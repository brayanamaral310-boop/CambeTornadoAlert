package br.com.cambe.tornadoalert

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Serviço em primeiro plano persistente (notificação fixa obrigatória).
 *  - Android 7-8: startForegroundService/ startForeground clássicos.
 *  - Android 14+: tipo "specialUse" declarado no manifest e informado em startForeground.
 * A cadência das checagens vem do AlarmManager (acorda o aparelho em Doze); este serviço mantém o
 * processo prioritário vivo e é quem toca o MP3 do alerta com a tela apagada.
 */
class MonitorService : Service() {

    companion object {
        private const val TAG = "MonitorService"
        const val ACTION_START = "br.com.cambe.tornadoalert.action.START"
        const val ACTION_STOP = "br.com.cambe.tornadoalert.action.STOP"
        private const val NOTIF_ID = 1001

        @Volatile var instance: MonitorService? = null
        val isRunning: Boolean get() = instance != null

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, MonitorService::class.java).setAction(ACTION_START)
            )
        }

        fun stopAll(ctx: Context) {
            val app = ctx.applicationContext
            AlarmScheduler.cancel(app)
            WatchdogWorker.cancel(app)
            app.stopService(Intent(app, MonitorService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val busy = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        NotificationHelper.createChannels(this)
        try {
            enterForeground(currentText())
        } catch (e: Exception) {
            Log.e(TAG, "Não foi possível entrar em primeiro plano: ${e.message}")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.setMonitoringEnabled(this, false)
            AlarmScheduler.cancel(this)
            WatchdogWorker.cancel(this)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        checkNow()
        return START_STICKY
    }

    /** Executa um ciclo agora (ignora se já houver um em andamento) e agenda o próximo. */
    fun checkNow() {
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                val r = MonitoringEngine.runCycle(applicationContext)
                AlarmScheduler.schedule(applicationContext, r.nextDelaySec)
                updateNotification()
            } catch (e: Exception) {
                Log.e(TAG, "Erro inesperado no ciclo: ${e.message}")
                AlarmScheduler.schedule(applicationContext, 300)
            } finally {
                busy.set(false)
            }
        }
    }

    private fun enterForeground(text: String) {
        val n = NotificationHelper.buildMonitorNotification(this, text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun currentText(): String {
        val s = MonitorState.snapshot.value ?: Prefs.loadSnapshot(this)
            ?: return "Monitoramento ativo • aguardando primeira leitura"
        return "Tornado: ${Fmt.pct(s.assessment.probabilityPercent)}% (${s.assessment.level.label}) • " +
            "rajadas ${Fmt.n0(s.reading.windGustKmh)} km/h • ${Fmt.time(s.reading.fetchedAtMs)}"
    }

    private fun updateNotification() {
        val text = currentText() + "\n" + MonitorState.status.value
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIF_ID, NotificationHelper.buildMonitorNotification(this, text))
    }

    override fun onDestroy() {
        instance = null
        scope.cancel()
        super.onDestroy()
    }
}
