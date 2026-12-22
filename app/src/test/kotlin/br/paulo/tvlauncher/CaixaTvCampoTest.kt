package br.paulo.tvlauncher

import android.app.Activity
import android.content.DialogInterface
import android.graphics.Insets
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * Digitar numa pergunta da TV (Sala, 22/12/2026), na peça comum a todas as telas ([CaixaTv]):
 * - Enter no teclado ia para "Cancelar" nas telas que esqueceram de ligar o atalho: agora a caixa liga sozinha;
 * - com o teclado aberto, a caixa de dois campos ficava com os botões cobertos: agora ela encolhe e os campos rolam.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class CaixaTvCampoTest {
    private lateinit var controle: ActivityController<Activity>
    private lateinit var tela: Activity
    private var confirmou = 0

    @Before fun preparar() { controle = Robolectric.buildActivity(Activity::class.java).setup(); tela = controle.get(); confirmou = 0 }
    @After fun fechar() { controle.pause().stop().destroy(); ShadowLooper.idleMainLooper() }

    private fun campo(tipo: Int = InputType.TYPE_CLASS_TEXT) = EditText(tela).apply { inputType = tipo; isFocusableInTouchMode = true }

    private fun abrir(vararg campos: View, ajuste: CaixaTv.() -> Unit = {}): CaixaTv.Janela {
        val corpo = LinearLayout(tela).apply { orientation = LinearLayout.VERTICAL; campos.forEach { addView(it) } }
        return CaixaTv(tela).setTitle("Título").setView(corpo).setNegativeButton("Cancelar", null)
            .setPositiveButton("OK") { _, _ -> confirmou++ }.apply(ajuste).show().also { ShadowLooper.idleMainLooper() }
    }

    private fun enter(c: View) {
        c.requestFocus()
        c.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        c.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        ShadowLooper.idleMainLooper()
    }

    @Test fun enterConfirmaSemATelaPedir() {
        val c = campo(); val d = abrir(c)
        enter(c)
        assertEquals("Enter aperta o OK uma vez", 1, confirmou)
        assertFalse(d.isShowing)
    }

    @Test fun teclaDoTecladoDaTvTambemConfirma() {
        val c = campo(); abrir(c)
        assertEquals(EditorInfo.IME_ACTION_DONE, c.imeOptions and EditorInfo.IME_MASK_ACTION)
        c.onEditorAction(EditorInfo.IME_ACTION_DONE)
        assertEquals(1, confirmou)
    }

    @Test fun comDoisCamposEnterPassaAoProximoEDepoisConfirma() {
        val cep = campo(); val numero = campo(InputType.TYPE_CLASS_NUMBER); val d = abrir(cep, numero)
        assertEquals(EditorInfo.IME_ACTION_NEXT, cep.imeOptions and EditorInfo.IME_MASK_ACTION)
        enter(cep)
        assertTrue("foi para o número", numero.isFocused); assertEquals(0, confirmou); assertTrue(d.isShowing)
        enter(numero)
        assertEquals(1, confirmou)
    }

    @Test fun campoEscondidoNaoSeguraOEnter() {
        val a = campo(); val b = campo().apply { visibility = View.GONE }; abrir(a, b)
        enter(a)
        assertEquals(1, confirmou)
    }

    @Test fun variasLinhasContinuaQuebrandoLinha() {
        val c = campo(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE); val d = abrir(c)
        enter(c)
        assertEquals(0, confirmou); assertTrue(d.isShowing)
    }

    /** PIN que só o controle físico confirma: o Enter do teclado não aperta o OK. */
    @Test fun desligadoOEnterNaoConfirma() {
        val c = campo(); val d = abrir(c) { enterConfirma(false) }
        enter(c)
        assertEquals(0, confirmou); assertTrue(d.isShowing)
    }

    @Test fun aLupaDaBuscaContinua() {
        val c = campo().apply { imeOptions = EditorInfo.IME_ACTION_SEARCH }; abrir(c)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, c.imeOptions and EditorInfo.IME_MASK_ACTION)
        c.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        assertEquals(1, confirmou)
    }

    // ---- teclado por cima da caixa

    private fun dp(v: Int) = (v * tela.resources.displayMetrics.density).toInt()
    private fun medir(raiz: View) {
        raiz.measure(View.MeasureSpec.makeMeasureSpec(dp(640), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dp(540), View.MeasureSpec.AT_MOST))
        raiz.layout(0, 0, raiz.measuredWidth, raiz.measuredHeight)
    }
    private var recuos: WindowInsets? = null
    private fun teclado(raiz: View, altura: Int, aberto: Boolean = altura > 0) {
        if (recuos == null) repetirRecuos(raiz)
        recuos = WindowInsets.Builder().setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, altura))
            .setVisible(WindowInsets.Type.ime(), aberto).build()
        raiz.dispatchApplyWindowInsets(recuos)
        medir(raiz)
    }
    /**
     * Na TV todo aviso de recuos repete o estado do teclado; o Robolectric diz "fechado" a cada mudança da janela.
     * Aqui a caixa recebe sempre o último estado que o teste pôs.
     */
    private fun repetirRecuos(raiz: View) {
        val daCaixa = ReflectionHelpers.getField<View.OnApplyWindowInsetsListener>(
            ReflectionHelpers.callInstanceMethod<Any>(raiz, "getListenerInfo"), "mOnApplyWindowInsetsListener")
        raiz.setOnApplyWindowInsetsListener { v, _ -> daCaixa.onApplyWindowInsets(v, recuos!!) }
    }
    private fun fundo(v: View, raiz: View): Int {
        var y = v.height; var x: View = v
        while (x !== raiz) { y += x.top - (x.parent as View).scrollY; x = x.parent as ViewGroup }
        return y
    }

    @Test fun comTecladoOsBotoesFicamAcimaDele() {
        val d = abrir(campo(), campo(), campo())
        val raiz = d.window!!.decorView; val ok = d.getButton(DialogInterface.BUTTON_POSITIVE)!!
        medir(raiz)
        val inteira = raiz.height; val altura = ok.height
        val coberto = dp(90)
        assertTrue("sem o conserto o OK estaria coberto", fundo(ok, raiz) > inteira - coberto)
        teclado(raiz, coberto)
        assertTrue("OK acaba em ${fundo(ok, raiz)}, o teclado começa em ${inteira - coberto}", fundo(ok, raiz) <= inteira - coberto)
        assertEquals("o botão não é espremido", altura, ok.height)
        teclado(raiz, 0)
        assertEquals("fechado o teclado, volta ao tamanho", inteira, raiz.height)
    }

    /** A TV repete os recuos com o teclado aberto: a caixa não pode encolher de novo a cada vez. */
    @Test fun recuosRepetidosNaoEncolhemDeNovo() {
        val d = abrir(campo(), campo(), campo())
        val raiz = d.window!!.decorView
        medir(raiz)
        val inteira = raiz.height; val coberto = dp(90)
        teclado(raiz, coberto)
        val primeira = raiz.height
        repeat(3) { teclado(raiz, coberto) }
        assertEquals("mesma altura depois de repetir", primeira, raiz.height)
        teclado(raiz, 0)
        assertEquals(inteira, raiz.height)
    }

    // ---- teclado numérico do Google: aberto, mas com altura zero

    /** Onde a janela está na tela (o Robolectric não põe a caixa no centro sozinho). */
    private fun porEm(raiz: View, topo: Int) =
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(raiz, "mAttachInfo"), "mWindowTop", topo)
    private fun esperar(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun tecladoSemAlturaLevaACaixaParaOAlto() {
        val d = abrir(campo(InputType.TYPE_CLASS_NUMBER), campo(), campo())
        val raiz = d.window!!.decorView; medir(raiz)
        val inteira = raiz.height; val tela = this.tela.resources.displayMetrics.heightPixels
        teclado(raiz, 0, aberto = true)
        esperar(TecladoSemAltura.ESPERA_MS - 50)   // o quadro que os recuos pedem roda aqui e repõe a posição da janela
        assertEquals("não mexe antes de o teclado comum ter tempo de dizer a altura", Gravity.CENTER, d.window!!.attributes.gravity)
        porEm(raiz, (tela - inteira) / 2)
        esperar(50)
        val lugar = d.window!!.attributes
        assertEquals(Gravity.TOP or Gravity.CENTER_HORIZONTAL, lugar.gravity)
        medir(raiz)
        assertTrue("a caixa acaba em ${lugar.y + raiz.height}, o teclado medido começa em ${tela * 602 / 1080}", lugar.y + raiz.height <= tela * 602 / 1080)
        teclado(raiz, 0)
        assertEquals("fechado o teclado, volta ao meio", Gravity.CENTER, d.window!!.attributes.gravity)
        assertEquals(0, d.window!!.attributes.y)
        assertEquals("e ao tamanho", inteira, raiz.height)
    }

    @Test fun alturaQueChegaLogoDepoisCancelaASubida() {
        val d = abrir(campo(), campo(), campo())
        val raiz = d.window!!.decorView; medir(raiz)
        teclado(raiz, 0, aberto = true)
        teclado(raiz, dp(90))
        esperar(TecladoSemAltura.ESPERA_MS - 50); porEm(raiz, (tela.resources.displayMetrics.heightPixels - raiz.height) / 2); esperar(100)
        assertEquals(Gravity.CENTER, d.window!!.attributes.gravity)
    }

    /** Os números medidos na Sala (tela de 1080): a caixa do endereço, 255 a 825, e o teclado a partir de 602. */
    @Test fun contaDoTecladoSemAltura() {
        assertTrue(TecladoSemAltura.cobre(255, 570, 1080))
        assertFalse("já acima do teclado comum", TecladoSemAltura.cobre(30, 570, 1080))
        assertFalse("ainda sem medida", TecladoSemAltura.cobre(0, 0, 1080))
        val margem = 16
        assertTrue("a caixa do endereço cabe inteira", TecladoSemAltura.teto(1080, margem) >= 570)
        assertTrue(margem + TecladoSemAltura.teto(1080, margem) <= 602)
    }
}
