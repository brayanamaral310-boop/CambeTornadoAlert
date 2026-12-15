package br.com.cambe.tornadoalert

import android.content.Context
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Um ciclo completo: atualiza config remota (se vencida) → busca clima real → estima a
 * probabilidade → decide se dispara alerta. Usado pelo serviço, pelo watchdog e pelos botões da UI.
 * O Mutex impede dois ciclos simultâneos.
 */
object MonitoringEngine {
    private const val TAG = "MonitoringEngine"
    private val mutex = Mutex()

    data class CycleResult(val nextDelaySec: Int, val snapshot: Snapshot?, val error: String?)

    /**
     * @param forceAlert true no botão "Test Alert": dispara o alerta com a telemetria REAL atual
     *                   (a probabilidade mostrada é a calculada de verdade, só marcada como teste).
     *                   Se a busca de dados falhar, nenhum alerta é disparado (nunca inventamos dados).
     * @param forceConfig força o download da config remota ignorando o intervalo de polling.
     */
    suspend fun runCycle(ctx: Context, forceAlert: Boolean = false, forceConfig: Boolean = false): CycleResult =
        mutex.withLock { cycle(ctx.applicationContext, forceAlert, forceConfig) }

    private suspend fun cycle(app: Context, forceAlert: Boolean, forceConfig: Boolean): CycleResult {
        // WakeLock parcial durante a checagem (CPU acordada com a tela apagada); expira sozinho.
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tornadoalert:check")
        wl.acquire(120_000L)
        var cfg = ConfigRepository.current(app)
        try {
            cfg = ConfigRepository.refreshIfDue(app, forceConfig)

            if (!cfg.features.monitoringEnabled && !forceAlert) {
                MonitorState.status.value = "Monitoramento desativado remotamente (feature flag)"
                return CycleResult(cfg.checkIntervalSeconds, null, null)
            }

            val reading = WeatherRepository.fetch()
            val assessment = TornadoEstimator.assess(reading, cfg)
            val snap = Snapshot(reading, assessment, cfg.configVersion)
            MonitorState.snapshot.value = snap
            Prefs.saveSnapshot(app, snap)
            MonitorState.status.value = "Última leitura: ${Fmt.time(reading.fetchedAtMs)}"

            val now = System.currentTimeMillis()
            if (forceAlert) {
                AlertDispatcher.raise(app, snap, cfg, isTest = true)
            } else if (shouldAlert(app, snap, cfg, now)) {
                Prefs.setLastAlert(app, now, assessment.level.ordinal)
                AlertDispatcher.raise(app, snap, cfg, isTest = false)
            }

            // Com risco em elevação, checa com mais frequência.
            val fast = assessment.probabilityPercent >= cfg.thresholds.moderate
            return CycleResult(if (fast) cfg.fastCheckIntervalSeconds else cfg.checkIntervalSeconds, snap, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "Ciclo falhou: $msg")
            MonitorState.status.value = "Falha ao obter dados reais: $msg"
            return CycleResult(minOf(cfg.checkIntervalSeconds, 300), null, msg)
        } finally {
            if (wl.isHeld) wl.release()
        }
    }

    /** Dispara se acima do limiar e (fora do cooldown OU o nível de risco subiu desde o último alerta). */
    private fun shouldAlert(app: Context, snap: Snapshot, cfg: RemoteConfig, now: Long): Boolean {
        val a = snap.assessment
        if (a.probabilityPercent < cfg.alertThresholdPercent) return false
        val sinceLast = now - Prefs.lastAlertMs(app)
        val escalated = a.level.ordinal > Prefs.lastAlertLevel(app)
        return sinceLast >= cfg.alertCooldownMinutes * 60_000L || escalated
    }
}
