package br.com.dmebike.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Abre o DM TV Player sozinho quando a TV liga (ou quando o app é atualizado). */
class AoLigar : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val acoes = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
        )
        if (intent.action !in acoes) return
        // O guardião fica rodando, tenta abrir de novo algumas vezes e reabre quando a TV sai do modo de espera.
        Guardiao.iniciar(context, abrir = true)
        try {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        } catch (_: Exception) {
        }
    }
}
