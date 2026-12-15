package br.paulo.tvlauncher

import android.app.Activity
import br.paulo.tvlauncher.player.FichaAcoes
import br.paulo.tvlauncher.player.LiveAnnounce
import android.view.View
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * As peças que vinham com o nó de acessibilidade vazio na Sala (caça de 03/12/2026) dizem o nome no PRÓPRIO nó: cartão
 * das telas de leitura (Como esta TV está indo), botão da ficha de filme e série, linha de Assistir > Rede. A tela
 * inteira é conferida no NodeNamesScreenTest (-Ptelas); aqui, as peças, no teste de sempre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AccessibleNamesTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun nomeNoNo(v: View): String? = v.createAccessibilityNodeInfo().let { (it.contentDescription ?: it.text)?.toString() }

    @Test fun cartaoDaTelaDeLeituraDizTituloNumeroEEstado() {
        val tela = CardsScreen(a, "Como esta TV está indo")
        val c = tela.card()
        tela.name(c, "Liga e está pronta")
        tela.number(c, "0,6 s")
        tela.caption(c, "Meta: 1 s")
        tela.caption(c, "✓  Dentro do alvo").contentDescription = "Dentro do alvo"
        assertEquals("Liga e está pronta, 0,6 s, Meta: 1 s, Dentro do alvo", nomeNoNo(c))
    }

    @Test fun simboloSoltoForaDaLeituraNaoEntra() {
        val tela = CardsScreen(a, "Como esta TV está indo")
        val c = tela.card()
        tela.name(c, "TV ao vivo que não falha")
        tela.caption(c, "Ainda não medido")
        tela.caption(c, "—").importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        assertEquals("TV ao vivo que não falha, Ainda não medido", nomeNoNo(c))
    }

    @Test fun botoesDaFichaTemNome() {
        val rotulos = listOf(R.string.filmes_continuar, R.string.filmes_do_comeco, R.string.coluna_menu_tirar_continuar,
            R.string.trailer, R.string.onde_assistir_botao, R.string.series_sinopse_mais).map { a.getString(it) }
        val marcas = listOf("continuar", "comeco", "tirarcontinuar", "trailer", "onde", "sinopse")
        for ((r, m) in rotulos.zip(marcas)) {
            val b = FichaAcoes.acao(a, r, marca = m) {}
            assertEquals("ficha: $m", r.removePrefix("▶").trim(), nomeNoNo(b))
        }
        // Com o detalhe ("Continuar" + o ponto onde parou), os dois entram.
        assertEquals("Continuar, 16:48", nomeNoNo(FichaAcoes.acao(a, "Continuar", "16:48", marca = "continuar") {}))
    }

    /**
     * A linha de Assistir > Rede e dos Addons mora numa ListView de verdade, que recicla: a cada notifyDataSetChanged
     * (todo desenhar() das duas telas) as linhas passam pela pilha de sobras, e o RecycleBin do AbsListView tira o
     * accessibilityDelegate delas (clearScrapForRebind). Nome que dependia do delegate sumia na segunda pintura (revisão
     * de 03/12/2026, a mesma lição do #1187 no PlayerListaTela). Aqui: a lista real, repintada e rolada, e o nó de cada
     * linha à vista com o nome do item que ela mostra AGORA.
     */
    @Test fun linhaDaListaComFichaTemNomeDepoisDeRepintarERolar() {
        val itens = (1..40).map { n -> Triple("Servidor $n", if (n % 2 == 0) "Entra com um código" else null, if (n % 3 == 0) "Ligado" else null) }
        lateinit var q: ListWithSheet
        val adaptador = object : BaseAdapter() {
            var sufixo = ""
            override fun getCount() = itens.size
            override fun getItem(p: Int) = itens[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, v: View?, g: ViewGroup): View {
                val linha = (v as? LinearLayout) ?: q.novaLinha(g.context, comValor = true)
                val (t, sub, valor) = itens[p]
                q.preencher(linha, ColorDrawable(0), t + sufixo, sub, valor, foco = false)
                return linha
            }
        }
        q = ListWithSheet(a, "Rede", adaptador, {}) {}
        val lista = q.lista
        (lista.parent as ViewGroup).removeView(lista)   // só a lista, com tamanho fixo (a coluna inteira não importa aqui)
        a.setContentView(FrameLayout(a).apply { addView(lista, FrameLayout.LayoutParams(800, 400)) })
        fun medir() {
            lista.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
            lista.layout(0, 0, 800, 400)
            // A animação do foco (scale) dá "estado passageiro" à linha, e linha assim não volta para a reciclagem:
            // deixa a animação acabar, como na TV (150 ms), para a lista reaproveitar as linhas de verdade.
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        }
        fun esperado(p: Int, sufixo: String) = itens[p].let { (t, sub, valor) -> listOfNotNull(t + sufixo, sub, valor).joinToString(", ") }
        fun conferir(quando: String, sufixo: String) {
            assertTrue("$quando: a lista mostra linhas", lista.childCount > 0)
            for (i in 0 until lista.childCount) {
                val p = lista.firstVisiblePosition + i
                assertEquals("$quando, linha $p", esperado(p, sufixo), nomeNoNo(lista.getChildAt(i)))
            }
        }
        medir(); conferir("primeira pintura", "")
        // Repintar (o desenhar() das telas chama notifyDataSetChanged): as linhas voltam da pilha de sobras.
        adaptador.sufixo = " (novo)"; adaptador.notifyDataSetChanged(); medir(); conferir("depois de repintar", " (novo)")
        adaptador.notifyDataSetChanged(); medir(); conferir("depois de repintar de novo", " (novo)")
        // Rolar: as linhas que saem por cima voltam por baixo com outro item.
        lista.setSelection(20); medir(); conferir("depois de rolar", " (novo)")
        lista.setSelection(5); medir(); conferir("depois de voltar", " (novo)")
    }

    /**
     * Pílula "Conversa com" das Configurações: o nome junta o rótulo do bloco e as partes da pílula com a pontuação da
     * língua (o francês põe espaço antes dos dois-pontos; japonês e chinês usam os largos), e o rótulo que já termina em
     * dois-pontos (húngaro "Működik vele:") não ganha um segundo.
     */
    @Test fun pilulaDasConfiguracoesSemDoisPontosDobradosENaPontuacaoDaLingua() {
        fun em(lingua: String) = a.createConfigurationContext(android.content.res.Configuration(a.resources.configuration).apply {
            setLocale(java.util.Locale.forLanguageTag(lingua))
        })
        fun nome(lingua: String, vararg partes: String) = em(lingua).let {
            br.paulo.tvlauncher.settings.nomeDaPilula(it, it.getString(R.string.cfg_related_label), partes.toList())
        }
        assertEquals("Conversa com: Confirmações, Avançado", nome("pt", "Confirmações", "Avançado"))
        assertEquals("Works with: Confirmations", nome("en", "Confirmations"))
        assertEquals("Működik vele: Megerősítések", nome("hu", "Megerősítések"))
        assertEquals("Fonctionne avec : Confirmations", nome("fr", "Confirmations"))
        assertEquals("連動する設定：確認", nome("ja", "確認"))
        // Em nenhuma língua o rótulo sai com dois-pontos dobrados.
        for (l in listOf("ar", "cs", "da", "de", "el", "es", "fi", "fr", "hi", "hu", "in", "it", "ja", "ko", "nb", "nl", "pl", "pt", "pt-PT",
                "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh-CN", "en")) {
            val n = nome(l, "X")
            assertTrue("$l: $n", "::" !in n && ": :" !in n && "：：" !in n && ":：" !in n)
        }
    }

    /** Pôster de Filmes e Séries: o título, o selo LEG à vista (lido por extenso, "Legendado") e a etiqueta. */
    @Test fun posterDizTituloLegendadoEEtiqueta() {
        val nome = TextView(a).apply { text = "Duna (2021)" }
        val selo = TextView(a).apply { text = a.getString(R.string.filmes_selo_leg) }
        val etiqueta = TextView(a).apply { text = a.getString(R.string.filmes_assistido) }
        assertEquals("Duna (2021), Legendado, Assistido", PosterName.of(nome, selo, etiqueta))
        selo.visibility = View.GONE
        assertEquals("Duna (2021), Assistido", PosterName.of(nome, selo, etiqueta))
        etiqueta.visibility = View.GONE; selo.visibility = View.VISIBLE
        assertEquals("Duna (2021), Legendado", PosterName.of(nome, selo, etiqueta))
    }

    /** A ★ do pôster (na lista para assistir) não é texto: o leitor de tela diz "na sua lista" no nome do pôster. */
    @Test fun posterNaListaDizOQueAEstrelaMostra() {
        val nome = TextView(a).apply { text = "Duna (2021)" }
        val selo = TextView(a).apply { text = a.getString(R.string.filmes_selo_leg); visibility = View.GONE }
        val etiqueta = TextView(a).apply { text = ""; visibility = View.GONE }
        assertEquals("Duna (2021)", PosterName.of(nome, selo, etiqueta))
        assertEquals("Duna (2021), ${a.getString(R.string.filmes_na_lista)}", PosterName.of(nome, selo, etiqueta, naLista = true))
    }

    /** A linha de canal favorito diz "favorito" (a estrela é só desenho, fora do leitor) e o logo não repete o nome. */
    @Test fun linhaDeCanalDizFavoritoEEscondeOsDesenhos() {
        val tela = CodeSource.file("PlayerListaTela.kt").readText()
        assertTrue(tela.contains("if (c.id in favoritos) act.getString(R.string.player_canal_favorito)"))
        val linha = CodeSource.file("PlayerListRow.kt").readText()
        val logo = linha.substringAfter("val logo = ImageView").substringBefore("linha.addView(logo")
        assertTrue("logo do canal fora do leitor", "IMPORTANT_FOR_ACCESSIBILITY_NO" in logo)
        val estrela = linha.substringAfter("val estrela = ImageView").substringBefore("\n")
        assertTrue("estrela fora do leitor", "IMPORTANT_FOR_ACCESSIBILITY_NO" in estrela)
    }

    private fun faladoPor(v: View, bloco: () -> Unit): List<String> {
        val am = a.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        shadowOf(am).setEnabled(true)
        bloco()
        return shadowOf(am).sentAccessibilityEvents
            .filter { it.eventType == android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT }
            .flatMap { e -> e.text.map { it.toString() } }
    }

    /** Estado do player dito uma vez só: aviso repetido não fala de novo, "pronto" fecha o aviso e pausa/play alternam. */
    @Test fun anunciosDoPlayerFalamCadaMudancaUmaVez() {
        val pai = FrameLayout(a)
        val aviso = TextView(a).also { pai.addView(it) }
        val barra = TextView(a).also { pai.addView(it) }
        a.setContentView(pai)   // anexada à janela: view solta não manda o evento
        val ditos = faladoPor(aviso) {
            LiveAnnounce.say(aviso, "Carregando")
            LiveAnnounce.say(aviso, "Carregando")           // igual ao último: não repete
            LiveAnnounce.ready(aviso, "Pronto")             // fecha o aviso
            LiveAnnounce.ready(aviso, "Pronto")             // sem aviso aberto: calado
            LiveAnnounce.toggle(barra, true, "Em pausa", "Reproduzindo")    // primeiro play: calado
            LiveAnnounce.toggle(barra, false, "Em pausa", "Reproduzindo")
            LiveAnnounce.toggle(barra, true, "Em pausa", "Reproduzindo")
        }
        assertEquals(listOf("Carregando", "Pronto", "Em pausa", "Reproduzindo"), ditos)
    }

    /** Os avisos dos dois players, o zap de canal e a pausa do ao vivo passam pelo anúncio (e o "pronto" vem antes de esconder). */
    @Test fun playersLigamOsAnuncios() {
        assertTrue(CodeSource.file("PlayerInfoStrip.kt").readText().contains("LiveAnnounce.say(aviso, t)"))
        assertTrue(CodeSource.file("PlayerInfoStrip.kt").readText().contains("R.string.anuncio_canal"))
        assertTrue(CodeSource.file("VodActivity.kt").readText().contains("LiveAnnounce.say(aviso, t)"))
        val vivo = CodeSource.file("PlayerLiveEvents.kt").readText()
        assertTrue(vivo.contains("LiveAnnounce.ready(aviso, getString(R.string.anuncio_pronto)); esconderAviso()"))
        val vod = CodeSource.file("VodPlayerEvents.kt").readText()
        assertTrue(vod.contains("LiveAnnounce.ready(aviso, getString(R.string.anuncio_pronto))"))
        assertTrue(vod.contains("LiveAnnounce.toggle(barra, tocando"))
        assertTrue(CodeSource.file("PlayerOptions.kt").readText().contains("LiveAnnounce.toggle(vivo"))
    }
}
