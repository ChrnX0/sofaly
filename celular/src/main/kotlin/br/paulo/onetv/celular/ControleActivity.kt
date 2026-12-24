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
import br.paulo.tvlauncher.optText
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
        private const val CHAVE_ABERTA = "chave_aberta"
        /** As 4 setas da área de deslizar como ações do leitor de tela: id da ação -> (nome falado, tecla). */
        private val ACOES_DA_AREA: Map<Int, Pair<Int, String>> = mapOf(
            R.id.acao_area_cima to (R.string.cel_ctrl_cima to "cima"),
            R.id.acao_area_baixo to (R.string.cel_ctrl_baixo to "baixo"),
            R.id.acao_area_esquerda to (R.string.cel_ctrl_esquerda to "esquerda"),
            R.id.acao_area_direita to (R.string.cel_ctrl_direita to "direita"))
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tv: Pareamento.Tv
    private lateinit var nome: TextView
    private lateinit var situacao: TextView
    /** "Usar fora de casa": só aparece em casa, enquanto este celular não tem as chaves do relay desta TV. */
    private lateinit var fora: TextView
    private lateinit var campo: EditText
    private var tecladoAberto = false
    private var abriuPainel = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Visual.atualizar(this)
        // A TV salva no estado vem antes: a tela pode ter trocado de TV (onNewIntent) desde a Intent original.
        tv = Tvs.porChave(this, savedInstanceState?.getString(CHAVE_ABERTA)) ?: tvDa(intent) ?: run { finish(); return }
        if (!ApiTv.podeUsar(tv)) { abrirPainel(); finish(); return }
        ApiTv.lembrar(this, tv)
        window.statusBarColor = Visual.FUNDO; window.navigationBarColor = Visual.FUNDO
        setContentView(montar())
        // Recriada com o teclado aberto: volta aberto (o texto do campo o Android devolve pelo id).
        if (savedInstanceState?.getBoolean(TECLADO_ABERTO) == true) { tecladoAberto = true; campo.visibility = View.VISIBLE }
    }

    /** A TV que a Intent pede; sem nenhuma (o bloco das Configurações rápidas), a última usada. */
    private fun tvDa(i: Intent): Pareamento.Tv? = Tvs.porChave(this, i.getStringExtra(EXTRA_CHAVE)) ?: ApiTv.ultima(this)

    /**
     * Notificação ou bloco tocados com um controle já aberto (singleTop): se for outra TV, a tela se refaz para ela. Antes a
     * Intent era ignorada e a pessoa mexia na TV errada (24/12/2026).
     */
    override fun onNewIntent(nova: Intent) {
        super.onNewIntent(nova)
        setIntent(nova)
        val outra = tvDa(nova) ?: return
        if (Pareamento.chave(outra) == Pareamento.chave(tv)) return
        tv = outra
        // O campo tem id e volta preenchido depois do recreate(): o rascunho para uma TV ia parar na outra.
        campo.setText("")
        recreate()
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
    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        // Enquanto outra tela estava na frente a TV pode ter sido esquecida, renomeada ou mudado de IP (24/12/2026).
        tv = Tvs.atual(this, tv) ?: run { finish(); return }
        nome.text = tv.nome.ifEmpty { tv.ip }
        ativo = true; rodada++; abriuPainel = false
        ui.removeCallbacks(perguntar); ui.post(perguntar)
        // A TV desta tela é a última usada e a da notificação: as duas sempre juntas.
        ApiTv.lembrar(this, tv)
        ControleNotificacao.mostrar(this, tv)
    }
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
        nome = Visual.texto(context, tv.nome.ifEmpty { tv.ip }, 24f, negrito = true, cabecalho = true)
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
        // Cartão "tocando agora" (proposta A): some quando a TV não diz o que toca.
        cartaoTocando = montarCartao()
        addView(cartaoTocando, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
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
        // Proposta A (vieses, 15/12/2026): como o app do Google TV, a fila principal fica com o que se usa toda hora
        // (Voltar, Início, ⏯ e Mais) e as teclas raras (volume, «/», canal, entrada, ligar/dormir) vão para a folha "Mais",
        // agrupadas (Gestalt: proximidade) e com Energia por último, longe do polegar (Fitts: o toque errado custa caro).
        // Quatro botões numa fila: recuo pequeno e uma linha só; com letra grande ou tela estreita, duas filas de dois
        // (teste de telas do celular, 02/12 e 10/12/2026).
        fun TextView.fila() = apply { setPadding(dp(4), 0, dp(4), 0); maxLines = 1; encolherAteCaber() } // isSingleLine NÃO: ele troca o minHeight de 56 dp por 1 linha
        val bVoltar = Visual.botao(context, getString(R.string.cel_ctrl_voltar), primario = false) { tecla("voltar") }.fila()
        val bInicio = Visual.botao(context, getString(R.string.cel_ctrl_inicio), primario = false) { tecla("inicio") }.fila()
        // Símbolos sem texto: o leitor de tela precisa do nome (revisor 26/11). \uFE0E pede a forma de texto, não emoji.
        val bPlay = Visual.botao(context, "⏯\uFE0E") { tecla("play") }.fila().apply { contentDescription = getString(R.string.cel_ctrl_play) }
        val bMais = Visual.botao(context, getString(R.string.cel_ctrl_mais), primario = false) { abrirMais() }.fila()
        fun filaDe(vararg bs: TextView) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            bs.forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < bs.size - 1) marginEnd = dp(8) })
            }
        }
        if (apertado) {
            addView(filaDe(bVoltar, bInicio), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            addView(filaDe(bPlay, bMais), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        } else {
            addView(filaDe(bVoltar, bInicio, bPlay, bMais), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        // Segunda fila: digitar na TV e trocar entre deslizar e setas (ControleModo).
        val bTeclado = Visual.botao(context, "⌨\uFE0E", primario = false) { mostrarTeclado(!tecladoAberto) }.fila()
            .apply { contentDescription = getString(R.string.cel_ctrl_digite) }
        botaoModo = Visual.botao(context, "", primario = false) { trocarModo() }.fila()
        addView(filaDe(bTeclado, botaoModo), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // "Hoje na TV" (proposta B, vieses 15/12/2026): o resumo do dia da HOME, na mão; um toque abre na TV.
        addView(Visual.botao(context, getString(R.string.cel_hoje_botao), primario = false) { abrirHoje() }
            .apply { maxLines = 1; setPadding(dp(4), 0, dp(4), 0); encolherAteCaber() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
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

    // ---- Cartão "tocando agora" (proposta A, vieses 15/12/2026) ----
    // Como o app do Google TV: o que a TV toca fica no topo (capa, título, barra), com os 3 botões que se usam vendo algo.
    // Porquê: o celular mandava teclas às cegas; quem pausa quer ver o QUE pausou e quanto falta (carga cognitiva menor).
    // Liga-se ao resto: os dados vêm de GET /api/extras/tocando (a mesma sessão de mídia da ilha e do descanso na TV).
    private lateinit var cartaoTocando: LinearLayout
    private lateinit var capa: android.widget.ImageView
    private lateinit var tituloTocando: TextView
    private lateinit var detalheTocando: TextView
    private lateinit var barraTocando: android.widget.ProgressBar
    private lateinit var tempoTocando: TextView
    private lateinit var bAlternar: TextView
    /** Capa já mostrada (ou pedida): só baixa de novo quando o que toca muda. */
    private var capaDe: String? = null
    /** Conta as voltas da pergunta de 2 s: o "tocando" vai em voltas alternadas (4 s), para não dobrar o tráfego. */
    private var volta = 0

    private fun montarCartao(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Visual.cartao(context)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        visibility = View.GONE
        val topo = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        capa = android.widget.ImageView(context).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO   // decorativa: o título já diz o que toca
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(8).toFloat()) }
            }
        }
        topo.addView(capa, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(12) })
        val textos = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        tituloTocando = Visual.texto(context, "", 17f, Visual.TEXTO, negrito = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        detalheTocando = Visual.texto(context, "", 14f, Visual.TEXTO_2).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        textos.addView(tituloTocando); textos.addView(detalheTocando)
        topo.addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
        addView(topo)
        barraTocando = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; isIndeterminate = false
            progressTintList = android.content.res.ColorStateList.valueOf(Visual.TEXTO)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Visual.TEXTO_2)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO   // o texto ao lado ("Faltam 12 min") fala por ela
        }
        addView(barraTocando, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(12) })
        tempoTocando = Visual.texto(context, "", 14f, Visual.TEXTO_2).apply { setPadding(0, dp(4), 0, 0) }
        addView(tempoTocando)
        // Os botões do cartão no fundo da tela (não na cor do cartão), senão somem sobre ele.
        fun TextView.noCartao() = apply {
            setPadding(dp(4), 0, dp(4), 0); maxLines = 1
            (background as? android.graphics.drawable.GradientDrawable)?.setColor(Visual.FUNDO)
        }
        val bAnterior = Visual.botao(context, "⏮\uFE0E", primario = false) { acaoDoCartao(NowPlayingCard.Companion.Button.PREVIOUS) }
            .noCartao().apply { contentDescription = getString(R.string.cel_ctrl_anterior) }
        bAlternar = Visual.botao(context, "⏯\uFE0E", primario = false) { acaoDoCartao(NowPlayingCard.Companion.Button.TOGGLE) }
            // Nome falado desde o início: o cartão só troca para "pausar"/"continuar" quando sabe o estado.
            .noCartao().apply { contentDescription = getString(R.string.cel_ctrl_play) }
        val bProxima = Visual.botao(context, "⏭\uFE0E", primario = false) { acaoDoCartao(NowPlayingCard.Companion.Button.NEXT) }
            .noCartao().apply { contentDescription = getString(R.string.cel_ctrl_proxima) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(bAnterior, bAlternar, bProxima).forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < 2) marginEnd = dp(8) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    /** Mostra (ou esconde, com null) o que a TV toca. Só mexe na capa quando o que toca mudou. */
    private fun mostrarCartao(c: NowPlayingCard?) {
        if (c == null) { cartaoTocando.visibility = View.GONE; capaDe = null; capa.visibility = View.GONE; return }
        cartaoTocando.visibility = View.VISIBLE
        tituloTocando.text = c.title
        detalheTocando.text = c.artist.ifEmpty { c.app }
        detalheTocando.visibility = if (detalheTocando.text.isEmpty()) View.GONE else View.VISIBLE
        val fr = c.fraction
        barraTocando.visibility = if (fr == null) View.GONE else View.VISIBLE
        if (fr != null) barraTocando.progress = (fr * 1000).toInt()
        val falta = c.minutesLeft
        tempoTocando.text = when {
            c.live -> getString(R.string.cel_ctrl_ao_vivo)
            falta != null -> getString(R.string.cel_ctrl_faltam, falta)
            else -> ""
        }
        tempoTocando.visibility = if (tempoTocando.text.isEmpty()) View.GONE else View.VISIBLE
        // O nome diz o que o toque FAZ agora (pausar ou continuar), não o símbolo: a pessoa sabe o estado sem olhar a TV.
        bAlternar.contentDescription = getString(if (c.playing) R.string.cel_ctrl_pausar else R.string.cel_ctrl_continuar)
        bAlternar.text = if (c.playing) "⏸\uFE0E" else "▶\uFE0E"
        if (c.coverKey != capaDe) {
            capaDe = c.coverKey
            capa.visibility = View.GONE
            if (c.hasCover) {
                val chave = c.coverKey
                val alvo = tv
                ApiTv.emSegundoPlano {
                    val r = ApiTv.capa(alvo)
                    val bytes = r.bytes
                    // Capa de no máximo 512 KB (ApiTv.CAPA_MAX); decodificada já reduzida para 2x o tamanho do quadro.
                    val bmp = bytes?.let { b ->
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
                        var amostra = 1
                        while (o.outWidth / (amostra * 2) >= dp(112) && o.outHeight / (amostra * 2) >= dp(112)) amostra *= 2
                        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = amostra })
                    }
                    ui.post {
                        // Sem resposta, a próxima volta (4 s) pede de novo: antes a capa sumia até a TV trocar de título.
                        if (capaDe == chave && ApiTv.capaDeNovo(r.codigo)) capaDe = null
                        // Só o que toca decide se a capa ainda vale; sair e voltar à tela no meio do download não (24/12/2026).
                        if (isFinishing || capaDe != chave || bmp == null) return@post
                        capa.setImageBitmap(bmp); capa.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    /** Botão do cartão: a ação de mídia da TV; se ela não souber agir (fora de casa, TV antiga, sem sessão), a tecla. */
    private fun acaoDoCartao(b: NowPlayingCard.Companion.Button) {
        window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val alvo = tv
        ApiTv.emOrdem {
            val r = ApiTv.tocandoAcao(alvo, b.action)
            if (NowPlayingCard.fallbackToKey(r.codigo)) {
                val t = ApiTv.tecla(alvo, b.key)
                ui.post { tratar(t.codigo) }
            } else ui.post { tratar(r.codigo) }
        }
    }

    // ---- Folha "Mais" (proposta A) ----
    /** Aberta em onDestroy é fechada: a recriação da tela (tema claro/escuro) a deixava vazar, como a do PIN. */
    private var janelaMais: android.app.Dialog? = null

    /**
     * As teclas raras, agrupadas (Gestalt: proximidade + título por grupo) em vez de 4 filas soltas na tela principal.
     * Ordem: o que se usa mais em cima; Energia por último, no pé da folha e longe do polegar (Fitts: dormir a TV sem
     * querer custa caro). Cada tecla é a mesma do painel web e da TV (PainelControle.TECLAS, ControleModoTest).
     */
    private fun abrirMais() {
        janelaMais?.dismiss()
        val d = android.app.Dialog(this)
        val corpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(DesignTokens.RADIUS_MEDIUM).toFloat(); setColor(Visual.FUNDO)
            }
        }
        fun grupo(titulo: Int, vararg botoes: TextView) {
            corpo.addView(Visual.texto(this, getString(titulo), 15f, Visual.TEXTO_2, cabecalho = true).apply {
                setPadding(0, if (corpo.childCount == 0) 0 else dp(16), 0, dp(8))
            })
            corpo.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                botoes.forEachIndexed { i, b ->
                    b.setPadding(dp(4), 0, dp(4), 0); b.maxLines = 1; b.encolherAteCaber()
                    addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < botoes.size - 1) marginEnd = dp(8) })
                }
            })
        }
        fun b(texto: String, nome: String, fala: Int? = null) =
            Visual.botao(this, texto, primario = false) { tecla(nome) }.apply { if (fala != null) contentDescription = getString(fala) }
        grupo(R.string.cel_ctrl_grupo_volume,
            b(getString(R.string.cel_ctrl_vol_menos), "volume-", R.string.cel_ctrl_vol_menos_fala),
            b(getString(R.string.cel_ctrl_mudo), "mudo"),
            b(getString(R.string.cel_ctrl_vol_mais), "volume+", R.string.cel_ctrl_vol_mais_fala))
        grupo(R.string.cel_ctrl_grupo_midia,
            b("«", ControleTeclas.RETROCEDER, R.string.cel_ctrl_retroceder),
            b("»", ControleTeclas.AVANCAR, R.string.cel_ctrl_avancar))
        grupo(R.string.cel_ctrl_grupo_canal,
            b("−", ControleTeclas.CANAL_MENOS, R.string.cel_ctrl_canal_menos_fala),
            b("+", ControleTeclas.CANAL_MAIS, R.string.cel_ctrl_canal_mais_fala))
        grupo(R.string.cel_ctrl_grupo_entrada, b(getString(R.string.cel_ctrl_entrada), ControleTeclas.ENTRADA))
        grupo(R.string.cel_ctrl_grupo_energia,
            b(getString(R.string.cel_ctrl_ligar), ControleTeclas.LIGAR),
            b(getString(R.string.cel_ctrl_dormir), ControleTeclas.DORMIR))
        corpo.addView(Visual.botao(this, getString(R.string.cel_enviar_fechar)) { d.dismiss() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        // Com letra grande do sistema a folha passa da altura da tela: ela rola.
        d.setContentView(android.widget.ScrollView(this).apply { addView(corpo) })
        d.window?.let { w ->
            w.setBackgroundDrawableResource(android.R.color.transparent)
            w.setLayout((resources.displayMetrics.widthPixels * 0.9).toInt(), android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        }
        d.setOnKeyListener { _, _, e -> volumeDaTv(e) }
        d.setOnDismissListener { if (janelaMais === d) janelaMais = null }
        janelaMais = d
        d.show()
    }

    // ---- Folha "Hoje na TV" (proposta B) ----
    // Porquê: saber o que dá para ver obrigava a ligar a TV e procurar na HOME. Para quê: o dia (continuar, agenda, apps e
    // o aviso da ilha) cabe num olhar no celular, e um toque abre na TV. Como: GET /api/today é a MESMA lista da HOME, já
    // com as travas de lá (parental, infantil, convidado); POST /api/today/open abre pelo mesmo caminho da TV.
    private var janelaHoje: android.app.Dialog? = null

    private fun abrirHoje() {
        janelaHoje?.dismiss()
        val d = android.app.Dialog(this)
        val corpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(DesignTokens.RADIUS_MEDIUM).toFloat(); setColor(Visual.FUNDO)
            }
        }
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        corpo.addView(Visual.texto(this, getString(R.string.cel_hoje_botao), 22f, Visual.TEXTO, negrito = true, cabecalho = true))
        // Enquanto a TV responde: uma linha de espera (a folha abre na hora, Doherty: resposta visível < 400 ms).
        // Em palavras, não "…": o leitor de tela não tem o que falar de três pontos.
        lista.addView(Visual.texto(this, getString(R.string.cel_apps_carregando), 17f, Visual.TEXTO_2).apply { setPadding(0, dp(12), 0, 0) })
        corpo.addView(lista)
        corpo.addView(Visual.botao(this, getString(R.string.cel_enviar_fechar)) { d.dismiss() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        d.setContentView(android.widget.ScrollView(this).apply { addView(corpo) })
        d.window?.let { w ->
            w.setBackgroundDrawableResource(android.R.color.transparent)
            w.setLayout((resources.displayMetrics.widthPixels * 0.9).toInt(), android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        }
        d.setOnKeyListener { _, _, e -> volumeDaTv(e) }
        d.setOnDismissListener { if (janelaHoje === d) janelaHoje = null }
        janelaHoje = d
        d.show()
        val alvo = tv
        ApiTv.emSegundoPlano {
            val r = ApiTv.hoje(alvo)
            val hoje = if (r.codigo == 200) TodayOnPhone.from(r.json) else null
            ui.post {
                if (isFinishing || janelaHoje !== d) return@post
                lista.removeAllViews()
                if (hoje == null) { avisoDaFolha(lista, ApiTv.motivo(r.codigo)); return@post }   // o motivo certo: "sem TV" valia para tudo
                preencherHoje(lista, hoje, d)
            }
        }
    }

    /** Linha única da folha (sem TV, nada para hoje): entra na lista e o leitor de tela a fala, porque chegou depois. */
    private fun avisoDaFolha(lista: LinearLayout, texto: Int) {
        val t = Visual.texto(this, "", 17f, Visual.TEXTO_2)
        lista.addView(t)
        t.dizer(getString(texto))
    }

    /** Ordem (Hick): o aviso de agora, o que continuar, os compromissos, e por último os apps (o mais longo). */
    private fun preencherHoje(lista: LinearLayout, hoje: TodayOnPhone, d: android.app.Dialog) {
        if (hoje.empty) { avisoDaFolha(lista, R.string.cel_hoje_vazio); return }
        fun titulo(res: Int) = lista.addView(Visual.texto(this, getString(res), 15f, Visual.TEXTO_2, cabecalho = true).apply {
            setPadding(0, dp(16), 0, dp(6))
        })
        hoje.notes.forEach { lista.addView(Visual.texto(this, it, 17f, Visual.TEXTO).apply { setPadding(0, dp(12), 0, 0) }) }
        fun abrivel(item: TodayOnPhone.Item) {
            val rotulo = if (item.subtitle.isEmpty()) item.title else item.title + " · " + item.subtitle
            val linha = Visual.botao(this, rotulo, primario = false) {
                abrirNaTv(item.id, d)
            }.apply { maxLines = 2; setPadding(dp(12), 0, dp(12), 0); gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL }
            // A barra de "já visto" é só desenho: o percentual vai no nome falado da linha.
            item.progress?.let { linha.contentDescription = TodayOnPhone.spoken(rotulo, it, java.text.NumberFormat.getPercentInstance()) }
            lista.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            item.progress?.let { p ->
                // Quanto já foi visto: barra fina sob a linha, como nos cards da HOME (#738).
                lista.addView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100; progress = (p * 100).toInt(); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(2) })
            }
        }
        if (hoje.resume.isNotEmpty()) { titulo(R.string.cel_hoje_continuar); hoje.resume.forEach(::abrivel) }
        if (hoje.agenda.isNotEmpty()) {
            titulo(R.string.cel_hoje_agenda)
            val hora = android.text.format.DateFormat.getTimeFormat(this)
            hoje.agenda.forEach { e ->
                val quando = if (e.allDay) getString(R.string.cel_hoje_dia_todo) else hora.format(java.util.Date(e.start))
                lista.addView(Visual.texto(this, "$quando  ${e.title}", 17f, Visual.TEXTO).apply { setPadding(0, dp(4), 0, dp(4)) })
            }
        }
        if (hoje.apps.isNotEmpty()) { titulo(R.string.cel_hoje_apps); hoje.apps.forEach(::abrivel) }
    }

    private fun abrirNaTv(id: String, d: android.app.Dialog) {
        val alvo = tv
        ApiTv.emOrdem {   // na fila das teclas: dois toques seguidos chegam na TV na ordem em que foram dados
            val ok = ApiTv.hojeAbrir(alvo, id).codigo == 200
            ui.post {
                if (isFinishing) return@post
                if (ok) d.dismiss()
                situacao.dizer(getString(if (ok) R.string.cel_hoje_abriu else R.string.cel_hoje_nao_abriu))
            }
        }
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

    /**
     * Uma tecla: vibra na hora (resposta do dedo) e manda em segundo plano; erro aparece na linha de situação. A TV é a da
     * hora do toque: lida só na vez da fila, a tecla presa numa TV que não responde ia para a TV aberta depois (24/12/2026).
     */
    private fun tecla(nome: String, origem: View? = null, depois: (() -> Unit)? = null) {
        (origem ?: window.decorView).performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val alvo = tv
        ApiTv.emOrdem {
            val r = try { ApiTv.tecla(alvo, nome) } finally { depois?.invoke() }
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
            else -> situacao.dizer(getString(ApiTv.motivo(codigo)))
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
        avisarEntrar()
        // A resposta pode chegar depois de a pessoa sair daqui: o painel abriria por cima de outra tela (24/12/2026). Ao
        // voltar, a pergunta de 2 s vê a sessão caída e o abre.
        if (!ativo || isFinishing) return
        painelPelaPergunta = true
        if (!abriuPainel) { abriuPainel = true; abrirPainel() }
    }

    /** "Entre no painel" na linha de situação, que a próxima resposta com a sessão viva apaga. */
    private fun avisarEntrar() {
        situacao.dizer(getString(R.string.cel_ctrl_entrar))
        erroNaLinha = true; erroEm = System.nanoTime()
    }

    /**
     * O painel já abriu para o PIN nesta queda de sessão: a pergunta de 2 s não o abre de novo sozinha. Reabrindo a cada volta à tela, quem
     * não queria entrar ficava preso no painel (24/12/2026). A tecla da pessoa continua abrindo ([entrarPrimeiro]).
     */
    private var painelPelaPergunta = false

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
        // O texto sai do campo já no envio: apagado só na resposta, levava junto o que a pessoa digitou no meio, e um 2º
        // toque mandava tudo de novo (24/12/2026).
        campo.setText("")
        val alvo = tv
        ApiTv.emOrdem {
            val r = ApiTv.texto(alvo, t)
            val foi = r.codigo in 200..299
            val codigo = if (foi) ApiTv.tecla(alvo, "entrar").codigo else r.codigo
            ui.post {
                tratar(codigo)
                if (!foi) {   // não chegou: volta para o campo, antes do que já foi digitado depois
                    campo.setText(t + campo.text); campo.setSelection(campo.text.length)
                    if (!tecladoAberto) mostrarTeclado(true)
                }
            }
        }
    }

    /** A cada 2 s, com a tela aberta: a TV está pedindo texto? Abre o teclado uma vez por pedido (e vibra). */
    private val perguntar = object : Runnable {
        private var pediaAntes = false
        override fun run() {
            val minha = rodada
            val inicio = System.nanoTime()
            // A TV desta pergunta: a tela pode trocar de TV com ela no ar, e a nova ganhava o nome da antiga (24/12/2026).
            val alvo = tv
            ApiTv.emSegundoPlano {
                val r = ApiTv.estado(alvo)
                // Sessão caiu: com a chave de aparelho, entra de novo sem PIN antes de abrir o painel.
                val semSessao = r.codigo == 200 && r.json?.optBoolean("logado") == false
                val voltou = semSessao && ApiTv.reentrar(alvo)
                // Caça 27/11: a TV diz o próprio nome.
                val renomeada = r.codigo == 200 && Tvs.renomear(applicationContext, alvo, r.json?.optText("aparelho"))
                if (r.codigo == 200) Visual.guardarLook(applicationContext, r.json?.optText("visual"))   // tema da TV (28/11/2026)
                // "Tocando agora" a cada 2ª volta (4 s); fora de casa a rota não passa pelo relay e o cartão some.
                val perguntaTocando = r.codigo == 200 && volta++ % 2 == 0
                val tocando = if (perguntaTocando) ApiTv.tocando(alvo).let { t -> if (t.codigo == 200) NowPlayingCard.from(t.json) else null } else null
                ui.post {
                    if (isFinishing || !ativo || minha != rodada) return@post
                    // O título e a notificação acompanham na hora (24/12/2026): depois do 1º QR ficavam "TV" até sair e voltar.
                    if (renomeada) Tvs.atual(this@ControleActivity, alvo)?.let { nova ->
                        tv = nova; nome.text = nova.nome
                        ApiTv.lembrar(this@ControleActivity, nova)
                        ControleNotificacao.mostrar(this@ControleActivity, nova)
                    }
                    if (semSessao && !voltou) {
                        if (painelPelaPergunta) avisarEntrar() else entrarPrimeiro()
                    } else if (r.codigo == 200) painelPelaPergunta = false
                    if (!semSessao) oferecerFora(r.codigo)
                    // Caça 09/12/2026: "Entre no painel" / "sem TV" ficava na tela depois de a pessoa entrar (ou a TV voltar)
                    // até a próxima tecla; a pergunta de 2 s já sabe que a TV respondeu e está logada.
                    if (r.codigo == 200 && !semSessao && erroNaLinha && inicio > erroEm) { situacao.dizer(""); erroNaLinha = false }
                    val pede = r.json?.optBoolean("pedeTexto") == true
                    if (pede && !pediaAntes) { window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); mostrarTeclado(true) }
                    if (!pede && pediaAntes && campo.text.isEmpty()) mostrarTeclado(false)
                    pediaAntes = pede
                    if (perguntaTocando || r.codigo != 200) mostrarCartao(tocando)
                    ui.postDelayed(this, PERGUNTAR_MS)
                }
            }
        }
    }

    /** Teclas de volume já na fila ou a caminho da TV. */
    private val volumeNoAr = java.util.concurrent.atomic.AtomicInteger(0)

    /** Botões de volume do celular = volume da TV (como no painel). */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean = volumeDaTv(e) || super.dispatchKeyEvent(e)

    /**
     * Botão de volume? Manda à TV e diz que tratou. As folhas "Mais" e "Hoje na TV" são outra janela e chamam daqui também:
     * com uma delas aberta, a tecla não passa pela Activity e mudava o volume do celular (24/12/2026).
     */
    private fun volumeDaTv(e: KeyEvent): Boolean {
        val sobe = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!sobe && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        // Segurado: só repete quando o volume anterior já chegou (ControleTeclas.mandaVolume, caça 02/12/2026).
        if (e.action == KeyEvent.ACTION_DOWN && ControleTeclas.mandaVolume(e.repeatCount, volumeNoAr.get())) {
            volumeNoAr.incrementAndGet()
            tecla(Pareamento.teclaDoVolume(sobe), depois = { volumeNoAr.decrementAndGet() })
        }
        return true
    }

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        estado.putBoolean(TECLADO_ABERTO, tecladoAberto)
        if (::tv.isInitialized) estado.putString(CHAVE_ABERTA, Pareamento.chave(tv))
    }

    override fun onDestroy() { ui.removeCallbacksAndMessages(null); janelaFora?.dismiss(); janelaFora = null; janelaMais?.dismiss(); janelaMais = null; janelaHoje?.dismiss(); janelaHoje = null; super.onDestroy() }
}
