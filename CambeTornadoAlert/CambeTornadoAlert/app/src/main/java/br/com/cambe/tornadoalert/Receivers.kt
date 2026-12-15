package br.com.cambe.tornadoalert

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Disparado pelo AlarmManager a cada ciclo (acorda o aparelho, inclusive em Doze). */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmScheduler.ACTION_TICK) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Recovery.ensureRunning(context, runCheck = true)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Reinicia o monitoramento após boot ou atualização do app (se estava ligado). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        if (!Prefs.monitoringEnabled(context)) return
        runCatching { MonitorService.start(context) }
        WatchdogWorker.schedule(context)
    }
}

/** Botão "OK / DISPENSAR" da notificação de alerta. */
class DismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlertDispatcher.dismiss(context)
    }
}
