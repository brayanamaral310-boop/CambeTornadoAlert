package br.com.cambe.tornadoalert

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/**
 * Tela de alerta estilo Defesa Civil/EAS: fundo escuro/vermelho de alto contraste, símbolo ⚠,
 * probabilidade, rajadas, pressão, condição e mensagem. O botão "OK / DISPENSAR" para áudio e
 * vibração e fecha o alerta. Aparece sobre a tela de bloqueio e acende a tela.
 */
class AlertActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        setContentView(R.layout.activity_alert)

        // Após o processo ser recriado, o alerta ativo vem do armazenamento local.
        val alert = MonitorState.active.value
            ?: Prefs.loadActiveAlert(this)?.also { MonitorState.active.value = it }
        if (alert == null) { finish(); return }
        render(alert)

        findViewById<Button>(R.id.btnDismiss).setOnClickListener {
            AlertDispatcher.dismiss(this)
            finish()
        }

        // Se o alerta for dispensado pela notificação, esta tela fecha sozinha.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                MonitorState.active.collect { a -> if (a == null) finish() else render(a) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        MonitorState.active.value?.let { render(it) }
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun render(a: ActiveAlert) {
        val cfg = ConfigRepository.current(this)
        val r = a.snapshot.reading
        findViewById<TextView>(R.id.tvTitle).text = AlertDispatcher.title(a, cfg)
        findViewById<TextView>(R.id.tvProb).text = "${Fmt.pct(a.snapshot.assessment.probabilityPercent)}%"
        findViewById<TextView>(R.id.tvRisk).text = "RISCO ${a.snapshot.assessment.level.label}"
        findViewById<TextView>(R.id.tvDetails).text =
            "Rajadas de vento: ${Fmt.n0(r.windGustKmh)} km/h\n" +
                "Pressão: ${Fmt.n1(r.pressureHpa)} hPa" +
                (r.pressureChange3hHpa?.let { " (${Fmt.n1(it)} em 3 h)" } ?: "") + "\n" +
                "Condição: ${WeatherCodes.describe(r.weatherCode)}\n" +
                "CAPE: ${r.capeMaxNext3hJkg?.let { Fmt.n0(it) + " J/kg" } ?: "n/d"}\n" +
                "Leitura: ${Fmt.time(r.fetchedAtMs)}"
        findViewById<TextView>(R.id.tvMessage).text = AlertDispatcher.message(a, cfg)
        findViewById<TextView>(R.id.tvFooter).text = AlertDispatcher.footer(a, cfg)
    }
}
