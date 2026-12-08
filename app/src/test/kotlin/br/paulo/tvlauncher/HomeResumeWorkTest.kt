package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Avisos do armazenamento e serviços da volta moram em HomeResumeWork (refatoração G, 08/12/2026); o onResume só chama. */
class HomeResumeWorkTest {
    private val volta get() = CodeSource.file("HomeResumeWork.kt").readText()
    private val onResume get() = CodeSource.file("HomeResumePause.kt").readText().substringAfter("internal fun MainActivity.voltarAFrente()").substringBefore("internal fun MainActivity.sairDaFrente()")   // o corpo do onResume (HomeResumePause, 08/12/2026)

    @Test fun oOnResumeChamaAsPartesNoMesmoPonto() {
        val r = onResume
        for (x in listOf("AppStorage.ausentes(", "StorageMode.sugestao(", "Privilegio.religarAcessibilidade(this)",
                "avatarDaBolinha()", "Despertador.agendar(", "BackupAutomatico.talvezGravar(", "Dns.voltarAoAutomaticoSeQuebrado("))
            assertFalse("$x voltou ao onResume (vai em HomeResumeWork)", r.contains(x))
        assertEquals(1, Regex("""avisosDoArmazenamento\(\)""").findAll(r).count())
        assertEquals(1, Regex("""servicosAoVoltar\(\)""").findAll(r).count())
        // Mesma ordem de antes: avisos antes do som da cruz, serviços depois do vigia da internet e no fim.
        assertTrue(r.indexOf("recongelarPendentes()") < r.indexOf("avisosDoArmazenamento()"))
        assertTrue(r.indexOf("avisosDoArmazenamento()") < r.indexOf("SonsCruz.naFrente = true"))
        assertTrue(r.indexOf("avaliarSemInternet()") < r.indexOf("servicosAoVoltar()"))
        assertEquals("servicosAoVoltar() é a última linha do onResume", "",
            r.substringAfter("servicosAoVoltar()").substringBefore("\n}").substringAfter("\n", "").trim())
    }

    @Test fun asPartesGuardamAOrdemInterna() {
        val v = volta
        val ordem = listOf("Privilegio.religarAcessibilidade(this)", "Privilegio.vigiarServicoTeclas(this, \"home\")",
            "Privilegio.religarDepuracaoSemFio(this)", "filaApps.execute {", "avatarDaBolinha()", "Despertador.agendar(this)",
            "Rotinas.agendar(this)", "PainelFicha.aquecer(this)", "ComunidadeApps.talvezAtualizar(this)",
            "BackupAutomatico.talvezGravar(this)", "rede.execute { Dns.voltarAoAutomaticoSeQuebrado(this) }")
        val pos = ordem.map { v.indexOf(it) }
        assertTrue("faltou: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.all { it >= 0 })
        assertEquals(pos.sorted(), pos)
        assertTrue(v.indexOf("AppStorage.ausentes(this)") < v.indexOf("Fundo.rodar(\"StorageAdvice\")"))
    }
}
