package br.paulo.tvlauncher

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.WindowManager

/**
 * Toda janela por cima da tela (caixa de pergunta, ficha, menu) passa por aqui (caça de corridas, 04/12/2026).
 *
 * Por quê: a maioria abre depois de um trabalho em fundo (`Fundo.rodar { ... runOnUiThread { caixa.show() } }`). Se a
 * pessoa já saiu da tela (VOLTAR durante a busca), o `Dialog.show()` numa Activity destruída lança
 * `WindowManager.BadTokenException` ("is your activity running?") e derruba o launcher; numa Activity fechando, a
 * janela fica órfã ("has leaked window"). Aqui a janela só abre se a tela dona ainda está viva; senão não abre e
 * não cai. `JanelaGateTest` confere que ninguém cria `Dialog(` cru fora daqui.
 */
open class JanelaTv(ctx: Context) : Dialog(ctx) {
    override fun show() {
        val a = dona(context)
        if (a != null && (a.isFinishing || a.isDestroyed)) { Log.i(TAG, "não abriu: ${a.javaClass.simpleName} já fechou"); return }
        try { super.show() } catch (e: WindowManager.BadTokenException) {
            // A tela fechou entre a conferência e o addView (outra corrida): melhor não abrir do que derrubar a HOME.
            Log.w(TAG, "não abriu: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "TvLauncher.Janela"

        /** A Activity por trás do contexto (o Dialog embrulha o contexto num ContextThemeWrapper). */
        fun dona(c: Context?): Activity? {
            var x = c
            while (x != null) { if (x is Activity) return x; x = (x as? ContextWrapper)?.baseContext }
            return null
        }
    }
}
