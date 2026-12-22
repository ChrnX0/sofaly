package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Paulo, 14/12/2026: nada do que se faz no celular pode faltar na TV. As ações que só o painel tinha (21/12/2026) ficam
 * presas aqui: a linha existe, o que abre acesso pede PIN, grava pelo mesmo caminho do painel e segredo não vai ao Registro.
 */
class TvParityTest {
    private fun fonte(nome: String) = CodeSource.file(nome).readText()

    @Test fun acessoRemotoPedePin() {
        val aba = fonte("ConfigRemoteTab.kt")
        for (abre in listOf("digitaisNaTv()", "tailscaleNaTv()", "loginGoogleNaTv {", "appsDeIaNaTv()", "linkDoRecadoNaTv()"))
            assertTrue("$abre sem PIN", "pedirPinParental { $abre" in aba)
    }

    @Test fun sistemaECasaTemAsLinhas() {
        val sistema = fonte("ConfigSystemTab.kt")
        assertTrue("pedirPinParental { avisosNoCelularNaTv() }" in sistema)
        assertTrue("pedirPinParental { arquivosDaTvNaTv() }" in sistema)
        assertTrue("reiniciarNaTv()" in sistema)
        assertTrue("lembretesDaGradeNaTv()" in fonte("ConfigHomeNetworkTab.kt"))
        val caixas = fonte("ConfigOnTvDialogs.kt")
        assertTrue("casaOpcoesNaTv()" in caixas && "UnifiArmazem.esquecer(" in caixas)
        val dialogos = fonte("ConfigDialogs.kt")
        assertTrue("LocalClima.definirPorCidade(" in dialogos && "VisualCodigoTv.aplicar(" in dialogos)
        // Reiniciar confirma e pede o PIN antes de mandar.
        val reinicio = dialogos.substringAfter("fun ConfigLauncherActivity.reiniciarNaTv()").substringBefore("\n}")
        assertTrue(reinicio.indexOf("confirmarNaTv(") in 0 until reinicio.indexOf("comPinNaTv {"))
        assertTrue(reinicio.indexOf("comPinNaTv {") < reinicio.indexOf("TvOwner.reboot("))
    }

    @Test fun foraDasConfiguracoesTambemPedemPin() {
        val extras = fonte("ExtrasActivity.kt")
        assertTrue("comPinNaTv { diarioNaTv() }" in extras && "MODO_DORMIR" in extras && "textoDaSemana(it)" in extras)
        assertTrue("comPinNaTv { iaDaSofyNaTv() }" in fonte("SofyMemoryActivity.kt"))
        assertTrue("comPinNaTv { configurarWebhook() }" in fonte("JogosTurma.kt"))
        assertTrue("comPinNaTv { loginGoogleNaTv {" in fonte("FotoPerfilActivity.kt"))
        assertTrue("Radios.colar(" in fonte("RadioShelves.kt"))
        val backup = fonte("BackupNoturnoActivity.kt")
        for (acao in listOf("copiasAutomaticas()", "chaveDeRecuperacao()", "backupCompletoEmArquivo()", "restaurarDeArquivo()", "levarParaTvNova()"))
            assertTrue("$acao sem PIN", backup.lines().any { "comPin {" in it && acao in it })
    }

    /** Emprestar o shell ou o dono a um app pede o PIN toda vez; tirar é livre. */
    @Test fun emprestarPedePinSempre() {
        val s = fonte("LendingOnTv.kt")
        assertTrue(Regex("""if \(liberar\) pedirPinSempre\(""").containsMatchIn(s))
        assertTrue(Regex("""pedirPinSempre\([^\n]*gravar\("total"\)""").containsMatchIn(s))
    }

    /** Chave, segredo, link e código nunca entram no Registro nem voltam ao campo. */
    @Test fun segredoNaoVaiParaORegistro() {
        val proibido = Regex("""\b(chave|segredo|link|codigo|url|senha)\b""")
        for (arq in listOf("RemoteAccessOnTv.kt", "SofyAiOnTv.kt", "BackupOnTv.kt", "DiaryOnTv.kt", "HomeAssistantOnTv.kt")) {
            for (linha in fonte(arq).lines().filter { "PainelArmazem.registrar(" in it }) {
                // Só o que é código: sem os textos entre aspas (o "${...}" de dentro deles conta) e sem comentário.
                val chamada = linha.substringAfter("PainelArmazem.registrar(").substringBefore("//")
                val expr = Regex("""\$\{([^}]*)\}|\$(\w+)""").findAll(chamada).joinToString(" ") { it.value } + " " +
                    chamada.replace(Regex(""""[^"]*""""), "")
                assertFalse("$arq: $linha", proibido.containsMatchIn(expr.replace("RecuperacaoTv.digital(app)", "")))
            }
        }
        val remoto = fonte("RemoteAccessOnTv.kt")
        for (campo in listOf("tvp_ts_colar", "tvp_google_segredo)")) {
            val linha = remoto.lines().first { "textoNaTv(" in it && campo in it }
            assertTrue(linha, "senha = true" in linha)
        }
        assertTrue("senha = true" in fonte("SofyAiOnTv.kt").lines().first { "tvp_ia_chave), max" in it })
    }

    /** Cada recusa de levar para a TV nova tem a frase dela: se o texto do MudarDeTv mudar, a TV cairia no erro de rede. */
    @Test fun recusasDaMudancaSeguemOsTextosDoMudarDeTv() {
        val origem = fonte("MudarDeTv.kt") + fonte("PanelRoutes.kt")
        val corpo = fonte("BackupOnTv.kt").substringAfter("fun motivoDaMudanca(")
        val casos = Regex("""startsWith\("([^"]+)"\)|"([^"]+)" in motivo""").findAll(corpo).map { it.groupValues[1] + it.groupValues[2] }.toList()
        assertEquals(6, casos.size)
        for (c in casos) assertTrue("ninguém mais diz \"$c\"", "\"$c" in origem || c == "não está esperando" && c in origem)
    }

    /** Os textos novos existem nas 28 pastas de língua. */
    @Test fun textosNasVinteEOitoLinguas() {
        val res = File(CodeSource.repo, "app/src/main/res")
        val nome = Regex("""<string name="(tvp_\w+)"""")
        val porPasta = res.listFiles().orEmpty().map { File(it, "strings_tv_parity.xml") }.filter { it.isFile }
            .associate { f -> f.parentFile!!.name to nome.findAll(f.readText()).map { it.groupValues[1] }.toSet() }
        assertEquals(28, porPasta.size)
        for ((pasta, nomes) in porPasta) assertEquals(pasta, porPasta.getValue("values"), nomes)
    }
}
