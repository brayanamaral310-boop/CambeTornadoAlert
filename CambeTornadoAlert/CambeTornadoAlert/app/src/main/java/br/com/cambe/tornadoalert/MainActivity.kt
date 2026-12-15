package br.com.cambe.tornadoalert

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var tvProb: TextView
    private lateinit var tvLevel: TextView
    private lateinit var tvDetails: TextView
    private lateinit var tvLive: TextView
    private lateinit var tvDnd: TextView
    private lateinit var tvPerms: TextView
    private lateinit var tvConfig: TextView
    private lateinit var etUrl: EditText
    private lateinit var btnToggle: Button
    private lateinit var btnCheck: Button
    private lateinit var btnTest: Button

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshUi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvProb = findViewById(R.id.tvProb)
        tvLevel = findViewById(R.id.tvLevel)
        tvDetails = findViewById(R.id.tvDetails)
        tvLive = findViewById(R.id.tvLive)
        tvDnd = findViewById(R.id.tvDnd)
        tvPerms = findViewById(R.id.tvPerms)
        tvConfig = findViewById(R.id.tvConfig)
        etUrl = findViewById(R.id.etUrl)
        btnToggle = findViewById(R.id.btnToggle)
        btnCheck = findViewById(R.id.btnCheck)
        btnTest = findViewById(R.id.btnTest)

        etUrl.setText(Prefs.remoteUrl(this))
        if (MonitorState.snapshot.value == null) Prefs.loadSnapshot(this)?.let { MonitorState.snapshot.value = it }

        btnToggle.setOnClickListener { toggleMonitoring() }
        btnCheck.setOnClickListener { runNow(test = false) }
        btnTest.setOnClickListener { runNow(test = true) }
        findViewById<Button>(R.id.btnPerms).setOnClickListener { requestNextPermission() }
        findViewById<Button>(R.id.btnSaveUrl).setOnClickListener { saveUrl() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { MonitorState.snapshot.collect { render(it) } }
                launch { MonitorState.status.collect { tvLive.text = it } }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
        // Se o usuário deixou o monitoramento ligado mas o serviço morreu, religa ao abrir o app.
        if (Prefs.monitoringEnabled(this) && !MonitorService.isRunning) runCatching { MonitorService.start(this) }
    }

    // ---- ações --------------------------------------------------------------------------------

    private fun toggleMonitoring() {
        val on = !Prefs.monitoringEnabled(this)
        Prefs.setMonitoringEnabled(this, on)
        if (on) {
            MonitorService.start(this)
            WatchdogWorker.schedule(this)
        } else {
            MonitorService.stopAll(this)
        }
        refreshUi()
    }

    /** Roda um ciclo com dados reais. Em test=true dispara o alerta (marcado como TESTE). */
    private fun runNow(test: Boolean) {
        btnTest.isEnabled = false
        btnCheck.isEnabled = false
        MonitorState.status.value = "Buscando dados reais na Open-Meteo…"
        lifecycleScope.launch {
            val res = MonitoringEngine.runCycle(applicationContext, forceAlert = test, forceConfig = true)
            btnTest.isEnabled = true
            btnCheck.isEnabled = true
            if (res.error != null) {
                Toast.makeText(this@MainActivity, "Sem dados reais agora: ${res.error}", Toast.LENGTH_LONG).show()
            }
            refreshUi()
        }
    }

    private fun saveUrl() {
        val url = etUrl.text.toString().trim()
        if (url.isNotEmpty() && !url.startsWith("https://")) {
            Toast.makeText(this, "Use uma URL HTTPS.", Toast.LENGTH_LONG).show()
            return
        }
        Prefs.setRemoteUrl(this, url)
        Prefs.setEtag(this, null)
        Prefs.setLastConfigFetchMs(this, 0L)
        lifecycleScope.launch {
            val cfg = ConfigRepository.refreshIfDue(applicationContext, force = true)
            Toast.makeText(this@MainActivity, "Config v${cfg.configVersion} ativa", Toast.LENGTH_SHORT).show()
            refreshUi()
        }
    }

    // ---- UI ----------------------------------------------------------------------------------

    private fun render(s: Snapshot?) {
        refreshUi()
        if (s == null) return
        val a = s.assessment
        val r = s.reading
        tvProb.text = "${Fmt.pct(a.probabilityPercent)}%"
        tvProb.setTextColor(
            when (a.level) {
                RiskLevel.LOW -> Color.parseColor("#4CAF50")
                RiskLevel.MODERATE -> Color.parseColor("#FFC107")
                RiskLevel.HIGH -> Color.parseColor("#FF7043")
                RiskLevel.EXTREME -> Color.parseColor("#FF1744")
            }
        )
        tvLevel.text = "Risco ${a.level.label} • ${WeatherCodes.describe(r.weatherCode)}"
        tvDetails.text =
            "Temperatura ${Fmt.n1(r.temperatureC)} °C • Umidade ${Fmt.n0(r.humidityPct)}%\n" +
                "Precipitação ${Fmt.n1(r.precipitationMm)} mm • Vento ${Fmt.n0(r.windSpeedKmh)} km/h • " +
                "Rajadas ${Fmt.n0(r.windGustKmh)} km/h\n" +
                "Pressão ${Fmt.n1(r.pressureHpa)} hPa" +
                (r.pressureChange3hHpa?.let { " (Δ3h ${Fmt.n1(it)})" } ?: "") + "\n" +
                "CAPE agora ${r.capeNowJkg?.let { Fmt.n0(it) } ?: "n/d"} J/kg • " +
                "próx. 3h ${r.capeMaxNext3hJkg?.let { Fmt.n0(it) } ?: "n/d"} J/kg\n" +
                "Leitura: ${Fmt.time(r.fetchedAtMs)}\n\n" +
                "Fatores:\n• " + a.factors.joinToString("\n• ")
    }

    private fun refreshUi() {
        val cfg = ConfigRepository.current(this)
        val on = Prefs.monitoringEnabled(this)
        btnToggle.text = if (on) "Parar monitoramento" else "Iniciar monitoramento"
        btnTest.visibility = if (cfg.features.testButtonEnabled) android.view.View.VISIBLE else android.view.View.GONE
        tvDnd.text = if (DndChecker.isDndOn(this)) "Não Perturbe ATIVO: alertas só visuais (sem som/vibração)."
        else "Não Perturbe desligado: alertas tocam o MP3 e vibram."
        tvConfig.text = "Config remota v${cfg.configVersion} • checagem ${cfg.checkIntervalSeconds}s " +
            "(rápida ${cfg.fastCheckIntervalSeconds}s) • limiar de alerta ${Fmt.n1(cfg.alertThresholdPercent)}%"
        tvPerms.text = listOf(
            "Notificações" to notifOk(),
            "Ignorar otimização de bateria (Doze)" to batteryOk(),
            "Alarmes exatos" to exactOk(),
            "Alerta em tela cheia" to fullScreenOk()
        ).joinToString("\n") { (name, ok) -> (if (ok) "✔ " else "✖ ") + name }
    }

    // ---- permissões ---------------------------------------------------------------------------

    private fun notifOk() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun batteryOk() =
        (getSystemService(PowerManager::class.java)).isIgnoringBatteryOptimizations(packageName)

    private fun exactOk() = Build.VERSION.SDK_INT < 31 ||
        (getSystemService(AlarmManager::class.java)).canScheduleExactAlarms()

    private fun fullScreenOk() = Build.VERSION.SDK_INT < 34 ||
        (getSystemService(NotificationManager::class.java)).canUseFullScreenIntent()

    private fun requestNextPermission() {
        val pkg = Uri.parse("package:$packageName")
        when {
            !notifOk() -> notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            !batteryOk() -> openSettings(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
            !exactOk() -> openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
            !fullScreenOk() -> openSettings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            else -> Toast.makeText(this, "Todas as permissões já foram concedidas.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }
}
