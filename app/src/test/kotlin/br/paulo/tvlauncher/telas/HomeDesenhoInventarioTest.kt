package br.paulo.tvlauncher.telas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * O que a HOME desenha num quadro inteiro (07/12/2026, fluidez na Sala). Na TV cada quadro custa ~7 ms fixos na
 * RenderThread, até quando só um ícone de 44x44 px muda (Perfetto de 02/12, defeitos/home-lenta): o tempo não segue a
 * área, segue as operações. O trace mostrou 2 traços com estêncil e ~7 traços pelo atlas por quadro: são desenhos
 * vetoriais (drawPath), que a placa de vídeo refaz do zero em todo quadro, num passe a mais.
 *
 * Este teste abre a HOME, desenha a janela inteira num Canvas que conta as operações e diz quem pediu cada uma (a
 * primeira classe nossa na pilha). Relatório em app/build/home-desenho.txt. Por enquanto só conta: os tetos entram
 * com a correção, medida na Sala.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class HomeDesenhoInventarioTest {

    private val proxyAntes = listOf("https.proxyHost", "https.proxyPort", "http.proxyHost", "http.proxyPort").associateWith { System.getProperty(it) }

    @After fun soltar() { for ((k, v) in proxyAntes) if (v == null) System.clearProperty(k) else System.setProperty(k, v) }

    /** Conta cada operação por tipo e por quem pediu. */
    class Contador(b: Bitmap) : Canvas(b) {
        val porTipo = sortedMapOf<String, Int>()
        val porQuem = sortedMapOf<String, Int>()

        private fun quem(): String {
            val f = Throwable().stackTrace.firstOrNull { it.className.startsWith("br.paulo") && !it.className.contains(".telas.") }
            return f?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "(android)"
        }

        private fun conta(tipo: String) {
            porTipo.merge(tipo, 1, Int::plus)
            porQuem.merge("$tipo <- ${quem()}", 1, Int::plus)
        }

        override fun drawPath(path: Path, paint: Paint) { conta(if (paint.pathEffect != null) "drawPath+efeito" else "drawPath"); super.drawPath(path, paint) }
        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) { conta("drawRoundRect"); super.drawRoundRect(rect, rx, ry, paint) }
        override fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, paint: Paint) { conta("drawRoundRect"); super.drawRoundRect(l, t, r, b, rx, ry, paint) }
        override fun drawArc(oval: RectF, s: Float, w: Float, c: Boolean, paint: Paint) { conta("drawArc"); super.drawArc(oval, s, w, c, paint) }
        override fun drawCircle(cx: Float, cy: Float, r: Float, paint: Paint) { conta("drawCircle"); super.drawCircle(cx, cy, r, paint) }
        override fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, paint: Paint) { conta("drawLine"); super.drawLine(x0, y0, x1, y1, paint) }
        override fun saveLayer(bounds: RectF?, paint: Paint?): Int { conta("saveLayer"); return super.saveLayer(bounds, paint) }
        override fun saveLayer(l: Float, t: Float, r: Float, b: Float, paint: Paint?): Int { conta("saveLayer"); return super.saveLayer(l, t, r, b, paint) }
        override fun saveLayerAlpha(bounds: RectF?, alpha: Int): Int { conta("saveLayerAlpha"); return super.saveLayerAlpha(bounds, alpha) }
        override fun saveLayerAlpha(l: Float, t: Float, r: Float, b: Float, alpha: Int): Int { conta("saveLayerAlpha"); return super.saveLayerAlpha(l, t, r, b, alpha) }
        override fun drawBitmap(bitmap: Bitmap, src: android.graphics.Rect?, dst: RectF, paint: Paint?) { conta("drawBitmap"); super.drawBitmap(bitmap, src, dst, paint) }
        override fun drawBitmap(bitmap: Bitmap, src: android.graphics.Rect?, dst: android.graphics.Rect, paint: Paint?) { conta("drawBitmap"); super.drawBitmap(bitmap, src, dst, paint) }
        override fun drawBitmap(bitmap: Bitmap, l: Float, t: Float, paint: Paint?) { conta("drawBitmap"); super.drawBitmap(bitmap, l, t, paint) }
        override fun drawBitmap(bitmap: Bitmap, m: android.graphics.Matrix, paint: Paint?) { conta("drawBitmap"); super.drawBitmap(bitmap, m, paint) }
        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) { conta(if (paint.shadowLayerRadius > 0f) "texto+sombra" else "texto"); super.drawText(text, start, end, x, y, paint) }
        override fun drawText(text: String, x: Float, y: Float, paint: Paint) { conta(if (paint.shadowLayerRadius > 0f) "texto+sombra" else "texto"); super.drawText(text, x, y, paint) }
        override fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, paint: Paint) { conta(if (paint.shadowLayerRadius > 0f) "texto+sombra" else "texto"); super.drawText(text, start, end, x, y, paint) }
        override fun drawTextRun(text: CharSequence, start: Int, end: Int, cs: Int, ce: Int, x: Float, y: Float, rtl: Boolean, paint: Paint) { conta(if (paint.shadowLayerRadius > 0f) "texto+sombra" else "texto"); super.drawTextRun(text, start, end, cs, ce, x, y, rtl, paint) }
        override fun drawRect(rect: RectF, paint: Paint) { conta("drawRect"); super.drawRect(rect, paint) }
        override fun drawRect(l: Float, t: Float, r: Float, b: Float, paint: Paint) { conta("drawRect"); super.drawRect(l, t, r, b, paint) }
        override fun drawPaint(paint: Paint) { conta("drawPaint"); super.drawPaint(paint) }
    }

    @Test fun inventarioDeUmQuadro() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.weather.ClimaMet.esquecerCache()
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        System.setProperty("http.proxyHost", "127.0.0.1"); System.setProperty("http.proxyPort", "9")
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(RuntimeEnvironment.getApplication(), false)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        val ate = System.currentTimeMillis() + 8000
        while (a.focoInicialNaTv && System.currentTimeMillis() < ate) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) }
        ShadowLooper.idleMainLooper(3000, TimeUnit.MILLISECONDS)

        val raiz: View = a.window.decorView
        val c = Contador(br.paulo.tvlauncher.image.Images.create("teste/HomeDesenhoInventario", raiz.width, raiz.height, Bitmap.Config.ARGB_8888))
        raiz.draw(c)

        val vistas = mutableListOf<View>()
        fun andar(v: View) { if (v.visibility == View.VISIBLE) { vistas += v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i)) } }
        andar(raiz)
        val texto = buildString {
            appendLine("HOME ${raiz.width}x${raiz.height}, views visíveis ${vistas.size}, com elevation ${vistas.count { it.elevation + it.translationZ > 0f }}, " +
                "clipToOutline ${vistas.count { it.clipToOutline }}, camada ${vistas.count { it.layerType != View.LAYER_TYPE_NONE }}")
            // Na placa de vídeo, view com alpha < 1 que se sobrepõe (hasOverlappingRendering) e sem camada própria é
            // desenhada fora da tela e colada de volta em todo quadro ("alpha caused saveLayer", #714).
            appendLine("-- alpha com camada fora da tela (alpha < 1, hasOverlappingRendering, sem layerType)")
            vistas.filter { (it.alpha < 1f || it.transitionAlpha < 1f) && it.layerType == View.LAYER_TYPE_NONE }
                .forEach { v -> appendLine("${v.javaClass.name.substringAfterLast('.')} ${v.width}x${v.height} alpha=${"%.2f".format(v.alpha)} transicao=${"%.2f".format(v.transitionAlpha)} sobrepoe=${v.hasOverlappingRendering()} pai=${(v.parent as? View)?.javaClass?.simpleName}") }
            appendLine("-- por tipo")
            c.porTipo.forEach { (k, v) -> appendLine("$v\t$k") }
            appendLine("-- por quem pediu")
            c.porQuem.entries.sortedByDescending { it.value }.forEach { (k, v) -> appendLine("$v\t$k") }
        }
        File("build").mkdirs(); File("build/home-desenho.txt").writeText(texto)
        println(texto)
    }
}
