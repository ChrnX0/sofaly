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
        assertTrue(RegrasEmprestimo.adbSoDoDono(Parado.DESLIGADO, rodando = false))
        assertFalse(RegrasEmprestimo.adbSoDoDono(Parado.NAO, rodando = false))        // sob demanda: sobe quando um app aparece
        assertFalse(RegrasEmprestimo.adbSoDoDono(Parado.NAO, rodando = true))
        assertFalse(RegrasEmprestimo.adbSoDoDono(Parado.DESLIGADO, rodando = true))   // ainda descendo
        assertFalse(RegrasEmprestimo.adbSoDoDono(Parado.SHIZUKU_OFICIAL, rodando = false))   // o dono ligou; há shell emprestado
    }

    /** Sem empréstimo possível (plano sem o recurso, versão da Play): uma preferência de modo velha não recusa o adb. */
    @Test fun semEmprestimoPossivelModoVelhoNaoRecusa() {
        val play = RegrasEmprestimo.parado(Modo.SEMPRE, planoPermite = false, oficialInstalado = false)
        assertEquals(Parado.PLANO, play)
        assertTrue(RegrasEmprestimo.adbSoDoDono(play, rodando = false))
        assertFalse(RegrasEmprestimo.adbSoDoDono(play, rodando = true))   // servidor ainda de pé depois de o plano cair
    }

    @Test fun pinPeloAdb() {
        assertEquals(P.RECUSA, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = false, temPin = true))
        assertEquals(P.RECUSA, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = false, temPin = false))
        assertEquals(P.PERGUNTA_NA_TV, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = true, temPin = true))
        assertEquals(P.DEFINE, RegrasEmprestimo.pinPeloAdb(adbSoDoDono = true, temPin = false))   // TV nova: teste só pelo adb
    }

    @Test fun extrasDoDonoSoSemEmprestimo() {
        for (o in listOf("migration_rollback", "migration_remove_legacy", "migration_start", "migration_auto", "hospede_desligar",
                "receitas_aplicar", "receitas_desfazer", "dormir_apps", "home_devolver", "baseline_restore", "modo_seguro_testar", "retrato",
                "sofy_ai", "sofy_ai_test", "screen_review", "sofy_bench", "sofy_bench_stop", "sofy_bench_dump", "sofy_bench_clear", "test_mute", "measuring")) {
            assertFalse(o, RegrasEmprestimo.extraPermitido(o, adbSoDoDono = false))
            assertTrue(o, RegrasEmprestimo.extraPermitido(o, adbSoDoDono = true))
        }
        assertTrue(RegrasEmprestimo.extraPermitido("migration", adbSoDoDono = false))   // só leitura
        assertTrue(RegrasEmprestimo.extraPermitido("saude", adbSoDoDono = false))
        assertTrue(RegrasEmprestimo.extraPermitido("sofy_bench_status", adbSoDoDono = false))   // só leitura
        assertTrue(RegrasEmprestimo.extraPermitido("baseline", adbSoDoDono = false))
        assertTrue(RegrasEmprestimo.extraPermitido("home_retomar", adbSoDoDono = false))   // a direção segura
    }

    /** "chave": o que na tela pede o PIN (Extras.precisaPinNaTv) não vale pelo shell emprestado. */
    @Test fun chavesComPinSoDoDono() {
        fun pode(chave: String, ligado: Boolean, dono: Boolean = false) =
            RegrasEmprestimo.extraPermitido("chave", dono, chave = chave, ligado = ligado)
        assertFalse(pode("HORA_DORMIR", ligado = false))     // desligar a hora de dormir pede o PIN
        assertTrue(pode("HORA_DORMIR", ligado = true))       // ligar é a direção segura
        assertFalse(pode("PIN_HOME", ligado = false))
        assertFalse(pode("PIN_HOME", ligado = true))
        assertFalse(pode("TRAVAR_CRITICOS", ligado = false))
        assertFalse(pode("VER_TELA", ligado = true))         // privacidade: qualquer direção
        assertTrue(pode("FILTRO_NOTURNO", ligado = false))   // sem PIN na tela
        assertTrue(pode("NAO_EXISTE", ligado = false))       // o comando responde "chave desconhecida"
        assertTrue(pode("PIN_HOME", ligado = false, dono = true))
        for (c in br.paulo.tvlauncher.settings.Extras.CHAVES_COM_PIN)
            assertFalse(c.name, pode(c.name, ligado = false))
    }

    @Test fun canalSoLerComEmprestimo() {
        assertTrue(RegrasEmprestimo.extraPermitido("canal", adbSoDoDono = false))   // só mostra o canal
        assertFalse(RegrasEmprestimo.extraPermitido("canal", adbSoDoDono = false, canal = "teste"))
        assertFalse(RegrasEmprestimo.extraPermitido("canal", adbSoDoDono = false, canal = "normal"))
        assertTrue(RegrasEmprestimo.extraPermitido("canal", adbSoDoDono = true, canal = "teste"))
    }

    @Test fun ocultarSoDoDono() {
        assertTrue(RegrasEmprestimo.acaoSoDoDono("br.paulo.tvlauncher.OCULTAR"))
        assertFalse(RegrasEmprestimo.acaoSoDoDono("br.paulo.tvlauncher.ESTADO"))
        assertFalse(RegrasEmprestimo.acaoSoDoDono(null))
    }

    /**
     * As telas que liberam poder emprestado só aceitam o OK de um controle de verdade; o receiver usa as regras.
     * O comportamento (clique sem tecla física recusado) está em PinSoControleTest.
     */
    @Test fun aprovacaoSoComControleFisico() {
        for (f in listOf("PedidoDhizukuActivity.kt", "PedidoShizukuActivity.kt"))
            assertTrue(f, CodeSource.file(f).readText().contains("soControle = true"))
        val receiver = CodeSource.file("ControleShizukuReceiver.kt").readText()
        assertTrue(receiver.contains("RegrasEmprestimo.pinPeloAdb("))
        assertTrue(receiver.contains("RegrasEmprestimo.extraPermitido("))   // a mesma função que os testes acima conferem
        assertTrue(receiver.contains("RegrasEmprestimo.acaoSoDoDono(intent.action)"))
        assertTrue(CodeSource.file("ShizukuEmbutido.kt").readText().contains("RegrasEmprestimo.adbSoDoDono(parado(ctx), rodando())"))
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
