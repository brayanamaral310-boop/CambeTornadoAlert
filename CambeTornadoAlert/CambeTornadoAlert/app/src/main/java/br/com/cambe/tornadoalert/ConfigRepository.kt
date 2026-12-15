package br.com.cambe.tornadoalert

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Configuração remota com cache local:
 *  1. Padrões embutidos (data classes de RemoteConfig) — sempre funcionam offline.
 *  2. Último JSON válido baixado, salvo em filesDir/remote_config.json.
 *  3. Download periódico (configPollMinutes) com ETag; JSON inválido é descartado e o cache é mantido.
 */
object ConfigRepository {
    private const val TAG = "ConfigRepository"
    private const val FILE = "remote_config.json"
    private const val MAX_BYTES = 64 * 1024

    @Volatile private var cached: RemoteConfig? = null

    /** Configuração vigente (cache em memória → arquivo → padrões). Não faz rede. */
    fun current(ctx: Context): RemoteConfig {
        cached?.let { return it }
        val f = File(ctx.applicationContext.filesDir, FILE)
        val cfg = try {
            if (f.exists()) RemoteConfig.parse(f.readText()) else RemoteConfig()
        } catch (e: Exception) {
            Log.w(TAG, "Cache de config inválido, usando padrões: ${e.message}")
            RemoteConfig()
        }
        cached = cfg
        return cfg
    }

    /** Baixa a config remota se estiver "vencida" (ou se [force]). Nunca lança exceção. */
    suspend fun refreshIfDue(ctx: Context, force: Boolean = false): RemoteConfig =
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            val cfg = current(app)
            val url = Prefs.remoteUrl(app)
            if (!url.startsWith("https://")) return@withContext cfg
            val age = System.currentTimeMillis() - Prefs.lastConfigFetchMs(app)
            if (!force && age < cfg.configPollMinutes * 60_000L) return@withContext cfg

            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 8_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("Accept", "application/json")
                // Com "force" ignoramos o ETag para sempre receber o conteúdo.
                if (!force) Prefs.etag(app)?.let { conn.setRequestProperty("If-None-Match", it) }
                try {
                    when (conn.responseCode) {
                        HttpURLConnection.HTTP_NOT_MODIFIED -> {
                            Prefs.setLastConfigFetchMs(app, System.currentTimeMillis())
                            cfg
                        }
                        HttpURLConnection.HTTP_OK -> {
                            val text = conn.inputStream.bufferedReader().use { it.readText() }
                            require(text.length <= MAX_BYTES) { "JSON de config grande demais" }
                            val newCfg = RemoteConfig.parse(text) // valida antes de gravar
                            val dest = File(app.filesDir, FILE)
                            val tmp = File(app.filesDir, "$FILE.tmp")
                            tmp.writeText(text)
                            if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest) }
                            cached = newCfg
                            Prefs.setEtag(app, conn.getHeaderField("ETag"))
                            Prefs.setLastConfigFetchMs(app, System.currentTimeMillis())
                            AudioAssetSync.sync(app, newCfg.audio.customUrl)
                            Log.i(TAG, "Config remota v${newCfg.configVersion} aplicada")
                            newCfg
                        }
                        else -> {
                            Log.w(TAG, "HTTP ${conn.responseCode} ao buscar config")
                            cfg
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Falha ao atualizar config remota (mantendo cache): ${e.message}")
                cfg
            }
        }
}
