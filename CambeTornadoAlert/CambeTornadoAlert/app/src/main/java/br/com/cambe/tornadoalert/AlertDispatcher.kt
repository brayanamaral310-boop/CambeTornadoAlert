package br.com.cambe.tornadoalert

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Orquestra um alerta: checa o DND, acende a tela, posta a notificação de tela cheia, toca o MP3 e
 * vibra (só com DND desligado) e grava o alerta ativo até o usuário tocar em "OK / DISPENSAR".
 */
object AlertDispatcher {
    private const val TAG = "AlertDispatcher"
    const val NOTIF_ID = 2001
    const val ACTION_DISMISS = "br.com.cambe.tornadoalert.action.DISMISS"
    private val VIBE = longArrayOf(0, 800, 400, 800, 400, 1200)

    // ---- textos -----------------------------------------------------------------------------

    private fun render(template: String, s: Snapshot): String {
        val r = s.reading
        return template
            .replace("{prob}", Fmt.pct(s.assessment.probabilityPercent))
            .replace("{gust}", Fmt.n0(r.windGustKmh))
            .replace("{wind}", Fmt.n0(r.windSpeedKmh))
            .replace("{pressure}", Fmt.n1(r.pressureHpa))
            .replace("{condition}", WeatherCodes.describe(r.weatherCode))
            .replace("{level}", s.assessment.level.label)
            .replace("{cape}", r.capeMaxNext3hJkg?.let { Fmt.n0(it) } ?: "n/d")
            .replace("{city}", "Cambé-PR")
    }

    fun title(a: ActiveAlert, cfg: RemoteConfig): String =
        (if (a.isTest) "[TESTE] " else "") + render(cfg.alert.title, a.snapshot)

    fun message(a: ActiveAlert, cfg: RemoteConfig): String {
        val tpl = if (a.snapshot.assessment.level == RiskLevel.EXTREME) cfg.alert.messageExtreme else cfg.alert.message
        val prefix = if (a.isTest) "Este é um TESTE com dados meteorológicos reais atuais. " else ""
        return prefix + render(tpl, a.snapshot)
    }

    fun footer(a: ActiveAlert, cfg: RemoteConfig): String = render(cfg.alert.footer, a.snapshot)

    // ---- disparo ----------------------------------------------------------------------------

    fun raise(ctx: Context, snap: Snapshot, cfg: RemoteConfig, isTest: Boolean) {
        val app = ctx.applicationContext
        NotificationHelper.createChannels(app)

        val alert = ActiveAlert(snap, isTest, System.currentTimeMillis())
        Prefs.saveActiveAlert(app, alert)
        MonitorState.active.value = alert

        // Regra de DND: com o Não Perturbe ligado, nada de som/vibração — só o visual.
        val dnd = DndChecker.isDndOn(app)
        val allowSound = cfg.features.audioEnabled && !dnd
        val allowVibe = cfg.features.vibrationEnabled && !dnd
        Log.i(TAG, "Alerta: prob=${snap.assessment.probabilityPercent}% dnd=$dnd som=$allowSound vibra=$allowVibe teste=$isTest")

        wakeScreen(app)

        // Se o serviço em primeiro plano está vivo, ele toca o MP3 (controle total de volume/loop).
        // Se não, o canal "loud" faz o sistema tocar o som (alarme) como plano B.
        val serviceHandlesAudio = MonitorService.isRunning
        val channelMakesNoise = !serviceHandlesAudio && (allowSound || allowVibe)
        val channel = if (channelMakesNoise) NotificationHelper.CH_ALERT_LOUD else NotificationHelper.CH_ALERT_SILENT

        val activityIntent = Intent(app, AlertActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPi = PendingIntent.getActivity(app, 10, activityIntent, NotificationHelper.PI_FLAGS)
        val dismissPi = PendingIntent.getBroadcast(
            app, 11, Intent(app, DismissReceiver::class.java).setAction(ACTION_DISMISS), NotificationHelper.PI_FLAGS
        )

        val body = message(alert, cfg)
        val builder = NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_warning)
            .setContentTitle(title(alert, cfg))
            .setContentText("Prob. de tornado ${Fmt.pct(snap.assessment.probabilityPercent)}% • rajadas ${Fmt.n0(snap.reading.windGustKmh)} km/h")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(Color.parseColor("#C62828"))
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openPi)
            .addAction(0, "OK / DISPENSAR", dismissPi)
        if (cfg.features.fullScreenIntent) builder.setFullScreenIntent(openPi, true)

        if (Build.VERSION.SDK_INT < 26) {
            // Android 7.x: sem canais — som/vibração no próprio builder (e só se o DND permitir).
            if (channelMakesNoise && allowSound) builder.setSound(NotificationHelper.alertSoundUri(app), AudioManager.STREAM_ALARM)
            if (channelMakesNoise && allowVibe) builder.setVibrate(VIBE)
        }

        val notification = builder.build()
        if (channelMakesNoise && cfg.audio.loop) notification.flags = notification.flags or Notification.FLAG_INSISTENT

        if (NotificationManagerCompat.from(app).areNotificationsEnabled()) {
            app.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification)
        } else {
            Log.w(TAG, "Notificações bloqueadas pelo usuário; tentando só áudio + tela")
        }

        if (serviceHandlesAudio) AlertPlayer.start(app, cfg, allowSound, allowVibe)

        // Com o app visível, abre a tela de alerta direto (em segundo plano o Android 10+ bloqueia
        // este start; aí quem aparece é o full-screen intent da notificação).
        try {
            app.startActivity(activityIntent)
        } catch (e: Exception) {
            Log.d(TAG, "startActivity direto bloqueado (esperado em segundo plano): ${e.message}")
        }
    }

    /** Botão OK / DISPENSAR (tela ou notificação): para áudio/vibração e fecha o alerta. */
    fun dismiss(ctx: Context) {
        val app = ctx.applicationContext
        AlertPlayer.stop(app)
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        Prefs.clearActiveAlert(app)
        MonitorState.active.value = null
    }

    /** Acende a tela por alguns segundos (a AlertActivity também mantém a tela ligada). */
    @Suppress("DEPRECATION")
    private fun wakeScreen(app: Context) {
        try {
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "tornadoalert:screen"
            )
            wl.acquire(15_000L)
        } catch (e: Exception) {
            Log.w(TAG, "Não foi possível acender a tela: ${e.message}")
        }
    }
}
