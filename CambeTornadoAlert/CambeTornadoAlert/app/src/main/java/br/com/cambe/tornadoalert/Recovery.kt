package br.com.cambe.tornadoalert

import android.content.Context

/**
 * Garante que o monitoramento esteja vivo. Chamado pelo AlarmReceiver (a cada ciclo) e pelo
 * WatchdogWorker (rede de segurança a cada ~15 min).
 *
 * Caminho feliz: o serviço em primeiro plano está vivo → ele mesmo faz a checagem.
 * Se foi morto (OEM/economia de bateria): tenta reiniciá-lo; se o Android 12+ proibir iniciar um
 * serviço em primeiro plano a partir do segundo plano, faz a checagem direto aqui (inclusive
 * disparando alerta) e reagenda o alarme.
 */
object Recovery {
    suspend fun ensureRunning(ctx: Context, runCheck: Boolean) {
        val app = ctx.applicationContext
        if (!Prefs.monitoringEnabled(app)) return

        val svc = MonitorService.instance
        if (svc != null) {
            if (runCheck || isStale(app)) svc.checkNow()
            return
        }

        val started = runCatching { MonitorService.start(app) }.isSuccess
        if (started) return // o onStartCommand do serviço faz a checagem e reagenda

        val r = MonitoringEngine.runCycle(app)
        AlarmScheduler.schedule(app, r.nextDelaySec)
    }

    private fun isStale(app: Context): Boolean {
        val last = MonitorState.snapshot.value?.reading?.fetchedAtMs
            ?: Prefs.loadSnapshot(app)?.reading?.fetchedAtMs
            ?: 0L
        return System.currentTimeMillis() - last > ConfigRepository.current(app).checkIntervalSeconds * 2000L
    }
}
