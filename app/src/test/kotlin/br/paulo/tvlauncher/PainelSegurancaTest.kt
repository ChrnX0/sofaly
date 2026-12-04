package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.ChecagensPainel
import br.paulo.tvlauncher.panel.CodigoEntrada
import br.paulo.tvlauncher.panel.ControleTentativas
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.panel.Sessoes
import br.paulo.tvlauncher.panel.TentativasPorIp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testes da parte de segurança do painel no navegador (sem Android: roda no computador). */
class PainelSegurancaTest {

    // ---------------------------------------------------------------- PIN

    @Test fun pinValidoSoComSeisADozeDigitos() {
        assertTrue(PinSeguro.valido("123456"))
        assertTrue(PinSeguro.valido("123456789012"))
        assertFalse(PinSeguro.valido("12345"))
        assertFalse(PinSeguro.valido("1234567890123"))
        assertFalse(PinSeguro.valido("12345a"))
        assertFalse(PinSeguro.valido("12 456"))
        assertFalse(PinSeguro.valido("١٢٣٤٥٦"))   // dígitos arábicos: isDigit() aceitaria, o PIN não
        assertFalse(PinSeguro.valido(""))
    }

    @Test fun resumoConfereSoComOPinCerto() {
        val sal = PinSeguro.novoSal()
        val resumo = PinSeguro.resumo("246810", sal, 1000)
        assertTrue(PinSeguro.confere("246810", sal, 1000, resumo))
        assertFalse(PinSeguro.confere("246811", sal, 1000, resumo))
        assertFalse(PinSeguro.confere("246810", sal, 1001, resumo))   // outro número de voltas
        assertFalse(PinSeguro.confere("246810", PinSeguro.novoSal(), 1000, resumo))   // outro sal
        assertFalse(PinSeguro.confere("", sal, 1000, resumo))
    }

    @Test fun salAleatorioMudaOResumo() {
        val a = PinSeguro.resumo("135790", PinSeguro.novoSal(), 1000)
        val b = PinSeguro.resumo("135790", PinSeguro.novoSal(), 1000)
        assertEquals(32, a.size)
        assertFalse(a.contentEquals(b))
    }

    // ---------------------------------------------------------------- tentativas

    @Test fun cincoErrosBloqueiamUmMinutoDepoisDobra() {
        var agora = 0L
        val c = ControleTentativas({ agora })
        repeat(4) { assertTrue(c.registrarFalha() is ControleTentativas.Resultado.Errou) }
        assertEquals(ControleTentativas.Resultado.Bloqueou(60_000), c.registrarFalha())
        assertEquals(60_000, c.esperaMs())
        agora = 59_999
        assertEquals(1, c.esperaMs())
        agora = 60_000
        assertEquals(0, c.esperaMs())
        repeat(4) { c.registrarFalha() }
        assertEquals(ControleTentativas.Resultado.Bloqueou(120_000), c.registrarFalha())
        agora += 120_000
        repeat(4) { c.registrarFalha() }
        assertEquals(ControleTentativas.Resultado.Bloqueou(240_000), c.registrarFalha())
    }

    @Test fun vinteErrosDesligam() {
        val c = ControleTentativas({ 0L })
        repeat(19) { assertNotEquals(ControleTentativas.Resultado.Desligar, c.registrarFalha()) }
        assertEquals(ControleTentativas.Resultado.Desligar, c.registrarFalha())
    }

    @Test fun errouInformaQuantasFaltam() {
        val c = ControleTentativas({ 0L })
        assertEquals(ControleTentativas.Resultado.Errou(4), c.registrarFalha())
        assertEquals(ControleTentativas.Resultado.Errou(3), c.registrarFalha())
    }

    @Test fun acertarZeraEGravaZero() {
        val gravados = ArrayList<Int>()
        val c = ControleTentativas({ 0L }, falhasIniciais = 3) { gravados.add(it) }
        c.registrarFalha()
        c.registrarSucesso()
        assertEquals(listOf(4, 0), gravados)
        assertEquals(0, c.falhas)
        assertEquals(0, c.esperaMs())
    }

    @Test fun falhasGravadasSobrevivemAoReinicio() {
        // 18 erros antes de reiniciar: faltam 2 para desligar, não 20.
        val c = ControleTentativas({ 0L }, falhasIniciais = 18)
        assertTrue(c.registrarFalha() is ControleTentativas.Resultado.Errou)
        assertEquals(ControleTentativas.Resultado.Desligar, c.registrarFalha())
    }

    // ---------------------------------------------------------------- sessões

    @Test fun sessaoValeEExpiraPorOciosidade() {
        var agora = 1_000L
        val s = Sessoes({ agora })
        val t = s.criar()
        assertEquals(32, t.length)
        assertTrue(s.valida(t))
        agora += Sessoes.OCIOSO_MS - 1
        assertTrue(s.valida(t))   // usar renova
        agora += Sessoes.OCIOSO_MS - 1
        assertTrue(s.valida(t))
        agora += Sessoes.OCIOSO_MS + 1
        assertFalse(s.valida(t))
    }

    @Test fun sessaoExpiraNoMaximoMesmoEmUso() {
        var agora = 0L
        val s = Sessoes({ agora })
        val t = s.criar()
        while (agora < Sessoes.MAXIMO_MS - 60_000) { agora += 60_000; assertTrue(s.valida(t)) }
        agora += 120_000
        assertFalse(s.valida(t))
    }

    @Test fun tokenErradoOuNuloNaoVale() {
        val s = Sessoes({ 0L })
        s.criar()
        assertFalse(s.valida(null))
        assertFalse(s.valida(""))
        assertFalse(s.valida("0".repeat(32)))
        assertFalse(s.valida("x"))
    }

    @Test fun elevadaPorCincoMinutos() {
        var agora = 0L
        val s = Sessoes({ agora })
        val t = s.criar()
        assertTrue(s.elevada(t))   // acabou de digitar o PIN
        agora = Sessoes.ELEVADA_MS
        assertFalse(s.elevada(t))
        assertTrue(s.elevar(t))
        assertTrue(s.elevada(t))
        assertFalse(s.elevar("f".repeat(32)))
    }

    @Test fun encerrarDerruba() {
        val s = Sessoes({ 0L })
        val a = s.criar(); val b = s.criar()
        s.encerrar(a)
        assertFalse(s.valida(a)); assertTrue(s.valida(b))
        s.encerrarTodas()
        assertFalse(s.valida(b))
    }

    @Test fun limiteDeSessoesTiraAMaisAntiga() {
        val s = Sessoes({ 0L }, maximoSessoes = 2)
        val a = s.criar(); val b = s.criar(); val c = s.criar()
        assertFalse(s.valida(a)); assertTrue(s.valida(b)); assertTrue(s.valida(c))
        assertEquals(2, s.quantas())
    }

    @Test fun tokensSaoDiferentes() {
        val s = Sessoes({ 0L }, maximoSessoes = 100)
        val tokens = (1..50).map { s.criar() }.toSet()
        assertEquals(50, tokens.size)
    }

    // ---------------------------------------------------------------- Host / Origin / pacote

    private val nomes = setOf("192.168.1.50", "chromecast")

    @Test fun hostAceitaIpENomeComOuSemPorta() {
        assertTrue(ChecagensPainel.hostPermitido("192.168.1.50:8080", nomes, 8080))
        assertTrue(ChecagensPainel.hostPermitido("192.168.1.50", nomes, 8080))
        assertTrue(ChecagensPainel.hostPermitido("Chromecast:8080", nomes, 8080))
    }

    @Test fun hostAceitaNomeDeUmaPalavraDaRedeLocal() {
        assertTrue(ChecagensPainel.hostPermitido("tv:8080", nomes, 8080))
        assertTrue(ChecagensPainel.hostPermitido("Quarto:8080", nomes, 8080))
        assertTrue(ChecagensPainel.hostPermitido("sala-de-estar.lan:8080", nomes, 8080))
        assertTrue(ChecagensPainel.hostPermitido("tv.home.arpa", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("tv.evil.example:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("evil.com:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("a.b.lan:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("localhost:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("-tv:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("tv:8081", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido(".lan:8080", nomes, 8080))
    }

    @Test fun hostRecusaRebindingEPortaErrada() {
        assertFalse(ChecagensPainel.hostPermitido("evil.example:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("chromecast.evil.example:8080", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("192.168.1.50:8081", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("192.168.1.50:", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("", nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido(null, nomes, 8080))
        assertFalse(ChecagensPainel.hostPermitido("[::1]:8080", nomes, 8080))
    }

    @Test fun origemTemDeSerOProprioPainel() {
        assertTrue(ChecagensPainel.origemPermitida("http://192.168.1.50:8080", "192.168.1.50:8080"))
        assertTrue(ChecagensPainel.origemPermitida("http://chromecast:8080", "Chromecast:8080"))
        assertFalse(ChecagensPainel.origemPermitida("http://evil.example", "192.168.1.50:8080"))
        assertFalse(ChecagensPainel.origemPermitida("https://192.168.1.50:8080", "192.168.1.50:8080"))
        assertFalse(ChecagensPainel.origemPermitida("null", "192.168.1.50:8080"))
        assertFalse(ChecagensPainel.origemPermitida(null, "192.168.1.50:8080"))
        assertFalse(ChecagensPainel.origemPermitida("http://192.168.1.50:8080", null))
    }

    @Test fun httpsSoPeloNomeDoTailscaleNaPorta8443() {
        val ts = setOf("onetv-sala.tail1234.ts.net")
        assertTrue(ChecagensPainel.viaHttps("onetv-sala.tail1234.ts.net:8443", ts))
        assertTrue(ChecagensPainel.viaHttps("ONETV-SALA.tail1234.ts.net:8443", ts))
        assertFalse(ChecagensPainel.viaHttps("onetv-sala.tail1234.ts.net", ts))        // sem a porta
        assertFalse(ChecagensPainel.viaHttps("onetv-sala.tail1234.ts.net:8080", ts))
        assertFalse(ChecagensPainel.viaHttps("192.168.1.50:8443", ts))                // IP de casa não tem cadeado
        assertFalse(ChecagensPainel.viaHttps("evil.example:8443", ts))
        assertFalse(ChecagensPainel.viaHttps("onetv-sala.tail1234.ts.net:8443", emptySet()))   // rede Tailscale desligada
        assertFalse(ChecagensPainel.viaHttps(null, ts))
    }

    /** A porta https da rede de casa (PainelTls, 13/11/2026) usa a mesma regra, com os nomes do certificado + IPs. */
    @Test fun httpsDeCasaSoComNomesDoCertificado() {
        val tls = setOf("tv", "tv.lan", "tv.local", "192.168.1.50")
        val p = ChecagensPainel.PORTA_HTTPS_CASA
        assertTrue(p != ChecagensPainel.PORTA_HTTPS)                     // 8443 é do Chromecast embutido na TV
        assertTrue(ChecagensPainel.viaHttps("tv:$p", tls, p))
        assertTrue(ChecagensPainel.viaHttps("TV.LAN:$p", tls, p))
        assertTrue(ChecagensPainel.viaHttps("192.168.1.50:$p", tls, p))
        assertFalse(ChecagensPainel.viaHttps("tv:8443", tls, p))         // a porta do Tailscale não vale aqui
        assertFalse(ChecagensPainel.viaHttps("tv", tls, p))
        assertFalse(ChecagensPainel.viaHttps("tv:8080", tls, p))
        assertFalse(ChecagensPainel.viaHttps("sala:$p", tls, p))         // nome fora do certificado
        assertFalse(ChecagensPainel.viaHttps("tv.evil.example:$p", tls, p))
        assertTrue(ChecagensPainel.origemPermitida("https://tv:$p", "tv:$p"))
        assertFalse(ChecagensPainel.origemPermitida("https://evil.example", "tv:$p"))
        assertFalse(ChecagensPainel.origemPermitida("https://tv:$p", "tv:8080"))
    }

    @Test fun nomeDoCertificado() {
        for (ok in listOf("tv", "tv-sala", "quarto", "sala2")) assertTrue(ok, ChecagensPainel.nomeCertificadoValido(ok))
        for (ruim in listOf("", "tv.lan", "-tv", "tv-", "TV", "tv sala", "localhost", "123", "a".repeat(64), "tv_sala", "x/y"))
            assertFalse(ruim, ChecagensPainel.nomeCertificadoValido(ruim))
    }

    @Test fun origemHttpsSoNaPorta8443() {
        assertTrue(ChecagensPainel.origemPermitida("https://onetv-sala.tail1234.ts.net:8443", "onetv-sala.tail1234.ts.net:8443"))
        assertTrue(ChecagensPainel.origemPermitida("http://onetv-sala.tail1234.ts.net:8443", "onetv-sala.tail1234.ts.net:8443"))
        assertFalse(ChecagensPainel.origemPermitida("https://evil.example:8443", "onetv-sala.tail1234.ts.net:8443"))
        assertFalse(ChecagensPainel.origemPermitida("https://onetv-sala.tail1234.ts.net:8443", "onetv-sala.tail1234.ts.net:8080"))
    }

    @Test fun pacoteValido() {
        assertTrue(ChecagensPainel.pacoteValido("com.netflix.ninja"))
        assertTrue(ChecagensPainel.pacoteValido("br.paulo.tvlauncher"))
        assertTrue(ChecagensPainel.pacoteValido("com.google.android.youtube.tv"))
        assertFalse(ChecagensPainel.pacoteValido("android"))   // sem ponto
        assertFalse(ChecagensPainel.pacoteValido("com..x"))
        assertFalse(ChecagensPainel.pacoteValido("../etc"))
        assertFalse(ChecagensPainel.pacoteValido("com.x;rm"))
        assertFalse(ChecagensPainel.pacoteValido("com.x/y"))
        assertFalse(ChecagensPainel.pacoteValido("1com.x"))
        assertFalse(ChecagensPainel.pacoteValido(null))
        assertFalse(ChecagensPainel.pacoteValido("a." + "b".repeat(300)))
    }

    // ---------------------------------------------------------------- revisão (04/11/2026)

    @Test fun depoisDeVinteNadaMaisEConferido() {
        val c = ControleTentativas({ 0L })
        repeat(20) { c.registrarFalha() }
        assertTrue(c.esgotado())
        assertEquals(Long.MAX_VALUE, c.esperaMs())
        c.zerar()
        assertFalse(c.esgotado())
        assertEquals(0, c.esperaMs())
    }

    @Test fun existeNaoRenovaASessao() {
        var agora = 0L
        val s = Sessoes({ agora })
        val t = s.criar()
        agora = Sessoes.OCIOSO_MS - 1
        assertTrue(s.existe(t))   // não conta como uso...
        agora = Sessoes.OCIOSO_MS + 1
        assertFalse(s.existe(t))  // ...então cai com 30 min sem uso de verdade
    }

    private fun ip(t: String) = java.net.InetAddress.getByName(t).address

    @Test fun mesmaRedeConfereOPrefixo() {
        assertTrue(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("192.168.1.20"), 24))
        assertFalse(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("192.168.2.20"), 24))
        assertFalse(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("10.0.0.5"), 24))
        assertTrue(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("192.168.0.9"), 16))
        assertTrue(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("192.168.1.50"), 32))
        assertFalse(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("192.168.1.154"), 32))
        assertFalse(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ip("192.168.1.20"), 0))
        assertFalse(ChecagensPainel.mesmaRede(ip("192.168.1.50"), ByteArray(16), 24))
    }

    @Test fun jsonRasoBarraAninhamentoFundo() {
        assertTrue(ChecagensPainel.jsonRaso("""{"pin":"123456"}"""))
        assertTrue(ChecagensPainel.jsonRaso("""{"a":{"b":[1,2,{"c":"[[[[[[[[[[[[[[[[[[[[["}]}}"""))   // colchetes dentro de string não contam
        assertTrue(ChecagensPainel.jsonRaso("""{"a":"aspas \" e [[[[[[[[[[[[[[[[[[["}"""))
        assertFalse(ChecagensPainel.jsonRaso("[".repeat(17)))
        assertFalse(ChecagensPainel.jsonRaso("[".repeat(500_000)))
        assertTrue(ChecagensPainel.jsonRaso("[".repeat(16) + "]".repeat(16)))
    }

    // ---------------------------------------------------------------- fase 2: caminhos de arquivo

    @Test fun nomesDeArquivo() {
        for (ok in listOf("filme.mp4", "Férias 2026.jpg", ".escondido", "a..b", "x".repeat(200), "festa \uD83C\uDF89.jpg", "a\uFFFDb"))
            assertTrue(ok, ChecagensPainel.nomeArquivoValido(ok))
        for (ruim in listOf(null, "", ".", "..", "a/b", "a\\b", "   ", "x".repeat(201), "a\u0000b", "a\nb", "a\u007fb",
            "a\uFFFF.mp4", "a\uFFFE.mp4", "meia\uD83C.txt", "\uDF89solta"))   // fora do XML 1.0: quebrava a listagem WebDAV
            assertFalse(ruim.toString(), ChecagensPainel.nomeArquivoValido(ruim))
        // quem já está no disco com nome fora do XML continua alcançável (listar, abrir, apagar); só não se cria
        for (antigo in listOf("a\uFFFF.mp4", "a\uFFFE.mp4", "meia\uD83C.txt", "\uDF89solta"))
            assertTrue(antigo, ChecagensPainel.nomeExistenteValido(antigo))
        for (ruim in listOf(null, "", ".", "..", "a/b", "a\\b", "   ", "x".repeat(201), "a\u0000b", "a\nb", "a\u007fb"))
            assertFalse(ruim.toString(), ChecagensPainel.nomeExistenteValido(ruim))
        assertTrue(ChecagensPainel.metadeSolta("meia\uD83C.txt")); assertTrue(ChecagensPainel.metadeSolta("\uDF89solta"))
        assertFalse(ChecagensPainel.metadeSolta("festa \uD83C\uDF89.jpg")); assertFalse(ChecagensPainel.metadeSolta("a\uFFFF.mp4"))
    }

    @Test fun caminhosRelativos() {
        for (ok in listOf("", "Download", "Download/Filmes", "Movies/Férias 2026", "Download/antigo\uFFFF.txt"))
            assertTrue(ok, ChecagensPainel.caminhoRelativoValido(ok))
        for (ruim in listOf(null, "..", "Download/..", "../etc", "Download//x", "/Download", "Download/", "Android",
                "android/data", "ANDROID/obb", "Download/./x", "a".repeat(1001)))
            assertFalse(ruim.toString(), ChecagensPainel.caminhoRelativoValido(ruim))
    }

    @Test fun dentroDaRaiz() {
        org.junit.Assume.assumeFalse("só no Linux/Android (o Windows não aceita caminho com / da TV)", System.getProperty("os.name").startsWith("Windows"))
        assertTrue(ChecagensPainel.dentroDe("/storage/emulated/0", "/storage/emulated/0"))
        assertTrue(ChecagensPainel.dentroDe("/storage/emulated/0/Download/a", "/storage/emulated/0"))
        assertFalse(ChecagensPainel.dentroDe("/storage/emulated/01/x", "/storage/emulated/0"))
        assertFalse(ChecagensPainel.dentroDe("/data/data/br.paulo.tvlauncher", "/storage/emulated/0"))
        assertFalse(ChecagensPainel.dentroDe("/storage/emulated", "/storage/emulated/0"))
    }

    @Test fun textoParaDigitarNaTv() {
        for (ok in listOf("netflix", "Joao 123", "a.b@c.com", "x_y-z"))
            assertTrue(ok, ChecagensPainel.textoTvValido(ok))
        for (ruim in listOf(null, "", "a'b", "a;reboot", "\$(id)", "`id`", "a\nb", "a|b", "a&b", "a/b", "ação", "x".repeat(101), "a\"b"))
            assertFalse(ruim.toString(), ChecagensPainel.textoTvValido(ruim))
    }

    // Auditoria 10/11/2026: o org.json do Android aceita aspa simples e comentários; a varredura antiga só conhecia a
    // aspa dupla e deixava passar o aninhamento escondido atrás deles (e o nível negativo de "]]]]").
    @Test fun jsonRasoNaoSeEnganaComAspaSimplesNemComentario() {
        // Lote 10/11/2026 (jsonRaso = JsonSeguro.corpoAceitavel): corpo que NÃO começa com [ ou { passa, porque o org.json
        // lê um valor solto ("'\"'") e para, sem descer nível nenhum. O perigo é o mesmo texto DENTRO de um [ ou {:
        assertTrue(ChecagensPainel.jsonRaso("'\"' " + "[".repeat(5000)))
        assertFalse(ChecagensPainel.jsonRaso("['\"' " + "[".repeat(5000)))
        assertFalse(ChecagensPainel.jsonRaso("/*\"*/" + "[".repeat(5000)))
        assertFalse(ChecagensPainel.jsonRaso("/*" + "]".repeat(5000) + "*/" + "[".repeat(4000)))
        assertFalse(ChecagensPainel.jsonRaso("]]]]" + "[".repeat(19)))
        assertFalse(ChecagensPainel.jsonRaso("# x\n[]"))
        assertFalse(ChecagensPainel.jsonRaso("{a=1}"))
        // JSON de verdade continua passando: números, true/false/null, espaços e quebras.
        assertTrue(ChecagensPainel.jsonRaso("{\n  \"a\": -1.5e+3,\r\n\t\"b\": [true, false, null], \"c\": \"/* ' # dentro da string */\"\n}"))
        assertTrue(ChecagensPainel.jsonRaso(""))
    }

    @Test fun pastaPadraoSemDiferenciarMaiusculas() {
        for (p in listOf("Download", "download", "DOWNLOAD", "DCIM", "dcim", "Pictures", "music"))
            assertTrue(p, ChecagensPainel.pastaPadraoTopo(p))
        for (p in listOf("Download/x", "Downloads", "minhas fotos", ""))
            assertFalse(p, ChecagensPainel.pastaPadraoTopo(p))
    }

    // Entrar pelo QR da TV (10/11/2026): uso único, 2 min, um código por vez, sessão sem elevação.
    @Test fun codigoDoQrValeUmaVezEPorDoisMinutos() {
        var t = 1_000L
        val c = CodigoEntrada({ t })
        assertFalse(c.usar("qualquer"))                 // nenhum gerado
        val a = c.novo()
        assertEquals(48, a.length)
        assertTrue(c.ativo())
        assertFalse(c.usar(a.dropLast(1) + "x"))        // errado não gasta o certo
        assertFalse(c.usar(null))
        assertTrue(c.usar(a))
        assertEquals(1_000L, c.usadoEm)
        assertFalse(c.usar(a))                          // uma vez só
        assertFalse(c.ativo())

        val b = c.novo()
        val d = c.novo()                                // gerar outro anula o anterior
        assertFalse(c.usar(b))
        t += CodigoEntrada.VALIDADE_MS + 1              // venceu
        assertFalse(c.usar(d))
        assertFalse(c.ativo())

        val e = c.novo(); c.cancelar()                  // saiu da tela da TV
        assertFalse(c.usar(e))
    }

    @Test fun sessaoDoQrNasceSemElevacao() {
        val s = Sessoes({ 0L })
        assertFalse(s.elevada(s.criar(elevada = false)))
        assertTrue(s.elevada(s.criar()))
    }

    @Test fun revogarCelularDerrubaAsSessoesDele() {
        val s = Sessoes({ 0L })
        val dono = s.criar()
        val cel = s.criar(elevada = false, aparelho = "a1")
        val outro = s.criar(elevada = false, aparelho = "a2")
        s.encerrarAparelho("a1")
        assertFalse(s.valida(cel))
        assertTrue(s.valida(dono))
        assertTrue(s.valida(outro))
    }

    // Revisão de segurança 03/12/2026: o token das cenas e dos recados por link vai no caminho e não pode ir parar no log.
    @Test fun caminhoDeCenaERecadoNaoVaiParaOLog() {
        assertEquals("/cena/…", ChecagensPainel.caminhoParaLog("/cena/0123456789abcdef0123456789abcdef"))
        assertEquals("/recado/…", ChecagensPainel.caminhoParaLog("/recado/0123456789abcdef0123456789abcdef"))
        assertEquals("/api/arquivos", ChecagensPainel.caminhoParaLog("/api/arquivos"))
        // MCP/túnel: link da família e rotas entre TVs (token no caminho); as rotas sem token ficam como são
        val t = "0123456789abcdef0123456789abcdef"
        assertEquals("/familia/…", ChecagensPainel.caminhoParaLog("/familia/$t/recado"))
        assertEquals("/junto/…", ChecagensPainel.caminhoParaLog("/junto/$t/evento"))
        assertEquals("/sofy/…", ChecagensPainel.caminhoParaLog("/sofy/$t/conferir"))
        assertEquals("/continuar/…", ChecagensPainel.caminhoParaLog("/continuar/$t/estado"))
        assertEquals("/junto/convite", ChecagensPainel.caminhoParaLog("/junto/convite"))
        assertEquals("/sofy/licoes", ChecagensPainel.caminhoParaLog("/sofy/licoes"))
    }

    // ---------------------------------------------------------------- PIN por IP (revisão 04/12/2026)

    @Test fun errosDeUmIpNaoTravamOutroIp() {
        var agora = 1_000_000L
        val c = TentativasPorIp({ agora })
        repeat(5) { c.registrarFalha("10.0.0.9") }
        assertEquals(60_000L, c.esperaMs("10.0.0.9"))   // o convidado travou a si mesmo
        assertEquals(0L, c.esperaMs("10.0.0.2"))        // o dono segue livre
        agora += 60_000
        assertEquals(0L, c.esperaMs("10.0.0.9"))
    }

    @Test fun rodadasDobramEVinteErrosBloqueiamOIpPorUmDiaSemDesligar() {
        var agora = 0L
        val c = TentativasPorIp({ agora })
        var ultimo: TentativasPorIp.Falha? = null
        repeat(10) { ultimo = c.registrarFalha("a") }
        assertEquals(ControleTentativas.Resultado.Bloqueou(120_000), ultimo!!.resultado)
        repeat(10) { ultimo = c.registrarFalha("a") }
        assertEquals(ControleTentativas.Resultado.Bloqueou(TentativasPorIp.BLOQUEIO_DIA_MS), ultimo!!.resultado)
        assertEquals(TentativasPorIp.BLOQUEIO_DIA_MS, c.esperaMs("a"))
    }

    @Test fun soAPrimeiraFalhaDeUmIpContaComoNovaParaOGlobal() {
        val c = TentativasPorIp({ 0L })
        assertTrue(c.registrarFalha("a").novo)
        assertFalse(c.registrarFalha("a").novo)
        assertTrue(c.registrarFalha("b").novo)
    }

    @Test fun acertarZeraSoEsteIp() {
        val c = TentativasPorIp({ 0L })
        repeat(5) { c.registrarFalha("a"); c.registrarFalha("b") }
        c.registrarSucesso("a")
        assertEquals(0L, c.esperaMs("a"))
        assertTrue(c.esperaMs("b") > 0)
        c.zerar()
        assertEquals(0L, c.esperaMs("b"))
    }

    @Test fun memoriaFicaLimitadaEEntradaParadaEEsquecida() {
        var agora = 0L
        val c = TentativasPorIp({ agora }, maxIps = 4)
        repeat(10) { c.registrarFalha("ip$it") }
        assertEquals(4, c.total())
        agora += TentativasPorIp.OCIOSO_MS + 1
        c.registrarFalha("novo")
        assertEquals(1, c.total())
    }

    // ---------------------------------------------------------------- cookie separado no https (04/12/2026)

    @Test fun cookieDoHttpsTemNomeProprioESecure() {
        assertEquals("painel_sessao", ChecagensPainel.nomeCookie(false))
        assertEquals("__Secure-painel_sessao", ChecagensPainel.nomeCookie(true))
        val http = "painel_sessao=abc; Path=/; HttpOnly; SameSite=Strict"
        // Por http o cookie sai como sempre (sem Secure: o http não o aceitaria).
        assertEquals(http, ChecagensPainel.cookieDaConexao(http, false))
        // Por https: outro nome e Secure, o resto igual.
        assertEquals("__Secure-painel_sessao=abc; Path=/; HttpOnly; SameSite=Strict; Secure", ChecagensPainel.cookieDaConexao(http, true))
        // Apagar também troca de nome (senão o do https nunca sairia).
        val apagar = "painel_sessao=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0"
        assertEquals("__Secure-painel_sessao=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0; Secure", ChecagensPainel.cookieDaConexao(apagar, true))
        // Outro cabeçalho não é mexido.
        assertEquals("x=1", ChecagensPainel.cookieDaConexao("x=1", true))
    }

    @Test fun cookieDeUmaConexaoNaoValeNaOutra() {
        val cab = "painel_sessao=daqui; __Secure-painel_sessao=dali"
        assertEquals("daqui", br.paulo.tvlauncher.panel.PainelHttp.cookie(cab, ChecagensPainel.nomeCookie(false)))
        assertEquals("dali", br.paulo.tvlauncher.panel.PainelHttp.cookie(cab, ChecagensPainel.nomeCookie(true)))
        // Só o cookie do http (injetado por quem está na Wi-Fi) não passa por sessão do https.
        assertEquals(null, br.paulo.tvlauncher.panel.PainelHttp.cookie("painel_sessao=x", ChecagensPainel.nomeCookie(true)))
        assertEquals(null, br.paulo.tvlauncher.panel.PainelHttp.cookie("__Secure-painel_sessao=x", ChecagensPainel.nomeCookie(false)))
    }

    @Test fun conexaoSeguraVemDaPortaHttpsOuDoNomeDoTailscale() {
        val ts = setOf("tv.exemplo.ts.net")
        assertTrue(ChecagensPainel.conexaoSegura(true, "192.168.1.5:8444", emptySet()))        // socket TLS (porta de casa)
        assertTrue(ChecagensPainel.conexaoSegura(false, "tv.exemplo.ts.net:8443", ts))         // túnel decifra e repassa em http
        assertFalse(ChecagensPainel.conexaoSegura(false, "tv.exemplo.ts.net:8080", ts))        // o mesmo nome por http
        assertFalse(ChecagensPainel.conexaoSegura(false, "192.168.1.5:8080", ts))
        assertFalse(ChecagensPainel.conexaoSegura(false, null, ts))
    }
}
