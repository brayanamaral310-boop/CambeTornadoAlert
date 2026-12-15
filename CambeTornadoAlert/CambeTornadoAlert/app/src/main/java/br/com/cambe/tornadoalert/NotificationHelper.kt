package br.com.cambe.tornadoalert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * Canais de notificação (Android 8+). No Android 7.0 (API 24-25) não existem canais: o som e a
 * vibração são definidos diretamente no builder (ver AlertDispatcher).
 *
 * Atenção: depois de criado, o usuário é "dono" do canal; mudar som/importância no código só
 * vale após desinstalar o app ou criar um canal com outro ID.
 */
object NotificationHelper {
    const val CH_MONITOR = "monitor_status"
    const val CH_ALERT_SILENT = "alert_silent"
    const val CH_ALERT_LOUD = "alert_loud"

    val PI_FLAGS: Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun alertSoundUri(ctx: Context): Uri =
        Uri.parse("android.resource://${ctx.packageName}/${R.raw.alerta}")

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        nm.createNotificationChannel(
            NotificationChannel(CH_MONITOR, "Monitoramento contínuo", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Notificação fixa que mantém o monitoramento ativo em segundo plano."
                setShowBadge(false)
            }
        )

        // Alerta SEM som/vibração do sistema: usado com DND ligado e quando o serviço toca o MP3.
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT_SILENT, "Alerta de tornado (visual)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerta visual de risco de tornado, sem som do sistema."
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )

        // Alerta COM som de alarme + vibração: reserva quando o serviço não está ativo.
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT_LOUD, "Alerta de tornado (som)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerta de risco de tornado com som de alarme e vibração."
                setSound(
                    alertSoundUri(ctx),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 1200)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    fun buildMonitorNotification(ctx: Context, text: String): Notification {
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PI_FLAGS)
        val stop = PendingIntent.getService(
            ctx, 2,
            Intent(ctx, MonitorService::class.java).setAction(MonitorService.ACTION_STOP),
            PI_FLAGS
        )
        return NotificationCompat.Builder(ctx, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_warning)
            .setContentTitle("Monitor de tornado • Cambé-PR")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, "Parar", stop)
            .build()
    }
}
