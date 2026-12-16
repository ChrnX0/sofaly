package br.paulo.onetv.celular

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControleModoTest {
    @Test fun alternaEntreOsDoisModos() {
        assertEquals(ControleModo.SETAS, ControleModo.DESLIZAR.outro())
        assertEquals(ControleModo.DESLIZAR, ControleModo.SETAS.outro())
    }

    @Test fun lixoOuVazioVoltaParaDeslizar() {
        assertEquals(ControleModo.DESLIZAR, ControleModo.ler(null))
        assertEquals(ControleModo.DESLIZAR, ControleModo.ler(""))
        assertEquals(ControleModo.DESLIZAR, ControleModo.ler("outra"))
        assertEquals(ControleModo.SETAS, ControleModo.ler("SETAS"))
    }

    // Caça 02/12/2026: segurar o volume do celular enfileirava ~20 teclas por segundo para a TV.
    @Test fun volumeSeguradoSoRepeteQuandoOAnteriorChegou() {
        assertTrue("toque novo vai sempre", ControleTeclas.mandaVolume(0, 3))
        assertTrue(ControleTeclas.mandaVolume(5, 0))
        assertFalse("repetição com outro a caminho: descarta", ControleTeclas.mandaVolume(5, 1))
    }

    /** Cada tecla nova do app precisa existir na lista que a TV aceita, senão o botão apanha 400 sem ninguém ver. */
    @Test fun teclasExistemNoPainelDaTv() {
        val caminho = "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PainelControle.kt"
        val fonte = listOf(File("../$caminho"), File(caminho)).first { it.isFile }.readText()
        val bloco = fonte.substringAfter("val TECLAS = mapOf(").substringBefore("\n    )")
        val nomes = Regex(""""([a-z+_-]+)" to \d+""").findAll(bloco).map { it.groupValues[1] }.toSet()
        for (t in ControleTeclas.TODAS) assertTrue("a TV não conhece a tecla $t", t in nomes)
    }

    @Test fun cadaTextoNovoTemTraducaoEmTodasAsLinguasDoApp() {
        val chaves = listOf("cel_ctrl_ligar", "cel_ctrl_dormir", "cel_ctrl_setas", "cel_ctrl_deslizar", "cel_ctrl_cima",
            "cel_ctrl_baixo", "cel_ctrl_esquerda", "cel_ctrl_direita", "cel_ctrl_selecionar", "cel_ctrl_retroceder", "cel_ctrl_avancar",
            "cel_ctrl_mais", "cel_ctrl_grupo_volume", "cel_ctrl_grupo_midia", "cel_ctrl_grupo_canal", "cel_ctrl_canal_mais_fala",
            "cel_ctrl_canal_menos_fala", "cel_ctrl_grupo_entrada", "cel_ctrl_entrada", "cel_ctrl_grupo_energia", "cel_ctrl_ao_vivo",
            "cel_hoje_botao", "cel_hoje_continuar", "cel_hoje_agenda", "cel_hoje_apps", "cel_hoje_dia_todo", "cel_hoje_vazio", "cel_hoje_abriu", "cel_hoje_nao_abriu",
            "cel_ctrl_faltam", "cel_ctrl_pausar", "cel_ctrl_continuar", "cel_ctrl_anterior", "cel_ctrl_proxima")
        val res = listOf(File("src/main/res"), File("celular/src/main/res")).first { it.isDirectory }
        val pastas = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") && File(f, "strings.xml").isFile }!!
        assertTrue(pastas.size >= 15)
        for (p in pastas) { val t = File(p, "strings.xml").readText(); for (c in chaves) assertTrue("${p.name} sem $c", "name=\"$c\"" in t) }
    }
}
