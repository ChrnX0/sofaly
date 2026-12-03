package br.paulo.tvlauncher.telas

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityRecord
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAccessibilityManager
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.reflector.Direct
import org.robolectric.util.reflector.ForType
import org.robolectric.util.reflector.Reflector.reflector
import java.util.concurrent.TimeUnit

/**
 * "TalkBack lento na HOME" (caça de 02/12/2026): na TV, com o TalkBack ligado, a fala do foco na HOME levava 2-6 s (nos
 * Ajustes do Android, 0,5-0,8 s) e o log dele enchia de "windowContentChanged: error, node is null". A medida (este
 * teste, antes da correção) achou a HOME avisando mudança de views que o leitor não enxerga (StripLayer, filhos da
 * pílula da Ilha), uma região viva na Ilha que mandava 6-16 eventos de uma vez a cada passo na faixa de cima e a cada
 * minuto do relógio, e passos na cruz com 4-6 eventos (2 VIEW_FOCUSED na volta da faixa de cima).
 *
 * Agora é teste de regressão, com tetos: liga a acessibilidade do Robolectric, abre a HOME e conta cada AccessibilityEvent.
 * - Parado (65 s, atravessando a virada do minuto do relógio da Ilha): nenhum evento.
 * - Cada passo na cruz: um TYPE_VIEW_FOCUSED da cruz com o rótulo novo, no 1º quadro, e no máximo um aviso de mudança
 *   (o da descrição). Nada de views escondidas.
 * - Fim da fila: nada. Volta da faixa de cima: um VIEW_FOCUSED só.
 * - O texto que não cabe andando de verdade (animador rodando, scrollX > 0): nada.
 * - 1º foco com o rótulo nulo: o último VIEW_FOCUSED da cruz leva o rótulo de agora.
 * Sem rede (proxy que recusa): uma resposta de verdade do clima, numa hora qualquer, mudava a tela no meio da fase parada.
 * O relatório completo (com a pilha de quem pediu cada aviso) fica em app/build/a11y-home.txt.
 * [OrigemA11yShadow] guarda quem pediu cada aviso de mudança (a pilha na hora do pedido; o evento em si sai depois,
 * juntado pelo ViewRootImpl a cada 100 ms).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [OrigemA11yShadow::class, EnvioA11yShadow::class])
class HomeEventosLeitorTest {
    /** [escondida]: a origem não está na árvore do leitor (fora da árvore, ancestral NO_HIDE_DESCENDANTS ou não importante). */
    data class Evento(val t: Long, val tipo: Int, val mudanca: Int, val classe: String, val origem: String, val texto: String,
                      val vista: View?, val escondida: Boolean, val cd: String?)
    data class Pedido(val t: Long, val tipo: String, val mudanca: Int, val vista: String, val pilha: String)
    /** Uma fase medida: nome, início e fim (ms desde t0) e, para uma tecla, a cruz tinha o foco e o rótulo dela antes/depois. */
    data class Fase(val nome: String, val de: Long, val ate: Long, val tipo: String = "", val rotuloAntes: String? = null, val rotuloDepois: String? = null)

    companion object {
        @JvmStatic val pedidos = ArrayList<Pedido>()
        @JvmStatic var gravando = false
        /** Pilha de cada AccessibilityManager.sendAccessibilityEvent, na mesma ordem de sentAccessibilityEvents. */
        @JvmStatic val pilhasEnvio = ArrayList<String>()

        fun pilhaEnvio(): String {
            val f = Throwable().stackTrace.filter { !it.className.startsWith("org.robolectric") && !it.className.startsWith("java.") &&
                !it.className.startsWith("jdk.") && !it.className.startsWith("sun.") && !it.className.contains(".telas.") &&
                !it.className.startsWith("android.view.accessibility.") && !it.className.startsWith("android.view.ViewRootImpl") }
            val android = f.takeWhile { !it.className.startsWith("br.paulo") }.map { "${it.className.substringAfterLast('.')}.${it.methodName.substringAfterLast('$')}" }
                .distinct().filter { !it.startsWith("ViewGroup.requestSend") && !it.startsWith("View.sendAccessibilityEvent") }.take(4).joinToString(" < ")
            val nosso = f.filter { it.className.startsWith("br.paulo") }.take(4)
                .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName.substringAfterLast('$')}:${it.lineNumber}" }
            return "$android || $nosso"
        }

        fun descrever(v: View): String {
            val id = runCatching { if (v.id != View.NO_ID) v.resources.getResourceEntryName(v.id) else null }.getOrNull()
            val cd = v.contentDescription?.toString()?.take(40)?.replace("\n", " ")
            val txt = (v as? android.widget.TextView)?.text?.toString()?.take(30)?.replace("\n", " ")
            return buildString {
                append(v.javaClass.name.substringAfterLast('.'))
                id?.let { append("#").append(it) }
                cd?.let { append(" cd=\"").append(it).append('"') }
                if (cd == null && txt != null) append(" txt=\"").append(txt).append('"')
                (v.parent as? View)?.let { append(" em ").append(it.javaClass.name.substringAfterLast('.')) }
            }
        }

        fun pilha(): String {
            val f = Throwable().stackTrace
            // Depois do próprio notify*: o 1º quadro do Android (quem chamou: setText, setContentDescription, setVisibility...)
            // e os 4 primeiros quadros do launcher.
            val i = f.indexOfLast { (it.className == "android.view.View" || it.className == "android.view.ViewGroup") && it.methodName.contains("otify") }
            val resto = if (i >= 0) f.drop(i + 1) else f.toList()
            val limpo = resto.filter { !it.className.startsWith("org.robolectric") && !it.className.startsWith("java.") &&
                !it.className.startsWith("jdk.") && !it.className.startsWith("sun.") && !it.className.contains(".telas.") }
            val android = limpo.takeWhile { !it.className.startsWith("br.paulo") }.take(4)
                .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName.substringAfterLast('$')}" }
            val nosso = limpo.filter { it.className.startsWith("br.paulo") }.take(4)
                .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName.substringAfterLast('$')}:${it.lineNumber}" }
            return "$android || $nosso"
        }
    }

    private fun am() = RuntimeEnvironment.getApplication().getSystemService(AccessibilityManager::class.java)

    /** As propriedades de proxy de antes do teste (null = não havia), devolvidas no [soltar]. */
    private val proxyAntes = listOf("https.proxyHost", "https.proxyPort", "http.proxyHost", "http.proxyPort").associateWith { System.getProperty(it) }

    @After fun soltar() {
        gravando = false; pedidos.clear(); pilhasEnvio.clear()
        for ((k, v) in proxyAntes) if (v == null) System.clearProperty(k) else System.setProperty(k, v)
    }

    /**
     * Sem rede (como AuditoriaTelasTest/TelasTest): uma resposta de verdade do clima chegava numa hora qualquer do relógio
     * do Robolectric (a busca roda numa thread de verdade) e trocava o ícone do clima no meio da fase parada (2 avisos de
     * MainActivity.mostrarIcone, teste instável). Proxy que recusa (127.0.0.1:9) e sem o clima guardado na memória: a
     * busca falha logo e nada muda na tela.
     */
    private fun semRede() {
        br.paulo.tvlauncher.weather.ClimaMet.esquecerCache()
        br.paulo.tvlauncher.weather.WeatherApiSource.esquecerCache()
        br.paulo.tvlauncher.weather.OpenModelsSource.esquecerCache()
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        System.setProperty("http.proxyHost", "127.0.0.1"); System.setProperty("http.proxyPort", "9")
    }

    private fun idVista(v: View): Int = View::class.java.getMethod("getAccessibilityViewId").invoke(v) as Int
    private fun idOrigem(e: AccessibilityEvent): Long = AccessibilityRecord::class.java.getMethod("getSourceNodeId").invoke(e) as Long

    /** O serviço de acessibilidade enxerga esta view? (um ancestral com NO_HIDE_DESCENDANTS a esconde) */
    private fun oculto(v: View): String {
        var p: View? = v
        while (p != null) {
            if (p.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return " [ESCONDIDA por ${p.javaClass.simpleName}]"
            p = p.parent as? View
        }
        return if (!v.isImportantForAccessibility) " [nao-importante]" else ""
    }

    private fun mapa(raiz: View): Map<Int, View> {
        val m = HashMap<Int, View>()
        fun andar(v: View) { m[idVista(v)] = v; if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i)) }
        andar(raiz)
        return m
    }

    @Test fun eventosDeAcessibilidadeNaHome() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        semRede()
        val app = RuntimeEnvironment.getApplication()
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        val sam: ShadowAccessibilityManager = shadowOf(am())
        sam.setEnabled(true)
        sam.setTouchExplorationEnabled(true)
        check(am().isEnabled) { "AccessibilityManager.isEnabled continua false" }

        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        val ate = System.currentTimeMillis() + 8000
        while (a.focoInicialNaTv && System.currentTimeMillis() < ate) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) }
        ShadowLooper.idleMainLooper(3000, TimeUnit.MILLISECONDS)
        val raiz = a.window.decorView
        val cruz = checkNotNull(a.cruz) { "a HOME sem a cruz" }
        val saida = StringBuilder()
        saida.append("A11YHOME inicio: foco=${raiz.findFocus()?.let { descrever(it) }}\n")

        val eventos = ArrayList<Evento>()
        check(pilhasEnvio.size == sam.sentAccessibilityEvents.size) { "pilhas ${pilhasEnvio.size} != eventos ${sam.sentAccessibilityEvents.size}" }
        var lidos = sam.sentAccessibilityEvents.size
        // O 1º foco da cruz ao abrir a HOME: o VIEW_FOCUSED do Android leva a descrição de antes do ouvinte de foco (nula
        // se a cruz ainda não tinha anunciado nada). O último VIEW_FOCUSED dela na abertura tem de levar um rótulo.
        val idCruz = idVista(cruz)
        val focosAbrindo = sam.sentAccessibilityEvents.take(lidos).filter {
            it.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED && (idOrigem(it) and 0xFFFFFFFFL).toInt() == idCruz }
        saida.append("A11YHOME abertura: ${focosAbrindo.size} VIEW_FOCUSED da cruz, rótulos ${focosAbrindo.map { it.contentDescription?.toString()?.take(40) }}\n")
        gravando = true
        pedidos.clear()
        val t0 = SystemClock.uptimeMillis()
        fun colher() {
            val todos = sam.sentAccessibilityEvents
            if (todos.size == lidos) return
            val m = mapa(raiz)
            for ((j, e) in todos.subList(lidos, todos.size).withIndex()) {
                val no = idOrigem(e)
                val v = m[(no and 0xFFFFFFFFL).toInt()]
                val virtual = (no ushr 32).toInt()
                val oc = v?.let { oculto(it) }
                val texto = (e.text.joinToString(" | ") + (e.contentDescription?.let { " cd=$it" } ?: "")).replace("\n", " ").take(140) + " :: envio " + pilhasEnvio.getOrElse(lidos + j) { "?" }
                // Um anúncio (TYPE_ANNOUNCEMENT) não é lido do nó: vale de qualquer origem.
                val escondida = e.eventType != AccessibilityEvent.TYPE_ANNOUNCEMENT && (v == null || !oc.isNullOrEmpty())
                eventos += Evento(SystemClock.uptimeMillis() - t0, e.eventType, e.contentChangeTypes, e.className?.toString()?.substringAfterLast('.') ?: "?",
                    (v?.let { descrever(it) + oc } ?: "fora-da-arvore(id=${no and 0xFFFFFFFFL})") + (if (virtual != -1 && virtual != 0) " virtual=$virtual" else ""), texto,
                    v, escondida, e.contentDescription?.toString())
            }
            lidos = todos.size
        }
        fun passar(ms: Long, aCada: () -> Unit = {}) { var r = ms; while (r > 0) { val p = minOf(100L, r); ShadowLooper.idleMainLooper(p, TimeUnit.MILLISECONDS); colher(); aCada(); r -= p } }
        val fases = ArrayList<Fase>()

        // 1) parado 70 s: a HOME assenta (no Robolectric a rede cai: chega o "Sem internet" na Ilha, uma mudança de verdade)
        var ini = SystemClock.uptimeMillis() - t0
        passar(70_000)
        fases += Fase("assentar 70s", ini, SystemClock.uptimeMillis() - t0, "assentar")

        // 2) teclas, 2 s entre elas: ▶, ▼ até Aplicativos, ▲ até Ferramentas, ▶ pela fila inteira (e passando do fim),
        //    ▲ até a faixa de cima, ▶ nela, ▼ de volta
        fun tecla(k: Int) {
            ini = SystemClock.uptimeMillis() - t0
            val naCruz = cruz.isFocused
            val antes = cruz.contentDescription?.toString()
            val usou = a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
            if (!usou) raiz.findFocus()?.let { atual ->
                val dir = when (k) { KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN; KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
                    KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT; else -> View.FOCUS_RIGHT }
                atual.focusSearch(dir)?.requestFocus(dir)
            }
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
            colher()
            val nome = KeyEvent.keyCodeToString(k).removePrefix("KEYCODE_DPAD_") + " usou=$usou foco=${raiz.findFocus()?.let { descrever(it) }}"
            passar(2000)
            val tipo = when {
                naCruz && cruz.isFocused -> "cruz"
                !naCruz && cruz.isFocused -> "volta"
                else -> "faixa"
            }
            fases += Fase("tecla $nome", ini, SystemClock.uptimeMillis() - t0, tipo, antes, cruz.contentDescription?.toString())
        }
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(3) { tecla(KeyEvent.KEYCODE_DPAD_DOWN) }
        // Ferramentas fica acima de Assistir (a fila dá a volta): ▲ até ela e ▶ pela fila inteira
        for (i in 0 until 6) { if (cruz.contentDescription?.startsWith("Ferramentas") == true) break; tecla(KeyEvent.KEYCODE_DPAD_UP) }
        repeat(8) { tecla(KeyEvent.KEYCODE_DPAD_RIGHT) }
        for (i in 0 until 8) { if (!cruz.isFocused) break; tecla(KeyEvent.KEYCODE_DPAD_UP) }
        repeat(2) { tecla(KeyEvent.KEYCODE_DPAD_RIGHT) }
        tecla(KeyEvent.KEYCODE_DPAD_DOWN)

        // 3) parado 65 s com o foco na cruz: atravessa a virada do minuto (relógio da Ilha, tique da cruz, a volta de 60 s
        //    do "Sem internet")
        val horaAntes = a.ilhaHora?.text?.toString()
        ini = SystemClock.uptimeMillis() - t0
        passar(65_000)
        val horaDepois = a.ilhaHora?.text?.toString()
        fases += Fase("parado 65s (hora $horaAntes -> $horaDepois)", ini, SystemClock.uptimeMillis() - t0, "parado")

        // 4) o estado do item que não cabe "anda" (StripLayer.andarTexto): texto longo forçado e 12 s parado. As condições
        //    de verdade da rolagem, forçadas: animações ligadas (escala 1), movimento COMPLETO (o juiz dos quadros do
        //    Robolectric, lento, rebaixa para PARADO), texto mais largo que a view e a view à vista. E a rolagem tem de
        //    acontecer (animador rodando, scrollX > 0); sem isso a fase não prova nada.
        android.provider.Settings.Global.putFloat(app.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        runCatching { android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f) }
        br.paulo.tvlauncher.observer.DesempenhoTv.aoPesado = null
        cruz.nivel = br.paulo.tvlauncher.home.MovimentoAdaptativo.Nivel.COMPLETO
        passar(300)
        val desc = cruz.descricaoDoMundo()
        val strip = generateSequence(desc.parent) { it.parent }.first { it is br.paulo.tvlauncher.home.StripLayer } as br.paulo.tvlauncher.home.StripLayer
        fun campo(nome: String) = br.paulo.tvlauncher.home.StripLayer::class.java.getDeclaredField(nome).apply { isAccessible = true }
        fun metodo(nome: String) = br.paulo.tvlauncher.home.StripLayer::class.java.getDeclaredMethod(nome).apply { isAccessible = true }
        // Cada passo da rolagem, na hora (o Robolectric pode rodar vários quadros do animador num passo de [passar]).
        var maxScroll = 0
        var animou = false
        desc.setOnScrollChangeListener { _, x, _, _, _ ->
            maxScroll = maxOf(maxScroll, x)
            if ((campo("rolagem").get(strip) as? android.animation.ValueAnimator)?.isRunning == true) animou = true
        }
        // Só um pouco maior que a linha (uns 500 px a andar, ~7 s): o Robolectric pode passar o animador inteiro dentro de um
        // passo de [passar], e o relógio anda junto. Um texto enorme (53 s andando) empurrava a fase para perto do descanso
        // da HOME (2 min sem tecla).
        val forcado = "Um texto de estado bem comprido que não cabe na linha, ".repeat(2)
        var sobra = 0
        var condicoes = ""
        var tentativas = 0
        ini = SystemClock.uptimeMillis() - t0
        // O tique do minuto reescreve a descrição do item (o texto forçado volta a caber e a rolagem recomeça do zero). Se
        // ele cair antes de o texto andar, força de novo: o próximo tique só vem 60 s depois. (Esperar a virada não serve:
        // parada por 2 min, a HOME entra no descanso e a barra some.)
        while (tentativas < 3 && maxScroll == 0) {
            tentativas++
            desc.text = forcado
            passar(200)   // mede e desenha o texto novo
            sobra = metodo("sobraDoTexto").invoke(strip) as Int
            condicoes = "escala=${android.animation.ValueAnimator.getDurationScale()} nivel=${strip.nivel} sobra=${sobra}px " +
                "visivel=${strip.isShown && desc.isShown} largura=${desc.width}"
            metodo("rolar").invoke(strip)
            for (i in 0 until 40) { if (maxScroll > 0 || desc.text.toString() != forcado) break; passar(100) }
        }
        passar(maxOf(0L, 12_000 - (SystemClock.uptimeMillis() - t0 - ini)))
        desc.setOnScrollChangeListener(null)
        fases += Fase("texto andando (forçado, $tentativas tentativa(s)) $condicoes animou=$animou scrollX max=$maxScroll", ini, SystemClock.uptimeMillis() - t0, "rolagem")
        val rolouDeVerdade = animou && maxScroll > 0

        // 5) 1º foco com o rótulo velho: a cruz sem foco e sem descrição (como ao abrir a HOME, antes de qualquer anunciar)
        //    ganha o foco. O VIEW_FOCUSED do Android sai nulo; o último da cruz tem de levar o rótulo de agora.
        for (i in 0 until 8) {
            if (!cruz.isFocused) break
            if (!a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))) raiz.findFocus()?.focusSearch(View.FOCUS_UP)?.requestFocus(View.FOCUS_UP)
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP))
            passar(1000)
        }
        val saiu = !cruz.isFocused
        passar(1000)
        ini = SystemClock.uptimeMillis() - t0
        cruz.contentDescription = null
        cruz.requestFocus()
        colher()
        passar(2000)
        fases += Fase("1º foco com rótulo nulo (saiu da cruz=$saiu)", ini, SystemClock.uptimeMillis() - t0, "primeiro", null, cruz.contentDescription?.toString())
        gravando = false

        // ---------------------------------------------------------------- relatório
        fun tipo(t: Int) = AccessibilityEvent.eventTypeToString(t).removePrefix("TYPE_")
        fun mud(c: Int) = if (c == 0) "" else " ct=" + listOf(1 to "SUBTREE", 2 to "TEXT", 4 to "CONTENT_DESCRIPTION", 8 to "STATE_DESCRIPTION",
            16 to "DRAG_STARTED", 32 to "DRAG_DROPPED", 64 to "DRAG_CANCELLED", 128 to "CONTENT_INVALID", 256 to "ERROR",
            512 to "ENABLED", 1024 to "CHECKED", 2048 to "EXPANDED").filter { c and it.first != 0 }.joinToString("|") { it.second }
        fun doFase(f: Fase) = eventos.filter { it.t in f.de until f.ate }
        for (f in fases) {
            val ev = doFase(f)
            val pd = pedidos.filter { it.t - t0 in f.de until f.ate }
            val seg = ((f.ate - f.de) / 1000.0).coerceAtLeast(0.001)
            saida.append("\n=== ${f.nome} [${f.de}..${f.ate} ms] eventos=${ev.size} (%.2f/s) pedidos=${pd.size}\n".format(ev.size / seg))
            ev.groupBy { "${tipo(it.tipo)}${mud(it.mudanca)} <- ${it.origem}" }.entries.sortedByDescending { it.value.size }.forEach { (k, l) ->
                saida.append("  EV ${l.size}x (%.2f/s) $k\n".format(l.size / seg))
            }
            pd.groupBy { "${it.tipo}${mud(it.mudanca)} ${it.vista} :: ${it.pilha}" }.entries.sortedByDescending { it.value.size }.take(25).forEach { (k, l) ->
                saida.append("  PEDIDO ${l.size}x (%.2f/s) $k\n".format(l.size / seg))
            }
            ev.take(40).forEach { saida.append("    +${it.t - f.de}ms ${tipo(it.tipo)}${mud(it.mudanca)} <- ${it.origem} :: ${it.texto}\n") }
        }
        println(saida)
        java.io.File("build/a11y-home.txt").apply { parentFile?.mkdirs() }.writeText(saida.toString())

        // ---------------------------------------------------------------- tetos (Robolectric: medido, não o TalkBack real)
        val falhas = ArrayList<String>()
        fun linha(e: Evento) = "+${e.t}ms ${tipo(e.tipo)}${mud(e.mudanca)} <- ${e.origem}"
        val mudanca = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        val foco = AccessibilityEvent.TYPE_VIEW_FOCUSED
        // Nenhuma fase avisa mudança de view que o leitor não vê (o "node is null" do TalkBack), fora a faixa de cima,
        // que esconde a barra no mesmo passo em que tira o foco dela (a volta do 1º foco também sai de lá).
        for (f in fases.filter { it.tipo != "faixa" && it.tipo != "volta" && it.tipo != "primeiro" }) doFase(f).filter { it.escondida }.forEach { falhas += "${f.nome}: evento de view escondida ${linha(it)}" }
        // Assentando, só a chegada do "Sem internet" (pílula, barra, anúncio): era 15 com a região viva.
        fases.first { it.tipo == "assentar" }.let { f -> doFase(f).size.let { n -> if (n > 6) falhas += "${f.nome}: $n eventos (teto 6)" } }
        // Parado: nada, nem na virada do minuto.
        fases.first { it.tipo == "parado" }.let { f ->
            if (horaAntes == horaDepois) falhas += "${f.nome}: o relógio da Ilha não virou o minuto ($horaAntes): a fase não prova nada"
            doFase(f).forEach { falhas += "${f.nome}: evento com a HOME parada ${linha(it)}" }
        }
        // A rolagem do texto que não cabe, e a troca dele, não avisam nada (o StripLayer é invisível para o leitor). Só vale
        // se a rolagem aconteceu de verdade.
        fases.first { it.tipo == "rolagem" }.let { f ->
            if (!rolouDeVerdade) falhas += "${f.nome}: o texto não andou ($condicoes): a fase não prova nada"
            if (sobra <= 0) falhas += "${f.nome}: o texto forçado cabe na linha ($condicoes)"
            doFase(f).forEach { falhas += "${f.nome}: ${linha(it)}" }
        }
        // O 1º foco: o último VIEW_FOCUSED da cruz leva o rótulo de agora (o do Android sai com o velho), no 1º quadro, e
        // no máximo 2 (o do Android e o nosso).
        if (focosAbrindo.isNotEmpty() && focosAbrindo.last().contentDescription.isNullOrEmpty())
            falhas += "abertura: o último VIEW_FOCUSED da cruz saiu sem rótulo (${focosAbrindo.size} ao todo)"
        fases.first { it.tipo == "primeiro" }.let { f ->
            val focos = doFase(f).filter { it.tipo == foco && it.vista === cruz }
            if (!saiu) falhas += "${f.nome}: o foco não saiu da cruz (o roteiro de teclas quebrou?)"
            if (f.rotuloDepois.isNullOrEmpty()) falhas += "${f.nome}: a cruz ficou sem rótulo depois do foco"
            if (focos.isEmpty() || focos.size > 2 || focos.last().cd != f.rotuloDepois)
                falhas += "${f.nome}: quer 1-2 VIEW_FOCUSED da cruz, o último com \"${f.rotuloDepois}\", veio ${focos.map { linha(it) + " cd=" + it.cd }}"
            focos.lastOrNull()?.let { e -> if (e.t - f.de > 100) falhas += "${f.nome}: o VIEW_FOCUSED com o rótulo saiu ${e.t - f.de} ms depois do foco (teto 100)" }
        }
        // Cada passo na cruz: 1 VIEW_FOCUSED da cruz com o rótulo novo, no 1º quadro, e no máximo 1 aviso de mudança.
        var passos = 0
        for (f in fases.filter { it.tipo == "cruz" }) {
            val ev = doFase(f)
            if (f.rotuloAntes == f.rotuloDepois) {   // fim da fila: nada muda, nada se diz
                ev.forEach { falhas += "${f.nome}: passo parado no fim da fila avisou ${linha(it)}" }
                continue
            }
            passos++
            val focos = ev.filter { it.tipo == foco }
            if (focos.size != 1 || focos[0].vista !== cruz) falhas += "${f.nome}: ${focos.size} VIEW_FOCUSED (quer 1, da cruz): ${focos.map { linha(it) }}"
            focos.firstOrNull()?.let { e ->
                if (e.cd != f.rotuloDepois) falhas += "${f.nome}: o VIEW_FOCUSED leva \"${e.cd}\", a cruz diz \"${f.rotuloDepois}\""
                if (e.t - f.de > 100) falhas += "${f.nome}: o VIEW_FOCUSED saiu ${e.t - f.de} ms depois da tecla (teto 100)"
            }
            val avisos = ev.filter { it.tipo == mudanca }
            if (avisos.size > 1) falhas += "${f.nome}: ${avisos.size} avisos de mudança (teto 1): ${avisos.map { linha(it) }}"
            if (ev.size > 2) falhas += "${f.nome}: ${ev.size} eventos (teto 2): ${ev.map { linha(it) }}"
        }
        if (passos < 10) falhas += "só $passos passos na cruz mudaram o item (o roteiro de teclas quebrou?)"
        // Voltando da faixa de cima: 1 VIEW_FOCUSED (o do Android), com o rótulo de agora.
        for (f in fases.filter { it.tipo == "volta" }) {
            val focos = doFase(f).filter { it.tipo == foco }
            if (focos.size != 1 || focos[0].vista !== cruz || focos[0].cd != f.rotuloDepois)
                falhas += "${f.nome}: quer 1 VIEW_FOCUSED da cruz com \"${f.rotuloDepois}\", veio ${focos.map { linha(it) + " cd=" + it.cd }}"
        }
        if (fases.none { it.tipo == "volta" }) falhas += "a volta da faixa de cima para a cruz não aconteceu (o roteiro de teclas quebrou?)"
        // Faixa de cima (abre/fecha a barra e a gaveta da Ilha: mudança de verdade): teto 8 por tecla (eram 10-22).
        for (f in fases.filter { it.tipo == "faixa" || it.tipo == "volta" || it.tipo == "primeiro" }) doFase(f).size.let { n -> if (n > 8) falhas += "${f.nome}: $n eventos (teto 8)" }

        a.finish()
        assertTrue("HOME barulhenta para o leitor de tela (relatório em app/build/a11y-home.txt):\n" + falhas.joinToString("\n"), falhas.isEmpty())
    }
}

/**
 * Guarda quem pediu cada aviso de mudança (setText, setContentDescription, visibilidade...): todo aviso que não é de
 * região viva sobe pela árvore até o ViewRootImpl.notifySubtreeAccessibilityStateChanged, e a pilha nessa hora mostra a
 * origem. (Um shadow de View não serve: o Robolectric usa o shadow da subclasse, ShadowLinearLayout etc.)
 */
@Implements(className = "android.view.ViewRootImpl")
class OrigemA11yShadow : org.robolectric.shadows.ShadowViewRootImpl() {
    @ForType(className = "android.view.ViewRootImpl")
    interface Real {
        @Direct fun notifySubtreeAccessibilityStateChanged(child: View?, source: View, changeType: Int)
    }

    private val raiz: Any get() = org.robolectric.shadows.ShadowViewRootImpl::class.java.getDeclaredField("realObject").apply { isAccessible = true }.get(this)

    @Implementation
    fun notifySubtreeAccessibilityStateChanged(child: View?, source: View, changeType: Int) {
        if (HomeEventosLeitorTest.gravando && source.context.getSystemService(AccessibilityManager::class.java)?.isEnabled == true)
            HomeEventosLeitorTest.pedidos += HomeEventosLeitorTest.Pedido(SystemClock.uptimeMillis(), "subarvore", changeType,
                HomeEventosLeitorTest.descrever(source), HomeEventosLeitorTest.pilha())
        reflector(Real::class.java, raiz).notifySubtreeAccessibilityStateChanged(child, source, changeType)
    }
}

/** Guarda a pilha de cada envio (as regiões vivas mandam o evento direto, sem passar pelo ViewRootImpl.notifySubtree...). */
@Implements(AccessibilityManager::class)
class EnvioA11yShadow : ShadowAccessibilityManager() {
    @Implementation
    override fun sendAccessibilityEvent(event: AccessibilityEvent) {
        HomeEventosLeitorTest.pilhasEnvio += HomeEventosLeitorTest.pilhaEnvio()
        super.sendAccessibilityEvent(event)
    }
}
