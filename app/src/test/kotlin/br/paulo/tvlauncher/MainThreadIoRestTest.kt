package br.paulo.tvlauncher

import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import org.robolectric.RuntimeEnvironment
import br.paulo.tvlauncher.privilege.ServidorShizuku
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Caça de 03/12/2026 (disco na thread principal, 2ª leva): os lugares abaixo liam ou gravavam disco, Keystore ou trava
 * de arquivo na thread da tela (receivers do adb, onCreate, cliques, o relógio do guardião). O comportamento do log do
 * shell é conferido de verdade; o resto é conferido no código, para a chamada não voltar para a thread da tela.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MainThreadIoRestTest {
    private fun fonte(nome: String) = CodeSource.file(nome).readText()

    /** O trecho de [s] que começa em [inicio] e vai até [fim] (exclusive), para olhar só um ramo ou uma função. */
    private fun trecho(s: String, inicio: String, fim: String): String {
        val i = s.indexOf(inicio)
        assertTrue("não achei \"$inicio\"", i >= 0)
        val j = s.indexOf(fim, i + inicio.length)
        return if (j < 0) s.substring(i) else s.substring(i, j)
    }

    // ---------------------------------------------------------------- shell_proprio.log fora da thread da tela

    @Test fun logDoShellEscreveForaDaThreadDeQuemChamaEMantemAOrdem() {
        val app: Context = RuntimeEnvironment.getApplication()
        val pasta = File(app.cacheDir, "log-shell-teste").apply { deleteRecursively(); mkdirs() }
        val threads = CopyOnWriteArrayList<Thread>()
        val ctx = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getExternalFilesDir(type: String?): File { threads += Thread.currentThread(); return pasta }
        }
        assertTrue("o teste roda na thread principal", Looper.myLooper() == Looper.getMainLooper())
        val linhas = (1..40).map { "linha $it" }
        linhas.forEach { ServidorShizuku.anotar(ctx, it) }
        val arq = File(pasta, "shell_proprio.log")
        val ate = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < ate && (!arq.exists() || arq.readLines().size < linhas.size)) Thread.sleep(20)
        assertEquals("as linhas chegam inteiras e na ordem", linhas.map { "[shizuku] $it" }, arq.readLines())
        assertTrue(threads.isNotEmpty())
        assertFalse("o arquivo não pode ser escrito na thread de quem chamou (a principal, no app)",
            threads.any { it === Thread.currentThread() })
    }

    // ---------------------------------------------------------------- receiver do adb

    @Test fun receiverDoAdbNaoGravaNemLeNaThreadPrincipal() {
        val s = fonte("ControleShizukuReceiver.kt")
        val semPendente = Regex("""(?<![.\w])resultData\s*=""")   // resposta direta, na thread do onReceive
        val gravar = trecho(s, "TESTE_ERRO ->", "ROTINA ->").substringAfter("} else {")
        for ((ramo, t) in listOf("PLAYER_FONTE" to trecho(s, "PLAYER_FONTE ->", "PLAYER_ESTADO ->"),
                "ERROS" to trecho(s, "ERROS ->", "TESTE_ERRO ->"), "TESTE_ERRO sem derrubar" to gravar)) {
            assertTrue("$ramo precisa de goAsync()", t.contains("goAsync()"))
            assertTrue("$ramo precisa de Fundo.rodar", t.contains("Fundo.rodar"))
            assertFalse("$ramo responde pelo pendente, de dentro do Fundo", semPendente.containsMatchIn(t))
        }
        assertTrue("o erro de teste grava em Fundo", gravar.indexOf("Fundo.rodar") in 0 until gravar.indexOf("RegistroErros.gravar"))
    }

    // ---------------------------------------------------------------- telas e partida

    @Test fun midiaDaRedeLeAsContasNaFila() {
        val s = fonte("MidiaRedeActivity.kt")
        val raiz = trecho(s, "internal fun desenharRaiz(", "private fun montarRaiz(")
        assertTrue(raiz.contains("leituraContas.execute"))
        assertEquals("MidiaArmazem.contas só dentro da fila", 1, Regex("""MidiaArmazem\.contas""").findAll(raiz).count())
        assertTrue(raiz.indexOf("leituraContas.execute") < raiz.indexOf("MidiaArmazem.contas"))
        val criar = trecho(s, "override fun onCreate(", "override fun onStop(")
        assertTrue(criar.indexOf("leituraContas.execute") in 0 until criar.indexOf("MidiaArmazem.contas"))
        val montar = trecho(s, "private fun montarRaiz(", "private fun linhaConta(")
        assertFalse("montarRaiz desenha com o que recebe, sem ler o disco", montar.contains("MidiaArmazem."))
    }

    @Test fun tvAoVivoLeORegrasParentaisEmFundo() {
        for (tela in listOf("LiveTvActivity.kt", "LiveTvListActivity.kt")) {
            val criar = trecho(fonte(tela), "override fun onCreate(", "\n    private fun ")
            val fundo = criar.indexOf("Fundo.rodar")
            assertTrue("$tela: parental em Fundo", fundo >= 0 && fundo < criar.indexOf("PlayerArmazem.parental"))
        }
    }

    @Test fun bolinhaDoPerfilDecodificaNaFila() {
        val s = fonte("HomeProfile.kt")
        assertFalse("a bolinha não decodifica na thread da tela", s.contains("setImageBitmap(avatarDaBolinha())"))
        val atualizar = trecho(s, "internal fun MainActivity.atualizarFotoPerfil()", "\n}")
        assertTrue(atualizar.indexOf("filaApps.execute") in 0 until atualizar.indexOf("avatarDaBolinha()"))
    }

    @Test fun tabelaDasFichasAquecidaNaFilaDaHome() {
        val s = fonte("HomeResumeWork.kt")   // o fim do onResume mora lá (refatoração G, 08/12/2026)
        val fila = trecho(s, "filaApps.execute {", "BackupAutomatico.talvezGravar")   // sem recuo fixo: o bloco mora dentro do ColdOpenDefer.later (11/12/2026)
        assertTrue("o menu do segurar OK pergunta o risco na thread da tela: a tabela já vem lida", fila.contains("PainelFicha.aquecer(this)"))
    }

    @Test fun vigiaDaAtualizacaoAnotaAAberturaEmFundo() {
        val s = fonte("VigiaAtualizacao.kt")
        val abrir = trecho(s, "fun aoIniciar(ctx: Context)", "private fun anotarAbertura(")
        assertTrue(abrir.contains("Fundo.rodar"))
        assertFalse("a trava, a leitura e as saídas do Android ficam no Fundo", abrir.contains("mexer(") || abrir.contains("saidas("))
        val tique = trecho(fonte("GuardiaoShizuku.kt"), "private fun tique(", "\n    }")
        assertTrue("o aviso de versão ruim (trava de arquivo) sai do relógio da thread principal",
            Regex("""Fundo\.rodar\([^)]*\)\s*\{\s*Atualizador\.talvezVerificar""").containsMatchIn(tique))
    }

    @Test fun migracaoNaoFazCommitNaThreadPrincipalAoReceberODono() {
        val receber = trecho(fonte("PackageMigration.kt"), "fun onOwnershipReceived(", "PrivilegioDO.aplicar(app)")
        assertFalse("onOwnershipReceived roda no receiver do dono (thread principal)", receber.contains(".commit()"))
        assertTrue(receber.contains("agora = false"))
    }

    @Test fun autorizacaoDoDonoGravaEmFundo() {
        val s = fonte("PedidoDhizukuActivity.kt")
        val i = s.indexOf("DonoEmprestado.autorizar(")
        assertTrue(i >= 0)
        assertTrue("autorizar (commit + log) dentro do Fundo.rodar", s.lastIndexOf("Fundo.rodar", i) in 0 until i)
    }
}
