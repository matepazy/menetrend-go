package hu.matepazy.menetrendgo

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** The fényjármű roster: the bundled snapshot, replaced by the copy in the GitHub repository
 * whenever that one is newer. MÁV publishes the runs week by week, so the repository copy
 * can be edited without a release. Nothing about the user is sent. */
object LightVehicles {
    private const val Asset = "fenyjarmuvek.json"
    private const val RemoteUrl = "https://raw.githubusercontent.com/matepazy/menetrend-go/main/app/src/main/assets/$Asset"
    private const val RefreshMillis = 6 * 3600_000L
    private val client by lazy {
        OkHttpClient.Builder().addInterceptor(OfflineStatus.interceptor)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    var catalog by mutableStateOf(LightCatalog.Empty); private set
    private var loaded = false
    private var checkedAt = 0L
    private val mutex = Mutex()

    private fun cache(context: Context) = File(context.filesDir, Asset)

    /** Load the newer of the bundled and the cached roster, then check GitHub at most every six hours. */
    suspend fun refresh(context: Context): Unit = mutex.withLock { withContext(Dispatchers.IO) {
        if (!loaded) {
            val bundled = runCatching { context.assets.open(Asset).reader().use { LightCatalog.parse(it.readText()) } }.getOrNull()
            val cached = runCatching { LightCatalog.parse(cache(context).readText()) }.getOrNull()
            newer(bundled, cached)?.let { withContext(Dispatchers.Main) { catalog = it } }
            loaded = true
        }
        val now = System.currentTimeMillis()
        if (now - checkedAt < RefreshMillis) return@withContext
        checkedAt = now
        try {
            val text = client.newCall(Request.Builder().url(RemoteUrl).header("Accept", "application/json").build()).execute().use { response ->
                check(response.isSuccessful) { "HTTP ${response.code}" }
                val body = response.body ?: error("Empty body")
                check(body.contentLength() <= 512 * 1024) { "Too large" }
                body.string().also { check(it.length <= 512 * 1024) { "Too large" } }
            }
            val remote = LightCatalog.parse(text)
            // The repository copy is authoritative unless the app ships a later one; an edit there need not bump the date.
            if ((remote.updated ?: java.time.LocalDate.MIN) >= (catalog.updated ?: java.time.LocalDate.MIN) && remote != catalog) {
                cache(context).writeText(text)
                withContext(Dispatchers.Main) { catalog = remote }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { checkedAt = now - RefreshMillis + 15 * 60_000L /* retry in 15 minutes */ }
    } }

    /** A schema-valid roster with the later "updated" date; ties keep the first. */
    private fun newer(a: LightCatalog?, b: LightCatalog?): LightCatalog? = when {
        a == null || a.vehicles.isEmpty() -> b ?: a
        b == null -> a
        (b.updated ?: java.time.LocalDate.MIN) > (a.updated ?: java.time.LocalDate.MIN) -> b
        else -> a
    }
}
