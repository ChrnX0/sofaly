package br.paulo.tvlauncher

import android.app.Application
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.GravacaoCanal
import br.paulo.tvlauncher.player.GravacaoDestino
import br.paulo.tvlauncher.player.GravacaoRegras
import br.paulo.tvlauncher.player.Gravacoes
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.ConscryptMode

/** Gravações agendadas que se encostam numa gravação em curso, e o canal HLS cifrado (caça 24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecordingScheduleTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${servidor.localPort}"
    /** O que cada caminho responde; ausente = canal ao vivo sem fim. */
    @Volatile private var respostas = emptyMap<String, ByteArray>()
    private val min = 60_000L

    @Before fun liga() {
        AppContext.app = app
        thread(isDaemon = true) { while (!servidor.isClosed) runCatching { servidor.accept().let { s -> thread(isDaemon = true) { runCatching { atender(s) } } } } }
        agenda().delete(); Gravacoes.atual = null
    }
    @After fun desliga() { servidor.close(); agenda().delete(); Gravacoes.atual = null }

    private fun atender(s: java.net.Socket) = s.use {
        val leitor = s.getInputStream().bufferedReader()
        val caminho = leitor.readLine().orEmpty().split(' ')[1]
        while (!leitor.readLine().isNullOrEmpty()) Unit
        val saida = s.getOutputStream()
        val r = respostas[caminho]
        saida.write("HTTP/1.1 200 OK\r\n${r?.let { "Content-Length: ${it.size}\r\n" }.orEmpty()}Connection: close\r\n\r\n".toByteArray())
        if (r != null) saida.write(r) else while (true) { saida.write(ByteArray(188 * 10)); saida.flush(); Thread.sleep(20) }
    }

    private fun agenda() = File(app.filesDir, "gravacoes_agendadas.json")
    private fun guardar(vararg a: GravacaoRegras.Agendada) = agenda().writeText(GravacaoRegras.paraJson(a.toList()))
    private fun ag(id: String, canal: String, de: Long, ate: Long, semanal: Boolean = false): GravacaoRegras.Agendada {
        val agora = System.currentTimeMillis()
        return GravacaoRegras.Agendada(id, canal, canal, "Programa $id", agora + de, agora + ate, semanal)
    }

    /** Os ids das agendadas que o serviço recebeu ordem de gravar. */
    private fun pedidas(): List<String?> = generateSequence { shadowOf(app).nextStartedService }
        .filter { it.action == Gravacoes.ACAO_AGENDADA }.map { it.getStringExtra("id") }.toList()

    private fun sessao(canal: String, agendada: String?) =
        Gravacoes.Sessao(canal, canal, "", System.currentTimeMillis(), System.currentTimeMillis() + 60 * min, agendada, "pendrive")

    @Test fun aAgendadaSeguradaComecaQuandoAGravacaoManualAcaba() {
        guardar(ag("globo", "globo", -5 * min, 50 * min))
        val destino = object : GravacaoDestino.Destino {
            override val id = "x"; override val nome = "pendrive"
            override fun abrir(arquivo: String): OutputStream = ByteArrayOutputStream()
            override fun listar() = emptyList<GravacaoDestino.Item>()
            override fun apagar(arquivo: String) = Unit
            override fun uri(arquivo: String) = ""
            override fun ler(arquivo: String): java.io.InputStream = throw java.io.FileNotFoundException(arquivo)
            override fun tamanho(arquivo: String) = 0L
            override fun livre() = Long.MAX_VALUE
            override fun close() {}
        }
        val servico = Robolectric.buildService(GravacaoServico::class.java).create().get()
        val gravar = GravacaoServico::class.java.declaredMethods.first { it.name == "gravar" }.apply { isAccessible = true }
        pedidas()
        gravar.invoke(servico, Canal("sbt", "SBT", 4, url = "$base/sbt.ts"), "SBT", "", System.currentTimeMillis() + 1_500, null, destino)
        assertEquals("a do Globo ainda está na hora: começa agora", listOf<String?>("globo"), pedidas())
    }

    @Test fun oMesmoCanalJaGravandoSoEsticaEOOutroEspera() {
        guardar(ag("globo", "globo", -5 * min, 50 * min))
        Gravacoes.atual = sessao("globo", null)
        Gravacoes.armar(app)
        assertEquals("o serviço estica a gravação em curso", listOf<String?>("globo"), pedidas())
        Gravacoes.atual = sessao("sbt", null)
        Gravacoes.armar(app)
        assertEquals("outro canal: uma conexão só", emptyList<String?>(), pedidas())
    }

    @Test fun aSemanalNaoPulaUmaSemanaQuandoAGravacaoEsticou() {
        val a = ag("novela", "globo", -70 * min, -10 * min, semanal = true)
        guardar(a)
        Gravacoes.atual = sessao("globo", "novela")   // esticada: o fim da agendada já passou
        Gravacoes.armar(app)                          // a pessoa agenda outra, ou o alarme da próxima toca
        Gravacoes.atual = null
        Gravacoes.concluir(app, "novela")
        assertEquals(GravacaoRegras.maisSemanas(a.inicio, 1), Gravacoes.agendadas(app).single().inicio)
    }

    @Test fun hlsCifradoChegaEmClaro() {
        val chave = ByteArray(16) { (it * 7).toByte() }
        fun claro(n: Int) = ByteArray(188 * 5) { (it + n).toByte() }
        fun cifrar(b: ByteArray, iv: ByteArray) = Cipher.getInstance("AES/CBC/PKCS5Padding")
            .apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(chave, "AES"), IvParameterSpec(iv)) }.doFinal(b)
        val ivFixo = ByteArray(16) { 0x0a }
        respostas = mapOf(
            "/c/i.m3u8" to ("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:300\n" +
                "#EXT-X-KEY:METHOD=AES-128,URI=\"k.bin\"\n#EXTINF:1,\na.ts\n" +
                "#EXT-X-KEY:METHOD=AES-128,URI=\"k.bin\",IV=0x0a0a0a0a0a0a0a0a0a0a0a0a0a0a0a0a\n#EXTINF:1,\nb.ts\n#EXT-X-ENDLIST\n").toByteArray(),
            "/c/k.bin" to chave,
            "/c/a.ts" to cifrar(claro(1), ByteBuffer.allocate(16).putLong(8, 300L).array()),
            "/c/b.ts" to cifrar(claro(2), ivFixo),
        )
        assertArrayEquals(claro(1) + claro(2), GravacaoCanal.abrir("$base/c/i.m3u8").use { it.readBytes() })
    }

    @Test fun hlsComChaveQueNaoDaParaLerERecusado() {
        val r = runCatching { GravacaoCanal.lerLista("http://s/i.m3u8", "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"\n#EXTINF:6,\na.ts\n") }
        assertEquals(java.io.IOException::class.java, r.exceptionOrNull()?.javaClass)
        assertNull(GravacaoCanal.lerChave("http://s/i.m3u8", "#EXT-X-KEY:METHOD=NONE"))
    }
}
