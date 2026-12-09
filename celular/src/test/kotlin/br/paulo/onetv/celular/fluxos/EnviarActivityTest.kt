package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.onetv.celular.EnviarActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Compartilhar com a TV" pelo celular (EnviarActivity), de ponta a ponta com uma TV de mentira ([TvFalsa]): lê o arquivo,
 * oferece "Guardar" ou "Tocar", cria a pasta, escolhe um nome livre, manda os bytes com a pasta e o nome codificados,
 * confere o espaço livre, não manda de novo o vídeo que já está lá e diz o motivo quando a TV recusa.
 * NÃO cobre: foto que vira recado (decodificação de imagem real), arquivo de 1 GB, o desenho da tela no celular nem o
 * "Compartilhar" de uma galeria de verdade (aqui o arquivo vem por Uri de arquivo).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class EnviarActivityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private var tv: TvFalsa? = null

    @After fun parar() { TvFalsa.drenar(); tv?.parar() }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun com(a: Activity, t: String) = textos(a.window.decorView).firstOrNull { it.text.toString() == t }
    private fun esperarTexto(a: Activity, t: String) = TvFalsa.esperar(10_000) { com(a, t) != null }

    private fun arquivo(nome: String, bytes: ByteArray): Uri {
        val pasta = File(app.cacheDir, "envio" + System.nanoTime()).apply { mkdirs() }
        return Uri.fromFile(File(pasta, nome).apply { writeBytes(bytes) })
    }

    private fun abrir(arquivos: List<Uri>, config: (TvFalsa) -> Unit): EnviarActivity {
        val t0 = TvFalsa().also { tv = it; config(it) }
        val t = Pareamento.Tv("TV", "127.0.0.1", t0.fp, "", "c4".repeat(32), "").also { Tvs.guardar(app, it) }
        return Robolectric.buildActivity(EnviarActivity::class.java,
            Intent(app, EnviarActivity::class.java).putExtra(EnviarActivity.EXTRA_CHAVE, Pareamento.chave(t))
                .putParcelableArrayListExtra(EnviarActivity.EXTRA_ARQUIVOS, ArrayList(arquivos))).setup().get()
    }

    private fun pasta(f: TvFalsa, itens: String = "[]", livre: Long = 10_000_000L) {
        f.responder("/api/arquivos/pasta", """{"ok":true}""")
        f.responder("/api/arquivos", """{"itens":$itens,"livre":$livre}""")
        f.responder("/api/arquivos/enviar", """{"ok":true}""")
        f.responder("/api/arquivos/tocar", """{"ok":true}""")
    }

    @Test fun guardarMandaCadaArquivoParaAPastaDoSeuTipoComONomeLivreEOsBytesExatos() {
        val foto = "x".repeat(300).toByteArray()
        val doc = "contrato".toByteArray()
        val a = abrir(listOf(arquivo("foto 1.jpg", foto), arquivo("conta.pdf", doc))) {
            pasta(it, itens = """[{"nome":"foto 1.jpg","tamanho":5},{"nome":"conta.pdf","tamanho":8}]""")
        }
        assertTrue("não ofereceu guardar", esperarTexto(a, s(R.string.cel_enviar_guardar)))
        assertEquals(s(R.string.cel_enviar_n, 2), textos(a.window.decorView).map { it.text.toString() }.first { it.endsWith("files") })
        com(a, s(R.string.cel_enviar_guardar))!!.performClick()
        assertTrue("não terminou", esperarTexto(a, s(R.string.cel_enviar_pronto)))
        val envios = tv!!.pedidos.filter { it.caminho.startsWith("/api/arquivos/enviar") }
        assertEquals(listOf(
            "/api/arquivos/enviar?pasta=Pictures&nome=foto+1+%282%29.jpg",
            "/api/arquivos/enviar?pasta=Download&nome=conta+%282%29.pdf"), envios.map { it.caminho })
        assertEquals(foto.size.toString(), envios[0].cabecalhos["content-length"])
        assertEquals("os bytes chegaram diferentes", "x".repeat(300), envios[0].corpo)
        assertEquals("contrato", envios[1].corpo)
        // As duas pastas foram pedidas (e criadas antes de listar).
        assertTrue(tv!!.pedidos.any { it.metodo == "POST" && it.caminho == "/api/arquivos/pasta" && it.corpo.contains("Pictures") })
        assertTrue(tv!!.pedidos.any { it.metodo == "GET" && it.caminho == "/api/arquivos?caminho=Download" })
    }

    @Test fun videoUnicoToca_mandaParaMoviesEPedeParaTocar() {
        val a = abrir(listOf(arquivo("viagem.mp4", ByteArray(64) { 7 }))) { pasta(it) }
        assertTrue("sem o botão de tocar", esperarTexto(a, s(R.string.cel_enviar_tocar)))
        com(a, s(R.string.cel_enviar_tocar))!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_pronto)))
        assertTrue(tv!!.pedidos.any { it.caminho == "/api/arquivos/enviar?pasta=Movies&nome=viagem.mp4" })
        val tocar = tv!!.pedidos.last { it.caminho == "/api/arquivos/tocar" }
        assertTrue(tocar.corpo, tocar.corpo.contains("\"Movies/viagem.mp4\"") || tocar.corpo.contains("Movies\\/viagem.mp4"))
    }

    @Test fun mesmoVideoJaNaTvTocaSemMandarDeNovo_outroTamanhoVaiComNomeLivre() {
        val bytes = ByteArray(64) { 7 }
        val a = abrir(listOf(arquivo("viagem.mp4", bytes))) { pasta(it, itens = """[{"nome":"viagem.mp4","tamanho":64}]""") }
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_tocar)))
        com(a, s(R.string.cel_enviar_tocar))!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_pronto)))
        assertTrue("mandou de novo o que já estava lá", tv!!.pedidos.none { it.caminho.startsWith("/api/arquivos/enviar") })
        tv!!.parar(); tv = null
        // Outro vídeo com o mesmo nome (tamanho diferente): vai com nome livre e toca o novo, não o velho.
        val b = abrir(listOf(arquivo("viagem.mp4", ByteArray(99) { 1 }))) { pasta(it, itens = """[{"nome":"viagem.mp4","tamanho":64}]""") }
        assertTrue(esperarTexto(b, s(R.string.cel_enviar_tocar)))
        com(b, s(R.string.cel_enviar_tocar))!!.performClick()
        assertTrue(esperarTexto(b, s(R.string.cel_enviar_pronto)))
        assertTrue(tv!!.pedidos.any { it.caminho == "/api/arquivos/enviar?pasta=Movies&nome=viagem+%282%29.mp4" })
    }

    @Test fun semEspacoNaTvNemComecaAEnviarEDiz() {
        val a = abrir(listOf(arquivo("grande.mkv", ByteArray(500)))) { pasta(it, livre = 100) }
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_guardar)))
        com(a, s(R.string.cel_enviar_guardar))!!.performClick()
        assertTrue("não avisou da falta de espaço", esperarTexto(a, s(R.string.cel_enviar_sem_espaco)))
        assertTrue(tv!!.pedidos.none { it.caminho.startsWith("/api/arquivos/enviar") })
        assertTrue("sem 'Tentar de novo'", com(a, s(R.string.cel_enviar_de_novo)) != null)
    }

    @Test fun tvRecusaOTipo415_naoOfereceTentarDeNovo() {
        val a = abrir(listOf(arquivo("x.bin", ByteArray(10)))) {
            pasta(it); it.responder("/api/arquivos/enviar", """{"erro":"tipo"}""", codigo = 415)
        }
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_guardar)))
        com(a, s(R.string.cel_enviar_guardar))!!.performClick()
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_tipo)))
        assertEquals(null, com(a, s(R.string.cel_enviar_de_novo)))
    }

    @Test fun semArquivosOuTvDesconhecidaFechaATela() {
        Tvs.guardar(app, Pareamento.Tv("TV", "127.0.0.1", "00".repeat(32), "", "c4".repeat(32), ""))
        val c = Robolectric.buildActivity(EnviarActivity::class.java,
            Intent(app, EnviarActivity::class.java).putExtra(EnviarActivity.EXTRA_CHAVE, "chave-que-nao-existe")
                .putParcelableArrayListExtra(EnviarActivity.EXTRA_ARQUIVOS, arrayListOf(arquivo("a.txt", ByteArray(1))))).setup().get()
        assertTrue(c.isFinishing)
    }

    @Test fun sessaoCaidaDepoisDeSairDaTelaNaoAbreOPainelDoPin() {
        val a = abrir(listOf(arquivo("x.pdf", ByteArray(10)))) {
            pasta(it); it.responder("/api/arquivos/enviar", """{"erro":"entrar"}""", codigo = 401)
        }
        assertTrue(esperarTexto(a, s(R.string.cel_enviar_guardar)))
        com(a, s(R.string.cel_enviar_guardar))!!.performClick()
        a.finish()   // a pessoa apertou Voltar com o envio no ar
        assertTrue("a TV não recebeu o envio", TvFalsa.esperar(10_000) { tv!!.pedidos.any { it.caminho.startsWith("/api/arquivos/enviar") } })
        TvFalsa.drenar()
        assertEquals(null, org.robolectric.Shadows.shadowOf(a).nextStartedActivity)
    }
}
