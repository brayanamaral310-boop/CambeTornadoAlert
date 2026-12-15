package br.com.cambe.tornadoalert

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** Preferências locais simples (SharedPreferences). */
object Prefs {
    private fun sp(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("tornado_prefs", Context.MODE_PRIVATE)

    fun remoteUrl(c: Context): String =
        sp(c).getString("remote_url", BuildConfig.DEFAULT_REMOTE_CONFIG_URL) ?: ""
    fun setRemoteUrl(c: Context, v: String) = sp(c).edit().putString("remote_url", v.trim()).apply()

    fun monitoringEnabled(c: Context): Boolean = sp(c).getBoolean("monitoring", false)
    fun setMonitoringEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("monitoring", v).apply()

    fun etag(c: Context): String? = sp(c).getString("config_etag", null)
    fun setEtag(c: Context, v: String?) = sp(c).edit().putString("config_etag", v).apply()

    fun lastConfigFetchMs(c: Context): Long = sp(c).getLong("config_fetch_ms", 0L)
    fun setLastConfigFetchMs(c: Context, v: Long) = sp(c).edit().putLong("config_fetch_ms", v).apply()

    fun customAudioUrl(c: Context): String = sp(c).getString("custom_audio_url", "") ?: ""
    fun setCustomAudioUrl(c: Context, v: String) = sp(c).edit().putString("custom_audio_url", v).apply()

    fun lastAlertMs(c: Context): Long = sp(c).getLong("last_alert_ms", 0L)
    fun lastAlertLevel(c: Context): Int = sp(c).getInt("last_alert_level", -1)
    fun setLastAlert(c: Context, ms: Long, level: Int) =
        sp(c).edit().putLong("last_alert_ms", ms).putInt("last_alert_level", level).apply()

    fun saveSnapshot(c: Context, s: Snapshot) =
        sp(c).edit().putString("last_snapshot", s.toJson().toString()).apply()
    fun loadSnapshot(c: Context): Snapshot? = sp(c).getString("last_snapshot", null)?.let {
        runCatching { Snapshot.fromJson(JSONObject(it)) }.getOrNull()
    }

    fun saveActiveAlert(c: Context, a: ActiveAlert) =
        sp(c).edit().putString("active_alert", a.toJson().toString()).apply()
    fun loadActiveAlert(c: Context): ActiveAlert? = sp(c).getString("active_alert", null)?.let {
        runCatching { ActiveAlert.fromJson(JSONObject(it)) }.getOrNull()
    }
    fun clearActiveAlert(c: Context) = sp(c).edit().remove("active_alert").apply()
}
