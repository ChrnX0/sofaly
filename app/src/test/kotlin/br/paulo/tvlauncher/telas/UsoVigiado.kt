package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Uma tela USADA com o [VigiaDisco] ligado (caça de ANR/StrictMode, 09/12/2026): abre (com dados falsos de
 * [DadosDeTeste] se pedido), aperta as teclas que a pessoa apertaria, roda [depois], pausa e volta. Devolve o que o
 * nosso código pediu de disco ou rede na thread da tela e não é [VigiaDisco.PERMITIDOS] (vazio = nada), por fase.
 */
object UsoVigiado {
    private val app get() = RuntimeEnvironment.getApplication()

    const val D = KeyEvent.KEYCODE_DPAD_DOWN; const val U = KeyEvent.KEYCODE_DPAD_UP
    const val R = KeyEvent.KEYCODE_DPAD_RIGHT; const val L = KeyEvent.KEYCODE_DPAD_LEFT
    const val OK = KeyEvent.KEYCODE_DPAD_CENTER; const val PLAY = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
    const val VOLTAR = KeyEvent.KEYCODE_BACK

    fun esperar(ms: Long) = repeat((ms / 200).toInt()) { Thread.sleep(50); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }

    fun tecla(a: Activity, k: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
    }

    /** Fecha as janelas (PIN, confirmação, escolha) que um OK abriu, como quem aperta VOLTAR nelas. */
    fun fecharJanelas() {
        ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { runCatching { it.dismiss() } }
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
    }

    /** O que recebe foco, de dentro para fora: uma rolagem ou fileira focável que tem itens focáveis dá os itens. */
    fun focaveis(v: View): List<View> {
        if (v.visibility != View.VISIBLE) return emptyList()
        val dentro = if (v is ViewGroup) (0 until v.childCount).flatMap { focaveis(v.getChildAt(it)) } else emptyList()
        return dentro.ifEmpty { if (v.isFocusable && v.isEnabled) listOf(v) else emptyList() }
    }

    fun vigiar(cls: Class<out Activity>, dados: Boolean, teclas: List<Int>, extras: (Intent) -> Unit = {},
               depois: (Activity) -> Unit = {}): String {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        if (dados) DadosDeTeste.preparar(app, cls.simpleName, "pt")
        val v = VigiaDisco.ligar()
        val c = Robolectric.buildActivity(cls, Intent(app, cls).also(extras)).setup()
        esperar(3000)
        val abrir = v.colher()
        val a = c.get()
        teclas.forEach { if (!a.isFinishing) tecla(a, it) }
        depois(a)
        esperar(1500)
        val usar = v.colher()
        if (!a.isFinishing && !a.isDestroyed) { c.pause(); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); c.resume(); esperar(1000) }
        val voltar = v.colher()
        val commits = HashMap(v.commits)
        VigiaDisco.desligar()
        runCatching { c.pause().stop().destroy() }
        fecharJanelas()
        esperar(600)
        return listOf("abrir" to abrir, "usar" to usar, "voltar" to voltar, "commit() de preferências" to commits)
            .map { (f, m) -> f to VigiaDisco.naoPermitidos(m) }.filter { it.second.isNotEmpty() }
            .joinToString("\n") { (f, m) -> "${cls.simpleName} $f:\n" + VigiaDisco.relato(m) }
    }
}
