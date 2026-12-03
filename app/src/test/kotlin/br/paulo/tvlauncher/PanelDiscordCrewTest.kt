package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Chamar a turma" (tela Jogos) só aparece com o webhook de um canal guardado, e a TV manda colar esse webhook no painel
 * web (turma_config_texto). Até 03/12/2026 o painel não tinha esse campo: a rota /api/extras/turma existia, mas nenhuma
 * página a chamava, e o botão nunca aparecia. Confere o cartão, as chamadas e que o webhook nunca volta para o campo.
 */
class PanelDiscordCrewTest {
    private fun folder(): File = listOf("src/main/assets/painel", "app/src/main/assets/painel").map(::File).first { it.isDirectory }
    private val html get() = File(folder(), "index.html").readText()
    private val extras get() = File(folder(), "extras.js").readText()

    @Test fun thePanelHasTheCrewCard() {
        for (id in listOf("cartaoTurmaDiscord", "formTurma", "idTurma", "webhookTurma", "turmaWebhookEstado", "btnTirarWebhookTurma", "statusTurma"))
            assertTrue("index.html sem id=\"$id\" (cartão da turma do Discord)", "id=\"$id\"" in html)
        // O cartão fica na página Casa e automações, que acorda "extras" (é lá que o carregarExtras busca a turma).
        val casa = html.substringAfter("<section id=\"abaCasa\"").substringBefore("</section>")
        assertTrue("o cartão da turma fica em Casa e automações", "id=\"cartaoTurmaDiscord\"" in casa)
    }

    @Test fun extrasLoadsAndSavesTheCrew() {
        assertTrue("extras.js não busca a turma", Regex("""chamar\('GET', '/api/extras/turma'\)""").containsMatchIn(extras))
        assertTrue("extras.js não guarda a turma", Regex("""chamar\('POST', '/api/extras/turma'""").containsMatchIn(extras))
        val carregar = extras.substringAfter("async function carregarExtras()").substringBefore("\n}")
        assertTrue("carregarExtras não chama carregarTurma", "carregarTurma()" in carregar)
    }

    /** O GET só diz se existe webhook: o campo nunca recebe nada vindo da TV (só é limpo). */
    @Test fun theWebhookIsNeverEchoedBack() {
        val atribuicoes = Regex("""\$\('webhookTurma'\)\.value\s*=\s*([^;]+);""").findAll(extras).map { it.groupValues[1].trim() }.toList()
        assertTrue("o campo do webhook é limpo depois de guardar", atribuicoes.isNotEmpty())
        assertTrue("o campo do webhook só pode receber '' (veio: $atribuicoes)", atribuicoes.all { it == "''" })
        val rota = CodeSource.file("PainelExtras.kt").readText().lines().filter { "rota == \"turma\"" in it || "TurmaDiscordTv.temWebhook" in it }
        assertTrue(rota.isNotEmpty())
        assertFalse("a rota da turma não pode devolver o webhook", rota.any { Regex("""put\("webhook",(?!\s*TurmaDiscordTv\.temWebhook\(app\)\))""").containsMatchIn(it) })
    }
}
