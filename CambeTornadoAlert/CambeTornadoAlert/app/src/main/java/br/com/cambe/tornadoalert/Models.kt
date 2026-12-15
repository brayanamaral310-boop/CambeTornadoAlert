package br.com.cambe.tornadoalert

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Formatação pt-BR usada na UI, notificações e textos de alerta. */
object Fmt {
    private val ptBR = Locale("pt", "BR")
    fun n0(v: Double): String = String.format(ptBR, "%.0f", v)
    fun n1(v: Double): String = String.format(ptBR, "%.1f", v)
    /** Abaixo de 10% mostra uma casa decimal (ex.: 0,3%), acima mostra inteiro. */
    fun pct(p: Double): String = if (p < 10.0) n1(p) else n0(p)
    fun time(ms: Long): String = SimpleDateFormat("dd/MM HH:mm", ptBR).format(Date(ms))
}

/** Leitura meteorológica real vinda da Open-Meteo. Campos nulos = dado indisponível na API. */
data class WeatherReading(
    val timeIso: String,
    val temperatureC: Double,
    val humidityPct: Double,
    val precipitationMm: Double,
    val weatherCode: Int,
    val windSpeedKmh: Double,
    val windGustKmh: Double,
    val pressureHpa: Double,
    val capeNowJkg: Double?,
    val capeMaxNext3hJkg: Double?,
    val pressureChange3hHpa: Double?,
    val fetchedAtMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("timeIso", timeIso); put("t", temperatureC); put("rh", humidityPct)
        put("precip", precipitationMm); put("code", weatherCode)
        put("wind", windSpeedKmh); put("gust", windGustKmh); put("p", pressureHpa)
        capeNowJkg?.let { put("capeNow", it) }
        capeMaxNext3hJkg?.let { put("capeMax", it) }
        pressureChange3hHpa?.let { put("dp3h", it) }
        put("fetchedAt", fetchedAtMs)
    }

    companion object {
        fun fromJson(o: JSONObject) = WeatherReading(
            timeIso = o.optString("timeIso"),
            temperatureC = o.optDouble("t"),
            humidityPct = o.optDouble("rh"),
            precipitationMm = o.optDouble("precip"),
            weatherCode = o.optInt("code"),
            windSpeedKmh = o.optDouble("wind"),
            windGustKmh = o.optDouble("gust"),
            pressureHpa = o.optDouble("p"),
            capeNowJkg = if (o.has("capeNow")) o.getDouble("capeNow") else null,
            capeMaxNext3hJkg = if (o.has("capeMax")) o.getDouble("capeMax") else null,
            pressureChange3hHpa = if (o.has("dp3h")) o.getDouble("dp3h") else null,
            fetchedAtMs = o.optLong("fetchedAt")
        )
    }
}

enum class RiskLevel(val label: String) {
    LOW("BAIXO"), MODERATE("MODERADO"), HIGH("ALTO"), EXTREME("EXTREMO");

    companion object {
        fun from(p: Double, t: Thresholds): RiskLevel = when {
            p >= t.extreme -> EXTREME
            p >= t.high -> HIGH
            p >= t.moderate -> MODERATE
            else -> LOW
        }
    }
}

data class Assessment(
    val probabilityPercent: Double,
    val level: RiskLevel,
    val factors: List<String>
)

/** Leitura + avaliação, persistida para a UI mostrar o último estado mesmo após reiniciar o processo. */
data class Snapshot(
    val reading: WeatherReading,
    val assessment: Assessment,
    val configVersion: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("reading", reading.toJson())
        put("prob", assessment.probabilityPercent)
        put("level", assessment.level.name)
        put("factors", JSONArray(assessment.factors))
        put("cfgv", configVersion)
    }

    companion object {
        fun fromJson(o: JSONObject): Snapshot {
            val arr = o.optJSONArray("factors")
            val factors = ArrayList<String>()
            if (arr != null) for (i in 0 until arr.length()) factors.add(arr.getString(i))
            return Snapshot(
                reading = WeatherReading.fromJson(o.getJSONObject("reading")),
                assessment = Assessment(
                    o.getDouble("prob"),
                    runCatching { RiskLevel.valueOf(o.getString("level")) }.getOrDefault(RiskLevel.LOW),
                    factors
                ),
                configVersion = o.optInt("cfgv")
            )
        }
    }
}

/** Alerta atualmente exibido (até o usuário tocar em OK). */
data class ActiveAlert(val snapshot: Snapshot, val isTest: Boolean, val raisedAtMs: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("snap", snapshot.toJson()); put("test", isTest); put("at", raisedAtMs)
    }

    companion object {
        fun fromJson(o: JSONObject) = ActiveAlert(
            Snapshot.fromJson(o.getJSONObject("snap")), o.optBoolean("test"), o.optLong("at")
        )
    }
}
