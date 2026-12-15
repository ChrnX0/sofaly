package br.paulo.onetv.celular

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * O controle nativo da TV (estudo global 20/11/2026, ideia 14).
 *
 * Por quê: o app abria numa lista de TVs e, para mexer na cruz, a pessoa entrava no painel e rolava até o Controle.
 * Para quê: o uso mais comum do celular (controlar a TV) fica a 1 toque, como no app do Google TV e no da Apple TV.
 * Como: uma área grande de deslizar (deslizar = setas, tocar = OK), vibração em cada tecla, Voltar/Início/⏯ embaixo,
 * os botões de volume do celular mudam o volume da TV, e o teclado do celular abre sozinho quando a TV pede texto
 * (ideia 15: o painel diz "pedeTexto"; perguntamos a cada 2 s só com esta tela aberta, sem gastar bateria fora dela).
 * A notificação e o bloco das Configurações rápidas (ideia 16) ficam em [ControleNotificacao] e [ControleBloco].
 */
class ControleActivity : Activity() {
    companion object {
        const val EXTRA_CHAVE = "chave"
        private const val PERGUNTAR_MS = 2_000L
        private const val TECLADO_ABERTO = "teclado_aberto"
        /** As 4 setas da área de deslizar como ações do leitor de tela: id da ação -> (nome falado, tecla). */
        private val ACOES_DA_AREA: Map<Int, Pair<Int, String>> = mapOf(
            R.id.acao_area_cima to (R.string.cel_ctrl_cima to "cima"),
            R.id.acao_area_baixo to (R.string.cel_ctrl_baixo to "baixo"),
            R.id.acao_area_esquerda to (R.string.cel_ctrl_esquerda to "esquerda"),
            R.id.acao_area_direita to (R.string.cel_ctrl_direita to "direita"))
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tv: Pareamento.Tv
    private lateinit var situacao: TextView
    /** "Usar fora de casa": só aparece em casa, enquanto este celular não tem as chaves do relay desta TV. */
    private lateinit var fora: TextView
    private lateinit var campo: EditText
    private var tecladoAberto = false
    private var abriuPainel = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Visual.atualizar(this)
        tv = Tvs.porChave(this, intent.getStringExtra(EXTRA_CHAVE)) ?: ApiTv.ultima(this) ?: run { finish(); return }
        if (!ApiTv.podeUsar(tv)) { abrirPainel(); finish(); return }
        ApiTv.lembrar(this, tv)
        window.statusBarColor = Visual.FUNDO; window.navigationBarColor = Visual.FUNDO
        setContentView(montar())
        // Recriada com o teclado aberto: volta aberto (o texto do campo o Android devolve pelo id).
        if (savedInstanceState?.getBoolean(TECLADO_ABERTO) == true) { tecladoAberto = true; campo.visibility = View.VISIBLE }
    }

    // Vieses rodada 3 (15/12/2026): a permissão de notificação (o controle na barra) era pedida ao ABRIR, antes de a pessoa
    // ver o controle funcionar; pedido sem contexto é negado mais, e o Android para de perguntar após 2 nãos. Agora pede
    // uma vez por abertura, logo depois da 1ª tecla que a TV aceitou (o valor já foi visto).
    private var pediuNotificacao = false
    private fun pedirNotificacaoDepoisDeUsar() {
        if (pediuNotificacao) return
        pediuNotificacao = true
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    // Só pergunta com a tela na frente (revisor 26/11: a resposta atrasada reagendava com o app fechado, e cada volta
    // somava outra cadeia de perguntas).
    private var ativo = false
    // Cada volta à tela começa uma rodada nova de perguntas. Uma resposta da rodada anterior que chega depois (o pedido
    // leva até 12 s fora de casa) não agenda mais nada: antes, ela abria uma 2ª fila de perguntas a cada 2 s.
    private var rodada = 0
    override fun onResume() { super.onResume(); ativo = true; rodada++; abriuPainel = false; ui.removeCallbacks(perguntar); ui.post(perguntar); ControleNotificacao.mostrar(this, tv) }
    override fun onPause() { ativo = false; ui.removeCallbacks(perguntar); super.onPause() }

    private fun dp(v: Int) = Visual.dp(this, v)

    /** Botão de uma linha só: a letra encolhe (de 17 a 12 sp) até caber, em vez de quebrar e cortar a 2ª linha. */
    private fun TextView.encolherAteCaber() =
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 12, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP)

    /**
     * Com letra grande do sistema (130% a 200%) a coluna de botões passa da altura de um celular pequeno; antes, o miolo
     * (deslizar/setas) era o que encolhia e a cruz ficava com botões de 30 dp. Agora a coluna rola e o miolo tem altura
     * mínima (teste de telas com letra do sistema, 09/12/2026).
     */
    private fun montar(): View = android.widget.ScrollView(this).apply {
        isFillViewport = true; setBackgroundColor(Visual.FUNDO); overScrollMode = View.OVER_SCROLL_NEVER
        addView(coluna(), android.widget.FrameLayout.LayoutParams(-1, -2))
    }

    private fun coluna(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(Visual.FUNDO)
        setPadding(dp(20), dp(24), dp(20), dp(20))
        // Cabeçalho: o nome da TV (Nunito, como na TV) e o painel completo à direita, como link discreto.
        val nome = Visual.texto(context, tv.nome.ifEmpty { tv.ip }, 24f, negrito = true, cabecalho = true)
        val linkApps = Visual.texto(context, getString(R.string.cel_ctrl_apps), 16f, Visual.TEXTO_2).apply {
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
            isClickable = true
            setOnClickListener { startActivity(Intent(this@ControleActivity, AppsActivity::class.java).putExtra(AppsActivity.EXTRA_CHAVE, Pareamento.chave(tv))) }
            Visual.comoBotao(this)
        }
        val linkPainel = Visual.texto(context, getString(R.string.cel_painel_completo), 16f, Visual.TEXTO_2).apply {
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, 0, 0)
            isClickable = true; setOnClickListener { abrirPainel() }
            Visual.comoBotao(this)
        }
        // Tela estreita ou letra grande: nome e dois links na mesma linha não cabem (a 320 dp com letra 200% o 2º link saía cortado
        // e o nome sumia). Aí o nome ocupa a linha e os links vêm abaixo (caça 10/12/2026, telas-celular pt-pequeno-20).
        val apertado = resources.configuration.fontScale >= 1.4f || resources.configuration.screenWidthDp < 360
        if (apertado) {
            addView(nome, LinearLayout.LayoutParams(-1, -2))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                linkApps.setPadding(0, 0, dp(8), 0)   // alinha com o nome, que agora está acima
                addView(linkApps); addView(linkPainel)
            })
        } else {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(nome, LinearLayout.LayoutParams(0, -2, 1f))
                addView(linkApps); addView(linkPainel)
            })
        }
        // Sem dica de gesto ("deslize para mover..."): dicas de controle saíram de tudo (Paulo, 26/11/2026). A linha fica
        // só para o estado (fora de casa, sem TV, recusou).
        situacao = Visual.texto(context, "", 15f, Visual.TEXTO_2).apply { setPadding(0, dp(4), 0, dp(12)) }
        addView(situacao)
        fora = Visual.texto(context, getString(R.string.cel_fora_link), 16f, Visual.TEXTO).apply {
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            isClickable = true; setOnClickListener { perguntarFora() }
            Visual.comoBotao(this)
        }
        addView(fora)
        centro = FrameLayout(context).apply { minimumHeight = dp(224) }   // 3 filas de botões de 56 dp + folgas
        addView(centro, LinearLayout.LayoutParams(-1, 0, 1f))
        campo = EditText(context).apply {
            id = R.id.controle_campo   // sem id o texto digitado se perdia ao recriar a tela (caça 02/12/2026)
            // A TV descarta texto acima de 500 caracteres (RelayPairing.comando): o campo nem deixa passar disso.
            filters = arrayOf(android.text.InputFilter.LengthFilter(500))
            visibility = View.GONE; hint = getString(R.string.cel_ctrl_digite); setSingleLine()
            setTextColor(Visual.TEXTO); setHintTextColor(Visual.TEXTO_2); textSize = 18f
            background = Visual.cartao(context); setPadding(dp(16), dp(14), dp(16), dp(14))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> mandarTexto(); true }
        }
        addView(campo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        // Fila de baixo: os 3 botões que não cabem num gesto. ⏯ é o principal (o único preenchido), como na TV.
        // Quatro botões numa fila: o recuo padrão (20 dp de cada lado) quebrava "Voltar" em duas linhas e cortava a
        // segunda num celular de 411 dp (teste de telas do celular, 02/12/2026). Recuo menor e sempre uma linha só.
        // Com letra grande ou tela estreita nem a letra mínima cabe em 1/4 da largura ("Voltar" quebrava a 320 dp com
        // letra 200%): aí são duas filas de dois (caça 10/12/2026).
        fun TextView.fila() = apply { setPadding(dp(4), 0, dp(4), 0); maxLines = 1; encolherAteCaber() } // isSingleLine NÃO: ele troca o minHeight de 56 dp por 1 linha
        val bVoltar = Visual.botao(context, getString(R.string.cel_ctrl_voltar), primario = false) { tecla("voltar") }.fila()
        val bInicio = Visual.botao(context, getString(R.string.cel_ctrl_inicio), primario = false) { tecla("inicio") }.fila()
        // Símbolos sem texto: o leitor de tela precisa do nome (revisor 26/11).
        val bPlay = Visual.botao(context, "⏯\uFE0E") { tecla("play") }.fila().apply { contentDescription = getString(R.string.cel_ctrl_play) }
        val bTeclado = Visual.botao(context, "⌨\uFE0E", primario = false) { mostrarTeclado(!tecladoAberto) }.fila()
            .apply { contentDescription = getString(R.string.cel_ctrl_digite) }
        fun filaDe(vararg bs: TextView) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            bs.forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < bs.size - 1) marginEnd = dp(8) })
            }
        }
        if (apertado) {
            addView(filaDe(bVoltar, bInicio), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            addView(filaDe(bPlay, bTeclado), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        } else {
            addView(filaDe(bVoltar, bInicio, bPlay, bTeclado), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        // Voltar e adiantar o vídeo (a TV já aceita; o painel web tem): quem assiste do sofá não acha o controle de verdade.
        // « e », como no painel (passe de design 03/12/2026): ⏪/⏩ viravam emoji laranja, e o laranja é só da marca e da
        // seleção. O \uFE0E pede a forma de texto (traço branco) do ⏯ e do ⌨, que alguns celulares pintam como emoji.
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Visual.botao(context, "«", primario = false) { tecla(ControleTeclas.RETROCEDER) }
                .apply { contentDescription = getString(R.string.cel_ctrl_retroceder) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            addView(Visual.botao(context, "»", primario = false) { tecla(ControleTeclas.AVANCAR) }
                .apply { contentDescription = getString(R.string.cel_ctrl_avancar) }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            fun lp() = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
            // "Vol −" e "Vol +" são curtos para caber; o leitor de tela fala o nome inteiro, traduzido (o sinal − e a sigla "Vol" saíam iguais em todas as línguas).
            addView(Visual.botao(context, getString(R.string.cel_ctrl_vol_menos), primario = false) { tecla("volume-") }
                .apply { contentDescription = getString(R.string.cel_ctrl_vol_menos_fala) }, lp())
            addView(Visual.botao(context, getString(R.string.cel_ctrl_mudo), primario = false) { tecla("mudo") }, lp())
            addView(Visual.botao(context, getString(R.string.cel_ctrl_vol_mais), primario = false) { tecla("volume+") }
                .apply { contentDescription = getString(R.string.cel_ctrl_vol_mais_fala) }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Ligar e dormir a TV (os dois rivais têm) e o botão que troca entre deslizar e setas (ControleModo).
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            fun lp() = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
            // Uma linha e recuo curto, como a fila de 4 (teste de telas em alemão, 02/12/2026: "Einschalten" quebrava em
            // "Einschalt/en" e a 2ª linha saía cortada no pé da tela).
            fun TextView.fila() = apply { setPadding(dp(4), 0, dp(4), 0); maxLines = 1; encolherAteCaber() }
            addView(Visual.botao(context, getString(R.string.cel_ctrl_ligar), primario = false) { tecla(ControleTeclas.LIGAR) }.fila(), lp())
            addView(Visual.botao(context, getString(R.string.cel_ctrl_dormir), primario = false) { tecla(ControleTeclas.DORMIR) }.fila(), lp())
            botaoModo = Visual.botao(context, "", primario = false) { trocarModo() }.fila()
            addView(botaoModo, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Transmitir o que toca para outra TV da casa (03/12/2026): uma linha só, igual ao painel web.
        addView(Visual.botao(context, getString(R.string.cel_cast_botao), primario = false) {
            startActivity(Intent(this@ControleActivity, TransmitirActivity::class.java).putExtra(TransmitirActivity.EXTRA_CHAVE, Pareamento.chave(tv)))
        }.apply { maxLines = 1; setPadding(dp(4), 0, dp(4), 0); encolherAteCaber() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Primeiro uso (caça 15/12/2026): com uma TV só o app abre direto aqui e a lista, onde fica o "Ler o QR da TV", ficava
        // escondida atrás do Voltar. Sem ação na Intent o atalho da lista não dispara: ela aparece.
        addView(Visual.botao(context, getString(R.string.cel_outra_tv), primario = false) {
            startActivity(Intent(this@ControleActivity, TvsActivity::class.java))
        }.apply { maxLines = 1; setPadding(dp(4), 0, dp(4), 0); encolherAteCaber() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        mostrarModo()   // por último: precisa do botaoModo já criado
    }

    private lateinit var centro: FrameLayout
    private lateinit var botaoModo: TextView
    private var modo = ControleModo.DESLIZAR

    private fun trocarModo() {
        modo = modo.outro()
        getSharedPreferences("controle", MODE_PRIVATE).edit().putString("modo", modo.name).apply()
        mostrarModo()
    }

    /** Põe no meio a área de deslizar ou a cruz de setas, e no botão o nome do OUTRO modo (o que o toque vai trazer). */
    private fun mostrarModo() {
        if (!modoLido) { modo = ControleModo.ler(getSharedPreferences("controle", MODE_PRIVATE).getString("modo", null)); modoLido = true }
        centro.removeAllViews()
        centro.addView(if (modo == ControleModo.DESLIZAR) areaDeslizar() else cruzDeSetas(), FrameLayout.LayoutParams(-1, -1))
        botaoModo.text = getString(if (modo == ControleModo.DESLIZAR) R.string.cel_ctrl_setas else R.string.cel_ctrl_deslizar)
    }
    private var modoLido = false

    /** A cruz: grandes, um toque por seta (a tecla repete se a pessoa tocar de novo), OK no meio. */
    private fun cruzDeSetas(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = Visual.cartao(context); setPadding(dp(12), dp(12), dp(12), dp(12))
        fun botao(simbolo: String, descricao: Int, nome: String, principal: Boolean = false) =
            Visual.botao(context, simbolo, primario = principal) { tecla(nome) }
                .apply { contentDescription = getString(descricao); textSize = 28f; minHeight = dp(56) }
        fun linha(a: View?, b: View?, c: View?) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            for (v in listOf(a, b, c)) addView(v ?: View(context), LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
        addView(linha(null, botao("▲", R.string.cel_ctrl_cima, "cima"), null), LinearLayout.LayoutParams(-1, 0, 1f))
        addView(linha(botao("◀", R.string.cel_ctrl_esquerda, "esquerda"), botao("●", R.string.cel_ctrl_selecionar, "ok", true),
            botao("▶", R.string.cel_ctrl_direita, "direita")), LinearLayout.LayoutParams(-1, 0, 1f))
        addView(linha(null, botao("▼", R.string.cel_ctrl_baixo, "baixo"), null), LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** A área de deslizar: um cartão grande. Deslizar para um lado = a seta daquele lado; tocar = OK; segurar = Menu. */
    private fun areaDeslizar(): View = FrameLayout(this).apply {
        background = Visual.cartao(context)
        contentDescription = getString(R.string.cel_ctrl_area)
        // Sem texto no meio ("deslize ou toque aqui" era dica de gesto, e dicas saíram de tudo: Paulo, 26/11/2026). No lugar,
        // como o trackpad do controle da Apple TV e do Google TV: um círculo claro aparece sob o dedo e some, e é ele que
        // mostra que a área responde. O nome continua para o leitor de tela (contentDescription acima).
        val marca = View(context).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Visual.TEXTO)
            }
            alpha = 0f; isClickable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(marca, FrameLayout.LayoutParams(dp(56), dp(56)))
        fun mostrarMarca(x: Float, y: Float, ate: Float) {
            marca.animate().cancel()
            marca.x = x - dp(28); marca.y = y - dp(28)
            marca.alpha = ate; marca.scaleX = 1f; marca.scaleY = 1f
        }
        val gestos = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { tecla("ok", this@apply); return true }
            override fun onLongPress(e: MotionEvent) { tecla("menu", this@apply) }
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = b.x - (a?.x ?: b.x); val dy = b.y - (a?.y ?: b.y)
                if (abs(dx) < dp(24) && abs(dy) < dp(24)) return false
                tecla(if (abs(dx) > abs(dy)) (if (dx > 0) "direita" else "esquerda") else (if (dy > 0) "baixo" else "cima"), this@apply)
                return true
            }
        })
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.parent?.requestDisallowInterceptTouchEvent(true); mostrarMarca(e.x, e.y, 0.18f) }
                MotionEvent.ACTION_MOVE -> { marca.x = e.x - dp(28); marca.y = e.y - dp(28) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    marca.animate().alpha(0f).scaleX(1.4f).scaleY(1.4f).setDuration(220).start()
            }
            if (e.action == MotionEvent.ACTION_UP) v.performClick()
            gestos.onTouchEvent(e)
        }
        // Com o leitor de tela ligado, o TalkBack toma o deslizar e o segurar para ele: a área ficava muda ("Deslize ou
        // toque aqui" e nada acontecia). Cada gesto vira uma ação do leitor (menu de ações / dois toques), que manda a
        // mesma tecla do gesto (Sofy, 09/12/2026).
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, getString(R.string.cel_ctrl_selecionar)))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, getString(R.string.cel_ctrl_menu)))
                for ((id, par) in ACOES_DA_AREA) info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, getString(par.first)))
            }
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val nome = when (action) {
                    AccessibilityNodeInfo.ACTION_CLICK -> "ok"
                    AccessibilityNodeInfo.ACTION_LONG_CLICK -> "menu"
                    else -> ACOES_DA_AREA[action]?.second
                } ?: return super.performAccessibilityAction(host, action, args)
                tecla(nome, host)
                return true
            }
        }
    }

    /** Uma tecla: vibra na hora (resposta do dedo) e manda em segundo plano; erro aparece na linha de situação. */
    private fun tecla(nome: String, origem: View? = null, depois: (() -> Unit)? = null) {
        (origem ?: window.decorView).performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        ApiTv.emOrdem {
            val r = try { ApiTv.tecla(tv, nome) } finally { depois?.invoke() }
            ui.post { tratar(r.codigo) }
        }
    }

    /** A linha de situação mostra um erro (sem TV, entrar, recusou...) que a próxima resposta boa da TV deve apagar. */
    private var erroNaLinha = false
    /** Quando o erro apareceu: só uma pergunta que COMEÇOU depois dele pode apagá-lo (uma já no ar vê o estado de antes). */
    private var erroEm = 0L

    private fun tratar(codigo: Int) {
        erroNaLinha = codigo !in 200..299
        if (erroNaLinha) erroEm = System.nanoTime()
        when (codigo) {
            202 -> situacao.dizer(getString(R.string.cel_ctrl_fora))   // foi pelo relay (fora de casa): ApiTv.pelaCaixa
            in 200..299 -> { situacao.dizer(""); oferecerFora(codigo); if (ativo) pedirNotificacaoDepoisDeUsar() }
            401 -> entrarPrimeiro()
            0, ApiTv.DEMOROU -> situacao.dizer(getString(R.string.cel_ctrl_sem_tv))
            ApiTv.CERTIFICADO_TROCOU -> situacao.dizer(getString(R.string.cel_ctrl_cert_novo))
            else -> situacao.dizer(getString(R.string.cel_ctrl_recusou))
        }
    }

    /**
     * Em casa e sem as chaves do relay: mostra o link e, na primeira vez com esta TV, já pergunta (27/11/2026). Antes o
     * PIN que libera o uso pela internet só era pedido se a pessoa achasse sozinha algo no painel que pedisse o PIN.
     */
    private fun oferecerFora(codigo: Int) {
        val oferecer = ApiTv.deveOferecerFora(codigo, ApiTv.podeUsar(tv), RelayCelular.tv(this, tv) != null)
        fora.visibility = if (oferecer) View.VISIBLE else View.GONE
        if (oferecer && !ForaDeCasa.jaPerguntou(this, tv)) perguntarFora()
    }

    /** A janela do PIN de fora de casa: fechada em onDestroy, senão a recriação (tema claro/escuro) a deixava vazar. */
    private var janelaFora: android.app.Dialog? = null

    private fun perguntarFora() {
        janelaFora = ForaDeCasa.perguntar(this, tv) {
            fora.visibility = View.GONE
            situacao.dizer(getString(R.string.cel_fora_pronto))
        }
    }

    /** Sem sessão (nunca entrou ou passou 30 min sem uso): o painel abre para o PIN, e o controle volta a valer. */
    private fun entrarPrimeiro() {
        situacao.dizer(getString(R.string.cel_ctrl_entrar))
        if (!abriuPainel) { abriuPainel = true; abrirPainel() }
    }

    private fun abrirPainel() = startActivity(Intent(this, PainelActivity::class.java)
        .putExtra(PainelActivity.EXTRA_IP, tv.ip).putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv)))

    private fun mostrarTeclado(abrir: Boolean) {
        tecladoAberto = abrir
        campo.visibility = if (abrir) View.VISIBLE else View.GONE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (abrir) { campo.requestFocus(); imm.showSoftInput(campo, InputMethodManager.SHOW_IMPLICIT) }
        else imm.hideSoftInputFromWindow(campo.windowToken, 0)
    }

    private fun mandarTexto() {
        val t = campo.text.toString()
        if (t.isEmpty()) return
        campo.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        ApiTv.emOrdem {
            val r = ApiTv.texto(tv, t)
            if (r.codigo in 200..299) ApiTv.tecla(tv, "entrar")
            ui.post { tratar(r.codigo); if (r.codigo in 200..299) campo.setText("") }
        }
    }

    /** A cada 2 s, com a tela aberta: a TV está pedindo texto? Abre o teclado uma vez por pedido (e vibra). */
    private val perguntar = object : Runnable {
        private var pediaAntes = false
        override fun run() {
            val minha = rodada
            val inicio = System.nanoTime()
            ApiTv.emSegundoPlano {
                val r = ApiTv.estado(tv)
                // Sessão caiu: com a chave de aparelho, entra de novo sem PIN antes de abrir o painel.
                val semSessao = r.codigo == 200 && r.json?.optBoolean("logado") == false
                val voltou = semSessao && ApiTv.reentrar(tv)
                if (r.codigo == 200) r.json?.optString("aparelho")?.let { Tvs.renomear(applicationContext, tv, it) }   // caça 27/11
                if (r.codigo == 200) Visual.guardarLook(applicationContext, r.json?.optString("visual"))   // tema da TV (28/11/2026)
                ui.post {
                    if (isFinishing || !ativo || minha != rodada) return@post
                    if (semSessao && !voltou) { entrarPrimeiro(); return@post }
                    if (!semSessao) oferecerFora(r.codigo)
                    // Caça 09/12/2026: "Entre no painel" / "sem TV" ficava na tela depois de a pessoa entrar (ou a TV voltar)
                    // até a próxima tecla; a pergunta de 2 s já sabe que a TV respondeu e está logada.
                    if (r.codigo == 200 && !semSessao && erroNaLinha && inicio > erroEm) { situacao.dizer(""); erroNaLinha = false }
                    val pede = r.json?.optBoolean("pedeTexto") == true
                    if (pede && !pediaAntes) { window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); mostrarTeclado(true) }
                    if (!pede && pediaAntes && campo.text.isEmpty()) mostrarTeclado(false)
                    pediaAntes = pede
                    ui.postDelayed(this, PERGUNTAR_MS)
                }
            }
        }
    }

    /** Teclas de volume já na fila ou a caminho da TV. */
    private val volumeNoAr = java.util.concurrent.atomic.AtomicInteger(0)

    /** Botões de volume do celular = volume da TV (como no painel). */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val sobe = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (sobe || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            // Segurado: só repete quando o volume anterior já chegou (ControleTeclas.mandaVolume, caça 02/12/2026).
            if (e.action == KeyEvent.ACTION_DOWN && ControleTeclas.mandaVolume(e.repeatCount, volumeNoAr.get())) {
                volumeNoAr.incrementAndGet()
                tecla(Pareamento.teclaDoVolume(sobe), depois = { volumeNoAr.decrementAndGet() })
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        estado.putBoolean(TECLADO_ABERTO, tecladoAberto)
    }

    override fun onDestroy() { ui.removeCallbacksAndMessages(null); janelaFora?.dismiss(); janelaFora = null; super.onDestroy() }
}
