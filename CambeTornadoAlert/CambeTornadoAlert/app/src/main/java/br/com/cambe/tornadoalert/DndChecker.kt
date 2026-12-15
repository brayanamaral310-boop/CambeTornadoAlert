package br.com.cambe.tornadoalert

import android.app.NotificationManager
import android.content.Context

object DndChecker {
    /**
     * true se o Não Perturbe estiver ligado em QUALQUER modo (prioridade, só alarmes ou silêncio total).
     * Só consideramos "desligado" quando o filtro é INTERRUPTION_FILTER_ALL. Se o sistema não
     * informar (UNKNOWN), tratamos como desligado para não silenciar um alerta de segurança por engano.
     */
    fun isDndOn(ctx: Context): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        val f = nm.currentInterruptionFilter
        return f != NotificationManager.INTERRUPTION_FILTER_ALL &&
            f != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }
}
