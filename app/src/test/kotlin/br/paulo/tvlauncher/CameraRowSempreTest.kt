package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A linha "Câmera da casa como fundo" do Ajuste fino aparece mesmo sem o Home Assistant ligado (comparação com os
 * rivais, 02/12/2026: o Projectivy mostra câmera de fundo e quem não sabe que o Sofaly também faz, não procura).
 * Sem o HA, OK abre a tela da Casa; só a campainha continua escondida até o HA estar ligado.
 */
class CameraRowSempreTest {
    private val src = CodeSource.file("FineTuneActivity.kt").readText()

    @Test fun linhaDaCameraNaoDependeDoHomeAssistant() {
        val i = src.indexOf("Ajuste(R.string.bg_camera,")
        assertTrue("linha da câmera não achada", i > 0)
        val antes = src.substring(maxOf(0, i - 200), i)
        assertFalse("a linha da câmera voltou a ficar dentro do if do HA", antes.contains("if (CasaHA.configurado(this)) listOf("))
        assertTrue(src.contains("CasaActivity::class.java"))
        assertTrue(src.contains("R.string.bg_camera_sem_ha"))
    }

    @Test fun campainhaSoComHomeAssistant() {
        val i = src.indexOf("Ajuste(R.string.bg_campainha,")
        assertTrue(src.substring(maxOf(0, i - 80), i).contains("if (CasaHA.configurado(this)) listOf("))
    }

    @Test fun listaVaziaAvisa() {
        assertTrue(src.contains("R.string.bg_camera_vazia"))
    }
}
