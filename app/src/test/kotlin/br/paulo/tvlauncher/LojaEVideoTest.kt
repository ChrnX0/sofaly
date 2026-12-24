package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.LojaCurada
import br.paulo.tvlauncher.player.VideoAoVivo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Loja curada (escolha do APK, confiança no 1º uso) e vídeo ao vivo (corte do H.264). gradlew testReleaseUnitTest. */
class LojaEVideoTest {
    @Test fun escolheApkPelaArquiteturaDoAparelho() {   // ideia 69
        val r = listOf("app-x86_64.apk", "app-x86.apk", "app-arm64-v8a.apk", "app-armeabi-v7a.apk")
        assertEquals("app-arm64-v8a.apk", LojaCurada.escolherApk(r, listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("app-armeabi-v7a.apk", LojaCurada.escolherApk(r, listOf("armeabi-v7a", "armeabi")))
        assertEquals("app-x86.apk", LojaCurada.escolherApk(r, listOf("x86")))
        assertEquals("a-arm64.apk", LojaCurada.escolherApk(listOf("a-arm64.apk"), listOf("arm64-v8a", "armeabi-v7a")))
        assertNull(LojaCurada.escolherApk(listOf("a-x86_64.apk"), listOf("x86")))
    }

    @Test fun repoDeEndereco() {   // ideia 69
        assertEquals("dono/nome", LojaCurada.repoDeEndereco("dono/nome"))
        assertEquals("yuliskov/SmartTube", LojaCurada.repoDeEndereco("https://github.com/yuliskov/SmartTube/releases"))
        assertEquals("a-b/c.d_e", LojaCurada.repoDeEndereco(" www.github.com/a-b/c.d_e.git/ "))
        assertNull(LojaCurada.repoDeEndereco("https://gitlab.com/a/b"))
        assertNull(LojaCurada.repoDeEndereco("evil.com/a/b"))
        assertNull(LojaCurada.repoDeEndereco("so-um"))
        assertNull(LojaCurada.repoDeEndereco("a/.."))
        assertNull(LojaCurada.repoDeEndereco("-a/b"))
        assertEquals(listOf("a/b", "c/d"), LojaCurada.lerRepos("[\"a/b\",\"a/b\",\"lixo\",\"github.com/c/d\"]"))
        assertEquals(emptyList<String>(), LojaCurada.lerRepos("{quebrado"))
        assertEquals("gh:a/b", LojaCurada.itemExtra("a/b").id)
    }

    @Test fun escolheApkDe32Bits() {
        assertEquals("app-armeabi-v7a-release.apk", LojaCurada.escolherApk(listOf("app-arm64-v8a-release.apk", "app-armeabi-v7a-release.apk", "app-universal.apk")))
        assertEquals("app-universal.apk", LojaCurada.escolherApk(listOf("app-arm64-v8a.apk", "app-universal.apk", "notas.txt")))
        assertEquals("NewPipe_v0.27.apk", LojaCurada.escolherApk(listOf("NewPipe_v0.27.apk", "checksums.txt")))
        assertNull("só 64 bits", LojaCurada.escolherApk(listOf("app-arm64-v8a.apk")))
        assertNull("dois sem dizer arquitetura: não chuta", LojaCurada.escolherApk(listOf("a.apk", "b.apk")))
        assertNull("debug não", LojaCurada.escolherApk(listOf("app-debug.apk")))
    }

    @Test fun confiaNoPrimeiroUsoDepoisCobra() {
        assertNull(LojaCurada.conferir("org.x", setOf("aa"), null))
        assertNull(LojaCurada.conferir("org.x", setOf("aa"), "org.x" to setOf("aa")))
        assertNotNull("outra assinatura", LojaCurada.conferir("org.x", setOf("bb"), "org.x" to setOf("aa")))
        assertNotNull("outro pacote", LojaCurada.conferir("org.y", setOf("aa"), "org.x" to setOf("aa")))
        assertNotNull("sem assinatura", LojaCurada.conferir("org.x", emptySet(), null))
    }

    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun separaNalMesmoEmPedacos() {
        val fluxo = b(0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3, 0, 0, 0, 1, 0x65, 9, 9)
        val sep = VideoAoVivo.SeparadorNal()
        val saida = ArrayList<ByteArray>()
        for (x in fluxo) saida += sep.colocar(byteArrayOf(x))   // um byte por vez: o pior caso
        sep.fim()?.let { saida += it }
        assertEquals(3, saida.size)
        assertArrayEquals(b(0, 0, 0, 1, 0x67, 1, 2), saida[0])
        assertArrayEquals(b(0, 0, 1, 0x68, 3), saida[1])
        assertArrayEquals(b(0, 0, 0, 1, 0x65, 9, 9), saida[2])
    }

    /** O fluxo do adb de mentira: cada pedaço só "chega" quando o teste já viu [antes] bytes saírem; depois do último, fecha. */
    private class FluxoDeMentira(private val pedacos: List<Pair<Int, ByteArray>>, private val saida: java.io.ByteArrayOutputStream) : java.io.InputStream() {
        private var i = 0
        var fechado = false
        override fun available(): Int {
            if (i == pedacos.size) { fechado = true; throw java.io.IOException("Stream closed.") }
            return if (saida.size() >= pedacos[i].first) pedacos[i].second.size else 0
        }
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (i == pedacos.size) throw java.io.IOException("Stream closed.")
            val d = pedacos[i++].second
            d.copyInto(b, off)
            return d.size
        }
    }

    /** Os quadros que saíram: a NAL de cada um, ou vazio no aviso de tela parada. */
    private fun quadros(b: ByteArray): List<List<Int>> {
        val l = ArrayList<List<Int>>()
        val d = java.io.DataInputStream(b.inputStream())
        while (d.available() > 0) l += ByteArray(d.readInt()).also { d.readFully(it) }.map { it.toInt() and 255 }
        return l
    }

    private fun repassar(vararg pedacos: Pair<Int, ByteArray>): List<List<Int>> {
        val saida = java.io.ByteArrayOutputStream()
        val ent = FluxoDeMentira(pedacos.toList(), saida)
        val prazo = System.nanoTime() + 5_000_000_000
        VideoAoVivo.repassar(ent, { ent.fechado }, saida) { System.nanoTime() > prazo }
        assertTrue("o fluxo ficou esperando", ent.fechado)
        return quadros(saida.toByteArray())
    }

    /** Tela parada (24/12/2026): o screenrecord manda um quadro e se cala. Ele ficava guardado e o painel ficava preto. */
    @Test(timeout = 20_000) fun telaParadaEntregaOQuadroSemEsperarOProximo() {
        val sps = b(0, 0, 0, 1, 0x67, 1); val idr = b(0, 0, 0, 1, 0x65, 9, 9); val p = b(0, 0, 0, 1, 0x41, 5)
        val primeiro = sps.size + idr.size + 3 * 4   // o segundo quadro só chega depois de o primeiro e o aviso terem saído
        assertEquals(listOf(sps, idr, b(), p).map { q -> q.map { it.toInt() and 255 } }, repassar(0 to sps + idr, primeiro to p))
    }

    /** O adb travou no meio de um quadro: a metade saiu no silêncio e, quando o resto chega, ele vai de novo, inteiro. */
    @Test(timeout = 20_000) fun quadroCortadoPeloSilencioVaiDeNovoInteiro() {
        val metade = b(0, 0, 0, 1, 0x65, 9); val resto = b(8, 7); val p = b(0, 0, 0, 1, 0x41, 5)
        assertEquals(listOf(metade, b(), metade + resto, p).map { q -> q.map { it.toInt() and 255 } },
            repassar(0 to metade, metade.size + 8 to resto + p))
    }

    /** Sem quadro novo nada era escrito, a TV não notava o navegador fechado e a vez ficava presa até os 2 min. */
    @Test(timeout = 20_000) fun telaParadaNotaQueONavegadorFechou() {
        val ent = object : java.io.InputStream() { override fun available() = 0; override fun read() = -1 }
        val fechou = object : java.io.OutputStream() { override fun write(b: Int) = throw java.io.IOException("Broken pipe") }
        val prazo = System.nanoTime() + 5_000_000_000
        val r = runCatching { VideoAoVivo.repassar(ent, { false }, fechou) { System.nanoTime() > prazo } }
        assertTrue("parou por causa do navegador", r.exceptionOrNull() is java.io.IOException)
    }

    @Test fun quadroComTamanho() {
        assertArrayEquals(b(0, 0, 1, 2, 7, 7, 7) .copyOfRange(0, 4) + ByteArray(258) { 7 }, VideoAoVivo.quadro(ByteArray(258) { 7 }))
    }

    @Test(expected = IllegalStateException::class) fun nalGiganteEhLixo() {
        VideoAoVivo.SeparadorNal(maximo = 10).colocar(ByteArray(20))
    }

    @Test fun enderecoDoApkNaoDependeDeMaiuscula() {
        val url = "https://github.com/Dono/App/releases/download/v1/app.apk"
        assertTrue(LojaCurada.doProjeto(url, "Dono/App"))
        assertTrue("digitado em minúsculas", LojaCurada.doProjeto(url, "dono/app"))
        assertTrue("outro projeto", !LojaCurada.doProjeto(url, "dono/app2"))
        assertTrue("outro site", !LojaCurada.doProjeto("https://github.com.evil.example/dono/app/releases/download/v1/app.apk", "dono/app"))
    }
}
