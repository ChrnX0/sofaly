package br.paulo.tvlauncher

import br.paulo.tvlauncher.mcp.ComandosIa
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.CanalBusca
import br.paulo.tvlauncher.player.Guia
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.Programa
import java.io.StringReader
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Coloca na Globo" / "o que passa na Globo" (CanalBusca e as ações novas do ComandosIa). gradlew testReleaseUnitTest. */
class CanalBuscaTest {
    private fun canal(id: String, nome: String, n: Int, grupo: String = "Abertos", guia: String = "") =
        Canal(id, nome, n, grupo, "", "http://x/$id", guia)

    private val lista = listOf(
        canal("a:1", "TV Globo HD", 5, guia = "globo"),
        canal("a:2", "Globo News", 40),
        canal("a:3", "SBT", 4),
        canal("a:4", "BR: SporTV 2 FHD", 39),
        canal("a:5", "Rede Bandeirantes", 13),
        canal("a:6", "Canal Proibido", 99, grupo = "Adultos"),
        canal("a:7", "TV Cultura", 2),
    )

    private fun primeiro(termo: String) = CanalBusca.buscar(lista, termo).firstOrNull()?.canal?.id

    @Test fun chaveTiraRuido() {
        assertEquals("globo", CanalBusca.chave("TV Globo HD"))
        assertEquals("sportv 2", CanalBusca.chave("BR: SporTV 2 FHD", "BR"))
        assertEquals("tv hd", CanalBusca.chave("TV HD"))   // só ruído: fica o nome inteiro
    }

    @Test fun globoAchaTvGloboHdENaoGloboNews() {
        assertEquals("a:1", primeiro("globo"))
        assertEquals("a:1", primeiro("TV Globo"))
        assertEquals("a:2", primeiro("globo news"))
    }

    @Test fun nomeJuntoGanhaDoComecoDeOutro() {
        // Na lista da Sala o canal é "GloboNews FHD" (junto); "globo news" achava o "TV Globo" (11/11/2026).
        val sala = listOf(canal("s:1", "TV Globo HD", 2006), canal("s:2", "GloboNews FHD", 50), canal("s:3", "Globo SP FHD", 2))
        assertEquals("s:2", CanalBusca.buscar(sala, "globo news").firstOrNull()?.canal?.id)
        assertEquals("s:2", CanalBusca.buscar(sala, "globonews").firstOrNull()?.canal?.id)
        assertEquals("s:1", CanalBusca.buscar(sala, "globo").firstOrNull()?.canal?.id)
    }

    @Test fun acentoCaixaEErroPequeno() {
        assertEquals("a:1", primeiro("GLÓBO"))
        assertEquals("a:1", primeiro("glbo"))
        assertEquals("a:7", primeiro("cultúra"))
        assertEquals("a:5", primeiro("bandeirante"))
        assertEquals("a:4", primeiro("sportv dois"))
    }

    @Test fun palavraCurtaNaoAceitaErro() {
        assertNull(primeiro("sic"))   // não pode virar SBT
        assertEquals("a:3", primeiro("sbt"))
    }

    @Test fun pedacoDePalavraCurtaNaoCasa() {
        val outros = listOf(canal("m:1", "Music Box", 70), canal("m:2", "Classic Movies", 71), canal("m:3", "Rede Bandeirantes", 13))
        assertNull(CanalBusca.buscar(outros, "sic").firstOrNull())        // não pode virar "Music Box"
        assertEquals("m:3", CanalBusca.buscar(outros, "band").firstOrNull()?.canal?.id)   // começo de palavra vale
    }

    // 22/12/2026, Sala (v512319): pedir "NASA" abriu a "Globo TV Asa Branca FHD" (a palavra "asa" a 1 letra).
    @Test fun semCorrespondenciaConfiavelNaoAbreOutroCanal() {
        val sala = listOf(canal("s:1", "Globo TV Asa Branca FHD", 301), canal("s:2", "Casa e Jardim", 302),
            canal("s:3", "SporTV 3", 303), canal("s:4", "SporTV", 304), canal("s:5", "ESPNU", 305))
        for (termo in listOf("NASA", "nasa tv", "sportv 2", "sportv dois", "espn 2")) {
            assertTrue(termo, CanalBusca.escolher(sala, termo, { true }) is CanalBusca.Escolha.NaoAchou)
        }
    }

    // O que já acertava por aproximação continua acertando.
    @Test fun pedidoAproximadoContinuaAchando() {
        val sala = listOf(canal("s:1", "Globo SP FHD", 2), canal("s:2", "SporTV", 38), canal("s:3", "SporTV 2", 39),
            canal("s:4", "Discovery Channel", 60), canal("s:5", "NASA TV", 90))
        fun achar(termo: String) = CanalBusca.buscar(sala, termo).firstOrNull()?.canal?.id
        assertEquals("s:1", achar("globo"))
        assertEquals("s:1", achar("glbo"))
        assertEquals("s:1", achar("globu"))
        assertEquals("s:2", achar("sportv"))
        assertEquals("s:2", achar("sportv um"))
        assertEquals("s:3", achar("sportv 2"))
        assertEquals("s:3", achar("esportv 2"))
        assertEquals("s:4", achar("discovry"))
        assertEquals("s:5", achar("nasa"))
    }

    @Test fun numero() {
        assertEquals("a:3", primeiro("4"))
        assertEquals("a:3", primeiro("canal 4"))
        assertEquals("a:1", primeiro("cinco"))
        assertNull(primeiro("777"))
    }

    @Test fun bloqueadoNaoTocaNemCaiEmOutro() {
        val permitido: (Canal) -> Boolean = { it.grupo != "Adultos" }
        assertTrue(CanalBusca.escolher(lista, "proibido", permitido) is CanalBusca.Escolha.Bloqueado)
        assertTrue(CanalBusca.escolher(lista, "xyzw", permitido) is CanalBusca.Escolha.NaoAchou)
        assertEquals("a:3", (CanalBusca.escolher(lista, "sbt", permitido) as CanalBusca.Escolha.Achou).canal.id)
    }

    @Test fun catalogoConfereTocarCanal() {
        val p = ComandosIa.conferir("""{"acoes":[{"tipo":"tocar_canal","canal":"globo"},{"tipo":"o_que_passa","canal":""}]}""", emptyMap())
        assertEquals(1, p.acoes.size)
        assertEquals("globo", (p.acoes[0] as ComandosIa.Acao.TocarCanal).pedido)
        assertEquals(1, p.recusadas.size)
    }

    @Test fun resolverEscolheCanalERespeitaParental() {
        val plano = ComandosIa.conferir("""{"acoes":[{"tipo":"tocar_canal","canal":"globo"},
            {"tipo":"tocar_canal","canal":"proibido"},{"tipo":"tocar_canal","canal":"nada disso"},
            {"tipo":"volume","acao":"mudo"}]}""", emptyMap())
        val dados = CanalBusca.Dados(lista, { it.grupo != "Adultos" }, { Guia(emptyList()) })
        val r = CanalBusca.resolver(plano, dados, 0L, TimeZone.getTimeZone("UTC"))
        val tocar = r.acoes[0] as ComandosIa.Acao.TocarCanal
        assertEquals("a:1", tocar.canalId)
        assertEquals("Colocar no canal 5 (TV Globo HD)", tocar.descricao)
        assertTrue(r.acoes[1] is ComandosIa.Acao.Volume)
        assertEquals(2, r.recusadas.size)
        assertTrue(r.recusadas.none { it.contains("Proibido") })   // não revela o nome do canal bloqueado
        // Sem lista de canais: recusa, não quebra.
        assertTrue(CanalBusca.resolver(plano, null, 0L, TimeZone.getTimeZone("UTC")).acoes.none { it is ComandosIa.Acao.TocarCanal })
    }

    @Test fun oQuePassaComGuia() {
        val h = 3_600_000L
        // O guia já filtrado pelos canais pedidos (o caminho vivo lê do guia.db: PlayerCarga.guiaDoCache).
        val progs = listOf(Programa("globo", 20 * h, 21 * h, "Jornal"), Programa("globo", 21 * h, 22 * h, "Novela"))
        var pedidos = 0
        val dados = CanalBusca.Dados(lista, { true }, { ids -> pedidos++; assertEquals(setOf("globo"), ids); Guia(progs) })
        val plano = ComandosIa.conferir("""{"acoes":[{"tipo":"o_que_passa","canal":"Globo"},{"tipo":"o_que_passa","canal":"tv globo"}]}""", emptyMap())
        val r = CanalBusca.resolver(plano, dados, 20 * h + 600_000L, TimeZone.getTimeZone("UTC"))
        assertEquals("TV Globo HD (5) agora: Jornal (até 21:00). Depois: Novela (21:00).", r.acoes[0].descricao)
        assertEquals(1, pedidos)   // o guia é lido uma vez só
        assertEquals("SBT (4): sem programação no guia.", CanalBusca.textoAgora(lista[2], Guia(progs), 0L, TimeZone.getTimeZone("UTC")))
    }

    // 22/12/2026, Sala: "Discovery Channel" caía na FHD, que vem sem guia do provedor, e respondia "sem programação" com a
    // grade cheia (a lista junta as qualidades e usa o guia de outra delas).
    private val discovery = listOf(
        canal("d:1", "Discovery Channel FHD", 134, grupo = "Discovery"),
        canal("d:2", "Discovery Channel HD", 135, grupo = "Discovery", guia = "discovery"),
        canal("d:3", "Discovery Turbo FHD", 153, grupo = "Discovery"),
    )

    private fun oQuePassa(canal: String, permitido: (Canal) -> Boolean): Pair<ComandosIa.Plano, Set<String>> {
        val h = 3_600_000L
        var lidos = emptySet<String>()
        val dados = CanalBusca.Dados(discovery, permitido, { ids -> lidos = ids
            Guia(listOf(Programa("discovery", 17 * h, 18 * h, "Ed Stafford")).filter { it.guiaId in ids }) })
        val plano = ComandosIa.conferir("""{"acoes":[{"tipo":"o_que_passa","canal":"$canal"}]}""", emptyMap())
        return CanalBusca.resolver(plano, dados, 17 * h + 600_000L, TimeZone.getTimeZone("UTC")) to lidos
    }

    @Test fun oQuePassaUsaOGuiaDeOutraQualidadeDoMesmoCanal() {
        for (pedido in listOf("Discovery Channel", "134")) {
            val (r, lidos) = oQuePassa(pedido) { true }
            assertEquals("Discovery Channel (134) agora: Ed Stafford (até 18:00).", r.acoes.single().descricao)
            assertEquals(setOf("discovery"), lidos)
        }
        // Canal sem guia em nenhuma qualidade continua dizendo que não tem, e não pega o do vizinho.
        assertEquals("Discovery Turbo FHD (153): sem programação no guia.", oQuePassa("Discovery Turbo") { true }.first.acoes.single().descricao)
    }

    // Revisão do #2367: o mesmo canal em dois países não pode trocar de guia (Portugal vem antes na lista).
    @Test fun oQuePassaNaoUsaOGuiaDeOutroPais() {
        val dois = listOf(
            canal("pt", "Discovery Channel FHD", 134, grupo = "Portugal", guia = "disc.pt"),
            canal("br", "Discovery Channel HD", 135, grupo = "Brasil", guia = "disc.br"),
            canal("br2", "Discovery Channel SD", 136, grupo = "Brasil"),
        )
        fun lidos(pedido: String, lista: List<Canal>, tv: String?): Set<String> {
            var ids = emptySet<String>()
            val dados = CanalBusca.Dados(lista, { true }, { ids = it; Guia(emptyList()) }, tv)
            CanalBusca.resolver(ComandosIa.conferir("""{"acoes":[{"tipo":"o_que_passa","canal":"$pedido"}]}""", emptyMap()), dados, 0L, TimeZone.getTimeZone("UTC"))
            return ids
        }
        assertEquals(setOf("disc.br"), lidos("discovery channel brasil", dois, "PT"))
        assertEquals(setOf("disc.pt"), lidos("discovery channel portugal", dois, "BR"))
        assertEquals(setOf("disc.br"), lidos("136", dois, "PT"))          // SD do Brasil, sem guia: usa a HD do Brasil
        // A lista não diz o país do canal escolhido: vale o da TV, e a variante de outro país fica de fora.
        val semPais = listOf(canal("x", "Discovery Channel 4K", 1, grupo = "4K")) + dois
        assertEquals(setOf("disc.br"), lidos("1", semPais, "BR"))
    }

    @Test fun oQuePassaNaoLeOGuiaDeVarianteBloqueada() {
        val (r, lidos) = oQuePassa("134") { it.id != "d:2" }
        assertEquals("Discovery Channel FHD (134): sem programação no guia.", r.acoes.single().descricao)
        assertTrue(lidos.isEmpty())
    }

    @Test fun frasesDeVoz() {
        fun t(f: String) = (CanalBusca.interpretarFrase(f) as? CanalBusca.PedidoVoz.Tocar)?.canal
        fun q(f: String) = (CanalBusca.interpretarFrase(f) as? CanalBusca.PedidoVoz.OQuePassa)?.canal
        assertEquals("globo", t("Assistir no canal Globo"))
        assertEquals("globo", t("coloca na Globo"))
        assertEquals("sbt", t("quero ver o SBT agora"))
        assertEquals("5", t("mudar para o canal 5"))
        assertEquals("globo", q("O que está passando na Globo?"))
        assertEquals("sbt", q("o que passa no SBT agora"))
        assertNull(CanalBusca.interpretarFrase("desligar em 30 minutos"))
        assertEquals("globo", (CanalBusca.interpretarFrase("Globo", semVerboTocar = true) as CanalBusca.PedidoVoz.Tocar).canal)
        // Ideia 72: as mesmas frases em inglês, ao lado do português.
        assertEquals("globo", t("Watch Globo"))
        assertEquals("5", t("switch to channel 5 please"))
        assertEquals("cnn", t("hey google, put on CNN"))
        assertEquals("hbo", t("I want to watch the HBO now"))
        assertEquals("globo", q("What's on Globo?"))
        assertEquals("5", q("what is playing on channel 5 right now"))
        assertEquals("sbt", q("what's on now on SBT"))
        assertNull(CanalBusca.interpretarFrase("turn off in 30 minutes please"))
        val json = CanalBusca.acoesDaVoz(CanalBusca.PedidoVoz.Tocar("globo \"x\""))
        assertEquals("globo \"x\"", (ComandosIa.conferir(json, emptyMap()).acoes.single() as ComandosIa.Acao.TocarCanal).pedido)
    }

    // 16/11/2026, Sala: "globo" abriu a "TV Globo HD" do grupo Portugal (nome igual) em vez da Globo do Brasil.
    private val salaPaises = listOf(
        canal("p:1", "TV Globo HD", 2003, grupo = "Portugal"),
        canal("b:1", "Globo SP FHD", 2, grupo = "Globo"),
        canal("b:2", "Globo SP HD", 4, grupo = "Globo"),
        canal("b:3", "GloboNews HD", 401, grupo = "Notícias"),
        canal("p:2", "SIC HD", 2010, grupo = "Portugal"),
        canal("b:4", "Canal Brasil HD", 70, grupo = "Filmes"),
        canal("u:1", "USA: Fox News", 900, grupo = "Notícias"),
    )

    private fun noPais(termo: String, pais: String?) = CanalBusca.buscar(salaPaises, termo, paisUsuario = pais).firstOrNull()?.canal?.id

    @Test fun preferePaisDoUsuario() {
        assertEquals("b:1", noPais("globo", "BR"))
        assertEquals("p:1", noPais("globo", "PT"))
        assertEquals("p:1", noPais("globo", null))      // sem país conhecido: como antes, o nome igual
    }

    @Test fun paisDitoNoPedidoGanha() {
        assertEquals("p:1", noPais("globo portugal", "BR"))
        assertEquals("p:1", noPais("globo de portugal", "BR"))
        assertEquals("b:1", noPais("globo brasil", "PT"))
    }

    @Test fun palavraDePaisDentroDoNomeContinuaAchando() {
        assertEquals("b:4", noPais("canal brasil", "BR"))
        assertEquals("b:4", noPais("canal brasil", "PT"))
    }

    @Test fun canalSoDeOutroPaisAindaAcha() {
        assertEquals("p:2", noPais("sic", "BR"))
        assertEquals("u:1", noPais("fox news", "BR"))
    }

    @Test fun paisDoCanal() {
        assertEquals("PT", CanalBusca.paisDoCanal(salaPaises[0]))
        assertEquals("US", CanalBusca.paisDoCanal(salaPaises[6]))
        assertNull(CanalBusca.paisDoCanal(salaPaises[1]))
    }

    @Test fun escolherUsaOPais() {
        val e = CanalBusca.escolher(salaPaises, "globo", { true }, "BR")
        assertEquals("b:1", (e as CanalBusca.Escolha.Achou).canal.id)
    }
}
