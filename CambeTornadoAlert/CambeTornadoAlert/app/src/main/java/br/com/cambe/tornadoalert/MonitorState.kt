package br.com.cambe.tornadoalert

import kotlinx.coroutines.flow.MutableStateFlow

/** Estado em memória observado pelas telas (a MainActivity e a AlertActivity). */
object MonitorState {
    val snapshot = MutableStateFlow<Snapshot?>(null)
    val status = MutableStateFlow("Aguardando primeira leitura…")
    /** Não nulo enquanto houver um alerta na tela/notificação aguardando "OK". */
    val active = MutableStateFlow<ActiveAlert?>(null)
}
