package br.com.cambe.tornadoalert

import org.json.JSONObject

data class Thresholds(
    val moderate: Double = 4.0,
    val high: Double = 12.0,
    val extreme: Double = 25.0
)

/**
 * Textos do alerta. Placeholders aceitos: {prob} {gust} {wind} {pressure} {condition}
 * {level} {city} {cape}.
 */
data class AlertTexts(
    val title: String = "ALERTA DE DEFESA CIVIL • RISCO DE TORNADO",
    val message: String = "Condições favoráveis a tempestades severas em {city}. " +
        "Probabilidade estimada de tornado: {prob}% (estimativa experimental). " +
        "Rajadas de {gust} km/h. Afaste-se de janelas, abrigue-se em local fechado e resistente " +
        "e acompanhe os canais oficiais da Defesa Civil (199).",
    val messageExtreme: String = "RISCO EXTREMO em {city}: probabilidade estimada de tornado {prob}%, " +
        "rajadas de {gust} km/h. Procure abrigo AGORA em cômodo interno, no andar mais baixo, " +
        "longe de janelas. Em emergência, ligue 199 (Defesa Civil) ou 193 (Bombeiros).",
    val footer: String = "Estimativa automática e experimental com dados Open-Meteo. " +
        "Não substitui alertas oficiais da Defesa Civil, INMET ou SIMEPAR."
)

data class AudioCfg(
    val loop: Boolean = true,
    val maxLoopSeconds: Int = 120,
    val volumePercent: Int = 100,
    /** URL HTTPS opcional de um MP3 que substitui o res/raw/alerta.mp3 (sincronização OTA de ativo). */
    val customUrl: String = ""
)

data class Features(
    val audioEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val fullScreenIntent: Boolean = true,
    val testButtonEnabled: Boolean = true,
    val monitoringEnabled: Boolean = true
)

data class EstimatorCfg(
    /** Probabilidade-base (%) em tempo calmo, antes dos indicadores. */
    val baseProbabilityPercent: Double = 0.1,
    /** Multiplicador dos pesos dos indicadores (1.0 = padrão; <1 = mais conservador). */
    val weightScale: Double = 1.0,
    /** Teto da estimativa (%): o modelo não enxerga cisalhamento/rotação, então nunca passa disso. */
    val maxProbabilityPercent: Double = 50.0
)

/** Configuração atualizável remotamente. Todos os campos têm padrão seguro embutido no app. */
data class RemoteConfig(
    val configVersion: Int = 0,
    val checkIntervalSeconds: Int = 600,
    val fastCheckIntervalSeconds: Int = 180,
    val configPollMinutes: Int = 30,
    val alertThresholdPercent: Double = 12.0,
    val alertCooldownMinutes: Int = 60,
    val thresholds: Thresholds = Thresholds(),
    val alert: AlertTexts = AlertTexts(),
    val audio: AudioCfg = AudioCfg(),
    val features: Features = Features(),
    val estimator: EstimatorCfg = EstimatorCfg()
) {
    companion object {
        /**
         * Lê o JSON remoto, aplica padrões para campos ausentes e LIMITA todos os valores a faixas
         * seguras (um JSON errado/malicioso não consegue, por exemplo, pedir checagens a cada 1 s).
         * Lança exceção se o JSON for inválido ou a schemaVersion não for suportada.
         */
        fun parse(text: String): RemoteConfig {
            val o = JSONObject(text)
            require(o.optInt("schemaVersion", 1) == 1) { "schemaVersion não suportada" }
            val d = RemoteConfig()

            val th = o.optJSONObject("thresholds")
            val ts = listOf(
                th.dbl("moderate", d.thresholds.moderate),
                th.dbl("high", d.thresholds.high),
                th.dbl("extreme", d.thresholds.extreme)
            ).map { it.coerceIn(0.1, 99.0) }.sorted()

            val tx = o.optJSONObject("alert")
            val au = o.optJSONObject("audio")
            val ft = o.optJSONObject("features")
            val es = o.optJSONObject("estimator")

            val check = o.int("checkIntervalSeconds", d.checkIntervalSeconds).coerceIn(60, 3600)
            val customUrl = au.str("customUrl", "").trim()

            return RemoteConfig(
                configVersion = o.int("configVersion", 0),
                checkIntervalSeconds = check,
                fastCheckIntervalSeconds = o.int("fastCheckIntervalSeconds", d.fastCheckIntervalSeconds)
                    .coerceIn(30, 1800).coerceAtMost(check),
                configPollMinutes = o.int("configPollMinutes", d.configPollMinutes).coerceIn(5, 1440),
                alertThresholdPercent = o.dbl("alertThresholdPercent", d.alertThresholdPercent).coerceIn(0.5, 90.0),
                alertCooldownMinutes = o.int("alertCooldownMinutes", d.alertCooldownMinutes).coerceIn(1, 1440),
                thresholds = Thresholds(ts[0], ts[1], ts[2]),
                alert = AlertTexts(
                    title = tx.str("title", d.alert.title).take(120),
                    message = tx.str("message", d.alert.message).take(600),
                    messageExtreme = tx.str("messageExtreme", d.alert.messageExtreme).take(600),
                    footer = tx.str("footer", d.alert.footer).take(300)
                ),
                audio = AudioCfg(
                    loop = au.bool("loop", d.audio.loop),
                    maxLoopSeconds = au.int("maxLoopSeconds", d.audio.maxLoopSeconds).coerceIn(10, 600),
                    volumePercent = au.int("volumePercent", d.audio.volumePercent).coerceIn(10, 100),
                    customUrl = if (customUrl.startsWith("https://")) customUrl else ""
                ),
                features = Features(
                    audioEnabled = ft.bool("audioEnabled", d.features.audioEnabled),
                    vibrationEnabled = ft.bool("vibrationEnabled", d.features.vibrationEnabled),
                    fullScreenIntent = ft.bool("fullScreenIntent", d.features.fullScreenIntent),
                    testButtonEnabled = ft.bool("testButtonEnabled", d.features.testButtonEnabled),
                    monitoringEnabled = ft.bool("monitoringEnabled", d.features.monitoringEnabled)
                ),
                estimator = EstimatorCfg(
                    baseProbabilityPercent = es.dbl("baseProbabilityPercent", d.estimator.baseProbabilityPercent).coerceIn(0.01, 5.0),
                    weightScale = es.dbl("weightScale", d.estimator.weightScale).coerceIn(0.25, 2.0),
                    maxProbabilityPercent = es.dbl("maxProbabilityPercent", d.estimator.maxProbabilityPercent).coerceIn(5.0, 80.0)
                )
            )
        }
    }
}

// Auxiliares tolerantes a objeto nulo / chave ausente / valor null.
private fun JSONObject?.has2(k: String) = this != null && has(k) && !isNull(k)
private fun JSONObject?.dbl(k: String, def: Double): Double = if (has2(k)) this!!.optDouble(k, def) else def
private fun JSONObject?.int(k: String, def: Int): Int = if (has2(k)) this!!.optInt(k, def) else def
private fun JSONObject?.bool(k: String, def: Boolean): Boolean = if (has2(k)) this!!.optBoolean(k, def) else def
private fun JSONObject?.str(k: String, def: String): String = if (has2(k)) this!!.optString(k, def) else def
