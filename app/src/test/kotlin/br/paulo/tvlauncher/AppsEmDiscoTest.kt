package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.AppsEmDisco
import br.paulo.tvlauncher.home.AppsEmDisco.Registro
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lista de apps da HOME em disco para a abertura a frio (Brainstorm 26/11/2026, item 27). */
class AppsEmDiscoTest {
    private val regs = listOf(
        Registro("com.netflix.ninja", "Netflix", "/data/app/x/base.apk|Main|0", 2, false, 1_700_000_000_000L),
        Registro("entrada:hdmi1", "HDMI 1", "", -1, true, 0L),
    )

    /** Entrada HDMI renomeada, outro pacote de ícones ou outro idioma: a chave muda e o item guardado não vale (caça 02/12/2026). */
    @Test fun chaveDaEntradaSegueNomeIconesEIdioma() {
        val k = br.paulo.tvlauncher.home.HomeAppLoader.entryKey("HDMI 1", "|0|false", "pt-BR")
        assertEquals(k, br.paulo.tvlauncher.home.HomeAppLoader.entryKey("HDMI 1", "|0|false", "pt-BR"))
        assertNotEquals(k, br.paulo.tvlauncher.home.HomeAppLoader.entryKey("PlayStation", "|0|false", "pt-BR"))
        assertNotEquals(k, br.paulo.tvlauncher.home.HomeAppLoader.entryKey("HDMI 1", "duo|0|false", "pt-BR"))
        assertNotEquals(k, br.paulo.tvlauncher.home.HomeAppLoader.entryKey("HDMI 1", "|0|false", "en-US"))
        assertNotEquals("", k)   // a chave velha do disco ("") nunca casa: a entrada é relida uma vez
    }

    @Test fun idaEVolta() {
        val t = AppsEmDisco.indice(regs, "BANNER", 474999, 2f)
        val i = AppsEmDisco.lerIndice(t, 474999, 2f)!!
        assertEquals("BANNER", i.estilo)
        assertEquals(regs, i.apps)
    }

    @Test fun ignoraOutraVersaoDensidadeOuLixo() {
        val t = AppsEmDisco.indice(regs, "BANNER", 474999, 2f)
        assertNull(AppsEmDisco.lerIndice(t, 475000, 2f))    // app atualizado: o desenho pode ter mudado
        assertNull(AppsEmDisco.lerIndice(t, 474999, 1.5f))  // outra tela: ícone do tamanho errado
        assertNull(AppsEmDisco.lerIndice("{", 474999, 2f))
        assertNull(AppsEmDisco.lerIndice(null, 474999, 2f))
        assertNull(AppsEmDisco.lerIndice(t.replace("\"formato\":${AppsEmDisco.FORMATO}", "\"formato\":99"), 474999, 2f))
    }

    @Test fun cruzEArquivoPorPacote() {
        val t = AppsEmDisco.indice(regs, "BANNER", 474999, 2f, setOf("com.netflix.ninja"))
        assertEquals(setOf("com.netflix.ninja"), AppsEmDisco.lerIndice(t, 474999, 2f)!!.comCruz)
        assertEquals("com.netflix.ninja.i.png", AppsEmDisco.arquivo("com.netflix.ninja", false))
        assertEquals("entrada_hdmi1.c.png", AppsEmDisco.arquivo("entrada:hdmi1", true))
    }

    @Test fun soGravaQuandoMuda() {
        val a = AppsEmDisco.assinatura(regs, "BANNER", setOf("com.netflix.ninja"))
        // Uso alguns minutos depois (mesma hora): não regrava a cada volta à HOME.
        val poucoDepois = regs.map { if (it.uso > 0) it.copy(uso = it.uso + 60_000) else it }
        assertEquals(a, AppsEmDisco.assinatura(poucoDepois, "BANNER", setOf("com.netflix.ninja")))
        assertNotEquals(a, AppsEmDisco.assinatura(regs, "REDONDO", setOf("com.netflix.ninja")))
        assertNotEquals(a, AppsEmDisco.assinatura(regs.take(1), "BANNER", setOf("com.netflix.ninja")))
        assertNotEquals(a, AppsEmDisco.assinatura(regs, "BANNER", emptySet()))
        assertNotEquals(a, AppsEmDisco.assinatura(listOf(regs[0].copy(chave = "novo.apk")) + regs[1], "BANNER", setOf("com.netflix.ninja")))
    }

    // Revisão 30/11/2026: este teste roda no testReleaseUnitTest (o AppsEmDiscoGravarTest, com Robolectric, só com -Ptelas).
    @Test fun trocaSoQuandoGravouDireito() {
        val dir = java.nio.file.Files.createTempDirectory("apps").toFile()
        try {
            val f = java.io.File(dir, "a.png").apply { writeText("velho") }
            var avisos = 0
            // Escrita que falha, que lança e que deixa arquivo vazio: o velho fica, o .tmp some, nada é avisado.
            for (escrever in listOf<(java.io.File) -> Boolean>({ false }, { error("disco") }, { it.writeText(""); true }, { it.writeText("meio"); false })) {
                assertTrue(runCatching { AppsEmDisco.trocarArquivo(dir, "a.png", escrever) { avisos++ } }.isFailure)
                assertEquals("velho", f.readText())
                assertFalse(java.io.File(dir, "a.png.tmp").exists())
            }
            assertEquals(0, avisos)
            AppsEmDisco.trocarArquivo(dir, "a.png", { it.writeText("novo"); true }) { avisos++ }
            assertEquals("novo", f.readText())
            assertEquals(1, avisos)
        } finally { dir.deleteRecursively() }
    }
}
