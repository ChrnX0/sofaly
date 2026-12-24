package br.paulo.tvlauncher

import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.network.Rede
import java.util.Date
import java.util.concurrent.Executors
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.panel.icone

/**
 * O painel rápido do launcher (11/11/2026, dono: "quero o padrão visual e as funcionalidades do painel do Google para o
 * nosso, e ocultar o do Google"; v2 no mesmo dia: "deixar mais bonito" e atalhos úteis, proposta aprovada).
 *
 * Desenho no molde do painel do Google TV (13/11/2026, dono: "meio transparente", "muito grande" e depois "seguindo a
 * referência do painel do launcherx"; medido numa foto do painel do Google na Sala): coluna SÓLIDA de 272 dp na direita,
 * da altura da tela (16 dp de margem), POR CIMA de qualquer app; o resto da tela só escurece (FLAG_DIM_BEHIND). De cima
 * para baixo:
 *  - hora (28 sp, peso único) com os botões Configurações do launcher, Configurações da TV e perfil (OK mostra os
 *    perfis); embaixo, a data e o clima da HOME numa linha;
 *  - "Tocando agora" (só quando há mídia): app, título, tocar/pausar e próxima;
 *  - tiles de 54 dp, ícone solto e nome de 14 sp: Wi-Fi, Bluetooth, Timer, Dormir, Protetor, Áudio, Alarme e Visita. O
 *    detalhe (12 sp) só aparece quando diz algo (rede, controle, horário); ligado = ícone e detalhe verde-água;
 *  - as notificações com o ícone do app (OK abre, o X dispensa) e, no pé do painel, "Limpar tudo". O aviso fixo de
 *    depuração por Wi-Fi nem chega: o ouvinte o adia.
 *
 * Quem abre: a bolinha do perfil na HOME, o HOME segurado (BotoesControle) e, se algo abrir o painel do Google por outro
 * caminho, o vigia de janelas troca pelo nosso (Home.janelaApareceu). Voltar ou abrir qualquer coisa fecha.
 * Sistema de design: Estilo (Nunito, vidro, foco de linha = pílula branca, acento só para "ligado", 8/16 dp).
 */
class PainelRapidoActivity : Activity() {
    companion object {
        fun abrir(ctx: Context) = TvScreens.openQuickPanel(ctx)

        /** Opções do timer de suspensão, em minutos: cada OK passa para a próxima; depois da última, desliga. */
        val OPCOES_TIMER = listOf(15, 30, 60, 90, 120)
        /** Diálogo "Saída de áudio" da SystemUI de TV (Android 14 do Chromecast; visto na Sala em 17/11/2026). */
        const val SAIDA_AUDIO = "com.android.systemui.TV_MEDIA_OUTPUT_DIALOG"

        /** Marca do X de uma linha de aviso/recado, para devolver o foco a ele depois de redesenhar a lista. */
        const val TAG_X = "x"

        /**
         * Para qual linha da lista o foco volta depois de redesenhar. Antes ele ia sempre para a 1ª: qualquer notificação
         * de outro app redesenhava o painel e o OK seguinte abria outro aviso (Sala, 17/11/2026: o OK no X do "Teste" abriu
         * o "Novo login" do Google Play). Volta à mesma linha ([chave]); se ela saiu (foi dispensada), à que ficou no lugar
         * dela ([indice]) ou à anterior focável. [tags] e [focaveis] são as linhas novas. null: nenhuma. Puro.
         */
        fun linhaDoFoco(tags: List<String?>, focaveis: List<Boolean>, chave: String?, indice: Int): Int? {
            if (chave != null) tags.indexOf(chave).takeIf { it >= 0 && focaveis[it] }?.let { return it }
            if (indice < 0 || tags.isEmpty()) return null
            val i = minOf(indice, tags.size - 1)
            return (i until tags.size).firstOrNull { focaveis[it] } ?: (i downTo 0).firstOrNull { focaveis[it] }
        }

        /**
         * O próximo passo do botão Timer: avança a partir do que foi ESCOLHIDO (15 → 30 → 60 → 90 → 120 → desligado).
         * Pelo tempo que falta não dava: 1 min depois de marcar 15 faltavam 14 e o OK voltava a marcar 15 (Sala, 17/11).
         * [faltamMin] só vale para timer antigo, sem o escolhido guardado. null na saída = desligar o timer. Puro.
         */
        fun proximoTimer(escolhidoMin: Int?, faltamMin: Int? = null): Int? {
            val base = escolhidoMin ?: faltamMin ?: return OPCOES_TIMER.first()
            return OPCOES_TIMER.firstOrNull { it > base }
        }

        /**
         * `service call` deu certo? A 1ª palavra da resposta é o código de erro: 00000000 = ok; uma exceção (sem permissão,
         * serviço errado) volta como ffffff.. com a mensagem. Puro.
         */
        /** O shell próprio; o teste troca por uma resposta fixa (TodoTileFazAlgoTest, no :app: shell fora = null). */
        @Volatile var shell: (android.content.Context, String, Long) -> String? = { c, cmd, ms -> TvShell.run(c, cmd, ms) }

        fun chamadaRespondeu(saida: String?): Boolean =
            saida != null && Regex("""Result: Parcel\(\s*(0x[0-9a-f]+:\s*)?00000000\b""").containsMatchIn(saida)

        /** Largura: a do painel do Google TV medida na foto da Sala (13/11/2026). */
        // 26/11/2026 (Paulo aprovou a prévia "Arte com véu"): 440 dp, para a grade de 3 cartões; era 272, a do Google.
        private const val LARGURA_DP = 440
        /** Margem da janela: 16 dp em cima e embaixo, 24 dp à direita (como o do Google). */
        private const val MARGEM_V_DP = 16
        private const val MARGEM_D_DP = 24
        /** Raio do painel (o do Google é bem arredondado). */
        private const val RAIO_PAINEL_DP = 24
        /** Hora: informação, não o assunto (o DISPLAY da HOME é 56 sp). */
        internal const val HORA_SP = 28f
        /** Tile: altura fixa e tamanhos do nome e do detalhe. */
        // Brainstorm 26/11 (item 3, letras grandes para idosos): uma coluna, nome 18 sp e detalhe 16 sp. Em duas colunas
        // sobravam ~74 dp por nome e a 18 sp "Bluetooth" já não cabia.
        // Grade de 3 cartões (prévia aprovada 26/11/2026): a caixa do ícone tem 48 dp; nome e estado ficam embaixo dela.
        internal const val TILE_DP = 48
        internal const val TILE_SP = 18f
        internal const val DETALHE_SP = 16f
        /** Botões redondos do cabeçalho e do Tocando agora. */
        internal const val BOTAO_DP = 34
        /** Área de toque e de foco dos botões redondos (48 dp); o círculo continua com [BOTAO_DP] e a folga fica transparente. */
        internal const val ALVO_DP = 48
        internal const val FOLGA_ANEL_DP = (ALVO_DP - BOTAO_DP) / 2
        /** A tag da bolinha "+" (um id de perfil nunca é "+"): o foco volta para ela depois de apagar o último perfil. */
        internal const val TAG_MAIS = "+"
        /** Fundo do painel: azul-ardósia escuro e opaco, como o do Google (e próximo do FUNDO do launcher). */
        private const val FUNDO_PAINEL = DesignTokens.SURFACE
        /** Ícone de tile desligado: o texto do sistema a 85%. */
        private const val ICONE_APAGADO = 0xD9FFF3E6.toInt()
    }

    /** Um tile: a casca focável, o ícone, o nome e o detalhe (some quando vazio). [ligado] pinta ícone e detalhe de acento. */
    internal inner class Tile(val casca: LinearLayout, val caixa: View, val icone: IconeCard, val titulo: TextView, val detalhe: TextView) {
        var ligado = false
            set(v) { field = v; pintar(); falar() }
        /** Bloco de liga/desliga (Visita, Filtro noturno): o leitor de tela diz o estado ("Ligado"/"Desligado"). */
        var alterna = false
            set(v) { field = v; falar() }
        fun pintar() {
            val foco = casca.isFocused
            val ctx = this@PainelRapidoActivity
            // O cartão das Fileiras: só a caixa do ícone ganha o foco; nome e estado ficam embaixo, sobre o painel.
            caixa.background = Estilo.superficie(ctx, foco)
            titulo.setTextColor(if (foco) Estilo.TEXTO else Estilo.TEXTO_2)
            icone.definirCor(when {
                foco && Estilo.focoEscurece(ctx) -> Estilo.TEXTO_NO_FOCO
                foco -> Estilo.corIconeNoFoco(ctx)
                ligado -> Estilo.ACENTO
                else -> Estilo.corEmRepouso(icone.tipo, ICONE_APAGADO)   // tema do sistema (28/11/2026)
            })
            detalhe.setTextColor(if (ligado) Estilo.ACENTO else Estilo.TEXTO_3)
        }
        /** Troca o detalhe; vazio = tile de uma linha só. */
        fun detalhe(texto: String) {
            detalhe.text = texto
            // INVISIBLE, não GONE: os cartões da mesma fileira ficam da mesma altura.
            detalhe.visibility = if (texto.isEmpty()) View.INVISIBLE else View.VISIBLE
            falar()
        }
        /** Troca o nome (Wi-Fi vira o nome da rede; botão de outro app). */
        fun nome(texto: CharSequence) {
            titulo.text = texto
            falar()
        }
        /**
         * O nome do bloco para o leitor de tela (QuickPanelSpeech): nome e detalhe ("Wi-Fi, Casa, Sinal bom"); num bloco de
         * liga/desliga, o estado vai à parte (stateDescription) e o detalhe igual ao estado não se repete.
         */
        fun falar() {
            val ctx = this@PainelRapidoActivity
            val estado = if (alterna) ctx.getString(if (ligado) R.string.pm_ligado else R.string.pm_desligado) else null
            val det = detalhe.text?.toString().orEmpty().takeIf { detalhe.visibility == View.VISIBLE }
            casca.contentDescription = QuickPanelSpeech.phrase(titulo.text, det?.takeUnless { estado != null && it == ctx.getString(R.string.pr_ligado) })
            if (android.os.Build.VERSION.SDK_INT >= 30) casca.stateDescription = estado
        }
    }

    internal val ui = Handler(Looper.getMainLooper())
    internal val fundo = Executors.newSingleThreadExecutor()
    internal lateinit var txtData: TextView
    internal lateinit var txtHora: TextView
    internal lateinit var txtClima: TextView
    internal lateinit var imgClima: ImageView
    internal lateinit var sepClima: TextView
    internal lateinit var limpar: TextView
    internal lateinit var fotoPerfil: ImageView
    internal lateinit var linhaPerfis: View
    internal lateinit var cartaoMidia: LinearLayout
    internal lateinit var txtMidiaApp: TextView
    internal lateinit var txtMidiaTitulo: TextView
    internal lateinit var imgMidiaApp: ImageView
    internal lateinit var iconeTocar: IconeCard
    internal lateinit var linhaSecao: LinearLayout
    internal lateinit var txtSecao: TextView
    internal lateinit var listaAvisos: LinearLayout
    internal lateinit var tWifi: Tile
    internal lateinit var tBluetooth: Tile
    internal lateinit var tTimer: Tile
    internal lateinit var tAudio: Tile
    internal lateinit var tDespertador: Tile
    internal lateinit var tVisita: Tile
    internal lateinit var tFiltro: Tile
    /** Os blocos que entraram na tela, na ordem (ideia 42): o foco começa no 1º. */
    internal val blocosNaTela = ArrayList<View>()
    internal val visita by lazy { ModoVisita.ativo(this) }

    private val relogio = object : Runnable {
        override fun run() {
            val agora = Date()
            txtData.text = DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEdMMM"), agora).toString()
            mostrarTimer()
            mostrarDespertador()
            mostrarClima()
            ui.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50)
        }
    }

    /** A cada 3 s com o painel aberto: rede (fora da tela), mídia e Bluetooth (baratos). */
    internal val medir = object : Runnable {
        override fun run() {
            fundo.execute {
                val r = try { Rede.medir(this@PainelRapidoActivity) } catch (_: Exception) { null }
                val m = try { TocandoAgoraTv.paraPainel(this@PainelRapidoActivity) } catch (_: Exception) { null }
                ui.post { if (!isFinishing) { mostrarRede(r); mostrarMidia(m) } }
            }
            mostrarBluetooth()
            mostrarAudio()
            ui.postDelayed(this, 3_000)
        }
    }

    private val aoMudarAvisos: () -> Unit = { if (!isFinishing) preencherAvisos() }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        configurarJanela()

        val conteudo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPaddingRelative(dp(12), dp(20), dp(12), dp(12))
        }
        conteudo.addView(cabecalho())
        linhaPerfis = perfis().apply { visibility = View.GONE }
        conteudo.addView(linhaPerfis, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E2) })
        conteudo.addView(midia(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E2) })
        conteudo.addView(tiles(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        // Sem margem a mais: o título de seção (Estilo.secao) já traz 24 dp em cima e 8 embaixo. Com a margem antiga sobrava
        // um vão de ~45 dp entre os tiles e "Notificações" (foto na Sala, 13/11).
        conteudo.addView(secaoAvisos(), LinearLayout.LayoutParams(-1, -2))
        listaAvisos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        conteudo.addView(listaAvisos, LinearLayout.LayoutParams(-1, -2))
        // "Limpar tudo" no pé do painel: o espaço que sobra fica antes dele (a rolagem enche a altura: fillViewport).
        conteudo.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        conteudo.addView(botaoLimpar(), LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END; topMargin = dp(12) })

        val rolagem = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isFillViewport = true
            addView(conteudo, FrameLayout.LayoutParams(-1, -2))
        }
        val painel = FrameLayout(this).apply {
            // Opaco (13/11/2026): com o vidro, a HOME e os banners dos apps apareciam por trás ("meio transparente").
            // A arte com véu, como em toda tela (Paulo, 26/11/2026), e por cima um véu firme para ler sobre a HOME.
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                br.paulo.tvlauncher.home.GlassBackground.veiled(this@PainelRapidoActivity) ?: android.graphics.drawable.ColorDrawable(FUNDO_PAINEL),
                android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0xC7121212.toInt(), 0xF0121212.toInt(), 0xF0121212.toInt()))))
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(RAIO_PAINEL_DP).toFloat())
            }
            clipToOutline = true
            addView(rolagem, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(painel)
        // Entra deslizando do lado em que fica (direita; esquerda em árabe), como o do Google.
        painel.translationX = dp(Estilo.E3).toFloat() * (if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1)
        painel.alpha = 0f
        painel.animate().translationX(0f).alpha(1f).setDuration(Estilo.TRANSICAO_MS).setInterpolator(Estilo.curva()).start()
        painel.post { (blocosNaTela.firstOrNull() ?: tWifi.casca).requestFocus() }   // ideia 42: o 1º bloco escolhido

        // O ouvinte de notificações costuma estar ligado (o protetor usa). Se não estiver, liga pelo shell, fora da tela.
        if (!OuvinteNotificacoes.conectado) fundo.execute { TocandoAgoraTv.ajustar(applicationContext, true) }
    }

    /**
     * A janela do tamanho do painel: 272 dp, altura da tela menos 16 dp em cima e embaixo, a 24 dp da direita, com a tela
     * de trás escurecida. Sem desfoque de propósito: com o fundo opaco ele não aparece e só gastaria GPU.
     */
    private fun configurarJanela() {
        val w = window
        w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setDimAmount(0.5f)
        w.setLayout(dp(LARGURA_DP), resources.displayMetrics.heightPixels - 2 * dp(MARGEM_V_DP))
        w.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
        w.attributes = w.attributes.apply { x = dp(MARGEM_D_DP) }
    }

    override fun onResume() {
        super.onResume()
        ui.post(relogio)
        ui.post(medir)
        preencherAvisos()
        NotificacoesTv.ouvir(aoMudarAvisos)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(relogio)
        ui.removeCallbacks(medir)
        NotificacoesTv.parar(aoMudarAvisos)
    }

    override fun onDestroy() {
        super.onDestroy()
        fundo.shutdown()   // não "Now": apagar um recado e fechar logo em seguida perdia o pedido que ainda esperava a medida da rede
    }

    // ---------------------------------------------------------------- cabeçalho e perfis

    // cabecalho() e mostrarClima(): QuickPanelHeader.kt (Refatoração G, fase 5).

    /** Botão redondo do cabeçalho: vidro claro em repouso, branco e cresce com o foco. */
    internal fun botaoRedondo(dentro: View, descricao: String, folgaAnel: Int = 0, aoClicar: () -> Unit): FrameLayout = FrameLayout(this).apply {
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        contentDescription = descricao
        background = if (dentro is ImageView) null else anel(false, folgaAnel)
        val lado = if (dentro is ImageView) dp(BOTAO_DP - 4) else dp(16)
        addView(dentro, FrameLayout.LayoutParams(lado, lado, Gravity.CENTER))
        setOnClickListener { aoClicar() }
        setOnFocusChangeListener { v, foco ->
            v.background = if (dentro is ImageView && !foco) null else anel(foco, folgaAnel)
            (dentro as? IconeCard)?.let { it.definirCor(if (foco) Estilo.corIconeNoFoco(this@PainelRapidoActivity) else Estilo.corEmRepouso(it.tipo, Estilo.TEXTO)) }
            v.animate().scaleX(if (foco) 1.1f else 1f).scaleY(if (foco) 1.1f else 1f).setDuration(Estilo.FOCO_MS).start()
        }
    }

    /** O círculo; com [folga] > 0 ele fica encolhido dentro da área maior (a folga não desenha nem muda o visual). */
    private fun anel(foco: Boolean, folga: Int = 0): android.graphics.drawable.Drawable = android.graphics.drawable.InsetDrawable(circulo(foco), dp(folga))

    private fun circulo(foco: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        // o foco de todo o sistema (26/11/2026): círculo mais claro com a borda creme; parado, a caixa sem contorno
        setColor(if (foco) Estilo.FOCO_CARTAO else Estilo.CAIXA)
        if (foco) setStroke(dp(Estilo.ANEL_DP), Estilo.TEXTO)
    }

    internal var alvoCrianca: String? = null
    internal var txtCrianca: TextView? = null
    internal var txtEditar: TextView? = null

    // ---------------------------------------------------------------- tiles: QuickPanelGrid.kt

    // ---------------------------------------------------------------- estado dos tiles e protetor: QuickPanelTiles.kt

    // ---------------------------------------------------------------- notificações: QuickPanelNotices.kt

    internal var assinaturaAvisos: String? = null

    // ---------------------------------------------------------------- utilidades

    /** Abre outra tela e fecha o painel (como o do Google: o painel não fica por baixo do que abriu). */
    internal fun abrirEFechar(i: Intent) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            br.paulo.tvlauncher.observer.SofyRepairTv.expectScreen(applicationContext, "tile:" + (i.component?.shortClassName ?: i.action ?: "tela"), i)
        }
        catch (_: Exception) { AbrirOuAvisar.tela(this, Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        finish()
    }

    internal fun circulo() = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
    }

    internal fun dp(v: Int) = Estilo.dp(this, v)
}
