package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.settings.CameraChoice.Problema
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraChoiceTest {
    @Test fun semCamerasESemEscolhaSoAvisa() {
        assertEquals(emptyList<String>(), CameraChoice.ids(emptyList(), ""))
        assertEquals(emptyList<String>(), CameraChoice.ids(null, ""))
        assertEquals(Problema.SEM_CAMERAS, CameraChoice.problema(emptyList()))
        assertEquals(Problema.FORA_DO_AR, CameraChoice.problema(null))
    }

    @Test fun cameraEscolhidaSempreTemNenhumaParaTirar() {
        // Câmera apagada no HA: a lista abre com Nenhuma e a escolhida, para poder desligar o fundo.
        assertEquals(listOf("", "camera.porta"), CameraChoice.ids(emptyList(), "camera.porta"))
        // HA fora do ar (a busca falhou): o mesmo, e o aviso diz que ele não respondeu (não que não tem câmeras).
        assertEquals(listOf("", "camera.porta"), CameraChoice.ids(null, "camera.porta"))
    }

    @Test fun listaNormal() {
        assertEquals(Problema.NENHUM, CameraChoice.problema(listOf("camera.sala")))
        assertEquals(listOf("", "camera.sala", "camera.porta"), CameraChoice.ids(listOf("camera.sala", "camera.porta"), ""))
        assertEquals(listOf("", "camera.sala", "camera.porta"), CameraChoice.ids(listOf("camera.sala", "camera.porta"), "camera.porta"))
        // A escolhida sumiu do HA, as outras continuam: fica no fim, para ver o que está valendo.
        assertEquals(listOf("", "camera.sala", "camera.velha"), CameraChoice.ids(listOf("camera.sala"), "camera.velha"))
    }
}
