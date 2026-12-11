package br.paulo.tvlauncher.observer

import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import br.paulo.tvlauncher.Fundo

/**
 * Abertura a frio, parte 5 (11/12/2026). Porquê: no 1º quadro da HOME a thread principal fica ~80 ms parada em
 * `HardwareRenderer.setStopped` (amostras da Sala, v495545), esperando a RenderThread, que só começa a preparar a GPU
 * (contexto EGL, cache de shaders, superfície) quando a janela ganha a superfície, já perto de 360 ms. Para quê: o 1º
 * quadro sair antes, sem mudar nada do que se vê. Como: logo no onCreate do app um [HardwareRenderer] de 1×1 pixel
 * desenha uma vez numa superfície fora da tela ([ImageReader]); a RenderThread é uma só por processo, então o contexto
 * que ela monta aqui é o mesmo que a janela da HOME usa depois. Quem espera o desenho é uma tarefa do [Fundo], não a
 * thread principal; o renderizador de mentira só é solto depois do 1º quadro ([AfterFirstFrame]), para o contexto não
 * ser desmontado entre um e outro. Liga com: [ColdOpenDefer] (parte "gpu" do A/B) e [StartupTrace] (marcas
 * "gpu_aquecer" e "gpu_aquecida": quanto a GPU levou para ficar pronta).
 */
object RenderWarmUp {
    /** Só no processo principal (o que desenha a HOME), no começo do onCreate do app. */
    fun start() {
        if (!ColdOpenDefer.ligada("gpu")) return
        // Nos testes JVM (Robolectric) não há GPU: o desenho de mentira poderia esperar para sempre numa tarefa do Fundo.
        if (android.os.Build.FINGERPRINT == "robolectric") return
        Fundo.rodar("gpu-aquecer") { aquecer() }
    }

    private fun aquecer() {
        StartupTrace.marcar("gpu_aquecer")
        var leitor: ImageReader? = null
        var r: HardwareRenderer? = null
        try {
            leitor = ImageReader.newInstance(1, 1, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
            val no = RenderNode("aquecer").apply {
                setPosition(0, 0, 1, 1)
                beginRecording().drawColor(Color.TRANSPARENT)
                endRecording()
            }
            r = HardwareRenderer().apply {
                setContentRoot(no)
                setSurface(leitor.surface)
            }
            // Espera o desenho acabar na RenderThread: a marca diz quando a GPU ficou pronta.
            r.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            StartupTrace.marcar("gpu_aquecida")
        } catch (e: Throwable) {
            StartupTrace.marcar("gpu_falhou")
        } finally {
            val rr = r
            val ll = leitor
            AfterFirstFrame.run(3_000L) {
                runCatching { rr?.destroy() }
                runCatching { ll?.close() }
            }
        }
    }
}
