package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.PowerManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import br.paulo.tvlauncher.family.Recado
import br.paulo.tvlauncher.resources.R
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWindowManagerImpl

/**
 * O aviso por cima da tela mostra o texto INTEIRO (Revisão, 24/12/2026, foto na Sala: "Recado (enviado às 19:34) ·
 * recado de teste D…" e "Bate com… A lista só deixa u…"). Mede a janela de verdade, como o Android a mede.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pt-sw540dp-w960dp-h540dp-large-land-television-xhdpi")
class NoticeFullTextTest {
    class Servico : AccessibilityService() {
        override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private var antesServico: (() -> AccessibilityService?)? = null
    private lateinit var servico: Servico

    @Before fun prepara() {
        antesServico = TvAccessibility.source
        servico = Robolectric.buildService(Servico::class.java).get()
        TvAccessibility.source = { servico }
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(true)
    }

    @After fun restaura() {
        fechar()
        TvAccessibility.source = antesServico
    }

    private fun fechar() {
        AvisoTv.teclaVoltar(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
    }

    private fun janela(): View? = Shadow.extract<ShadowWindowManagerImpl>(servico.getSystemService(WindowManager::class.java)).views.lastOrNull()

    private fun textos(v: View): List<TextView> =
        (if (v is TextView) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { textos(g.getChildAt(it)) } } ?: emptyList())

    /** Mostra o aviso e devolve a janela já medida pelo Android. */
    private fun mostrar(titulo: String, texto: String, segundos: Int = 30, visto: String? = null): View {
        AvisoTv.mostrar(app, titulo, texto, segundos, som = false, guardarSeApagada = false, historico = false, vistoId = visto)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        return janela()!!.also(::medirComoATv)
    }

    /**
     * O Robolectric abre toda janela com a tela inteira à disposição. Na TV, uma janela WRAP_CONTENT é medida primeiro na
     * largura padrão de diálogo do Android (config_prefDialogWidth: 440 dp numa tela de 960x540 dp) e fica nela se nenhuma
     * view disser que não coube (ViewRootImpl.measureHierarchy). É a regra que cortava o recado na Sala.
     */
    private fun medirComoATv(v: View) {
        if (v.layoutParams.width != WindowManager.LayoutParams.WRAP_CONTENT) return
        val r = v.resources
        val padrao = r.getDimensionPixelSize(r.getIdentifier("config_prefDialogWidth", "dimen", "android"))
        assertEquals("a largura de diálogo desta TV", (440 * r.displayMetrics.density).toInt(), padrao)
        v.forceLayout()
        v.measure(View.MeasureSpec.makeMeasureSpec(padrao, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(r.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST))
        if (v.measuredWidthAndState and View.MEASURED_STATE_TOO_SMALL == 0) v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    /** Nenhuma linha com reticências, nenhuma letra depois da última linha visível, e a janela inteira dentro da tela. */
    private fun conferirInteiro(v: View, rotulo: String) {
        foto(v, rotulo)
        for (t in textos(v)) {
            val l = t.layout
            val cortadas = (0 until l.lineCount).sumOf { l.getEllipsisCount(it) }
            assertEquals("$rotulo: letras cortadas em \"${t.text}\" (${v.width}x${v.height} px, ${l.lineCount} linhas)", 0, cortadas)
            assertEquals("$rotulo: sobrou texto fora: \"${t.text}\"", t.text.length, l.getLineEnd(l.lineCount - 1))
            assertTrue("$rotulo: o texto não cabe na altura", l.height <= t.height - t.compoundPaddingTop - t.compoundPaddingBottom)
            assertTrue("$rotulo: linha mais larga que o texto", (0 until l.lineCount).all { l.getLineMax(it) <= l.width + 1f })
        }
        val tela = v.resources.displayMetrics
        val y = (v.layoutParams as WindowManager.LayoutParams).y
        assertTrue("$rotulo: passa do topo da tela (${v.height} + $y > ${tela.heightPixels})", v.height + y <= tela.heightPixels)
    }

    private fun foto(v: View, rotulo: String) {
        val pasta = System.getenv("NOTICE_PHOTOS") ?: return
        val m = v.resources.displayMetrics; val p = v.layoutParams as WindowManager.LayoutParams
        val b = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(Color.rgb(74, 82, 78))
        val rtl = v.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        c.translate(if (rtl) p.x.toFloat() else (m.widthPixels - v.width - p.x).toFloat(), (m.heightPixels - v.height - p.y).toFloat())
        v.draw(c)
        File(pasta).mkdirs(); File(pasta, "$rotulo.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Os dois avisos cortados na Sala: o recado que esperou a TV ligar e a gravação que bate com outra. */
    private fun osDoisDaFoto(rotulo: String) {
        val recado = mostrar(app.getString(R.string.av_enviado_as, app.getString(R.string.pg_recado), "19:34"), "recado de teste DOIS")
        foto(recado, "$rotulo-recado"); fechar()
        val conflito = mostrar(app.getString(R.string.grv_nao_agendou),
            app.getString(R.string.grv_conflito_agenda, "Jornal Nacional: edição especial", "Globo São Paulo HD", "19:30"))
        foto(conflito, "$rotulo-conflito"); fechar()
        conferirInteiro(recado, "$rotulo-recado"); conferirInteiro(conflito, "$rotulo-conflito")
    }

    @Test fun portugues() = osDoisDaFoto("pt")

    /** As línguas de frase mais comprida do app (alemão, grego, russo) e a de escrita da direita para a esquerda. */
    @Test @Config(qualifiers = "de-sw540dp-w960dp-h540dp-large-land-television-xhdpi") fun alemao() = osDoisDaFoto("de")
    @Test @Config(qualifiers = "el-sw540dp-w960dp-h540dp-large-land-television-xhdpi") fun grego() = osDoisDaFoto("el")
    @Test @Config(qualifiers = "ru-sw540dp-w960dp-h540dp-large-land-television-xhdpi") fun russo() = osDoisDaFoto("ru")
    @Test @Config(qualifiers = "ar-ldrtl-sw540dp-w960dp-h540dp-large-land-television-xhdpi") fun arabe() = osDoisDaFoto("ar")

    /** Letra do sistema em 130% (a maior das Configurações da TV), também na língua longa e com o maior recado que o painel aceita. */
    @Test @Config(fontScale = 1.3f) fun portuguesComLetraGrande() { osDoisDaFoto("pt-letra130"); recadoNoLimite("pt-letra130") }
    @Test @Config(qualifiers = "el-sw540dp-w960dp-h540dp-large-land-television-xhdpi", fontScale = 1.3f)
    fun gregoComLetraGrande() { osDoisDaFoto("el-letra130"); recadoNoLimite("el-letra130") }

    @Test fun recadoNoLimiteDoPainel() = recadoNoLimite("pt")

    private fun recadoNoLimite(rotulo: String) {
        val t = "Cheguei mais tarde hoje, a janta está no forno. ".repeat(5).take(Recado.MAX_CARACTERES).trim()
        assertEquals(t, Recado.limpar(t))
        conferirInteiro(mostrar(app.getString(R.string.av_enviado_as, app.getString(R.string.pg_recado), "19:34"), t, visto = "x"), "$rotulo-limite")
    }

    /** Recado escrito em linhas separadas: antes virava uma linha só e perdia o fim. */
    @Test fun recadoEmDuasLinhas() {
        val v = mostrar("Recado", "Comprar pão, leite e café\nBuscar a Ana na escola às cinco")
        conferirInteiro(v, "pt-duas-linhas")
        assertTrue("as linhas do recado ficam separadas", textos(v).first().layout.lineCount >= 2)
    }

    /** Aviso curto continua a pílula de uma linha, e o comprido não passa de metade da tela. */
    @Test fun oCurtoContinuaPilulaEOCompridoNaoTapaOFilme() {
        val curto = mostrar("Despertador", "salvo"); conferirInteiro(curto, "pt-curto")
        assertEquals(1, textos(curto).first().layout.lineCount)
        assertEquals((40 * curto.resources.displayMetrics.density).toInt(), curto.height); fechar()
        val comprido = mostrar("Recado", "Cheguei mais tarde hoje, a janta está no forno. ".repeat(3).trim())
        assertTrue("${comprido.width}", comprido.width <= comprido.resources.displayMetrics.widthPixels / 2 + 1)
    }

    /** Com foto e texto no limite, a foto cede espaço: o texto continua inteiro e nada sai da tela. */
    @Test @Config(fontScale = 1.3f) fun comFotoOTextoTambemApareceInteiro() {
        val foto = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 150, 90)) }
        val t = "Cheguei mais tarde hoje, a janta está no forno. ".repeat(5).take(Recado.MAX_CARACTERES).trim()
        AvisoTv.mostrar(app, "Recado", t, 30, som = false, guardarSeApagada = false, historico = false, imagem = foto)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        val v = janela()!!.also(::medirComoATv)
        conferirInteiro(v, "pt-letra130-foto")
    }

    /** O texto inteiro precisa de tempo para ser lido: 5 s bastam para uma frase curta, não para o recado no limite. */
    @Test fun oAvisoCompridoFicaOTempoDeLer() {
        mostrar("Recado", "Cheguei mais tarde hoje, a janta está no forno. ".repeat(4).trim(), segundos = 5)
        ShadowLooper.idleMainLooper(8, TimeUnit.SECONDS)
        assertTrue("sumiu antes de dar para ler", janela() != null)
        ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS)
        assertTrue("não some mais", janela() == null)
        mostrar("Despertador", "salvo", segundos = 5)
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS)
        assertTrue("o curto continua com o tempo pedido", janela() == null)
    }
}
