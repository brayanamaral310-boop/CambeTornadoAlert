package br.com.cambe.tornadoalert

import android.content.Context
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sincronização OTA opcional do MP3 do alerta. Se a config remota trouxer audio.customUrl (HTTPS),
 * o arquivo é baixado para filesDir e passa a substituir o res/raw/alerta.mp3. Se o campo for
 * esvaziado, voltamos ao MP3 embutido.
 */
object AudioAssetSync {
    private const val TAG = "AudioAssetSync"
    const val FILE = "alerta_custom.mp3"
    private const val MAX_BYTES = 5 * 1024 * 1024

    /** Chamar em thread de I/O. */
    fun sync(ctx: Context, url: String) {
        val app = ctx.applicationContext
        val dest = File(app.filesDir, FILE)
        if (url.isBlank()) {
            if (dest.exists()) dest.delete()
            Prefs.setCustomAudioUrl(app, "")
            return
        }
        if (url == Prefs.customAudioUrl(app) && dest.exists()) return

        val tmp = File(app.filesDir, "$FILE.tmp")
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            try {
                require(conn.responseCode == HttpURLConnection.HTTP_OK) { "HTTP ${conn.responseCode}" }
                var total = 0
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            require(total <= MAX_BYTES) { "MP3 maior que 5 MB" }
                            out.write(buf, 0, n)
                        }
                    }
                }
                require(total > 1024) { "MP3 suspeito (muito pequeno)" }
            } finally {
                conn.disconnect()
            }
            dest.delete()
            require(tmp.renameTo(dest)) { "Falha ao mover MP3 baixado" }
            Prefs.setCustomAudioUrl(app, url)
            Log.i(TAG, "Áudio OTA sincronizado")
        } catch (e: Exception) {
            tmp.delete()
            Log.w(TAG, "Falha ao sincronizar áudio (mantendo o atual): ${e.message}")
        }
    }
}
