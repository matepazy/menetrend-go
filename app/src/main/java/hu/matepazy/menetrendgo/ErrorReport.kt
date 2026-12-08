package hu.matepazy.menetrendgo

import android.content.Context
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.util.Locale

internal const val ErrorReportUrl = "https://matepazy.com/report-error"

/** The app and device facts the matepazy.com error form accepts as diagnostics. */
internal data class ReportDevice(
    val packageName: String, val version: String, val versionCode: Int, val build: String,
    val android: String, val sdk: Int, val device: String, val locale: String,
)

/**
 * Query parameters for the error form (service `menetrend-go`). Values are cleaned to the form's character rules and
 * kept under its limits, because it silently drops an invalid or oversized value; logs keep their newest entries.
 */
internal object ErrorReport {
    const val SERVICE = "menetrend-go"
    // Well under the form's 12 000 so the URL stays short enough for every Custom Tabs provider.
    const val LOG_CHARS = 8_000
    const val SETTINGS_CHARS = 4_000

    private fun clean(value: String, allowed: Regex, max: Int) = value.replace(allowed, " ").replace(Regex(" {2,}"), " ").trim().take(max).trim()

    fun parameters(device: ReportDevice, logs: List<ErrorLogEntry>, settings: JSONObject?): List<Pair<String, String>> = buildList {
        add("service" to SERVICE)
        add("package" to device.packageName)
        add("version" to clean(device.version, Regex("""[^\p{L}\p{N}._\-+() ]"""), 64))
        add("versionCode" to device.versionCode.toString())
        add("build" to clean(device.build, Regex("""[^\p{L}\p{N}._\-]"""), 32))
        add("android" to clean(device.android, Regex("""[^\p{L}\p{N}._\-() ]"""), 32))
        add("sdk" to device.sdk.toString())
        add("device" to clean(device.device, Regex("""[^\p{L}\p{N}.,_\-+/() ]"""), 100))
        add("locale" to device.locale.takeIf { it.matches(Regex("""[A-Za-z]{2,8}([-_][A-Za-z0-9]{1,8})*""")) && it.length <= 35 }.orEmpty())
        ErrorLogFormat.tail(logs, LOG_CHARS).takeIf { it.isNotBlank() }?.let { add("logs" to it) }
        settings?.toString()?.takeIf { it.length <= SETTINGS_CHARS }?.let { add("settings" to it) }
    }.filter { it.second.isNotEmpty() }

    /** Settings that explain app behaviour, without anything personal: no stations, searches, passes, map URL or location. */
    fun settings(vm: AppState): JSONObject = JSONObject()
        .put("theme", vm.theme)
        .put("dataSource", vm.dataSourceMode.id)
        .put("mapType", vm.mapType.id)
        .put("customMap", vm.customMapEnabled)
        .put("mapStops", vm.showMapStops)
        .put("rapidRefresh", vm.rapidRefresh)
        .put("offlineMode", OfflineStatus.forced)
        .put("offlineFeeds", OfflineSchedules.installed.size)
        .put("savedEnabled", vm.savedEnabled)
        .put("passesEnabled", vm.passesEnabled)
        .put("navLiquid", vm.navLiquid)
        .put("navLabels", vm.navLabels)
        .put("autoUpdates", vm.updates.enabled)
        .put("journeyTracking", vm.journeyTrackingBetaEnabled)
        .put("shakeToReport", vm.shakeToReport)
        .put("developer", vm.developerSettingsUnlocked)

    fun device(context: Context) = ReportDevice(context.packageName, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.BUILD_TYPE,
        Build.VERSION.RELEASE.orEmpty(), Build.VERSION.SDK_INT, "${Build.MANUFACTURER} ${Build.MODEL}", Locale.getDefault().toLanguageTag())

    fun uri(context: Context, vm: AppState): Uri = Uri.parse(ErrorReportUrl).buildUpon().apply {
        parameters(device(context), ErrorLog.entries, settings(vm)).forEach { (key, value) -> appendQueryParameter(key, value) }
    }.build()
}
