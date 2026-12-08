package hu.matepazy.menetrendgo

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

class MenetrendGoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ErrorLog.init(this)
        // Saved data is rewritten to the current schema before any screen, widget or service reads it.
        DataMigration.run(this)
        OfflineSchedules.init(this)
        OfflineStatus.init(this)
        OfflineExpiryNotifications.init(this)
        OfflineExpiryNotifications.schedule(this)
    }
}

/** Runs queued offline timetable downloads (on Wi-Fi, or on any network for feeds the rider allowed on mobile data),
 * and the weekly refresh (unmetered network, charging) when enabled. */
class OfflineScheduleJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        OfflineSchedules.init(this)
        OfflineStatus.init(this)
        // Offline mód: queued downloads wait, and the weekly refresh skips this run.
        if (OfflineStatus.forced) {
            if (params.jobId == EXPIRY) OfflineExpiryNotifications.check(this, announce = true)
            return false
        }
        jobs[params.jobId] = scope.launch {
            try {
                when (params.jobId) {
                    DOWNLOAD -> drainQueue()
                    REFRESH -> {
                        val catalog = runCatching { OfflineSchedules.catalog().first }.getOrDefault(emptyList())
                        for (feed in OfflineSchedules.installedAsFeeds(catalog)) OfflineSchedules.process(feed, onlyIfChanged = true)
                        // Seasonal lines without trips are tried again, in case their season has started.
                        for (feed in catalog.filter { it.id in OfflineSchedules.noService }) OfflineSchedules.process(feed)
                        drainQueue()
                    }
                    EXPIRY -> {
                        // A last try before warning: timetables that run out soon are fetched again on Wi-Fi.
                        if (OfflineSchedules.autoRefresh && !metered()) {
                            val today = java.time.LocalDate.now(Budapest)
                            val ids = OfflineExpiry.items(OfflineSchedules.installed, today).map { it.id }.toSet()
                            if (ids.isNotEmpty()) {
                                val catalog = runCatching { OfflineSchedules.catalog().first }.getOrDefault(emptyList())
                                for (feed in OfflineSchedules.installedAsFeeds(catalog).filter { it.id in ids }) OfflineSchedules.process(feed, onlyIfChanged = true)
                            }
                        }
                    }
                }
            } finally {
                OfflineExpiryNotifications.check(this@OfflineScheduleJob, announce = params.jobId == EXPIRY)
                withContext(NonCancellable + Dispatchers.Main) {
                    jobs.remove(params.jobId); jobFinished(params, false)
                    // Feeds left waiting for Wi-Fi get a job of their own.
                    if (params.jobId == DOWNLOAD || params.jobId == REFRESH) startDownloads(this@OfflineScheduleJob)
                }
            }
        }
        return true
    }

    private suspend fun drainQueue() {
        while (true) {
            running = true
            while (true) OfflineSchedules.process(OfflineSchedules.nextQueued(metered()) ?: break)
            running = false
            // A feed queued while the last one finished would otherwise wait for the next job.
            if (OfflineSchedules.nextQueued(metered()) == null) return
        }
    }

    private fun metered() = getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        running = false
        return true
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val DOWNLOAD = 7600
        private const val REFRESH = 7601
        private const val EXPIRY = 7602
        @Volatile private var running = false

        /** Schedules the download job: on any network when a queued feed may use mobile data, otherwise on Wi-Fi only. */
        fun startDownloads(context: Context) {
            if (running || !OfflineSchedules.hasQueued()) return
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val network = if (OfflineSchedules.queueAllowsMobile()) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
            scheduler.schedule(JobInfo.Builder(DOWNLOAD, ComponentName(context, OfflineScheduleJob::class.java))
                .setRequiredNetworkType(network).setPersisted(true).build())
        }

        /** The daily expiry check, started by the 9:00 alarm; it may download, so it runs as a job. */
        fun checkExpiry(context: Context) {
            if (OfflineSchedules.installed.isEmpty()) { OfflineExpiryNotifications.check(context, announce = false); return }
            context.getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(EXPIRY, ComponentName(context, OfflineScheduleJob::class.java))
                .setOverrideDeadline(TimeUnit.MINUTES.toMillis(15)).build())
        }

        fun scheduleRefresh(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!OfflineSchedules.autoRefresh || (OfflineSchedules.installed.isEmpty() && OfflineSchedules.noService.isEmpty())) { scheduler.cancel(REFRESH); return }
            if (scheduler.getPendingJob(REFRESH) != null) return
            scheduler.schedule(JobInfo.Builder(REFRESH, ComponentName(context, OfflineScheduleJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(true)
                .setPeriodic(TimeUnit.DAYS.toMillis(7)).setPersisted(true).build())
        }
    }
}
