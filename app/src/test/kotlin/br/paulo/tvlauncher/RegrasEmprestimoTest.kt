package br.paulo.tvlauncher

import br.paulo.tvlauncher.privilege.RegrasEmprestimo
import br.paulo.tvlauncher.privilege.RegrasEmprestimo.Modo
import br.paulo.tvlauncher.privilege.RegrasEmprestimo.Parado
import br.paulo.tvlauncher.privilege.RegrasEmprestimo.PinPeloAdb as P
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegrasEmprestimoTest {
    @Test fun desligadoDeFabrica() {
        assertEquals(Modo.DESLIGADO, RegrasEmprestimo.modoDe(null))
        assertEquals(Modo.DESLIGADO, RegrasEmprestimo.modoDe("LIGADO_DEMAIS"))   // texto de versão futura
        assertEquals(Modo.SEMPRE, RegrasEmprestimo.modoDe("SEMPRE"))
    }

    @Test fun quandoFicaParado() {
        assertEquals(Parado.DESLIGADO, RegrasEmprestimo.parado(Modo.DESLIGADO, true, false))
        assertEquals(Parado.PLANO, RegrasEmprestimo.parado(Modo.SEMPRE, false, false))
        assertEquals(Parado.SHIZUKU_OFICIAL, RegrasEmprestimo.parado(Modo.SOB_DEMANDA, true, true))
        assertEquals(Parado.NAO, RegrasEmprestimo.parado(Modo.SOB_DEMANDA, true, false))
    }

    @Test fun clienteEhQuemPedeAPermissao() {
        assertTrue(RegrasEmprestimo.ehCliente(arrayOf("android.permission.INTERNET", "moe.shizuku.manager.permission.API_V23")))
        assertFalse(RegrasEmprestimo.ehCliente(arrayOf("android.permission.INTERNET")))
        assertFalse(RegrasEmprestimo.ehCliente(null))
    }

    @Test fun comandoDePartida() {
        val c = RegrasEmprestimo.comandoPartida("/data/app/~~a1==/br.paulo.tvlauncher-b2==/base.apk", "/data/app/~~a1==/br.paulo.tvlauncher-b2==/lib/arm")
        assertTrue(c.contains("--nice-name=shizuku_server rikka.shizuku.server.ShizukuService"))
        assertTrue(c.contains("CLASSPATH=/data/app/~~a1==/br.paulo.tvlauncher-b2==/base.apk"))
        assertTrue(c.endsWith("sleep 2; echo disparado"))
    }

    @Test(expected = IllegalArgumentException::class) fun caminhoEstranhoNaoViraComando() {
        RegrasEmprestimo.comandoPartida("/data/app/x;reboot/base.apk", "/lib")
    }

    /** lending-F1 (02/12/2026): com o shell emprestado, o adb (uid 2000) não é mais prova de dono. */
    @Test fun adbSoDoDonoComEmprestimoDesligado() {
        assertTrue(RegrasEmprestimo.adbSoDoDono(Modo.DESLIGADO, rodando = false))
        assertFalse(RegrasEmprestimo.adbSoDoDono(Modo.SOB_DEMANDA, rodando = false))   // sobe quando um app aparece
        assertFalse(RegrasEmprestimo.adbSoDoDono(Modo.SEMPRE, rodando = true))
        assertFalse(RegrasEmprestimo.adbSoDoDono(Modo.DESLIGADO, rodando = true))      // ainda descendo
    }

    @Test fun pinPeloAdb() {
        assertEquals(P.RECUSA, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = false, temPin = true))
        assertEquals(P.RECUSA, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = false, temPin = false))
        assertEquals(P.PERGUNTA_NA_TV, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = true, temPin = true))
        assertEquals(P.DEFINE, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = true, temPin = false))   // TV nova: teste só pelo adb
    }

    @Test fun extrasDoDonoSoSemEmprestimo() {
        for (o in listOf("migration_rollback", "migration_remove_legacy", "migration_start", "hospede_desligar")) {
            assertFalse(o, RegrasEmprestimo.extraPermitido(o, adbSoDoDono = false))
            assertTrue(o, RegrasEmprestimo.extraPermitido(o, adbSoDoDono = true))
        }
        assertTrue(RegrasEmprestimo.extraPermitido("migration", adbSoDoDono = false))   // só leitura
        assertTrue(RegrasEmprestimo.extraPermitido("saude", adbSoDoDono = false))
    }

    /** As telas que liberam poder emprestado só aceitam o OK de um controle de verdade; o receiver usa as regras. */
    @Test fun aprovacaoSoComControleFisico() {
        for (f in listOf("PedidoDhizukuActivity.kt", "PedidoShizukuActivity.kt"))
            assertTrue(f, CodeSource.file(f).readText().contains("soControle = true"))
        val receiver = CodeSource.file("ControleShizukuReceiver.kt").readText()
        assertTrue(receiver.contains("RegrasEmprestimo.pinPeloAdb("))
        assertTrue(receiver.contains("RegrasEmprestimo.extraPermitido("))
        assertTrue(receiver.contains("soControle = true"))
        val pin = CodeSource.file("PinNaTela.kt").readText()
        assertTrue(pin.contains("controle.okFisico(e)"))
        assertTrue(CodeSource.file("PerguntaTvActivity.kt").readText().contains("okFisico(e)"))
    }

    /** O motivo da saída em 12/11/2026: definir permissão do Shizuku impede instalar onde o app Shizuku existe. */
    @Test fun manifestoNaoDefinePermissaoDoShizuku() {
        val m = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }.readText()
        assertFalse("o launcher não pode DEFINIR <permission> do Shizuku", Regex("""<permission(-group)?\s[^>]*moe\.shizuku""").containsMatchIn(m))
    }
}
