package br.paulo.tvlauncher

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Pergunta por cima da tela no cartão do sistema de design (12/11/2026, passada na TV: a busca de Filmes ainda abria a
 * caixa cinza do Android com campo branco e borda laranja). Faz o papel do AlertDialog.Builder com a mesma forma de
 * usar (título, texto, campo, botões), para trocar as perguntas que sobraram sem reescrever cada uma:
 * cartão [Estilo.CARTAO], título [Estilo.Papel.TITULO], texto em LEGENDA, botões em pílula ([Estilo.botao]) com o
 * seguro (Cancelar) à esquerda e o foco nele, e os campos de texto no mesmo estilo das Configurações.
 */
class CaixaTv(private val ctx: Context, @Suppress("UNUSED_PARAMETER") tema: Int = 0) {
    private var titulo: CharSequence? = null
    private var mensagem: CharSequence? = null
    private var corpo: View? = null
    private var positivo: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>? = null
    private var negativo: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>? = null
    private var neutro: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>? = null
    private var aoCancelar: (() -> Unit)? = null
    private var aoFechar: (() -> Unit)? = null
    private var enterConfirma = true

    fun setTitle(t: CharSequence?) = apply { titulo = t }
    fun setTitle(id: Int) = apply { titulo = ctx.getString(id) }
    fun setMessage(m: CharSequence?) = apply { mensagem = m }
    fun setMessage(id: Int) = apply { mensagem = ctx.getString(id) }
    fun setView(v: View) = apply { corpo = v }
    fun setPositiveButton(t: CharSequence, f: ((DialogInterface, Int) -> Unit)?) = apply { positivo = t to f }
    fun setPositiveButton(id: Int, f: ((DialogInterface, Int) -> Unit)?) = setPositiveButton(ctx.getString(id), f)
    fun setNegativeButton(t: CharSequence, f: ((DialogInterface, Int) -> Unit)?) = apply { negativo = t to f }
    fun setNegativeButton(id: Int, f: ((DialogInterface, Int) -> Unit)?) = setNegativeButton(ctx.getString(id), f)
    fun setNeutralButton(t: CharSequence, f: ((DialogInterface, Int) -> Unit)?) = apply { neutro = t to f }
    fun setOnCancelListener(f: (DialogInterface) -> Unit) = apply { aoCancelar = { f(janela!!) } }
    fun setOnDismissListener(f: (DialogInterface) -> Unit) = apply { aoFechar = { f(janela!!) } }

    /**
     * Enter no campo = botão de ação ([CampoTv.enterConfirma]) já vem ligado. Desligar só onde o OK tem de vir do controle
     * físico (PinNaTela com soControle): lá o Enter do teclado apenas leva o foco ao OK.
     */
    fun enterConfirma(sim: Boolean) = apply { enterConfirma = sim }

    private var janela: Janela? = null

    /** O Dialog pronto. getButton(BUTTON_*) devolve a pílula, como no AlertDialog. */
    class Janela(ctx: Context) : JanelaTv(ctx) {
        internal val botoes = HashMap<Int, TextView>()
        fun getButton(qual: Int): TextView? = botoes[qual]
    }

    fun create(): Janela {
        val d = Janela(ctx)
        janela = d
        val cartao = Cartao(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPaddingRelative(dp(Estilo.E3 + 8), dp(Estilo.E3 + 8), dp(Estilo.E3 + 8), dp(Estilo.E3 + 8))
            background = Estilo.fundo(ctx, Estilo.CARTAO, Estilo.RAIO, Estilo.VIDRO_BORDA)
        }
        titulo?.let { cartao.addView(Estilo.texto(ctx, Estilo.Papel.TITULO, it).apply { textSize = 22f }) }
        mensagem?.takeIf { it.isNotEmpty() }?.let {
            // Texto longo (diário, resultado de teste) rola dentro do cartão em vez de empurrar os botões para fora.
            // Com teto de altura: sem ele a lista longa (Internet por app) espremia a fileira de botões e o "OK" sumia
            // (teste 100%, Sala, 23/11/2026).
            val teto = (ctx.resources.displayMetrics.heightPixels * 0.55f).toInt()
            cartao.addView(object : ScrollView(ctx) {
                override fun onMeasure(w: Int, h: Int) =
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(teto, MeasureSpec.AT_MOST))
                // Texto maior que o teto: o D-pad precisa alcançar a rolagem (de cima dos botões), senão o fim some.
                // Texto que cabe não vira parada de foco à toa.
                override fun onLayout(mudou: Boolean, l: Int, t: Int, r: Int, b: Int) {
                    super.onLayout(mudou, l, t, r, b)
                    isFocusable = getChildAt(0).height > height
                }
            }.apply {
                isVerticalScrollBarEnabled = false
                addView(Estilo.texto(ctx, Estilo.Papel.LEGENDA, it).apply { textSize = 18f; setLineSpacing(0f, 1.25f) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E1 + 4) })
        }
        val campos = ArrayList<EditText>()
        corpo?.let { v ->
            (v.parent as? ViewGroup)?.removeView(v)
            estilizarCampos(v, campos)
            // Com campo, o corpo rola: o peso 1 com altura do conteúdo só ENCOLHE quando o cartão não cabe (teclado aberto).
            val conteudo = if (campos.isEmpty() || temRolagem(v)) v else ScrollView(ctx).apply {
                isVerticalScrollBarEnabled = false; isFocusable = false   // não é parada do controle; quem rola é o foco dos campos
                addView(v, ViewGroup.LayoutParams(-1, -2))
            }
            cartao.addView(conteudo, LinearLayout.LayoutParams(-1, -2, if (conteudo is ScrollView && campos.isNotEmpty()) 1f else 0f)
                .apply { topMargin = dp(Estilo.E2) })
        }
        // Ordem do Estilo.dialogo: o seguro à esquerda (Cancelar), o neutro no meio, a ação à direita.
        val linha = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; clipChildren = false }
        fun botao(par: Pair<CharSequence, ((DialogInterface, Int) -> Unit)?>?, qual: Int, primario: Boolean) {
            par ?: return
            val b = Estilo.botao(ctx, par.first.toString(), primario)
            b.setOnClickListener { d.dismiss(); par.second?.invoke(d, qual) }
            linha.addView(b, LinearLayout.LayoutParams(-2, -2).apply { if (linha.childCount > 0) marginStart = dp(Estilo.E2) })
            d.botoes[qual] = b
        }
        botao(negativo, DialogInterface.BUTTON_NEGATIVE, false)
        botao(neutro, DialogInterface.BUTTON_NEUTRAL, false)
        botao(positivo, DialogInterface.BUTTON_POSITIVE, true)
        if (linha.childCount > 0) cartao.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E3) })

        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(cartao)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            setLayout(dp(640), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        if (campos.isNotEmpty()) {
            caberAcimaDoTeclado(d, cartao)
            if (enterConfirma && positivo != null) CampoTv.enterConfirma(campos, d)
        }
        aoCancelar?.let { f -> d.setOnCancelListener { f() } }
        aoFechar?.let { f -> d.setOnDismissListener { f() } }
        // Sem campo, o foco começa no botão seguro; com campo, quem chama põe o foco nele (setOnShowListener).
        if (corpo == null) d.setOnShowListener { (d.botoes[DialogInterface.BUTTON_NEGATIVE] ?: d.botoes.values.firstOrNull())?.requestFocus() }
        return d
    }

    fun show(): Janela = create().also { it.show() }

    private fun dp(v: Int) = Estilo.dp(ctx, v)

    /** O cartão, com um teto de altura opcional ([teto] em px; 0 = sem teto). */
    private class Cartao(ctx: Context) : LinearLayout(ctx) {
        var teto = 0
            set(v) { if (field != v) { field = v; requestLayout() } }
        override fun onMeasure(w: Int, h: Int) {
            val cabe = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(h)
            super.onMeasure(w, if (teto in 1 until cabe) MeasureSpec.makeMeasureSpec(teto, MeasureSpec.AT_MOST) else h)
        }
    }

    /**
     * Teclado aberto: o Android centra a caixa na área livre, mas não a encolhe; a de dois campos (CEP e número) ficava com
     * os botões embaixo do teclado (Sala, 22/12/2026). Aqui o cartão perde exatamente o pedaço coberto e os campos rolam.
     * O teto fica até o teclado fechar: solto antes, o cartão cresceria e seria coberto de novo, sem parar.
     */
    private fun caberAcimaDoTeclado(d: Janela, cartao: Cartao) {
        // Sem isto o corpo rolável faria o Android trocar sozinho para "resize", que põe margem por conta própria.
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        if (android.os.Build.VERSION.SDK_INT < 30) return   // antes do Android 11 o sistema não diz a altura do teclado
        val raiz = d.window?.decorView ?: return
        val tela = ctx.resources.displayMetrics.heightPixels
        var noAlto = false
        // A altura da janela SEM teto. Medida só com o teto solto: o teto encolhe a janela, e tirar o teclado da janela já
        // encolhida fazia a caixa encolher de novo a cada aviso repetido (22/12/2026).
        var inteira = 0
        fun lugar(gravidade: Int, y: Int) { d.window?.let { w -> w.attributes = w.attributes.apply { gravity = gravidade; this.y = y } } }
        // Teclado aberto que não diz a altura: a caixa vai para o alto e cabe na parte que os teclados deixam livre.
        val subir = Runnable {
            val pos = IntArray(2).also { raiz.getLocationOnScreen(it) }
            if (d.isShowing && TecladoSemAltura.cobre(pos[1], raiz.height, tela)) {
                noAlto = true
                lugar(Gravity.TOP or Gravity.CENTER_HORIZONTAL, dp(TecladoSemAltura.MARGEM_DP))
                cartao.teto = TecladoSemAltura.teto(tela, dp(TecladoSemAltura.MARGEM_DP))
            }
        }
        // Na raiz da janela, e não no cartão: o Android gasta os recuos antes de eles chegarem ao conteúdo.
        raiz.setOnApplyWindowInsetsListener { v, insets ->
            val teclado = android.view.WindowInsets.Type.ime()
            val coberto = insets.getInsets(teclado).bottom
            v.removeCallbacks(subir)
            if (v.height > 0 && (inteira == 0 || cartao.teto == 0 && !v.isLayoutRequested)) inteira = v.height
            when {
                !insets.isVisible(teclado) -> {
                    cartao.teto = 0
                    if (noAlto) { noAlto = false; lugar(Gravity.CENTER, 0) }
                }
                coberto > 0 && inteira > coberto -> cartao.teto = inteira - coberto
                coberto > 0 && v.height == 0 -> v.post { v.requestApplyInsets() }   // teclado chegou antes da 1ª medida
                // Zero também aparece por um instante enquanto o teclado comum abre: espera a altura de verdade antes de mexer.
                coberto == 0 && !noAlto -> v.postDelayed(subir, TecladoSemAltura.ESPERA_MS)
            }
            v.onApplyWindowInsets(insets)   // o que a raiz já fazia
        }
    }

    private fun temRolagem(v: View): Boolean =
        v is ScrollView || v is ViewGroup && (0 until v.childCount).any { temRolagem(v.getChildAt(it)) }

    /** Campos de texto no padrão das Configurações: superfície escura, fio claro e borda branca no foco. Junta-os em [campos]. */
    private fun estilizarCampos(v: View, campos: MutableList<EditText>) {
        if (v is EditText) {
            campos += v
            val normal = Estilo.fundo(ctx, Estilo.SUPERFICIE_ALTA, Estilo.RAIO_PEQUENO)
            val focado = Estilo.fundo(ctx, Estilo.SUPERFICIE_ALTA, Estilo.RAIO_PEQUENO, Estilo.FOCO, 2)
            v.background = if (v.isFocused) focado else normal
            v.setTextColor(Estilo.TEXTO)
            v.setHintTextColor(Estilo.TEXTO_2)
            v.textSize = 18f
            v.setPaddingRelative(dp(Estilo.E2), dp(Estilo.E1 + 4), dp(Estilo.E2), dp(Estilo.E1 + 4))
            val antes = v.onFocusChangeListener
            v.setOnFocusChangeListener { c, f -> c.background = if (f) focado else normal; antes?.onFocusChange(c, f) }
            if (v.inputType == InputType.TYPE_NULL) v.inputType = InputType.TYPE_CLASS_TEXT
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) estilizarCampos(v.getChildAt(i), campos)
        if (v is TextView && v !is EditText) v.setTextColor(Estilo.TEXTO_2)
    }
}
