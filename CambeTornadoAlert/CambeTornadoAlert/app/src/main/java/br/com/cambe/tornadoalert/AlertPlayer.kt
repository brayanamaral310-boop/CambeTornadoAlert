package br.com.cambe.tornadoalert

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import java.io.File

/**
 * Toca o MP3 do alerta no fluxo ALARM (toca com a tela apagada/bloqueada e ignora o volume de mídia)
 * e vibra em padrão repetitivo. Tudo roda na thread principal (Handler) e é idempotente.
 *
 * - Volume do fluxo de alarme é levado ao nível configurado (padrão 100%) e restaurado ao parar.
 * - MediaPlayer usa PARTIAL_WAKE_LOCK para a CPU não dormir durante o áudio.
 * - Parada automática após audio.maxLoopSeconds.
 * - Usa o MP3 baixado via OTA (se existir) e, se falhar, o res/raw/alerta.mp3 embutido.
 */
object AlertPlayer {
    private const val TAG = "AlertPlayer"
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var previousVolume = -1
    private var focusRequest: AudioFocusRequest? = null
    private var autoStop: Runnable? = null

    private val alarmAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 1200, 800)

    fun start(ctx: Context, cfg: RemoteConfig, playAudio: Boolean, vibrate: Boolean) {
        val app = ctx.applicationContext
        main.post {
            stopNow(app)
            if (!playAudio && !vibrate) return@post
            if (playAudio) startAudio(app, cfg)
            if (vibrate) startVibration(app, cfg.audio.loop)
            val r = Runnable { stopNow(app) }
            autoStop = r
            main.postDelayed(r, cfg.audio.maxLoopSeconds * 1000L)
        }
    }

    fun stop(ctx: Context) {
        val app = ctx.applicationContext
        main.post { stopNow(app) }
    }

    // ---- áudio ------------------------------------------------------------------------------

    private fun startAudio(app: Context, cfg: RemoteConfig) {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            previousVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val target = (max * cfg.audio.volumePercent / 100).coerceIn(1, max)
            am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
        } catch (e: SecurityException) {
            previousVolume = -1 // política do sistema (ex.: DND) impediu mexer no volume
        }
        requestFocus(am)
        player = buildPlayer(app, cfg.audio.loop)
        try {
            player?.start()
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar MediaPlayer: ${e.message}")
        }
    }

    private fun buildPlayer(app: Context, loop: Boolean): MediaPlayer? {
        val custom = File(app.filesDir, AudioAssetSync.FILE)
        if (custom.exists() && custom.length() > 0) {
            val mp = tryCreate(app, loop) { it.setDataSource(custom.absolutePath) }
            if (mp != null) return mp
        }
        return tryCreate(app, loop) { mp ->
            app.resources.openRawResourceFd(R.raw.alerta).use {
                mp.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
        }
    }

    private fun tryCreate(app: Context, loop: Boolean, source: (MediaPlayer) -> Unit): MediaPlayer? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(alarmAttrs)
            mp.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
            source(mp)
            mp.isLooping = loop
            mp.setOnCompletionListener { if (!loop) stopNow(app) }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Erro de reprodução what=$what extra=$extra")
                stopNow(app)
                true
            }
            mp.prepare()
            mp
        } catch (e: Exception) {
            Log.w(TAG, "Não foi possível preparar o áudio: ${e.message}")
            mp.release()
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun requestFocus(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= 26) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(alarmAttrs)
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        } else {
            am.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        }
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus(am: AudioManager) {
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            am.abandonAudioFocus(null)
        }
    }

    // ---- vibração ---------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun vibrator(app: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    @Suppress("DEPRECATION")
    private fun startVibration(app: Context, loop: Boolean) {
        val v = vibrator(app) ?: return
        if (!v.hasVibrator()) return
        val repeat = if (loop) 0 else -1
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createWaveform(vibrationPattern, repeat), alarmAttrs)
        } else {
            v.vibrate(vibrationPattern, repeat)
        }
    }

    // ---- parada -----------------------------------------------------------------------------

    private fun stopNow(app: Context) {
        autoStop?.let { main.removeCallbacks(it) }
        autoStop = null

        player?.let {
            try { if (it.isPlaying) it.stop() } catch (_: Exception) { }
            it.release()
        }
        player = null

        vibrator(app)?.cancel()

        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (previousVolume >= 0) {
            try { am.setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0) } catch (_: SecurityException) { }
            previousVolume = -1
        }
        abandonFocus(am)
    }
}
