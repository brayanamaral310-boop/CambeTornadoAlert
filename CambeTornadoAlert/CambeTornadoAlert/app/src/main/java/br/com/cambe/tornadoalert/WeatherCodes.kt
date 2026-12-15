package br.com.cambe.tornadoalert

/** Descrição em português dos códigos WMO usados pela Open-Meteo. */
object WeatherCodes {
    fun describe(code: Int): String = when (code) {
        0 -> "Céu limpo"
        1 -> "Predominantemente limpo"
        2 -> "Parcialmente nublado"
        3 -> "Nublado"
        45, 48 -> "Nevoeiro"
        51, 53, 55 -> "Garoa"
        56, 57 -> "Garoa congelante"
        61 -> "Chuva fraca"
        63 -> "Chuva moderada"
        65 -> "Chuva forte"
        66, 67 -> "Chuva congelante"
        71, 73, 75, 77 -> "Neve"
        80 -> "Pancadas de chuva fracas"
        81 -> "Pancadas de chuva moderadas"
        82 -> "Pancadas de chuva violentas"
        85, 86 -> "Pancadas de neve"
        95 -> "Trovoada"
        96 -> "Trovoada com granizo leve"
        99 -> "Trovoada com granizo forte"
        else -> "Código WMO $code"
    }
}
