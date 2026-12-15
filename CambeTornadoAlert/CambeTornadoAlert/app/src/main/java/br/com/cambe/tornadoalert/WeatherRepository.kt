package br.com.cambe.tornadoalert

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Busca dados REAIS da Open-Meteo para Cambé-PR. Se a requisição falhar, lança exceção:
 * nunca inventamos valores (o chamador mostra o erro e tenta de novo mais tarde).
 *
 * - `current`: temperatura, umidade, precipitação, código WMO, vento, rajadas, pressão de superfície.
 * - `hourly` (cape, surface_pressure) com 3h passadas e 3h à frente: o CAPE só existe como série
 *   horária; usamos o da hora atual e o máximo das próximas horas, além da tendência de pressão em 3h.
 */
object WeatherRepository {
    private const val TAG = "WeatherRepository"

    private fun url(): String =
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${BuildConfig.LATITUDE}&longitude=${BuildConfig.LONGITUDE}" +
            "&current=temperature_2m,relative_humidity_2m,precipitation,weather_code," +
            "wind_speed_10m,wind_gusts_10m,surface_pressure" +
            "&hourly=cape,surface_pressure&past_hours=3&forecast_hours=3" +
            "&wind_speed_unit=kmh&timezone=America%2FSao_Paulo"

    suspend fun fetch(): WeatherReading = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (attempt in 1..2) {
            try {
                return@withContext parse(download(url()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                Log.w(TAG, "Tentativa $attempt falhou: ${e.message}")
                if (attempt == 1) delay(1_500)
            }
        }
        throw last ?: IOException("Falha desconhecida ao buscar dados")
    }

    private fun download(u: String): String {
        val conn = URL(u).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("Accept", "application/json")
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Open-Meteo respondeu HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun JSONArray?.num(i: Int): Double? =
        if (this == null || i < 0 || i >= length() || isNull(i)) null else getDouble(i)

    private fun parse(text: String): WeatherReading {
        val root = JSONObject(text)
        val cur = root.getJSONObject("current")
        val timeIso = cur.getString("time")
        val pressure = cur.getDouble("surface_pressure")

        var capeNow: Double? = null
        var capeMax: Double? = null
        var dp3h: Double? = null

        val hourly = root.optJSONObject("hourly")
        if (hourly != null) {
            val times = hourly.getJSONArray("time")
            val hourKey = timeIso.take(13) // "2026-12-14T15"
            var idx = -1
            for (i in 0 until times.length()) {
                if (times.getString(i).startsWith(hourKey)) { idx = i; break }
            }
            if (idx >= 0) {
                val cape = hourly.optJSONArray("cape")
                val ps = hourly.optJSONArray("surface_pressure")
                capeNow = cape.num(idx)
                if (cape != null) {
                    capeMax = (idx..minOf(idx + 2, cape.length() - 1)).mapNotNull { cape.num(it) }.maxOrNull()
                }
                ps.num(idx - 3)?.let { dp3h = pressure - it }
            }
        }

        return WeatherReading(
            timeIso = timeIso,
            temperatureC = cur.getDouble("temperature_2m"),
            humidityPct = cur.optDouble("relative_humidity_2m", 0.0),
            precipitationMm = cur.optDouble("precipitation", 0.0),
            weatherCode = cur.optInt("weather_code", 0),
            windSpeedKmh = cur.optDouble("wind_speed_10m", 0.0),
            windGustKmh = cur.optDouble("wind_gusts_10m", 0.0),
            pressureHpa = pressure,
            capeNowJkg = capeNow,
            capeMaxNext3hJkg = capeMax,
            pressureChange3hHpa = dp3h,
            fetchedAtMs = System.currentTimeMillis()
        )
    }
}
