package hu.matepazy.menetrendgo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.Interceptor
import java.io.IOException

/** Whether the app is in offline mode: Android reports no working internet, or MÁVPlusz stopped answering.
 * The provider flag clears on the next successful request, or as soon as the connection comes back. */
object OfflineStatus {
    /** What Android reports; [deviceOffline] adds the developer simulation. */
    private var systemOffline by mutableStateOf(false)
    val deviceOffline get() = systemOffline || DevTools.settings.deviceOffline
    var providerDown by mutableStateOf(false); private set
    /** The user's own Offline mód: the app makes no network request at all while it is on. */
    var forced by mutableStateOf(false); private set
    /** The current connection is billed by usage (mobile data, a phone hotspot); offline timetables wait for Wi-Fi then. */
    var metered by mutableStateOf(false); private set
    val active get() = forced || deviceOffline || providerDown
    @Volatile private var registered = false

    fun init(context: Context) {
        if (registered) return
        registered = true
        forced = context.getSharedPreferences("offline_schedules", Context.MODE_PRIVATE).getBoolean("forced_offline", false)
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        manager.getNetworkCapabilities(manager.activeNetwork).let { systemOffline = !online(it); metered = metered(it) }
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                metered = metered(capabilities); update(online(capabilities))
            }
            override fun onLost(network: Network) = update(false)
        })
    }

    private fun online(capabilities: NetworkCapabilities?) = capabilities != null &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private fun metered(capabilities: NetworkCapabilities?) =
        capabilities != null && !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

    private fun update(online: Boolean) {
        // A returning connection gives the provider a fresh chance instead of keeping an old failure.
        if (online && systemOffline) providerDown = false
        systemOffline = !online
    }

    fun chooseForced(context: Context, enabled: Boolean) {
        forced = enabled
        context.getSharedPreferences("offline_schedules", Context.MODE_PRIVATE).edit().putBoolean("forced_offline", enabled).apply()
        if (!enabled) {
            providerDown = false
            // Work that waited for the network resumes on its own.
            OfflineScheduleJob.startDownloads(context)
            OfflineScheduleJob.scheduleRefresh(context)
        }
    }

    /** Every network client calls this first; it fails before any connection is opened. */
    fun requireNetwork() { if (forced) throw ForcedOffline() }
    val interceptor = Interceptor { chain -> requireNetwork(); DevTools.interceptor.intercept(chain) }

    fun providerFailed() { if (!providerDown) providerDown = true }
    fun providerReachable() { if (providerDown) providerDown = false }
}

/** A request refused because the user switched on Offline mód. */
class ForcedOffline : IOException("Offline mód bekapcsolva: az alkalmazás nem használ internetet.")
