package br.com.cambe.tornadoalert

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Agenda a próxima checagem com AlarmManager "while idle". Handlers/delay() NÃO acordam o aparelho
 * em Doze; alarmes setExactAndAllowWhileIdle/setAndAllowWhileIdle acordam (com a limitação do
 * sistema de ~1 disparo por 9 min por app em Doze profundo, salvo se o app estiver isento de
 * otimização de bateria — por isso o app pede essa isenção).
 */
object AlarmScheduler {
    private const val TAG = "AlarmScheduler"
    const val ACTION_TICK = "br.com.cambe.tornadoalert.action.TICK"

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 0,
            Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun schedule(ctx: Context, delaySec: Int) {
        val app = ctx.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = SystemClock.elapsedRealtime() + delaySec * 1000L
        val pi = pending(app)
        val exactAllowed = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Alarme exato negado; usando inexato: ${e.message}")
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        }
    }

    fun cancel(ctx: Context) {
        val app = ctx.applicationContext
        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(app))
    }
}
