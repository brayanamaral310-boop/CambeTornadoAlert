package br.com.cambe.tornadoalert

import kotlin.math.exp
import kotlin.math.ln

/**
 * Estimador EXPERIMENTAL da probabilidade (%) de tornado nas próximas horas em Cambé-PR.
 *
 * Modelo logístico simples e transparente:
 *   logit(p) = logit(base) + Σ pesos dos indicadores
 *
 * Calibração de intenção para o Sul do Brasil (tornados são raros e quase sempre ligados a
 * supercélulas/linhas de instabilidade com trovoada forte):
 *  - Tempo calmo / chuva comum → ~0,1% (probabilidade-base).
 *  - Trovoada isolada com CAPE moderado → poucos %.
 *  - Só passa de ~12% (nível ALTO) quando vários indicadores se alinham: trovoada (com granizo),
 *    chuva intensa, CAPE alto, rajadas fortes, queda de pressão e ar quente/úmido.
 *  - Teto padrão de 50%: sem dados de cisalhamento/helicidade/radar não há como afirmar mais.
 *
 * Os pesos são aditivos no espaço logit e escalados por `estimator.weightScale` (remoto).
 * Nada aqui usa números fictícios: se um dado (ex.: CAPE) vier nulo, ele é ignorado e isso aparece
 * na lista de fatores.
 */
object TornadoEstimator {

    fun assess(r: WeatherReading, cfg: RemoteConfig): Assessment {
        val e = cfg.estimator
        val factors = ArrayList<String>()
        var z = 0.0
        fun add(weight: Double, why: String) {
            z += weight * e.weightScale
            factors.add(why)
        }

        // 1) Convecção ativa segundo o código WMO.
        val thunder = r.weatherCode in setOf(95, 96, 99)
        when (r.weatherCode) {
            96, 99 -> add(2.0, "Trovoada com granizo (${WeatherCodes.describe(r.weatherCode)})")
            95 -> add(1.6, "Trovoada em andamento")
        }

        // 2) Intensidade da precipitação.
        val heavy = r.weatherCode in setOf(65, 67, 82) || r.precipitationMm >= 7.5
        val moderate = r.weatherCode in setOf(63, 81) || r.precipitationMm >= 2.5
        when {
            heavy -> add(0.7, "Chuva forte (${Fmt.n1(r.precipitationMm)} mm)")
            moderate -> add(0.35, "Chuva moderada (${Fmt.n1(r.precipitationMm)} mm)")
            r.weatherCode == 80 -> add(0.2, "Pancadas de chuva")
        }

        // 3) Instabilidade: maior CAPE entre agora e as próximas 3 horas.
        val cape = listOfNotNull(r.capeNowJkg, r.capeMaxNext3hJkg).maxOrNull()
        if (cape == null) {
            factors.add("CAPE indisponível (ignorado)")
        } else when {
            cape >= 4000 -> add(1.6, "CAPE extremo (${Fmt.n0(cape)} J/kg)")
            cape >= 2500 -> add(1.2, "CAPE muito alto (${Fmt.n0(cape)} J/kg)")
            cape >= 1000 -> add(0.7, "CAPE alto (${Fmt.n0(cape)} J/kg)")
            cape >= 500 -> add(0.3, "CAPE moderado (${Fmt.n0(cape)} J/kg)")
        }

        // 4) Rajadas de vento à superfície.
        val g = r.windGustKmh
        when {
            g >= 110 -> add(1.6, "Rajadas destrutivas (${Fmt.n0(g)} km/h)")
            g >= 90 -> add(1.2, "Rajadas muito fortes (${Fmt.n0(g)} km/h)")
            g >= 70 -> add(0.7, "Rajadas fortes (${Fmt.n0(g)} km/h)")
            g >= 50 -> add(0.3, "Rajadas moderadas (${Fmt.n0(g)} km/h)")
        }

        // 5) Queda rápida de pressão em 3 h (aproximação de sistema forte).
        r.pressureChange3hHpa?.let { dp ->
            when {
                dp <= -5.0 -> add(0.6, "Queda de pressão forte (${Fmt.n1(dp)} hPa/3h)")
                dp <= -3.0 -> add(0.3, "Queda de pressão (${Fmt.n1(dp)} hPa/3h)")
            }
        }

        // 6) Massa de ar quente e úmida (combustível da tempestade).
        if (r.temperatureC >= 26.0 && r.humidityPct >= 65.0) {
            add(0.3, "Ar quente e úmido (${Fmt.n1(r.temperatureC)} °C, ${Fmt.n0(r.humidityPct)}%)")
        }

        // 7) Alinhamento de indicadores severos (só então a estimativa sobe de verdade).
        if (thunder && (cape ?: 0.0) >= 1500.0 && g >= 60.0) {
            add(0.8, "Alinhamento: trovoada + CAPE ≥ 1500 + rajadas ≥ 60 km/h")
        }

        if (factors.isEmpty()) factors.add("Sem indicadores convectivos relevantes")

        val base = (e.baseProbabilityPercent / 100.0).coerceIn(1e-5, 0.5)
        val logit = ln(base / (1.0 - base)) + z
        val pct = (100.0 / (1.0 + exp(-logit))).coerceIn(0.0, e.maxProbabilityPercent)
        val rounded = Math.round(pct * 10.0) / 10.0
        return Assessment(rounded, RiskLevel.from(rounded, cfg.thresholds), factors)
    }
}
