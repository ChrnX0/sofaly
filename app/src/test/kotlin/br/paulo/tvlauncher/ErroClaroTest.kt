package br.paulo.tvlauncher

import br.paulo.tvlauncher.ErroClaro.Motivo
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
        assertEquals(Motivo.SEM_DESTINO, m(ErroClaro.SemDestino("nenhum pendrive conectado")))
        assertEquals(Motivo.SEM_DESTINO, m(FileNotFoundException("/storage/AB12/x.tmp: open failed: ENOENT (No such file or directory)")))
        assertEquals(Motivo.SEM_DESTINO, m(FileNotFoundException("sem mais")))
        assertEquals(Motivo.SEM_DESTINO, m(RuntimeException("envolveu", ErroClaro.SemDestino("pasta"))))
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

    @Test fun outrosErros() {
        assertEquals(Motivo.GRAVACAO, m(IOException("não renomeei x")))
        assertEquals(Motivo.INESPERADO, m(IllegalStateException("algo")))
        assertEquals(Motivo.INESPERADO, m(NullPointerException()))
    }

    @Test fun causaCircularNaoTrava() {
        val a = RuntimeException("a"); val b = RuntimeException("b", a); a.initCause(b)
        assertEquals(Motivo.INESPERADO, m(a))
    }
}
