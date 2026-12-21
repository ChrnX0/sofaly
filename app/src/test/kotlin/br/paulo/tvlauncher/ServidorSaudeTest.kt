package br.paulo.tvlauncher

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.player.FaixaServidorFora
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.ServidorSaude
import br.paulo.tvlauncher.player.ServidorSaude.Causa
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "O servidor da sua lista não responde" (07/12/2026): a regra pura (causa, contagem, quando avisar), o arquivo (sem
 * endereço nem senha, apagado no sucesso, só contas que existem) e a faixa das telas (texto, botão, escondida sem aviso).
 * Não verifiquei com um provedor fora do ar de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ServidorSaudeTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private var instalouChaveiro = false
    private val dia = 24L * 3600 * 1000

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        File(PlayerArmazem.pasta(ctx), "servidor-saude.json").delete()
    }

    @After fun limpa() {
        File(PlayerArmazem.pasta(ctx), "servidor-saude.json").delete()
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    private fun conta(nome: String = "Lista da casa"): FonteTv =
        PlayerArmazem.fontes(ctx).firstOrNull { it.nome == nome }
            ?: PlayerArmazem.adicionar(ctx, nome, FonteTv.TIPO_M3U, "http://servidor.exemplo:8000/segredo.m3u").getOrThrow()

    // ------------------------------------------------------------------ regra pura

    @Test fun causaDeSoReconheceFalhaDeRedeDoServidor() {
        assertEquals(Causa.NOME_NAO_RESOLVE, ServidorSaude.causaDe(UnknownHostException("x")))
        assertEquals(Causa.SEM_RESPOSTA, ServidorSaude.causaDe(ConnectException("recusada")))
        assertEquals(Causa.SEM_RESPOSTA, ServidorSaude.causaDe(SocketTimeoutException("tempo")))
        assertEquals(Causa.SEM_RESPOSTA, ServidorSaude.causaDe(SSLHandshakeException("certificado")))
        // procura na corrente de causas
        assertEquals(Causa.NOME_NAO_RESOLVE, ServidorSaude.causaDe(IllegalStateException("embrulho", UnknownHostException("x"))))
        // outras falhas (formato da lista, conta recusada, nada) não são "servidor fora"
        assertNull(ServidorSaude.causaDe(IOException("HTTP 401")))
        assertNull(ServidorSaude.causaDe(IllegalArgumentException("lista inválida")))
        assertNull(ServidorSaude.causaDe(null))
    }

    @Test fun aposFalhaMantemADataDaPrimeiraEContaAsFalhas() {
        val a = ServidorSaude.aposFalha(null, Causa.SEM_RESPOSTA, 1000)
        assertEquals(ServidorSaude.Estado(1000, 1, Causa.SEM_RESPOSTA), a)
        val b = ServidorSaude.aposFalha(a, Causa.NOME_NAO_RESOLVE, 5000)
        assertEquals(ServidorSaude.Estado(1000, 2, Causa.NOME_NAO_RESOLVE), b)   // a data é a da primeira; a causa, a mais recente
    }

    @Test fun soAvisaDeDuasFalhasSeguidasEmDiante() {
        assertFalse(ServidorSaude.deveAvisar(null))
        assertFalse(ServidorSaude.deveAvisar(ServidorSaude.Estado(0, 1, Causa.SEM_RESPOSTA)))
        assertTrue(ServidorSaude.deveAvisar(ServidorSaude.Estado(0, 2, Causa.SEM_RESPOSTA)))
    }

    // ------------------------------------------------------------------ arquivo

    @Test fun umaFalhaSoNaoAvisaEDuasAvisam() {
        val f = conta()
        ServidorSaude.falhou(ctx, f.id, UnknownHostException("x"), agora = 10 * dia, rede = true)
        assertTrue(ServidorSaude.avisos(ctx).isEmpty())
        ServidorSaude.falhou(ctx, f.id, UnknownHostException("x"), agora = 11 * dia, rede = true)
        val a = ServidorSaude.avisos(ctx).single()
        assertEquals(f.nome, a.conta)
        assertEquals(10 * dia, a.desde)
        assertEquals(Causa.NOME_NAO_RESOLVE, a.causa)
        assertEquals(0, a.reservas)
    }

    @Test fun semInternetNaTvAFalhaNaoContaECulpaNaoEDoProvedor() {
        val f = conta()
        repeat(3) { ServidorSaude.falhou(ctx, f.id, UnknownHostException("x"), rede = false) }
        assertTrue(ServidorSaude.avisos(ctx).isEmpty())
    }

    @Test fun falhaQueNaoEDeRedeNaoContaEUmSucessoApagaTudo() {
        val f = conta()
        repeat(3) { ServidorSaude.falhou(ctx, f.id, IOException("HTTP 401"), rede = true) }
        assertTrue(ServidorSaude.avisos(ctx).isEmpty())
        repeat(2) { ServidorSaude.falhou(ctx, f.id, ConnectException("x"), rede = true) }
        assertEquals(1, ServidorSaude.avisos(ctx).size)
        ServidorSaude.deuCerto(ctx, f.id)
        assertTrue(ServidorSaude.avisos(ctx).isEmpty())
        assertFalse("sem aviso nenhum o arquivo some", File(PlayerArmazem.pasta(ctx), "servidor-saude.json").exists())
    }

    @Test fun soAparecemContasQueAindaExistemEOArquivoNaoGuardaEnderecoNemSenha() {
        val f = conta()
        repeat(2) { ServidorSaude.falhou(ctx, f.id, UnknownHostException("x"), rede = true) }
        repeat(2) { ServidorSaude.falhou(ctx, "conta-que-nao-existe", UnknownHostException("x"), rede = true) }
        assertEquals(listOf(f.id), ServidorSaude.avisos(ctx).map { it.fonteId })
        val texto = File(PlayerArmazem.pasta(ctx), "servidor-saude.json").readText()
        assertFalse(texto.contains("servidor.exemplo"))
        assertFalse(texto.contains("segredo"))
    }

    @Test fun osAvisosVemDaContaMaisAntigaPrimeiro() {
        val a = conta("A"); val b = conta("B")
        repeat(2) { ServidorSaude.falhou(ctx, b.id, UnknownHostException("x"), agora = 5 * dia, rede = true) }
        repeat(2) { ServidorSaude.falhou(ctx, a.id, UnknownHostException("x"), agora = 9 * dia, rede = true) }
        assertEquals(listOf("B", "A"), ServidorSaude.avisos(ctx).map { it.conta })
    }

    // ------------------------------------------------------------------ a faixa

    private fun aviso(causa: Causa, reservas: Int) = ServidorSaude.Aviso("id", "Lista da casa", 1_764_892_800_000L, causa, reservas)

    @Test fun oTextoDizOQueHouveDesdeQuandoEOQueFazer() {
        val dns = FaixaServidorFora.texto(ctx, aviso(Causa.NOME_NAO_RESOLVE, 0), java.util.Locale.US)
        assertTrue(dns, dns.contains("Lista da casa"))
        assertTrue(dns, dns.contains("12/5/25") || dns.contains("12/4/25"))   // a data curta (o fuso da máquina muda o dia)
        val sem = FaixaServidorFora.texto(ctx, aviso(Causa.SEM_RESPOSTA, 2), java.util.Locale.US)
        assertFalse("a causa muda o texto", sem == dns)
        assertEquals(FaixaServidorFora.textoDe(ctx, emptyList()), null)
        assertTrue(FaixaServidorFora.textoDe(ctx, listOf(aviso(Causa.SEM_RESPOSTA, 0), aviso(Causa.SEM_RESPOSTA, 0)))!!.endsWith("+1"))
    }

    @Test fun aFaixaFicaEscondidaSemAvisoEApareceComTextoEBotaoQueAbreAsContas() {
        val act = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val faixa: LinearLayout = FaixaServidorFora.nova(act)
        assertEquals(View.GONE, faixa.visibility)
        FaixaServidorFora.mostrar(faixa, listOf(aviso(Causa.NOME_NAO_RESOLVE, 0)))
        assertEquals(View.VISIBLE, faixa.visibility)
        val texto = faixa.findViewWithTag<TextView>("texto").text.toString()
        assertTrue(texto, texto.contains("Lista da casa"))
        val botao = faixa.getChildAt(1)
        assertTrue("o botão recebe o foco do controle", botao.isFocusable)
        botao.performClick()
        val aberta = shadowOf(act).nextStartedActivity
        assertEquals(TvScreens.CONFIG_TAB_ACCOUNT, aberta.getIntExtra(TvScreens.CONFIG_EXTRA_TAB, -1))
        assertEquals("o botão leva à troca de endereço da conta", "id", aberta.getStringExtra(TvScreens.CONFIG_EXTRA_TROCAR_CONTA))
        FaixaServidorFora.mostrar(faixa, emptyList())
        assertEquals(View.GONE, faixa.visibility)
    }
}
