package hu.matepazy.menetrendgo

import android.content.SharedPreferences

/** Moves every installation to the aggregated source once. Upgrades that were not already aggregated
 * (the old default or a chosen Egyforrásos mode) get the one-time notice. */
internal fun initializeDataSourcePreferences(prefs: SharedPreferences, existingInstallation: Boolean) {
    if (prefs.getString("data_source_mode", null) == DataSourceMode.Aggregated.id) return
    prefs.edit()
        .putString("data_source_mode", DataSourceMode.Aggregated.id)
        .putBoolean("data_source_intro_pending", existingInstallation)
        .apply()
}
