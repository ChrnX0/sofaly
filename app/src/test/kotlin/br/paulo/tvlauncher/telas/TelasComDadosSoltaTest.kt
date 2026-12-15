package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * As telas mais usadas COM dados abrem, recebem teclas e fecham [VEZES] vezes e saem da memória (caça de vazamento e
 * de ANR, 15/12/2026). O [TodaTelaSoltaTest] abre toda tela sem dados: a TV ao vivo (PlayerActivity) fecha sozinha sem
 * canais, e Filmes/Séries/vídeo abrem vazios, então o caminho que a pessoa usa todo dia (lista carregada, zapear,
 * abrir a ficha) não tinha prova de que solta a tela. Aqui cada tela abre com a lista de TV de [DadosDeTeste], aperta
 * as teclas de [CASOS], fecha, e no fim a coleta confere que nenhuma ficou presa. O [VigiaDisco] anota disco/rede pedidos
 * pelo nosso código na thread da tela e commit() de preferências, como no TodaTelaSoltaTest. Só roda com -Ptelas.
 * Desde 15/12/2026 também rádio, podcasts, player de podcast, jogos, configurações, pendrive ("Na rede"), navegador e o
 * descanso (SleepingHome, o que o ProtetorTela mostra), e na 1ª abertura de cada tela confere o D-pad: o foco não pode
 * ficar preso (nenhuma seta sai dele havendo outros itens focáveis) e Voltar fecha a tela em até [VOLTAS] toques.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class TelasComDadosSoltaTest {
    companion object {
        const val VEZES = 3
        private val C = KeyEvent.KEYCODE_DPAD_CENTER
        private val B = KeyEvent.KEYCODE_DPAD_DOWN
        private val CIMA = KeyEvent.KEYCODE_DPAD_UP
        private val VOLTA = KeyEvent.KEYCODE_BACK

        /** Tela, extras da abertura e teclas (na ordem) que imitam o uso de todo dia. */
        val CASOS: List<Triple<String, (Intent) -> Unit, List<Int>>> = listOf(
            // TV ao vivo: abre a lista de canais, desce, zapeia para cima, fecha a lista.
            Triple("PlayerActivity", {}, listOf(C, B, CIMA, VOLTA)),
            Triple("FilmesActivity", {}, listOf(C, VOLTA, B)),
            Triple("SeriesActivity", {}, listOf(C, VOLTA, B)),
            Triple("VodActivity", { i -> i.putExtra("url", "http://192.168.0.20:8096/videos/ferias-2025.mkv")
                .putExtra("titulo", "Férias") }, listOf(C, C)),
            Triple("BuscaActivity", {}, listOf(B, B)),
            // Demais telas (15/12/2026): rádio (OK toca uma favorita: o media3 tenta a rede e falha no proxy morto),
            // podcasts e o player de podcast, jogos, configurações, o pendrive em "Na rede" e o navegador (:browser).
            Triple("RadioActivity", {}, listOf(B, C, VOLTA)),
            Triple("PodcastsActivity", {}, listOf(C, VOLTA, B)),
            Triple("PodcastPlayerActivity", { i -> i.putExtra("ep", DadosDeTeste.episodioTocando("pt")) }, listOf(C, B, B, C)),
            Triple("JogosActivity", {}, listOf(B, C)),
            Triple("ConfigLauncherActivity", {}, listOf(B, C, VOLTA)),
            Triple("MidiaRedeActivity", {}, listOf(C, B, VOLTA)),
            Triple("BrowserActivity", { i -> i.putExtra("url", "http://127.0.0.1:9/") }, listOf(B, C)),
        )
        /** Quantas vezes a tecla Voltar pode ser apertada até a tela fechar (submenus, painéis, a lista do player). */
        const val VOLTAS = 8
    }

    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); DadosDeTeste.limpar(); Extras.prefs(app).edit().clear().commit() }

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun tecla(a: Activity, k: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        // As setas, numa TV, andam o foco pelo ViewRootImpl, que o dispatchKeyEvent da Activity não passa: aqui, à mão.
        val dir = when (k) { B -> View.FOCUS_DOWN; CIMA -> View.FOCUS_UP; else -> null } ?: return
        a.currentFocus?.let { it.focusSearch(dir)?.requestFocus(dir) }
    }

    @Test fun telasComDadosAbremUsamFechamESaemDaMemoria() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")

        val refs = ArrayList<Pair<String, WeakReference<Activity>>>()
        val quedas = ArrayList<String>()
        val vazias = ArrayList<String>()
        val disco = LinkedHashMap<String, Map<String, String>>()
        val commits = LinkedHashMap<String, Map<String, String>>()
        val presoFoco = ArrayList<String>()
        val semSaida = ArrayList<String>()
        for ((nome, extras, teclas) in CASOS) {
            val cls = Class.forName("${AppIdentity.NAMESPACE}.$nome").asSubclass(Activity::class.java)
            DadosDeTeste.preparar(app, nome, "pt")
            val v = VigiaDisco.ligar()
            try {
                for (vez in 1..VEZES) {
                    val c = try { Robolectric.buildActivity(cls, Intent(app, cls).also(extras)).setup() }
                    catch (t: Throwable) { quedas += "$nome (abrir $vez): ${t.javaClass.simpleName}: ${t.message?.take(160)}"; break }
                    esperar(2000)
                    val a = c.get()
                    // Sem dados a tela fecharia sozinha e o teste não provaria nada: isso é falha da preparação.
                    if (a.isFinishing) { vazias += "$nome (abertura $vez)"; runCatching { c.pause().stop().destroy() }; break }
                    try { teclas.forEach { tecla(a, it); esperar(600) } }
                    catch (t: Throwable) { quedas += "$nome (teclas $vez): ${t.javaClass.simpleName}: ${t.message?.take(160)}" }
                    if (vez == 1) try { foco(a)?.let { presoFoco += "$nome: $it" }; if (!saiComVoltar(a)) semSaida += nome }
                    catch (t: Throwable) { quedas += "$nome (foco/voltar): ${t.javaClass.simpleName}: ${t.message?.take(160)}" }
                    refs += "$nome#$vez" to WeakReference(a)
                    try { c.pause().stop().destroy() } catch (t: Throwable) { quedas += "$nome (fechar $vez): ${t.javaClass.simpleName}: ${t.message?.take(160)}" }
                    esperar(300)
                }
            } finally {
                v.colher().let { m -> VigiaDisco.naoPermitidos(m).takeIf { it.isNotEmpty() }?.let { disco[nome] = it } }
                if (v.commits.isNotEmpty()) { commits[nome] = HashMap(v.commits); v.commits.clear() }
                VigiaDisco.desligar()
                DadosDeTeste.limpar()
            }
        }

        // Descanso (DreamService ProtetorTela): o serviço só monta o SleepingHome na janela dele e solta no fim; aqui ele
        // mora numa Activity simples (como no SleepingHomeTelaTest), anda pela faixa, recebe tecla, solta e fecha.
        for (vez in 1..VEZES) {
            try {
                val c = Robolectric.buildActivity(Activity::class.java).setup()
                val a = c.get()
                val s = br.paulo.tvlauncher.screensaver.SleepingHome(a)
                a.setContentView(s.montar(), android.widget.FrameLayout.LayoutParams(-1, -1))
                esperar(2000)
                s.mover(1); esperar(300); s.mover(-1); esperar(300); s.tecla(); esperar(300)
                s.soltar()
                refs += "Descanso#$vez" to WeakReference(a)
                descansos += WeakReference(s)
                c.pause().stop().destroy()
                esperar(300)
            } catch (t: Throwable) { quedas += "Descanso ($vez): ${t.javaClass.simpleName}: ${t.message?.take(160)}" }
        }

        repeat(20) { esperar(1000); Thread.sleep(300) }   // tarefas em fundo terminam e o que elas postaram roda
        val ate = System.currentTimeMillis() + 120_000
        while (emFundo().isNotEmpty() && System.currentTimeMillis() < ate) { esperar(500); Thread.sleep(500) }
        esperar(1000)
        QuemSegura.limparGuardasDoRobolectric()
        soltarVigiasDeArquivo()
        esquecerCaixasFechadas()
        tirarFadesDeRolagem()
        repeat(4) { System.gc(); System.runFinalization(); esperar(200); Thread.sleep(100) }
        val presas = refs.filter { it.second.get() != null }.map { it.first } +
            descansos.filter { it.get() != null }.map { "SleepingHome" }.distinct()
        val porQue = presas.map { it.substringBefore('#') }.distinct().take(4)
            .joinToString("\n") { n -> "$n:\n" + QuemSegura.relatorio(classeDe(n)) }

        println("TelasComDadosSolta abertas: ${refs.size} de ${(CASOS.size + 1) * VEZES}")
        println("TelasComDadosSolta foco preso: $presoFoco\nsem saída pelo Voltar: $semSaida")
        println("TelasComDadosSolta quedas:\n" + quedas.joinToString("\n"))
        println("TelasComDadosSolta disco:\n" + disco.entries.joinToString("\n") { "${it.key}:\n" + VigiaDisco.relato(it.value) })
        println("TelasComDadosSolta commits:\n" + commits.entries.joinToString("\n") { "${it.key}: ${it.value}" })
        println("TelasComDadosSolta presas: $presas\n$porQue")
        assertTrue("Telas que fecharam sozinhas mesmo com dados (a preparação não serviu): $vazias", vazias.isEmpty())
        assertTrue("Telas fechadas ainda na memória (Fundo vivo: ${emFundo()}): $presas\n$porQue", presas.isEmpty())
        assertTrue("Quedas ao abrir, usar ou fechar:\n" + quedas.joinToString("\n"), quedas.isEmpty())
        assertTrue("Foco preso (o foco não sai para nenhum lado, mas há outros itens que recebem foco):\n" +
            presoFoco.joinToString("\n"), presoFoco.isEmpty())
        assertTrue("Telas que não fecham com Voltar em $VOLTAS toques: $semSaida", semSaida.isEmpty())
        assertTrue("commit() de preferências na thread da tela (use apply ou Fundo):\n" +
            commits.entries.joinToString("\n") { "${it.key}: ${it.value}" }, commits.isEmpty())
        assertTrue("Disco/rede na thread da tela (leve para Fundo.rodar ou ponha em VigiaDisco.PERMITIDOS com o motivo):\n" +
            disco.entries.joinToString("\n") { "${it.key}:\n" + VigiaDisco.relato(it.value) }, disco.isEmpty())
    }

    private val descansos = ArrayList<WeakReference<Any>>()

    /** Classe que o [QuemSegura] procura no relatório: a Activity pelo nome, o descanso pela classe dele. */
    private fun classeDe(n: String) = when (n) {
        "Descanso" -> "android.app.Activity"
        "SleepingHome" -> "br.paulo.tvlauncher.screensaver.SleepingHome"
        else -> "${AppIdentity.NAMESPACE}.$n"
    }

    /**
     * Foco preso: há um foco, há outros itens visíveis que recebem foco, e o focusSearch nas 4 setas não leva a nenhum
     * deles. Listas (AbsListView/RecyclerView) andam por dentro com as setas: só contam como presas se nem dentro delas
     * houver para onde ir. Devolve a descrição do foco preso ou null.
     */
    private fun foco(a: Activity): String? {
        val f = a.currentFocus ?: return null
        val raiz = a.window.decorView
        val outros = ArrayList<View>().also { raiz.addFocusables(it, View.FOCUS_DOWN) }.filter { it !== f && it.isShown }
        if (outros.isEmpty()) return null
        val dirs = listOf(View.FOCUS_UP, View.FOCUS_DOWN, View.FOCUS_LEFT, View.FOCUS_RIGHT)
        if (dirs.any { d -> f.focusSearch(d).let { it != null && it !== f } }) return null
        if (f is android.widget.AbsListView && f.count > 1) return null
        if (f.javaClass.name.endsWith("RecyclerView") && (f as android.view.ViewGroup).childCount > 1) return null
        return "${f.javaClass.simpleName}#${runCatching { a.resources.getResourceEntryName(f.id) }.getOrDefault(f.id.toString())} " +
            "(\"${(f as? android.widget.TextView)?.text ?: f.contentDescription ?: ""}\"), ${outros.size} outros focáveis"
    }

    /** Aperta Voltar até [VOLTAS] vezes; true se a tela pediu para fechar (ninguém fica preso numa tela). */
    private fun saiComVoltar(a: Activity): Boolean {
        repeat(VOLTAS) { if (a.isFinishing) return true; tecla(a, VOLTA); esperar(400) }
        return a.isFinishing
    }

    private fun emFundo(): List<String> = br.paulo.tvlauncher.Fundo.escopo.coroutineContext[kotlinx.coroutines.Job]!!.children
        .filter { it.isActive }.map { (it as? kotlinx.coroutines.CoroutineScope)?.coroutineContext?.get(kotlinx.coroutines.CoroutineName)?.name ?: "?" }.toList()

    /** Igual ao [TodaTelaSoltaTest]: a thread do ShadowFileObserver fica presa em take() e segura o dono. */
    private fun soltarVigiasDeArquivo() {
        Thread.getAllStackTraces().forEach { (t, pilha) -> if (pilha.any { it.className.contains("ShadowFileObserver") }) t.interrupt() }
        Thread.sleep(200)
    }

    /** Igual ao [TodaTelaSoltaTest]: o ShadowDialog guarda caixas já fechadas; uma esquecida aberta continua lá. */
    private fun esquecerCaixasFechadas() {
        val f = org.robolectric.shadows.ShadowDialog::class.java.getDeclaredField("shownDialogs").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(null) as MutableList<android.app.Dialog>).removeAll { !it.isShowing }
        val ultima = org.robolectric.shadows.ShadowDialog::class.java.getDeclaredField("latestDialog").apply { isAccessible = true }
        val sombra = ultima.get(null) ?: return
        val real = sombra.javaClass.getDeclaredField("realDialog").apply { isAccessible = true }.get(sombra) as? android.app.Dialog
        if (real?.isShowing != true) ultima.set(null, null)
    }

    /** Igual ao [TodaTelaSoltaTest]: o esmaecer da barra de rolagem fica na fila do Robolectric e segura a tela. */
    private fun tirarFadesDeRolagem() {
        val fila = android.os.Looper.getMainLooper().queue
        val cabeca = android.os.MessageQueue::class.java.getDeclaredField("mMessages").apply { isAccessible = true }
        val prox = android.os.Message::class.java.getDeclaredField("next").apply { isAccessible = true }
        val alvo = android.os.Message::class.java.getDeclaredField("target").apply { isAccessible = true }
        val tarefa = android.os.Message::class.java.getDeclaredField("callback").apply { isAccessible = true }
        val tirar = mutableListOf<Pair<android.os.Handler, Runnable>>()
        synchronized(fila) {
            var m = cabeca.get(fila) as android.os.Message?
            while (m != null) {
                val r = tarefa.get(m) as Runnable?
                val h = alvo.get(m) as android.os.Handler?
                if (r != null && h != null && r.javaClass.name == "android.view.View\$ScrollabilityCache") tirar += h to r
                m = prox.get(m) as android.os.Message?
            }
        }
        tirar.forEach { (h, r) -> h.removeCallbacks(r) }
    }
}
