package br.paulo.tvlauncher

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.BuscaAjustes
import br.paulo.tvlauncher.settings.Grupo
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.palavrasDaBuscaTabela
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Caça de 03/12/2026 (TV da Sala, v484770): a busca dos ajustes mostrava UM resultado só. "tempo" trazia só "Tempo de
 * tela (Avançado · Extras)", sem o "Tempo de tela por dia" da Família; "contagem" só "Contagem do próximo episódio".
 * A regra e o índice estavam certos (aqui, com a tela de verdade, o índice tem as linhas e a lista tem todas): aberta pela
 * busca da TV com o termo, a tela deixava o foco na caixa, e na TV isso chama o teclado, que cobria a lista.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigBuscaResultadosTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        ScreenStyle.set(app, ScreenStyle.GLASS)
    }

    private fun todas(v: View, saida: MutableList<View> = ArrayList()): List<View> {
        saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) todas(v.getChildAt(i), saida)
        return saida
    }

    private fun abrirNaBusca(termo: String): ConfigLauncherActivity {
        val intent = Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_BUSCA, termo)
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return a
    }

    /** Digita na caixa como a pessoa (o TextWatcher redesenha 300 ms depois). */
    private fun digitar(a: ConfigLauncherActivity, termo: String) {
        val campo = todas(a.window.decorView).filterIsInstance<EditText>().first()
        campo.setText(termo)
        ShadowLooper.idleMainLooper(800, TimeUnit.MILLISECONDS)
    }

    /** O índice que a tela montou (campo interno do módulo :ui, lido por reflexão). */
    @Suppress("UNCHECKED_CAST")
    private fun indice(a: ConfigLauncherActivity): List<BuscaAjustes.Entrada> =
        ConfigLauncherActivity::class.java.getDeclaredField("indice").apply { isAccessible = true }.get(a) as List<BuscaAjustes.Entrada>

    /** Os títulos das linhas de resultado à vista: o 1º texto de cada linha que leva a uma opção (tem "›"/foco). */
    private fun resultados(a: ConfigLauncherActivity): List<String> {
        val campo = todas(a.window.decorView).filterIsInstance<EditText>().first()
        val lista = (campo.parent as ViewGroup).let { it.getChildAt(it.indexOfChild(campo) + 1) as ViewGroup }
        return (0 until lista.childCount).map { lista.getChildAt(it) }
            .filter { it.isShown && it.isFocusable }
            .mapNotNull { linha -> todas(linha).filterIsInstance<TextView>().firstOrNull()?.text?.toString() }
    }

    /** O 2º texto de cada resultado ("onde fica · explicação"). */
    private fun detalhes(a: ConfigLauncherActivity): List<String> {
        val campo = todas(a.window.decorView).filterIsInstance<EditText>().first()
        val lista = (campo.parent as ViewGroup).let { it.getChildAt(it.indexOfChild(campo) + 1) as ViewGroup }
        return (0 until lista.childCount).map { lista.getChildAt(it) }
            .filter { it.isShown && it.isFocusable }
            .mapNotNull { linha ->
                // Entre o título e a explicação há o valor do Guiado, vazio e escondido aqui.
                todas(linha).filterIsInstance<TextView>().drop(1).firstOrNull { it.visibility == View.VISIBLE && it.text.isNotEmpty() }?.text?.toString() }
    }

    @Test fun todosOsResultadosNoVidro() = mostraTodosOsResultados()
    @Test fun todosOsResultadosNoGuiado() { ScreenStyle.set(app, ScreenStyle.GUIDED); mostraTodosOsResultados() }
    @Test fun todosOsResultadosNoPainel() { ScreenStyle.set(app, ScreenStyle.PANEL); mostraTodosOsResultados() }
    @Test fun todosOsResultadosNoSimples() {
        ScreenStyle.set(app, ScreenStyle.GUIDED)
        br.paulo.tvlauncher.family.UsoTv.escolher(app, br.paulo.tvlauncher.family.UsoTv.SIMPLES)
        mostraTodosOsResultados()
    }

    @Test fun todosOsResultadosPelasPortas() {
        ScreenStyle.set(app, ScreenStyle.GUIDED)
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        val nome = app.getString(R.string.elv_aj_buscar)
        val cartao = todas(a.window.decorView).first { v -> v.hasOnClickListeners() && v.isShown && todas(v).filterIsInstance<TextView>().any { it.text.toString().endsWith(nome) } }
        cartao.performClick()
        ShadowLooper.idleMainLooper(800, TimeUnit.MILLISECONDS)
        digitar(a, "tempo")
        conferir(a)
    }

    private fun mostraTodosOsResultados() = conferir(abrirNaBusca("tempo"))

    private fun conferir(a: ConfigLauncherActivity) {
        val idx = indice(a)
        val porDia = Extras.titleAndDetail(app.getString(R.string.extras_TEMPO_TELA)).first
        val contagem = Extras.titleAndDetail(app.getString(R.string.extras_CARTAO_CONTAGEM)).first
        assertTrue("o índice devia ter \"$porDia\" (${idx.size} linhas)", idx.any { it.titulo == porDia })
        assertTrue("o índice devia ter \"$contagem\"", idx.any { it.titulo == contagem })
        val tempo = resultados(a)
        assertTrue("\"tempo\" devia mostrar vários resultados, mostrou $tempo", tempo.size > 1)
        assertTrue("\"tempo\" devia mostrar \"$porDia\", mostrou $tempo", porDia in tempo)
        digitar(a, "contagem")
        val cont = resultados(a)
        assertTrue("\"contagem\" devia mostrar \"$contagem\", mostrou $cont", contagem in cont)
        assertTrue("\"contagem\" devia mostrar \"${app.getString(R.string.cf_proximo)}\", mostrou $cont", app.getString(R.string.cf_proximo) in cont)
        a.finish()
    }

    /**
     * O que a Sala via: aberta pela busca da TV, o foco ficava na caixa; na TV de verdade isso chama o teclado (tela
     * grande + caixa com foco ao abrir a janela), a janela encolhe e só o 1º resultado ficava à vista. O foco tem de ir
     * para o 1º resultado (sem teclado), com a lista inteira à vista.
     */
    @Test fun abertaComTermoFocaOPrimeiroResultado() {
        val a = abrirNaBusca("contagem")
        val foco = a.currentFocus
        assertTrue("o foco devia estar no 1º resultado, e não na caixa (o teclado cobre a lista): $foco",
            foco != null && foco !is EditText && todas(foco).filterIsInstance<TextView>().firstOrNull()?.text?.toString() == resultados(a).first())
        assertTrue("\"contagem\" devia mostrar mais de um resultado: ${resultados(a)}", resultados(a).size > 1)
        a.finish()
    }

    @Test fun detalheVazioSemPontoSolto() {
        val a = abrirNaBusca("lua")
        val textos = todas(a.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue("detalhe vazio deixou \" · \" solto: ${textos.filter { it.trimEnd().endsWith("·") }}",
            textos.none { it.trimEnd().endsWith("·") })
        a.finish()
    }
    /**
     * Revisão de 22/12/2026 (Sala, v511662): os resultados diziam "Acesso remoto ·" e "Tela inicial ·", abas que o menu por
     * grupos não mostra. O "onde fica" de cada resultado tem de ser um nome que está no menu.
     */
    @Test fun ondeFicaUsaOsNomesDoMenu() = ondeFicaNoMenu("tela", "acesso", "som", "rede")

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun ondeFicaUsaOsNomesDoMenuEmIngles() = ondeFicaNoMenu("screen", "remote", "sound", "network")

    private fun ondeFicaNoMenu(vararg termos: String) {
        val a = abrirNaBusca(termos.first())
        val menu = Grupo.entries.map { app.getString(it.titulo) }.toSet()
        termos.forEach { termo ->
            digitar(a, termo)
            val lugares = detalhes(a).map { it.substringBefore(" · ") }
            assertTrue("\"$termo\" devia ter resultados", lugares.isNotEmpty())
            assertTrue("\"$termo\": lugares fora do menu: ${lugares.filter { it !in menu }}", lugares.all { it in menu })
        }
        a.finish()
    }

    /** Revisão de 22/12/2026: "vídeos do protetor" não achava a linha "Vídeos do protetor de tela". */
    @Test fun achaOsVideosDoProtetor() {
        val a = abrirNaBusca("vídeos do protetor")
        val videos = app.getString(R.string.tvf_videos)
        val idx = indice(a)
        assertTrue("o índice devia ter \"$videos\": ${idx.filter { it.aba == 3 }.map { it.titulo }}", idx.any { it.titulo == videos })
        assertTrue("a tela devia mostrar \"$videos\": ${resultados(a)}", videos in resultados(a))
        a.finish()
    }

    /**
     * Caça de 03/12/2026 (Sala), com o índice de verdade e as palavras extras da tabela (palavrasDaBusca): "simples",
     * "falar", "placar" e "Netflix" não achavam nada; "ler" achava "Alertas oficiais de tempo" pelo meio da palavra.
     */
    @Test fun palavrasDaSala() {
        val a = abrirNaBusca("tempo")
        val idx = indice(a)
        val g = BuscaAjustes.grupos(app.getString(R.string.elv_aj_sinonimos))
        fun achar(t: String) = BuscaAjustes.procurar(idx, t, g).map { it.titulo }
        fun extra(id: Int) = Extras.titleAndDetail(app.getString(id)).first
        val facil = extra(R.string.extras_MODO_SIMPLES)
        assertTrue("\"simples\" devia achar \"$facil\": ${achar("simples")}", facil in achar("simples"))
        val lerFoco = extra(R.string.extras_LER_FOCO)
        assertTrue("\"falar\" devia achar \"$lerFoco\": ${achar("falar")}", lerFoco in achar("falar"))
        val placar = extra(R.string.extras_CARTAO_PLACAR)
        assertTrue("\"placar\" devia achar \"$placar\": ${achar("placar")}", placar in achar("placar"))
        val botoes = app.getString(R.string.tec_titulo)
        assertTrue("\"Netflix\" devia achar \"$botoes\": ${achar("Netflix")}", botoes in achar("Netflix"))
        val alertas = app.getString(R.string.ao_cfg)
        assertTrue("\"ler\" achou \"$alertas\" pelo meio da palavra: ${achar("ler")}", alertas !in achar("ler"))
        assertTrue("\"ler\" devia achar \"$lerFoco\" primeiro: ${achar("ler")}", achar("ler").first() == lerFoco)
        // E na tela: o que a pessoa vê ao digitar.
        digitar(a, "simples")
        assertTrue("a tela devia mostrar \"$facil\" para \"simples\": ${resultados(a)}", facil in resultados(a))
        a.finish()
    }

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun palavrasDaSalaEmIngles() {
        val a = abrirNaBusca("time")
        val idx = indice(a)
        val g = BuscaAjustes.grupos(app.getString(R.string.elv_aj_sinonimos))
        fun achar(t: String) = BuscaAjustes.procurar(idx, t, g).map { it.titulo }
        fun extra(id: Int) = Extras.titleAndDetail(app.getString(id)).first
        assertTrue(achar("simple").toString(), extra(R.string.extras_MODO_SIMPLES) in achar("simple"))
        assertTrue(achar("speak").toString(), extra(R.string.extras_LER_FOCO) in achar("speak"))
        assertTrue(achar("score").toString(), extra(R.string.extras_CARTAO_PLACAR) in achar("score"))
        assertTrue(achar("netflix").toString(), app.getString(R.string.tec_titulo) in achar("netflix"))
        a.finish()
    }

    /**
     * Cada palavra extra da tabela (palavrasDaBuscaTabela) tem de cair numa linha de verdade do índice. A tabela liga
     * pelo título que a tela mostra (o recurso de cada linha); se a linha mudar de texto ou sumir, a palavra ficaria
     * solta sem ninguém ver: aqui o teste quebra (revisão de 03/12/2026).
     */
    @Test fun palavrasExtrasPresasNasLinhas() = palavrasPresas("tempo")

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun palavrasExtrasPresasNasLinhasEmIngles() = palavrasPresas("time")

    @Config(qualifiers = "ja-w960dp-h540dp-land-television-xhdpi")
    @Test fun palavrasExtrasPresasNasLinhasEmJapones() = palavrasPresas("時間")

    private fun palavrasPresas(termo: String) {
        val a = abrirNaBusca(termo)
        val idx = indice(a)
        val tabela = a.palavrasDaBuscaTabela()
        assertTrue("a tabela devia ter linhas: $tabela", tabela.size >= 9)
        val soltas = tabela.filter { (titulo, palavras) -> idx.none { it.titulo == titulo && palavras in it.palavras } }
        assertTrue("palavras extras sem linha no índice (o título mudou ou a linha sumiu): $soltas", soltas.isEmpty())
        a.finish()
    }

    /**
     * Revisão de 03/12/2026: em ar/el/hi/ja/ko/ru/th/uk/zh a busca dos ajustes não achava nada (a normalização só
     * guardava a-z e 0-9). Com o índice de verdade em cada língua: o título dos botões do controle pelo nome, e a palavra
     * extra "netflix" (marca, igual em toda língua).
     */
    private fun buscaNaLingua(termoAbertura: String, vararg termos: String) {
        val a = abrirNaBusca(termoAbertura)
        val idx = indice(a)
        val g = BuscaAjustes.grupos(app.getString(R.string.elv_aj_sinonimos))
        fun achar(t: String) = BuscaAjustes.procurar(idx, t, g).map { it.titulo }
        val botoes = app.getString(R.string.tec_titulo)
        for (t in termos.toList() + "netflix") assertTrue("\"$t\" devia achar \"$botoes\": ${achar(t)}", botoes in achar(t))
        a.finish()
        val b = abrirNaBusca(termos.first())   // e na tela, aberta pela busca da TV com o termo
        assertTrue("a tela devia mostrar \"$botoes\" para \"${termos.first()}\": ${resultados(b)}", botoes in resultados(b))
        b.finish()
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmRusso() = buscaNaLingua("время", "пульт", "кнопки")

    @Config(qualifiers = "ja-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmJapones() = buscaNaLingua("時間", "ボタン", "リモコン")

    @Config(qualifiers = "zh-rCN-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmChines() = buscaNaLingua("时间", "按钮", "遥控")

    @Config(qualifiers = "ar-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmArabe() = buscaNaLingua("وقت", "أزرار", "التحكم")

    @Config(qualifiers = "th-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmTailandes() = buscaNaLingua("เวลา", "รีโมต", "ปุ่ม")

    @Config(qualifiers = "hi-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmHindi() = buscaNaLingua("समय", "बटन", "रिमोट")

    /**
     * Verificação de 03/12/2026 (só começo de palavra perdia o que o main achava): com o índice de verdade, cada termo
     * tem de achar a linha do recurso dado, no idioma da TV.
     */
    private fun achaNoIndice(termoAbertura: String, vararg pares: Pair<String, Int>) {
        val a = abrirNaBusca(termoAbertura)
        val idx = indice(a)
        val g = BuscaAjustes.grupos(app.getString(R.string.elv_aj_sinonimos))
        fun achar(t: String) = BuscaAjustes.procurar(idx, t, g).map { it.titulo }
        for ((termo, id) in pares) {
            val linha = app.getString(id)
            assertTrue("\"$linha\" devia estar no índice", idx.any { it.titulo == linha })
            assertTrue("\"$termo\" devia achar \"$linha\": ${achar(termo)}", linha in achar(termo))
        }
        a.finish()
    }

    /**
     * Vieses, fase 2 (11/12/2026): as funções que saem do 1º nível só são achadas pela busca, que é o socorro de quem não
     * sabe onde estão. Cada uma atende pela palavra comum de quem precisa dela, não só pelo nome da tela.
     */
    @Test fun funcoesEscondidasPelasPalavrasComuns() = achaNoIndice("tempo",
        "defeito" to R.string.rel_titulo, "travou" to R.string.cfg_diag, "rotina" to R.string.aut_titulo,
        "assistente" to R.string.cl_conectar_qr, "espaço" to R.string.st_titulo, "privacidade" to R.string.smem_titulo,
        "socorro" to R.string.cuidar_titulo, "brilho" to R.string.extras_calibracao)

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun funcoesEscondidasPelasPalavrasComunsEmIngles() = achaNoIndice("time",
        "broken" to R.string.rel_titulo, "frozen" to R.string.cfg_diag, "routine" to R.string.aut_titulo,
        "assistant" to R.string.cl_conectar_qr, "space" to R.string.st_titulo, "privacy" to R.string.smem_titulo,
        "medicine" to R.string.cuidar_titulo, "brightness" to R.string.extras_calibracao)

    /** Revisão de 22/12/2026 (Sala, v512319): "backup" e "Tailscale" não mostravam estas duas linhas. */
    @Test fun achaBackupAutomaticoEChaveDoTailscale() = achaNoIndice("tempo",
        "backup" to R.string.bkn_titulo, "Tailscale" to R.string.tvp_ts_chave)

    @Test fun achaBackupAutomaticoEChaveDoTailscaleNosGrupos() {
        ScreenStyle.set(app, ScreenStyle.GUIDED)
        achaBackupAutomaticoEChaveDoTailscale()
    }

    /** Alemão junta palavras: "filter" acha "Nachtfilter", "zeit" acha "Bildschirmzeit" e "Schlafenszeit". */
    @Config(qualifiers = "de-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmAlemaoNoMeioDaPalavraComposta() = achaNoIndice("zeit",
        "filter" to R.string.pb_filtro, "zeit" to R.string.tela_titulo, "zeit" to R.string.dormir_titulo)

    /** Árabe: depois do artigo ال também é começo ("فلتر" acha "الفلتر الليلي"). */
    @Config(qualifiers = "ar-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmArabeDepoisDoArtigo() = achaNoIndice("وقت",
        "فلتر" to R.string.pb_filtro, "شاشة" to R.string.tela_titulo, "تحكم" to R.string.tec_titulo)

    /** Tailandês: as vogais e os tons ficam; "ปม" (sem eles) não acha "ปุ่มรีโมต". */
    @Config(qualifiers = "th-w960dp-h540dp-land-television-xhdpi")
    @Test fun buscaEmTailandesGuardaVogaisETons() {
        achaNoIndice("เวลา", "ปุ่ม" to R.string.tec_titulo, "กลางคืน" to R.string.pb_filtro)
        val a = abrirNaBusca("เวลา")
        val achou = BuscaAjustes.procurar(indice(a), "ปม", BuscaAjustes.grupos(app.getString(R.string.elv_aj_sinonimos))).map { it.titulo }
        assertTrue("\"ปม\" achou \"${app.getString(R.string.tec_titulo)}\" sem as vogais e os tons: $achou",
            app.getString(R.string.tec_titulo) !in achou)
        a.finish()
    }
}
