package br.paulo.tvlauncher.telas

import android.app.Activity
import android.app.Dialog
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

/**
 * Janela que fecha devolve o foco (caça de acessibilidade e D-pad, 04/12/2026). Quem usa o controle ou o TalkBack abre uma
 * janela com OK e a fecha com VOLTAR; o foco tem de voltar para o item que a abriu. Se ele some (ninguém com o foco) o
 * próximo toque de seta não faz nada e o leitor fica mudo; se pula para o topo, a pessoa perde onde estava.
 *
 * Para cada tela principal e cada item focável, numa tela NOVA: foco, OK; se abriu uma janela, VOLTAR nela, e o foco tem
 * de estar de novo no item (ou, se o item saiu da tela, em algum lugar). Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class JanelaDevolveFocoTest {
    private val telas: List<Pair<String, Class<out Activity>>> = listOf(
        "configuracoes" to br.paulo.tvlauncher.ConfigLauncherActivity::class.java,
        "despertador" to br.paulo.tvlauncher.AlarmesActivity::class.java,
        "jogos" to br.paulo.tvlauncher.JogosActivity::class.java,
        "extras" to br.paulo.tvlauncher.ExtrasActivity::class.java,
        "automacoes" to br.paulo.tvlauncher.AutomacoesActivity::class.java,
        "diagnostico" to br.paulo.tvlauncher.DiagnosticoActivity::class.java,
        "radio" to br.paulo.tvlauncher.RadioActivity::class.java,
        "filmes" to br.paulo.tvlauncher.FilmesActivity::class.java,
        "previsao" to br.paulo.tvlauncher.PrevisaoActivity::class.java,
        "planos" to br.paulo.tvlauncher.ConhecerProActivity::class.java,
        "sobre" to br.paulo.tvlauncher.AboutActivity::class.java,
        "home" to br.paulo.tvlauncher.MainActivity::class.java,
    )

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun nome(v: View): String {
        val t = ArrayList<String>()
        fun andar(x: View) { if (x is TextView && x.text.isNotBlank()) t += x.text.toString(); if (x is ViewGroup) for (k in 0 until x.childCount) andar(x.getChildAt(k)) }
        andar(v)
        return (v.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: t.joinToString(" / ")).take(60)
            .ifBlank { v.javaClass.simpleName + "#" + v.id }
    }

    private fun focaveis(a: Activity): List<View> {
        val foc = ArrayList<View>(); a.window.decorView.addFocusables(foc, View.FOCUS_DOWN)
        return foc.filter { it.isShown && it.isEnabled && it !is android.widget.ScrollView && it !is android.widget.EditText &&
            it !is androidx.core.widget.NestedScrollView }
    }

    /**
     * Dentro da janela (rodada de D-pad, 09/12/2026): ela abre com o foco num item que se vê (não numa rolagem, que não
     * tem destaque), e as 4 setas, com o mesmo FocusFinder do Android, chegam a todo item focável dela. Item que nenhuma
     * seta alcança numa janela só existe para quem tem toque.
     */
    private fun dentroDaJanela(d: Dialog, onde: String): String? {
        val raiz = d.window?.decorView as? ViewGroup ?: return null
        val foc = ArrayList<View>(); raiz.addFocusables(foc, View.FOCUS_DOWN)
        val r = android.graphics.Rect()
        val todos = foc.filter { it.isShown && it.isEnabled && it.getGlobalVisibleRect(r) && r.width() > 0 && r.height() > 0 }
        if (todos.isEmpty()) return null
        val inicio = raiz.findFocus() ?: return "$onde: a janela abre sem foco em nenhum item"
        if (inicio is android.widget.ScrollView || inicio is androidx.core.widget.NestedScrollView || inicio is android.widget.HorizontalScrollView)
            return "$onde: a janela abre com o foco na rolagem (${inicio.javaClass.simpleName}), sem item destacado"
        val vistos = LinkedHashSet<View>(); val fila = ArrayDeque<View>()
        vistos += inicio; fila += inicio
        while (fila.isNotEmpty()) {
            val v = fila.removeFirst()
            for (s in intArrayOf(View.FOCUS_UP, View.FOCUS_DOWN, View.FOCUS_LEFT, View.FOCUS_RIGHT)) {
                val p = android.view.FocusFinder.getInstance().findNextFocus(raiz, v, s) ?: continue
                if (vistos.add(p)) fila += p
            }
        }
        // Quem só segura o foco por cima dos itens (o painel da ficha das Séries, enquanto ela carrega) não é destino de seta.
        val segura = todos.filter { c -> c is android.view.ViewGroup && todos.any { it !== c && ehDentro(it, c) } }.toSet()
        val fora = todos.filter { it !in vistos && it !in segura }
        return if (fora.isEmpty()) null else "$onde: na janela, nenhuma seta chega a " + fora.take(6).joinToString { "\"${nome(it)}\"" } + " (de ${todos.size})"
    }

    private fun tecla(alvo: (KeyEvent) -> Boolean, k: Int) {
        val t = SystemClock.uptimeMillis()
        alvo(KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0)); alvo(KeyEvent(t, t + 60, KeyEvent.ACTION_UP, k, 0))
    }

    /**
     * Para cada item: numa tela nova, OK; se abriu uma janela, VOLTAR nela e o foco tem de voltar. Só nos itens que abriram
     * janela, de novo numa tela nova: OK no que a janela oferece primeiro (o "Cancelar" numa confirmação, a 1ª opção numa
     * lista: a escolha refaz a linha). Eram dois testes que varriam tudo, ~5 min cada no CI, e estouraram os 28 min do
     * Telas no #1468 (07/12/2026).
     */
    @Test fun janelaDevolveOFoco() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        GoogleTvTelas.registrar()
        val falhas = ArrayList<String>()
        var janelas = 0; var escolhas = 0
        val nAbas = Robolectric.buildActivity(br.paulo.tvlauncher.ConfigLauncherActivity::class.java).setup().let { c ->
            esperar(1000)
            val m = br.paulo.tvlauncher.ConfigLauncherActivity::class.java.declaredMethods
                .first { (it.name == "getAbas" || it.name.startsWith("getAbas$")) && it.parameterCount == 0 }.apply { isAccessible = true }
            val n = (m.invoke(c.get()) as List<*>).size; runCatching { c.pause().stop().destroy() }; n
        }
        // Cada aba das Configurações é uma tela à parte (as janelas de escolha moram nelas, não na grade de portas).
        val todas: List<Triple<String, Class<out Activity>, android.content.Intent?>> = telas.map { Triple(it.first, it.second, null) } +
            (0 until nAbas).map { i -> Triple("configuracoes/aba$i", br.paulo.tvlauncher.ConfigLauncherActivity::class.java,
                android.content.Intent(app, br.paulo.tvlauncher.ConfigLauncherActivity::class.java).putExtra(br.paulo.tvlauncher.ConfigLauncherActivity.EXTRA_ABA, i)) }
        fun abrir(cls: Class<out Activity>, i: android.content.Intent?) = (if (i == null) Robolectric.buildActivity(cls) else Robolectric.buildActivity(cls, i)).setup()
        for ((tela, cls, intent) in todas) {
            val alvos = try {
                val c = abrir(cls, intent); esperar(1500)
                val l = focaveis(c.get()).map(::nome); runCatching { c.pause().stop().destroy() }; l
            } catch (e: Throwable) { println("JanelaDevolveFoco: $tela não abriu: $e"); continue }
            var tentados = 0; var semFoco = 0
            val vistos = HashMap<String, Int>()
            val comJanela = ArrayList<String>()

            /** Uma tentativa numa tela nova; devolve se abriu janela. */
            fun tentar(alvo: String, n: Int, escolher: Boolean): Boolean {
                val c = runCatching { abrir(cls, intent) }.getOrNull() ?: return false
                try {
                    val a = c.get()
                    esperar(1500)
                    if (a is br.paulo.tvlauncher.MainActivity) {
                        val ate = System.currentTimeMillis() + 5000
                        while (a.focoInicialNaTv && System.currentTimeMillis() < ate) { Thread.sleep(50); esperar(50) }
                    }
                    val v = focaveis(a).filter { nome(it) == alvo }.getOrNull(n - 1) ?: return false
                    v.requestFocus(); esperar(100)
                    if (!v.isFocused) { if (!escolher) semFoco++; return false }
                    if (!escolher) tentados++
                    val posAntes = focaveis(a).indexOf(v)
                    val antes = ShadowDialog.getLatestDialog()
                    tecla(a::dispatchKeyEvent, KeyEvent.KEYCODE_DPAD_CENTER)
                    var d: Dialog? = null
                    // Primeiro só o relógio do Robolectric (não custa tempo de verdade); depois um pouco de tempo real,
                    // para a janela que espera um trabalho em segundo plano. 1,5 s reais por item custavam ~5 min por passada.
                    for (k in 0 until 10) {
                        if (d != null || a.isFinishing) break
                        esperar(150); d = ShadowDialog.getLatestDialog()?.takeIf { it !== antes && it.isShowing }
                    }
                    val fim = System.currentTimeMillis() + ESPERA_REAL_MS
                    while (d == null && System.currentTimeMillis() < fim && !a.isFinishing) {
                        Thread.sleep(25); esperar(25)
                        d = ShadowDialog.getLatestDialog()?.takeIf { it !== antes && it.isShowing }
                    }
                    if (d == null || a.isFinishing) return false
                    if (escolher) {
                        escolhas++
                        tecla(d::dispatchKeyEvent, KeyEvent.KEYCODE_DPAD_CENTER); esperar(800)
                        if (a.isFinishing || shadowOf(a).nextStartedActivity != null) return true   // a escolha saiu da tela
                        // a escolha abriu outra janela (um passo seguinte): fecha com VOLTAR
                        ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.let { tecla(it::dispatchKeyEvent, KeyEvent.KEYCODE_BACK); esperar(600) }
                    } else {
                        janelas++
                        dentroDaJanela(d, "$tela › $alvo")?.let { falhas += it }
                        tecla(d::dispatchKeyEvent, KeyEvent.KEYCODE_BACK)
                        esperar(600)
                    }
                    ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.let { j ->
                        if (!escolher) falhas += "$tela › $alvo: VOLTAR não fechou a janela"
                        j.dismiss(); esperar(200)
                    }
                    val foco = a.window.decorView.findFocus()
                    val depois = focaveis(a)
                    val como = if (escolher) " (escolha)" else ""
                    when {
                        foco == null -> falhas += "$tela › $alvo$como: depois de fechar a janela ninguém tem o foco"
                        v.isAttachedToWindow && v.isShown && v.isFocusable && foco !== v && !v.hasFocus() ->
                            falhas += "$tela › $alvo$como: o foco foi para ${nome(foco)}, não voltou ao item"
                        !v.isAttachedToWindow && posAntes >= 0 && depois.indexOf(foco).let { it >= 0 && kotlin.math.abs(it - posAntes) > 1 } ->
                            falhas += "$tela › $alvo$como: a linha foi refeita e o foco pulou do ${posAntes + 1}º para o ${depois.indexOf(foco) + 1}º item (${nome(foco)})"
                    }
                    return true
                } finally { runCatching { c.pause().stop().destroy() } }
            }

            for (alvo in alvos.take(MAX_POR_TELA)) {
                val n = (vistos[alvo] ?: 0) + 1; vistos[alvo] = n
                if (tentar(alvo, n, escolher = false)) { comJanela += alvo; tentar(alvo, n, escolher = true) }
            }
            println("JanelaDevolveFoco: $tela ${alvos.size} focáveis, $tentados apertados, $semFoco sem foco, janela em: $comJanela")
        }
        println("JanelaDevolveFoco: $janelas janelas fechadas com VOLTAR, $escolhas com a escolha")
        assertTrue("janelas testadas: $janelas", janelas > 5)
        assertTrue("Janelas que não devolvem o foco (${falhas.size}):\n" + falhas.joinToString("\n"), falhas.isEmpty())
    }

    private companion object { const val MAX_POR_TELA = 60; const val ESPERA_REAL_MS = 300L }

    private fun ehDentro(v: View, pai: View): Boolean {
        var p = v.parent
        while (p is View) { if (p === pai) return true; p = p.parent }
        return false
    }
}
