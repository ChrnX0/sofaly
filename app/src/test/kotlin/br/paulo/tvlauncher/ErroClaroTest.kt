package br.paulo.tvlauncher

import br.paulo.tvlauncher.ErroMotivo.Motivo
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Test

/** O motivo que a tela mostra no lugar do nome da exceção (backup noturno, armazenamento, atualizador). */
class ErroClaroTest {
    private fun m(e: Throwable) = ErroClaro.classificar(e)

    @Test fun semEspacoDoSistema() {
        assertEquals(Motivo.SEM_ESPACO, m(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(Motivo.SEM_ESPACO, m(IOException("No space left on device")))
        assertEquals(Motivo.SEM_ESPACO, m(IOException("falhou", IOException("EDQUOT (Disk quota exceeded)"))))
    }

    @Test fun pendriveOuPastaSumiu() {
        assertEquals(Motivo.SEM_DESTINO, m(ErroMotivo.SemDestino("nenhum pendrive conectado")))
        assertEquals(Motivo.SEM_DESTINO, m(FileNotFoundException("/storage/AB12/x.tmp: open failed: ENOENT (No such file or directory)")))
        assertEquals(Motivo.SEM_DESTINO, m(FileNotFoundException("sem mais")))
        assertEquals(Motivo.SEM_DESTINO, m(RuntimeException("envolveu", ErroMotivo.SemDestino("pasta"))))
    }

    @Test fun semPermissaoMesmoQuandoVemComoFileNotFound() {
        // O Android devolve EACCES como FileNotFoundException: a mensagem manda mais que o tipo.
        assertEquals(Motivo.SEM_PERMISSAO, m(FileNotFoundException("open failed: EACCES (Permission denied)")))
        assertEquals(Motivo.SEM_PERMISSAO, m(IOException("open failed: EROFS (Read-only file system)")))
        assertEquals(Motivo.SEM_PERMISSAO, m(SecurityException("sem acesso")))
    }

    @Test fun semRede() {
        assertEquals(Motivo.SEM_REDE, m(UnknownHostException("nas.local")))
        assertEquals(Motivo.SEM_REDE, m(SocketTimeoutException("timeout")))
    }

    @Test fun cadaFalhaDeRedeTemSuaOrientacao() {
        assertEquals(ErroMotivo.Rede.ENDERECO, ErroMotivo.rede(UnknownHostException("ha.local")))
        assertEquals(ErroMotivo.Rede.SEM_REDE, ErroMotivo.rede(java.net.ConnectException("connect failed: ENETUNREACH (Network is unreachable)")))
        assertEquals(ErroMotivo.Rede.DEMOROU, ErroMotivo.rede(SocketTimeoutException("timeout")))
        assertEquals(ErroMotivo.Rede.SEGURA, ErroMotivo.rede(javax.net.ssl.SSLHandshakeException("x")))
        assertEquals(ErroMotivo.Rede.NAO_ATENDEU, ErroMotivo.rede(java.net.ConnectException("Connection refused")))
    }

    @Test fun outrosErros() {
        assertEquals(Motivo.GRAVACAO, m(IOException("não renomeei x")))
        assertEquals(Motivo.INESPERADO, m(IllegalStateException("algo")))
        assertEquals(Motivo.INESPERADO, m(NullPointerException()))
    }

    @Test fun causaCircularNaoTrava() {
        val a = RuntimeException("a"); val b = RuntimeException("b", a); a.initCause(b)
        assertEquals(Motivo.INESPERADO, m(a))
    }

    /** O painel escreve em português: as frases de fraseEmPt são as de values-pt, e o i18n do painel as traduz. */
    @Test fun fraseDoPainelEIgualAoTextoEmPortugues() {
        val pasta = listOf("src/main/res/values-pt", "app/src/main/res/values-pt").map { java.io.File(it) }.first { it.isDirectory }
        val xml = java.io.File(pasta, "strings_traducao.xml").readText()
        fun pt(nome: String) = Regex("""<string name="$nome">([^<]*)</string>""").find(xml)!!.groupValues[1]
        assertEquals(pt("erro_sem_espaco"), ErroMotivo.fraseEmPt(IOException("ENOSPC")))
        assertEquals(pt("erro_sem_destino"), ErroMotivo.fraseEmPt(ErroMotivo.SemDestino("x")))
        assertEquals(pt("erro_sem_permissao"), ErroMotivo.fraseEmPt(SecurityException("x")))
        assertEquals(pt("erro_sem_rede"), ErroMotivo.fraseEmPt(UnknownHostException("x")))
        assertEquals(pt("erro_gravacao"), ErroMotivo.fraseEmPt(IOException("x")))
        assertEquals(pt("erro_inesperado"), ErroMotivo.fraseEmPt(IllegalStateException("x")))
    }

    /** Nenhuma resposta do painel mostra o nome da exceção ("IOException"): vai o motivo (ErroMotivo.fraseEmPt). */
    @Test fun painelNaoMostraNomeDeExcecao() {
        val achados = CodeSource.all().filter { "/panel/" in it.path.replace('\\', '/') || "/mcp/" in it.path.replace('\\', '/') && it.name != "TunelTailscale.kt" || it.name == "PainelShizuku.kt" }.flatMap { f ->
            f.readLines().withIndex().filter { (_, l) ->
                "javaClass.simpleName" in l && !Regex("""Log\.|anotar\(|RegistroErros""").containsMatchIn(l)
            }.map { (i, l) -> "${f.name}:${i + 1}: ${l.trim()}" }
        }.toList()
        assertEquals("exceção nomeada na resposta do painel:\n" + achados.joinToString("\n"), emptyList<String>(), achados)
    }

    /** O painel (JS) mostra erro sempre por textoErro(e): e.message cru deixa passar "Cannot read properties…" de um bug. */
    @Test fun painelJsNaoMostraMensagemCrua() {
        val pasta = listOf("src/main/assets/painel", "app/src/main/assets/painel").map { java.io.File(it) }.first { it.isDirectory }
        val padrao = Regex("""(mostrar\([^;\n]*?,\s*|\bdizer2?\(|\.textContent = )e\.message\s*[);]""")
        val achados = pasta.listFiles { f -> f.name.endsWith(".js") && !f.name.startsWith("i18n") && !f.name.endsWith(".min.js") }!!.flatMap { f ->
            f.readLines().withIndex().filter { (_, l) -> padrao.containsMatchIn(l) }.map { (i, l) -> "${f.name}:${i + 1}: ${l.trim()}" }
        }
        assertEquals("e.message cru no painel (use textoErro(e)):\n" + achados.joinToString("\n"), emptyList<String>(), achados)
    }
}
