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
            return
        }
        if (a != null) abertas.getOrPut(a) { mutableListOf() }.add(java.lang.ref.WeakReference(this))
    }

    companion object {
        private const val TAG = "TvLauncher.Janela"

        // Janelas abertas por tela (15/12/2026, TelasComDadosSoltaTest): uma caixa ainda aberta quando a tela fecha
        // ("Este canal não está chegando", busca, PIN) segura a Activity pelo WindowManagerGlobal até o sistema
        // limpar ("has leaked window"). Só a thread da tela mexe aqui. Chaves fracas: a tela morta não fica presa.
        private val abertas = java.util.WeakHashMap<Activity, MutableList<java.lang.ref.WeakReference<JanelaTv>>>()

        /** Fecha as janelas que esta tela ainda tem abertas. Chamar no onDestroy da tela. */
        fun fecharDe(a: Activity) {
            abertas.remove(a)?.forEach { r -> r.get()?.let { j -> if (j.isShowing) runCatching { j.dismiss() } } }
        }

        /** A Activity por trás do contexto (o Dialog embrulha o contexto num ContextThemeWrapper). */
        fun dona(c: Context?): Activity? {
            var x = c
            while (x != null) { if (x is Activity) return x; x = (x as? ContextWrapper)?.baseContext }
            return null
        }
    }
}
