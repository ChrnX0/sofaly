package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.VisualCodigo
import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualCodigoTest {
    private val v = VisualCodigo.Visual("GALERIA", 110, "com.exemplo.icones", true, 20, -20)

    @Test fun idaEVolta() {
        val c = VisualCodigo.codificar(v)
        assertTrue(c.startsWith(VisualCodigo.PREFIXO))
        assertTrue("cabe num QR pequeno: ${c.length}", c.length < 200)
        assertEquals(v, VisualCodigo.decodificar(c))
        assertEquals(v, VisualCodigo.decodificar("https://x.github.io/one-tv-launcher/visual.html#$c"))
    }

    @Test fun recusaLixo() {
        assertNull(VisualCodigo.decodificar("qualquer coisa"))
        assertNull(VisualCodigo.decodificar(VisualCodigo.PREFIXO + "!!!"))
        assertNull(VisualCodigo.decodificar(VisualCodigo.PREFIXO + "A".repeat(2000)))
    }

    @Test fun valoresForaDaFaixaNaoAplicam() {
        val json = """{"t":"ROXO","x":300,"i":"../../x","c":"sim","b":500,"k":-20,"z":1}"""
        val c = VisualCodigo.PREFIXO + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        assertEquals(VisualCodigo.Visual(contraste = -20), VisualCodigo.decodificar(c))
    }

    /** Código feito antes de 21/11/2026 com cartões, transparência, grade e pilhas (HOME antiga): vale, sem esses campos. */
    @Test fun codigoDaHomeAntigaIgnoraOQueSaiu() {
        val json = """{"t":"ESCURO","x":100,"c":false,"p":true,"s":115,"v":true,"g":true}"""
        val c = VisualCodigo.PREFIXO + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        assertEquals(VisualCodigo.Visual("ESCURO", 100, corDoFundo = false), VisualCodigo.decodificar(c))
    }

    @Test fun prefixoAntigoContinuaValendo() {
        val novo = VisualCodigo.codificar(v)
        assertTrue(novo.startsWith("sofaly-visual:1:"))
        val antigo = VisualCodigo.PREFIXO_ANTIGO + novo.removePrefix(VisualCodigo.PREFIXO)
        assertEquals(v, VisualCodigo.decodificar(antigo))
    }

    @Test fun prontosValidos() {
        assertEquals(5, VisualCodigo.PRONTOS.size)
        assertEquals(VisualCodigo.PRONTOS.size, VisualCodigo.PRONTOS.map { it.id }.toSet().size)
        for (p in VisualCodigo.PRONTOS) assertEquals(p.visual, VisualCodigo.decodificar(VisualCodigo.codificar(p.visual)))   // nada fora da faixa
    }

    /** A galeria do site (scripts/gerar-visual.py) repete os PRONTOS: mesmos visuais, mesma ordem. */
    @Test fun siteBateComOApp() {
        val html = File("../site/visual.html").readText()
        val codigos = Regex("""data-codigo="([^"]+)"""").findAll(html).map { it.groupValues[1] }.distinct().toList()
        assertEquals(VisualCodigo.PRONTOS.map { it.visual }, codigos.map { VisualCodigo.decodificar(it) })
    }

    /** Letra e ajuste fino (21/11/2026): vão e voltam; valor fora da faixa ou chave estranha não aplica. */
    @Test fun letraEAjusteFino() {
        val x = VisualCodigo.Visual(letra = "atkinson", fino = mapOf("ac" to 3, "co" to 2, "bt" to 1))
        val volta = VisualCodigo.decodificar(VisualCodigo.codificar(x))!!
        org.junit.Assert.assertEquals("atkinson", volta.letra)
        org.junit.Assert.assertEquals(mapOf("ac" to 3, "co" to 2, "bt" to 1), volta.fino)
        val ruim = "sofaly-visual:1:" + java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"f":"../x","a":{"ac":9,"zz":1,"gl":2}}""".toByteArray())
        val r = VisualCodigo.decodificar(ruim)!!
        org.junit.Assert.assertNull(r.letra)
        org.junit.Assert.assertEquals(mapOf("gl" to 2), r.fino)
    }

    // ---- "Meu fundo" por link (24/11/2026)
    @Test fun fundoPorLinkSoFotoHttps() {
        val ok = "https://upload.example.org/fotos/praia.JPG?w=1920"
        val v = VisualCodigo.decodificar(VisualCodigo.codificar(VisualCodigo.Visual(tema = "MEU", fundo = ok)))!!
        assertEquals(ok, v.fundo); assertEquals("MEU", v.tema)
        for (ruim in listOf("http://a.b/x.jpg", "https://a.b/x.apk", "https://a.b/x.jpg x", "https://user@a.b/x.png",
            "https://localhost/x.png", "https://a.b/" + "x".repeat(400) + ".png", "javascript:alert(1)//.png", "https://a.b/x.svg"))
            assertNull(ruim, VisualCodigo.fundoLink(ruim))
        assertEquals("https://a.b/c.webp#x", VisualCodigo.fundoLink(" https://a.b/c.webp#x "))
        // Código sem "u" continua igual ao de antes (QR já gerado não muda).
        assertNull(VisualCodigo.decodificar(VisualCodigo.codificar(VisualCodigo.Visual(tema = "ESCURO")))!!.fundo)
    }

    // ---- código curto, para digitar com o controle (22/12/2026)

    private val comLetra = VisualCodigo.Visual("GALERIA", 110, corDoFundo = true, brilho = 20, contraste = -20,
        letra = "lexend", fino = mapOf("co" to 1, "gl" to 2))

    /** Um código já anotado tem de abrir sempre o mesmo visual: este valor nunca muda (ver a ordem das listas no VisualCodigo). */
    @Test fun curtoNaoMuda() {
        assertEquals("22XS-Y3MV-QJ41", VisualCodigo.curto(comLetra))
        assertEquals(comLetra, VisualCodigo.decodificar("22XS-Y3MV-QJ41"))
    }

    @Test fun curtoIdaEVolta() {
        val extremos = listOf(-100, -1, 0, 1, 100)
        val visuais = VisualCodigo.PRONTOS.map { it.visual } + VisualCodigo.Visual() + comLetra +
            VisualCodigo.LETRAS_CURTO.map { VisualCodigo.Visual(letra = it) } + VisualCodigo.TEMAS.map { VisualCodigo.Visual(tema = it) } +
            extremos.map { VisualCodigo.Visual(brilho = it, contraste = -it) } +
            VisualCodigo.Visual("MEU", 120, null, true, 100, 100, VisualCodigo.LETRAS_CURTO.last(), VisualCodigo.FINO.mapValues { it.value - 1 })
        for (x in visuais) {
            val c = VisualCodigo.curto(x)
            assertTrue(c, Regex("[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}").matches(c))
            assertEquals(c, x, VisualCodigo.decodificar(c))
        }
    }

    /** O que não cabe (ícones e fundo por link) fica de fora: a outra TV mantém os dela. */
    @Test fun curtoDeixaIconesEFundoDeFora() {
        val x = comLetra.copy(icones = "com.exemplo.icones", fundo = "https://a.b/c.jpg")
        assertEquals(comLetra, VisualCodigo.decodificar(VisualCodigo.curto(x)))
    }

    @Test fun curtoAceitaOJeitoDeDigitar() {
        for (t in listOf("22xsy3mvqj41", " 22XS Y3MV QJ41 ", "22xs-y3mv-qj4i", "22XS-Y3MV-QJ4L")) assertEquals(t, comLetra, VisualCodigo.decodificar(t))
    }

    /** Toda letra trocada e toda inversão de vizinhas é recusada, em vez de aplicar outro visual. */
    @Test fun curtoRecusaErroDeDigitacao() {
        val c = VisualCodigo.curto(comLetra).replace("-", "")
        for (i in c.indices) for (l in "0123456789ABCDEFGHJKMNPQRSTVWXYZ") if (l != c[i])
            assertNull(VisualCodigo.decodificar(c.replaceRange(i, i + 1, l.toString())))
        for (i in 0 until c.lastIndex) if (c[i] != c[i + 1])
            assertNull(VisualCodigo.decodificar(c.substring(0, i) + c[i + 1] + c[i] + c.substring(i + 2)))
        for (ruim in listOf(c.dropLast(1), c + "0", "U" + c.drop(1), "")) assertNull(ruim, VisualCodigo.decodificar(ruim))
    }

    /** Letra nova no app precisa entrar no fim de LETRAS_CURTO, senão some do código sem aviso. */
    @Test fun curtoConheceTodasAsLetrasETemas() {
        assertEquals(emptyList<String>(), br.paulo.tvlauncher.settings.FontChoice.FONTS.map { it.id } - VisualCodigo.LETRAS_CURTO.toSet())
        assertTrue("cabem 63 letras", VisualCodigo.LETRAS_CURTO.size <= 63)
    }

    /** Todo tamanho de letra que o app oferece vai e volta, no comprido e no curto (24/12/2026: 80 e 90 sumiam calados). */
    @Test fun todoTamanhoDeLetraVaiEVolta() {
        for (n in br.paulo.tvlauncher.settings.TamanhoTexto.OPCOES) {
            val x = comLetra.copy(texto = n)
            assertEquals("comprido $n", x, VisualCodigo.decodificar(VisualCodigo.codificar(x)))
            assertEquals("curto $n", x, VisualCodigo.decodificar(VisualCodigo.curto(x)))
        }
    }

    /** O código da letra menor também recusa letra trocada e vizinhas invertidas (nunca vira um código do outro resto). */
    @Test fun curtoDaLetraMenorRecusaErroDeDigitacao() {
        for (n in listOf(80, 90)) {
            val c = VisualCodigo.curto(comLetra.copy(texto = n)).replace("-", "")
            for (i in c.indices) for (l in "0123456789ABCDEFGHJKMNPQRSTVWXYZ") if (l != c[i])
                assertNull(VisualCodigo.decodificar(c.replaceRange(i, i + 1, l.toString())))
            for (i in 0 until c.lastIndex) if (c[i] != c[i + 1])
                assertNull(VisualCodigo.decodificar(c.substring(0, i) + c[i + 1] + c[i] + c.substring(i + 2)))
        }
    }
}
