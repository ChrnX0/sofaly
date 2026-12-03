package br.paulo.tvlauncher

import br.paulo.tvlauncher.privilege.ShellHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revisão 03/12/2026 (build da Play instalado do zero, logcat da 1ª abertura): numa TV sem shell pareado e sem Device
 * Owner o launcher não pode tentar o adb sozinho (AdbPairingRequiredException, SSLProtocolException da libadb) nem
 * escrever em Settings.Secure sem WRITE_SECURE_SETTINGS ("DO: fixarProtetor falhou"). Vale para todo build.
 */
class NoShellAttemptTest {
    private fun src(nome: String) = CodeSource.file(nome).readText()

    /** Só o código: sem linhas de comentário (KDoc citam nomes de funções). */
    private fun codigo(t: String) = t.lines().filterNot { val l = it.trimStart(); l.startsWith("*") || l.startsWith("//") || l.startsWith("/**") }
        .joinToString("\n") { it.substringBefore(" // ") }

    /** Cada `fun` de nível 1 do objeto (4 espaços) com o corpo até a próxima. */
    private fun funcoes(t: String): Map<String, String> {
        val r = Regex("""^    (?:private |internal )?fun (\w+)""", RegexOption.MULTILINE)
        val achados = r.findAll(t).toList()
        return achados.withIndex().associate { (i, m) ->
            m.groupValues[1] to t.substring(m.range.first, if (i + 1 < achados.size) achados[i + 1].range.first else t.length)
        }
    }

    @Test fun nuncaPareadoNaoConecta() {
        assertFalse(ShellHealth.mayConnect(worked = false, paired = false))
        assertTrue(ShellHealth.mayConnect(worked = true, paired = false))
        assertTrue("acabou de parear: o 1º comando confere o shell", ShellHealth.mayConnect(worked = false, paired = true))
        assertTrue("pedido explícito (migração) tenta assim mesmo", ShellHealth.mayConnect(worked = false, paired = false, forced = true))
    }

    /** Todo comando (TvShell.run vem para cá pelo CoreHooks) passa pela regra ANTES de tocar no adb. */
    @Test fun comandoPassaPelaRegraAntesDoAdb() {
        assertTrue(src("CoreHooks.kt").contains("GuardiaoShizuku.comando(ctx, cmd, timeoutMs)"))
        val g = funcoes(codigo(src("GuardiaoShizuku.kt")))
        val comando = g.getValue("comando")
        val regra = comando.indexOf("ShellHealth.mayConnect(")
        assertTrue("GuardiaoShizuku.comando sem a regra do nunca pareado", regra >= 0)
        for (adb in listOf("AdbConnectionManager", "pistas.", "ServidorShizuku", "Privilegio.religar"))
            comando.indexOf(adb).takeIf { it >= 0 }?.let { assertTrue("$adb antes da regra no comando", it > regra) }
        assertTrue("pareou = pode conectar", g.getValue("parearAgora").contains("ShellHealth.markPaired("))
        // garantir (partida da HOME, Wi-Fi, relógio) já não age sem o shell ter funcionado.
        assertTrue(g.getValue("garantir").contains("SaudeAcesso.shellEsperado(app)"))
    }

    /** A migração de pacote segue tentando o shell como antes (não depende das prefs da saúde, que podem estar velhas). */
    @Test fun migracaoTentaMesmoNuncaPareado() {
        val m = codigo(src("PackageMigration.kt"))
        val chamadas = Regex("""GuardiaoShizuku\.comando\(""").findAll(m).count()
        assertTrue(chamadas >= 4)
        assertEquals(chamadas, Regex("""GuardiaoShizuku\.comando\([^\n]*mesmoNuncaPareado = true\)""").findAll(m).count())
    }

    /** Settings.Secure só com WRITE_SECURE_SETTINGS (o dono não a dá): protetor e "dormir do sistema" na partida. */
    @Test fun protetorSoComPermissao() {
        val d = codigo(src("PrivilegioDO.kt"))
        val aplicar = funcoes(d).getValue("aplicar")
        val gate = aplicar.indexOf("if (Privilegio.canWriteSecureSettings(ctx)) {")
        val dono = aplicar.indexOf("if (somosDonos(ctx)) {")
        assertTrue(gate >= 0 && dono > gate)
        for (f in listOf("fixarProtetor(ctx)", "semDormirPeloSistema(ctx)")) {
            assertEquals("$f chamado fora da partida", 1, Regex(Regex.escape(f)).findAll(d).count())
            assertTrue("$f fora da checagem da permissão", aplicar.indexOf(f) in (gate + 1) until dono)
        }
        val p = funcoes(codigo(src("Privilegio.kt")))
        assertTrue(p.getValue("canWriteSecureSettings").contains("android.permission.WRITE_SECURE_SETTINGS"))
        for (f in listOf("religarAcessibilidade", "religarDepuracaoSemFio")) {
            val corpo = p.getValue(f)
            val i = corpo.indexOf("canWriteSecureSettings(ctx)")
            assertTrue("$f escreve sem conferir a permissão", i >= 0 && i < corpo.indexOf("Settings."))
        }
    }

    /**
     * Toda chamada ao DevicePolicyManager do PrivilegioDO confere o dono antes: na própria função, ou a função é privada
     * e só quem confere a chama (fixarHome, fixarSeletor).
     */
    @Test fun apiDoDonoSoComoDono() {
        val fs = funcoes(codigo(src("PrivilegioDO.kt"))) - setOf("dpm", "admin", "somosDonos")
        val usam = fs.filter { (_, corpo) -> corpo.contains("dpm(ctx).") }
        assertTrue(usam.size >= 8)
        val confere = { corpo: String -> corpo.contains("somosDonos(ctx)") }
        val falhas = usam.filter { (nome, corpo) ->
            if (confere(corpo)) false
            else {
                val privada = Regex("""^    private fun $nome\b""", RegexOption.MULTILINE).containsMatchIn(corpo)
                val quemChama = fs.filter { (outro, c) -> outro != nome && Regex("""\b$nome\(""").containsMatchIn(c) }
                !privada || quemChama.isEmpty() || quemChama.values.any { !confere(it) }
            }
        }.keys
        assertTrue("API do Device Owner sem checar o dono: $falhas", falhas.isEmpty())
    }
}
