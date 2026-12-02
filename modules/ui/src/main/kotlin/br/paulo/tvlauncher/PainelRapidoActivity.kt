package br.paulo.tvlauncher

import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.InputDevice
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.LocalProfileMenu
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Mural
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilAvatar
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.Rede
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.panel.PainelBlocos
import br.paulo.tvlauncher.panel.PainelBlocosTv
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.FiltroNoturno
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.IconesClima
import java.util.Date
import java.util.concurrent.Executors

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
        private const val HORA_SP = 28f
        /** Tile: altura fixa e tamanhos do nome e do detalhe. */
        // Brainstorm 26/11 (item 3, letras grandes para idosos): uma coluna, nome 18 sp e detalhe 16 sp. Em duas colunas
        // sobravam ~74 dp por nome e a 18 sp "Bluetooth" já não cabia.
        // Grade de 3 cartões (prévia aprovada 26/11/2026): a caixa do ícone tem 48 dp; nome e estado ficam embaixo dela.
        private const val TILE_DP = 48
        private const val TILE_SP = 18f
        private const val DETALHE_SP = 16f
        /** Botões redondos do cabeçalho e do Tocando agora. */
        private const val BOTAO_DP = 34
        /** A tag da bolinha "+" (um id de perfil nunca é "+"): o foco volta para ela depois de apagar o último perfil. */
        private const val TAG_MAIS = "+"
        /** Fundo do painel: azul-ardósia escuro e opaco, como o do Google (e próximo do FUNDO do launcher). */
        private const val FUNDO_PAINEL = DesignTokens.SURFACE
        /** Ícone de tile desligado: o texto do sistema a 85%. */
        private const val ICONE_APAGADO = 0xD9FFF3E6.toInt()
    }

    /** Um tile: a casca focável, o ícone, o nome e o detalhe (some quando vazio). [ligado] pinta ícone e detalhe de acento. */
    private inner class Tile(val casca: LinearLayout, val caixa: View, val icone: IconeCard, val titulo: TextView, val detalhe: TextView) {
        var ligado = false
            set(v) { field = v; pintar() }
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
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private val fundo = Executors.newSingleThreadExecutor()
    private lateinit var txtData: TextView
    private lateinit var txtHora: TextView
    private lateinit var txtClima: TextView
    private lateinit var imgClima: ImageView
    private lateinit var sepClima: TextView
    private lateinit var limpar: TextView
    private lateinit var fotoPerfil: ImageView
    private lateinit var linhaPerfis: View
    private lateinit var cartaoMidia: LinearLayout
    private lateinit var txtMidiaApp: TextView
    private lateinit var txtMidiaTitulo: TextView
    private lateinit var imgMidiaApp: ImageView
    private lateinit var iconeTocar: IconeCard
    private lateinit var linhaSecao: LinearLayout
    private lateinit var txtSecao: TextView
    private lateinit var listaAvisos: LinearLayout
    private lateinit var tWifi: Tile
    private lateinit var tBluetooth: Tile
    private lateinit var tTimer: Tile
    private lateinit var tAudio: Tile
    private lateinit var tDespertador: Tile
    private lateinit var tVisita: Tile
    private lateinit var tFiltro: Tile
    /** Os blocos que entraram na tela, na ordem (ideia 42): o foco começa no 1º. */
    private val blocosNaTela = ArrayList<View>()
    private val visita by lazy { ModoVisita.ativo(this) }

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
    private val medir = object : Runnable {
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
        // Entra deslizando da direita, como o do Google.
        painel.translationX = dp(Estilo.E3).toFloat()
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
        fundo.shutdownNow()
    }

    // ---------------------------------------------------------------- cabeçalho e perfis

    private fun cabecalho(): View {
        // Hora num peso só (o desenho forte/fino da HOME fica estranho pequeno). TextClock: atualiza sozinho.
        txtHora = android.widget.TextClock(this).apply {
            // O mesmo formato da hora da barra (Aparência > ClockStyle; caça 02/12/2026: era sempre 24 h).
            val f = br.paulo.tvlauncher.settings.ClockStyle.pattern(this@PainelRapidoActivity)
            format12Hour = f; format24Hour = f
            textSize = HORA_SP
            typeface = Estilo.fonte(600)
            setTextColor(Estilo.TEXTO)
            fontFeatureSettings = "tnum"
            letterSpacing = -0.01f
            includeFontPadding = false
        }
        // Data e clima numa linha, embaixo da hora (dono, 13/11: "hora acima da data", para os 3 botões caberem).
        txtData = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { maxLines = 1; typeface = Estilo.fonte(500) }
        sepClima = Estilo.texto(this, Estilo.Papel.LEGENDA, " · ").apply { typeface = Estilo.fonte(500) }
        imgClima = ImageView(this)
        txtClima = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; typeface = Estilo.fonte(500) }
        val linhaInfo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(6), dp(4), dp(6), 0)
            addView(txtData)
            addView(sepClima)
            addView(imgClima, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(4) })
            addView(txtClima, LinearLayout.LayoutParams(0, -2, 1f))
        }
        // Dois botões de configurações ao lado do perfil (12/11/2026, dono): o ícone do launcher abre as nossas
        // Configurações; a engrenagem abre as do Android (o app de Configurações fica fora da linha de apps).
        val configLauncher = botaoRedondo(IconeCard(this, "launcher"), getString(R.string.pr_configuracoes)) {
            abrirEFechar(TvScreens.intent(this, TvScreens.CONFIG))
        }
        val configTv = botaoRedondo(IconeCard(this, "sistema"), getString(R.string.pr_config_tv)) {
            abrirEFechar(Intent(Settings.ACTION_SETTINGS))
        }
        fotoPerfil = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = circulo()
            setImageBitmap(PerfilAvatar.avatar(this@PainelRapidoActivity, dp(BOTAO_DP), conta = if (visita) null else Perfil.ativa(this@PainelRapidoActivity)))
        }
        val perfil = botaoRedondo(fotoPerfil, getString(R.string.pr_perfis)) {
            linhaPerfis.visibility = if (linhaPerfis.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val topo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            setPaddingRelative(dp(6), 0, dp(4), 0)
            addView(txtHora, LinearLayout.LayoutParams(0, -2, 1f))
            // Modo visita: nada de Configurações nem de trocar perfil.
            if (!visita) {
                addView(configLauncher, LinearLayout.LayoutParams(dp(BOTAO_DP), dp(BOTAO_DP)).apply { marginEnd = dp(Estilo.E1) })
                addView(configTv, LinearLayout.LayoutParams(dp(BOTAO_DP), dp(BOTAO_DP)).apply { marginEnd = dp(Estilo.E1) })
                addView(perfil, LinearLayout.LayoutParams(dp(BOTAO_DP), dp(BOTAO_DP)))
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(topo)
            addView(linhaInfo, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** O clima que a HOME guardou (prefs "clima"): ícone, temperatura e condição. Velho (> 3 h) some. */
    private fun mostrarClima() {
        val c = br.paulo.tvlauncher.weather.SavedWeather.now(this)
        val codigo = c?.codigo ?: -1
        if (c == null || codigo < 0 || System.currentTimeMillis() - c.em > 3 * 3600_000L) {
            sepClima.visibility = View.GONE; imgClima.visibility = View.GONE; txtClima.visibility = View.GONE; return
        }
        val chovendo = c.chovendo
        val (lat, lon) = br.paulo.tvlauncher.weather.SavedWeather.place(this)
        val eDia = Astronomia.eDia(System.currentTimeMillis(), lat, lon, c.eDia)
        val chave = IconesClima.comFaseDaLua(IconesClima.chave(codigo, eDia, chovendo || c.chuvaAgora), lat)   // A+C, 25/11/2026; lua de hoje (item 20)
        val bmp = IconesClima.bitmap(this, chave)
        imgClima.visibility = if (bmp != null) View.VISIBLE else View.GONE
        if (bmp != null) imgClima.setImageBitmap(bmp)
        val temp = "${c.temp ?: 0}°"
        txtClima.text = "$temp ${IconesClima.texto(codigo, chovendo)}"
        txtClima.visibility = View.VISIBLE
        // Sem "25° Pou...": se a condição não cabe inteira ao lado da data, fica só a temperatura (o ícone já diz o tempo).
        txtClima.post { if ((txtClima.layout?.getEllipsisCount(0) ?: 0) > 0) txtClima.text = temp }
        sepClima.visibility = View.VISIBLE
    }

    /** Botão redondo do cabeçalho: vidro claro em repouso, branco e cresce com o foco. */
    private fun botaoRedondo(dentro: View, descricao: String, aoClicar: () -> Unit): FrameLayout = FrameLayout(this).apply {
        isFocusable = true
        isClickable = true
        contentDescription = descricao
        background = if (dentro is ImageView) null else anel(false)
        val lado = if (dentro is ImageView) dp(BOTAO_DP - 4) else dp(16)
        addView(dentro, FrameLayout.LayoutParams(lado, lado, Gravity.CENTER))
        setOnClickListener { aoClicar() }
        setOnFocusChangeListener { v, foco ->
            v.background = if (dentro is ImageView && !foco) null else anel(foco)
            (dentro as? IconeCard)?.let { it.definirCor(if (foco) Estilo.corIconeNoFoco(this@PainelRapidoActivity) else Estilo.corEmRepouso(it.tipo, Estilo.TEXTO)) }
            v.animate().scaleX(if (foco) 1.1f else 1f).scaleY(if (foco) 1.1f else 1f).setDuration(Estilo.FOCO_MS).start()
        }
    }

    private fun anel(foco: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        // o foco de todo o sistema (26/11/2026): círculo mais claro com a borda creme; parado, a caixa sem contorno
        setColor(if (foco) Estilo.FOCO_CARTAO else Estilo.CAIXA)
        if (foco) setStroke(dp(Estilo.ANEL_DP), Estilo.TEXTO)
    }

    /**
     * Os perfis da TV como bolinhas (OK troca o perfil ativo) e o "+". Desde 01/12/2026 são as contas Google e depois os
     * perfis locais (Perfil.perfis): com a lista só das contas, o ativa() derrubaria um perfil local ativo para a primeira
     * conta Google. O "+" pergunta "Adicionar pessoa" ou "Adicionar conta Google" (LocalProfileMenu); um perfil local se
     * edita (renomear, apagar) pelo OK longo na bolinha ou pela linha "Editar perfil" embaixo, que fica à vista porque o
     * controle do Chromecast não tem tecla Menu.
     */
    private fun perfis(): View {
        val contas = Perfil.perfis(this)
        val ativa = Perfil.ativa(this, contas)
        val legenda = Estilo.texto(this, Estilo.Papel.LEGENDA, ativa?.let { Perfil.nome(this, it) } ?: getString(R.string.pp_sem_conta))
        val bolinhas = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        for (conta in contas) {
            val eAtiva = conta == ativa
            val foto = ImageView(this).apply {
                setImageBitmap(PerfilAvatar.avatar(this@PainelRapidoActivity, dp(48), conta, contas))
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = circulo()
            }
            val b = bolinhaPerfil(foto, eAtiva) {
                // Ideia 11: a troca leva favoritos, "continuar" e ordem dos apps do perfil; sair de um perfil de criança
                // pede o PIN dos pais (sem PIN certo, fica onde está). A HOME redesenha a bolinha no onResume.
                if (eAtiva) finish() else PerfilCriancaTv.trocar(this, ativa, conta) { trocou -> if (trocou) finish() }
            }
            b.tag = conta
            b.contentDescription = Perfil.nome(this, conta)
            if (Perfil.ehLocal(conta)) b.setOnLongClickListener { LocalProfileMenu.editar(this, conta) { refazerPerfis(it) }; true }
            b.setOnFocusChangeListener { v, foco ->
                v.background = anelPerfil(foco, eAtiva)
                v.animate().scaleX(if (foco) 1.1f else 1f).scaleY(if (foco) 1.1f else 1f).setDuration(Estilo.FOCO_MS).start()
                if (foco) {
                    legenda.text = Perfil.nome(this, conta) + if (eAtiva) getString(R.string.pp_ativo) else ""
                    alvoCrianca = conta; mostrarCrianca()
                }
            }
            bolinhas.addView(b, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(Estilo.E1) })
        }
        val mais = Estilo.texto(this, Estilo.Papel.TITULO, "+").apply {
            gravity = Gravity.CENTER
            typeface = Estilo.fonte(200)
            includeFontPadding = false
        }
        val b = bolinhaPerfil(mais, false) {
            LocalProfileMenu.mais(this, contaGoogle = { abrirEFechar(Intent(Settings.ACTION_SETTINGS)) }) { novo -> refazerPerfis(novo) }
        }
        b.tag = TAG_MAIS
        b.contentDescription = getString(R.string.pp_adicionar)
        b.setOnFocusChangeListener { v, foco ->
            v.background = anelPerfil(foco, false)
            v.animate().scaleX(if (foco) 1.1f else 1f).scaleY(if (foco) 1.1f else 1f).setDuration(Estilo.FOCO_MS).start()
            if (foco) legenda.text = getString(R.string.pp_adicionar)
        }
        bolinhas.addView(b, LinearLayout.LayoutParams(dp(56), dp(56)))
        val rolagem = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            setPaddingRelative(dp(4), dp(4), dp(4), dp(4))
            addView(bolinhas)
        }
        // "Perfil de criança" (ideia 11): vale para a última bolinha com foco (de início, a ativa). Mudar pede o PIN dos pais.
        alvoCrianca = ativa
        txtCrianca = linhaPerfilCaixa().apply {
            setOnClickListener {
                val conta = alvoCrianca ?: return@setOnClickListener
                PerfilCriancaTv.alternarMarca(this@PainelRapidoActivity, conta, ativa) { mostrarCrianca() }
            }
            visibility = if (contas.isEmpty()) View.GONE else View.VISIBLE   // contas = perfis(): um perfil local também marca
        }
        // "Editar perfil · Ana" (01/12/2026): só para um perfil local (uma conta Google se edita no Android). Fica à vista
        // porque o controle do Chromecast não tem tecla Menu; o OK longo na bolinha faz o mesmo.
        txtEditar = linhaPerfilCaixa().apply {
            setOnClickListener {
                val conta = alvoCrianca ?: return@setOnClickListener
                LocalProfileMenu.editar(this@PainelRapidoActivity, conta) { refazerPerfis(it) }
            }
        }
        mostrarCrianca()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(rolagem)
            addView(legenda, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(txtCrianca, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E1) })
            addView(txtEditar, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E1) })
        }
    }

    private var alvoCrianca: String? = null
    private var txtCrianca: TextView? = null
    private var txtEditar: TextView? = null

    /** Uma linha-botão da caixa de perfis ("Perfil de criança", "Editar perfil"): a mesma caixa e o mesmo foco. */
    private fun linhaPerfilCaixa() = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply {
        isFocusable = true
        isClickable = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        typeface = Estilo.fonte(500)
        setPaddingRelative(dp(Estilo.E2 - 4), dp(7), dp(Estilo.E2 - 4), dp(7))
        background = Estilo.caixa(this@PainelRapidoActivity)
        setOnFocusChangeListener { v, foco ->
            // Foco do padrão único (26/11/2026): o jeito escolhido (Anel por padrão), não um branco próprio.
            v.background = if (foco) Estilo.fundoFocado(this@PainelRapidoActivity, Estilo.RAIO, Estilo.caixa(this@PainelRapidoActivity)) else Estilo.caixa(this@PainelRapidoActivity)
            (v as TextView).setTextColor(when { !foco -> Estilo.TEXTO_2; Estilo.focoEscurece(this@PainelRapidoActivity) -> Estilo.TEXTO_NO_FOCO; else -> Estilo.TEXTO })
        }
    }

    /**
     * Refaz a linha de perfis depois de criar, renomear ou apagar um perfil local, no mesmo lugar e aberta, com o foco
     * na bolinha de [focar] (null = na do perfil ativo; sem nenhuma, no "+"). A bolinha do topo também (o ativo pode
     * ter mudado ao apagar).
     */
    private fun refazerPerfis(focar: String?) {
        if (isFinishing) return
        val pai = linhaPerfis.parent as? ViewGroup ?: return
        val i = pai.indexOfChild(linhaPerfis)
        val lp = linhaPerfis.layoutParams
        pai.removeView(linhaPerfis)
        linhaPerfis = perfis()
        pai.addView(linhaPerfis, i, lp)
        val ativa = Perfil.ativa(this)
        fotoPerfil.setImageBitmap(PerfilAvatar.avatar(this, dp(BOTAO_DP), conta = if (visita) null else ativa))
        val alvo = linhaPerfis.findViewWithTag<View>(focar ?: ativa) ?: linhaPerfis.findViewWithTag<View>(TAG_MAIS)
        alvo?.requestFocus()
    }

    /** "Perfil de criança · ana: sim/não" para a conta [alvoCrianca] (e "Editar perfil · ana" se ela é um perfil local). */
    private fun mostrarCrianca() {
        val conta = alvoCrianca
        txtEditar?.let { e ->
            val local = conta != null && Perfil.ehLocal(conta)
            e.visibility = if (local && !visita) View.VISIBLE else View.GONE
            if (local) e.text = getString(R.string.pp_editar_linha, Perfil.nome(this, conta!!))
        }
        val t = txtCrianca ?: return
        conta ?: return
        t.text = getString(R.string.perfil_crianca_linha, Perfil.nome(this, conta),
            getString(if (PerfilCriancaTv.eCrianca(this, conta)) R.string.pr_ligado else R.string.perfil_crianca_nao))
    }

    private fun bolinhaPerfil(dentro: View, eAtiva: Boolean, aoClicar: () -> Unit) = FrameLayout(this).apply {
        isFocusable = true
        isClickable = true
        setPaddingRelative(dp(4), dp(4), dp(4), dp(4))
        background = anelPerfil(false, eAtiva)
        addView(dentro, FrameLayout.LayoutParams(-1, -1))
        setOnClickListener { aoClicar() }
    }

    private fun anelPerfil(foco: Boolean, eAtiva: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.TRANSPARENT)
        // foco = a borda creme do sistema; o perfil ativo, o laranja; os outros, sem contorno (26/11/2026)
        when { foco -> setStroke(dp(Estilo.ANEL_DP), Estilo.TEXTO); eAtiva -> setStroke(dp(Estilo.ANEL_DP), Estilo.ACENTO) }
    }

    // ---------------------------------------------------------------- tocando agora

    private fun midia(): View {
        imgMidiaApp = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(Estilo.RAIO_PEQUENO).toFloat())
            }
        }
        txtMidiaApp = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        txtMidiaTitulo = Estilo.texto(this, Estilo.Papel.CORPO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txtMidiaApp)
            addView(txtMidiaTitulo)
        }
        iconeTocar = IconeCard(this, "pausar")
        val tocar = botaoRedondo(iconeTocar, getString(R.string.pr_tocar_pausar)) {
            fundo.execute { TocandoAgoraTv.controlar(applicationContext, "alternar") }
            ui.removeCallbacks(medir); ui.postDelayed(medir, 400)   // sem tirar o agendado, cada OK criava outro ciclo de 3 s
        }
        val proxima = botaoRedondo(IconeCard(this, "proxima"), getString(R.string.pr_proxima)) {
            fundo.execute { TocandoAgoraTv.controlar(applicationContext, "proxima") }
            ui.removeCallbacks(medir); ui.postDelayed(medir, 600)   // sem tirar o agendado, cada OK criava outro ciclo de 3 s
        }
        cartaoMidia = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            visibility = View.GONE
            setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E2 - 4), dp(Estilo.E2 - 4), dp(Estilo.E2 - 4))
            background = Estilo.superficie(this@PainelRapidoActivity, false)
            addView(imgMidiaApp, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(Estilo.E2 - 4) })
            addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tocar, LinearLayout.LayoutParams(dp(BOTAO_DP), dp(BOTAO_DP)).apply { marginStart = dp(Estilo.E1) })
            addView(proxima, LinearLayout.LayoutParams(dp(BOTAO_DP), dp(BOTAO_DP)).apply { marginStart = dp(Estilo.E1) })
        }
        return cartaoMidia
    }

    private fun mostrarMidia(m: org.json.JSONObject?) {
        if (m == null) { if (!cartaoMidia.hasFocus()) cartaoMidia.visibility = View.GONE; return }
        val tocando = m.optBoolean("tocando")
        txtMidiaApp.text = "${m.optString("app")} · ${getString(if (tocando) R.string.pr_tocando else R.string.pr_pausado)}"
        val artista = m.optString("artista")
        txtMidiaTitulo.text = if (artista.isNotBlank()) "${m.optString("titulo")} — $artista" else m.optString("titulo")
        if (imgMidiaApp.tag != m.optString("pacote")) {
            imgMidiaApp.tag = m.optString("pacote")
            imgMidiaApp.setImageDrawable(try { Images.systemIcon("PainelRapidoActivity", packageManager, m.optString("pacote")) } catch (_: Exception) { null })
        }
        val novo = if (tocando) "pausar" else "tocar"
        if (iconeTocar.tag != novo) {
            // O ícone é desenhado pelo tipo: troca a view inteira dentro do botão, mantendo a cor do foco.
            iconeTocar.tag = novo
            val pai = iconeTocar.parent as FrameLayout
            val focado = pai.isFocused
            pai.removeView(iconeTocar)
            iconeTocar = IconeCard(this, novo).also { it.tag = novo; it.definirCor(if (focado) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO) }
            pai.addView(iconeTocar, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        cartaoMidia.visibility = View.VISIBLE
    }

    // ---------------------------------------------------------------- tiles

    private fun tiles(): View {
        tWifi = tile("wifi", "Wi-Fi") {
            // Ideia 54: com visita em casa e o Wi-Fi das visitas gravado, o OK mostra o QR (visita não mexe na rede da TV).
            if (ModoVisita.ativo(this) && WifiVisita.configurado(this)) WifiVisita.mostrarQr(this)
            else abrirEFechar(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        // Fones e caixas em um clique (BluetoothAudioActivity, 01/12/2026); parear um novo fica lá dentro.
        tBluetooth = tile("bluetooth", "Bluetooth") { abrirEFechar(Intent(this, BluetoothAudioActivity::class.java)) }
        tTimer = tile("timer", getString(R.string.pr_timer)) { trocarTimer() }
        val dormir = tile("dormir", getString(R.string.pr_dormir)) {
            val app = applicationContext
            finish()
            ui.postDelayed({ Desligamento.apagarTela(app) }, 300)
            // Sofy: em 8 s a tela tem que estar apagada.
            br.paulo.tvlauncher.observer.SofyRepairTv.expect(app, "tile:sleep", afterMs = 8_000) {
                app.getSystemService(android.os.PowerManager::class.java)?.isInteractive == false
            }
        }
        val protetor = tile("protetor", getString(R.string.pr_protetor)) { ligarProtetor() }
        // Áudio (17/11/2026): a "Saída de áudio" do sistema (a mesma do painel do Google: TV, fone, caixa Bluetooth).
        // Antes abria Tela e som, que começa em HDMI-CEC e deixa o som lá embaixo. Sem esse diálogo (ou sem permissão
        // para abri-lo), volta para Tela e som.
        tAudio = tile("audio", getString(R.string.pp_audio)) {
            try { startActivity(Intent(SAIDA_AUDIO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
            catch (_: Exception) { abrirEFechar(Intent(Settings.ACTION_SOUND_SETTINGS)) }
        }
        tDespertador = tile("despertador", getString(R.string.pr_despertador)) {
            abrirEFechar(TvScreens.intent(this, TvScreens.ALARMS))
        }
        tVisita = tile("visita", getString(R.string.pr_visita)) {
            // Modo hóspede (degrau 2): a visita só sai com o PIN, e sai junto com o hóspede.
            if (ModoHospede.ativo(this)) ModoHospede.desligarComPin(this) { mostrarVisita() }
            else { ModoVisita.definir(this, !ModoVisita.ativo(this)); mostrarVisita() }
        }
        mostrarVisita()
        // Casa (13/11/2026): as luzes e cenas do Home Assistant (CasaActivity), no lugar do "Google Home" do painel
        // do Google (a tela da casa do Google não tem intent público; ver Home.abrirGoogleHome).
        val casa = tile("casa", getString(R.string.pr_casa)) { abrirEFechar(Intent(this, CasaActivity::class.java)) }
        // Cenas (14/11/2026, ideia 4; degrau 3: sempre, com as cenas prontas Dormir, Novela e Jogo).
        val cenas = tile("cena", getString(R.string.pr_cenas)) { abrirEFechar(Intent(this, CenasActivity::class.java)) }
        // Ideia 42 (14/11/2026): filtro noturno e DNS também podem virar bloco; quais e em que ordem é escolha de
        // quem usa (Configurações > Aparência > Blocos do painel rápido, PainelBlocos). Sem escolha = o painel de antes.
        tFiltro = tile("filtro", getString(R.string.pb_filtro)) {
            Extras.alternar(this, Extras.Chave.FILTRO_NOTURNO)
            mostrarFiltro()
        }
        mostrarFiltro()
        val dns = tile("dns", getString(R.string.pb_dns)) { abrirEFechar(Intent(this, DnsActivity::class.java)) }
        dns.detalhe(Dns.rotulo(this))
        val porId = mapOf("wifi" to tWifi, "bluetooth" to tBluetooth, "timer" to tTimer, "dormir" to dormir, "protetor" to protetor,
            "audio" to tAudio, "despertador" to tDespertador, "visita" to tVisita, "casa" to casa, "cenas" to cenas,
            "filtro" to tFiltro, "dns" to dns)
        val visiveis = PainelBlocos.visiveis(PainelBlocosTv.escolhidos(this)) { id ->
            when (id) {
                "casa" -> CasaHA.configurado(this)
                "cenas" -> true   // degrau 3: a tela Cenas oferece as prontas (Dormir, Novela, Jogo) mesmo sem nenhuma criada
                else -> id in porId
            }
        }
        // Grade de 3 cartões (prévia aprovada 26/11/2026), na ordem escolhida em Blocos do painel rápido.
        val grade = android.widget.GridLayout(this).apply { columnCount = 3; clipChildren = false; clipToPadding = false }
        for (id in PainelBlocos.linhas(visiveis).flatten()) noGrid(grade, porId.getValue(id).casca.also { blocosNaTela += it })
        botoesDePlugins(grade)
        return grade
    }

    /**
     * Botões de outros apps (PluginTile, 24/11/2026): lidos fora da thread da tela e postos numa linha a mais no fim da
     * grade, só se houver algum ligado. O OK pede ao app a ação dele e redesenha com a resposta (ligado/desligado).
     */
    /** Um cartão na grade de 3, a coluna esticada por igual (a grade se arruma sozinha linha a linha). */
    private fun noGrid(grade: android.widget.GridLayout, v: View) {
        grade.addView(v, android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
            android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)).apply {
            width = 0; setMargins(dp(5), dp(4), dp(5), dp(6))
        })
    }

    private fun botoesDePlugins(grade: android.widget.GridLayout) {
        val app = applicationContext
        fundo.execute {
            val lista = runCatching { PluginTilesTv.botoes(app) }.getOrDefault(emptyList())
            if (lista.isEmpty()) return@execute
            ui.post {
                if (isFinishing || isDestroyed) return@post
                for (par in lista) {
                    val (instalado, b) = par
                    lateinit var t: Tile
                    fun aplicar(n: br.paulo.tvlauncher.screensaver.PluginTile.Botao) {
                        t.titulo.text = n.titulo
                        t.detalhe(n.detalhe)
                        t.ligado = n.estado == br.paulo.tvlauncher.screensaver.PluginTile.Estado.LIGADO
                    }
                    t = tile(b.icone, b.titulo) {
                        fundo.execute {
                            val novo = runCatching { PluginTilesTv.clicar(app, instalado) }.getOrNull()
                            ui.post { if (!isDestroyed && novo != null) aplicar(novo) }
                        }
                    }
                    aplicar(b)
                    blocosNaTela += t.casca
                    noGrid(grade, t.casca)
                }
            }
        }
    }

    /**
     * Um tile no molde do Google: ícone solto (18 dp) à esquerda; nome (18 sp) e, só quando diz algo, o detalhe (16 sp).
     * Uma coluna (Brainstorm 26/11): o texto tem a largura toda do painel, ~200 dp.
     */
    private fun tile(tipoIcone: String, titulo: String, aoClicar: () -> Unit): Tile {
        val icone = IconeCard(this, tipoIcone)
        val tit = Estilo.texto(this, Estilo.Papel.CORPO, titulo).apply {
            // Até 2 linhas (caça 02/12/2026: "Bildschirmsch…", "Προφύλαξη οθ…"): nome longo quebra em vez de cortar; palavra
            // única longa quebra no hífen suave da tradução (de/nl), com o hífen aparecendo só quando quebra.
            textSize = TILE_SP; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
            hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
        }
        val det = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply {
            textSize = DETALHE_SP; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false; visibility = View.INVISIBLE
        }
        // O cartão das Fileiras (prévia aprovada 26/11/2026): caixa com o ícone no centro; nome e estado embaixo.
        val caixa = FrameLayout(this).apply {
            addView(icone, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        val casca = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            isFocusable = true
            isClickable = true
            addView(caixa, LinearLayout.LayoutParams(-1, dp(TILE_DP)))
            addView(tit, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            addView(det, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
            setOnClickListener { aoClicar() }
        }
        val t = Tile(casca, caixa, icone, tit, det)
        casca.setOnFocusChangeListener { v, foco ->
            t.pintar()
            // Passada na TV (12/11): o tile da última linha ganhava o foco cortado pela borda do painel. Rola até caber.
            if (foco) v.post { mostrarLinhaInteira(v) }
            caixa.animate().scaleX(if (foco) Estilo.ESCALA_CARD else 1f).scaleY(if (foco) Estilo.ESCALA_CARD else 1f).setDuration(Estilo.FOCO_MS).start()
        }
        t.pintar()
        return t
    }

    private fun mostrarRede(r: Rede.Resultado?) {
        when {
            r == null -> {}
            !r.conectado -> { tWifi.ligado = false; tWifi.titulo.text = "Wi-Fi"; tWifi.detalhe(getString(R.string.pp_conectar)) }
            else -> {
                tWifi.ligado = true
                tWifi.titulo.text = r.nome
                val sinal = getString(when (r.nivel) { 0 -> R.string.pr_sinal_bom; 1 -> R.string.pr_sinal_medio; else -> R.string.pr_sinal_fraco })
                tWifi.detalhe(sinal)   // "Sinal bom", não "433 Mbps" (jargão; crítica de design 19/11/2026)
            }
        }
    }

    /**
     * Bluetooth sem pedir permissão de Bluetooth: o que está conectado aparece como aparelho de entrada (o controle) ou
     * como saída de som (fone, caixa). Na Sala (dumpsys input, 11/11/2026) só o "Chromecast Remote" (bus 0x0005, Bluetooth)
     * é externo; os de fábrica (vad_keypad, gpio_keypad, cec_input, input_btrcu) não são. O virtual-remote também é
     * externo, por isso o filtro pelo nome. Filtrar por fabricante contava 5.
     */
    private fun mostrarBluetooth() {
        val audio = try {
            getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }?.productName?.toString()
        } catch (_: Exception) { null }
        val controles = try {
            InputDevice.getDeviceIds().toList().mapNotNull { id -> InputDevice.getDevice(id) }
                .filter { it.isExternal && !it.isVirtual && !it.name.startsWith("virtual", ignoreCase = true) }
        } catch (_: Exception) { emptyList() }
        // O controle aparece com o nome de fábrica ("Chromecast Remote"), que não cabe no tile: vira "Controle".
        val nomes = listOfNotNull(audio) + controles.map {
            if (it.name.contains("remote", ignoreCase = true)) getString(R.string.pr_bt_controle) else it.name
        }
        tBluetooth.ligado = nomes.isNotEmpty()
        tBluetooth.detalhe(when {
            nomes.isEmpty() -> ""
            nomes.size == 1 -> nomes[0]
            else -> getString(R.string.pr_bt_conectados, nomes.size)
        })
    }

    /** Timer de suspensão (Desligamento.kt): cada OK passa para a próxima opção (15, 30, 60, 90, 120 min, desligado). */
    private fun trocarTimer() {
        // O que falta (arredondado para cima) só serve de base para um timer marcado antes de guardarmos o escolhido.
        val faltam = Desligamento.marcado(this)?.let { ((it - System.currentTimeMillis() + 59_999) / 60_000).toInt() }
        val proximo = proximoTimer(Desligamento.escolhido(this), faltam)
        if (proximo == null) Desligamento.cancelar(this) else Desligamento.agendar(this, proximo)
        mostrarTimer()
    }

    private fun mostrarTimer() {
        val em = Desligamento.marcado(this)
        tTimer.ligado = em != null
        tTimer.detalhe(if (em == null) "" else getString(R.string.pr_timer_as, DateFormat.getTimeFormat(this).format(Date(em))))
    }

    /** O próximo alarme do despertador: "Amanhã, 6:30", "Hoje, 22:00" ou "qua., 6:30". */
    private fun mostrarDespertador() {
        val p = try { Despertador.proximo(this) } catch (_: Exception) { null }
        tDespertador.ligado = p != null
        tDespertador.detalhe(p?.let { (_, em) ->
            val hora = DateFormat.getTimeFormat(this).format(Date(em))
            val dia = when {
                DateUtils.isToday(em) -> getString(R.string.pr_hoje)
                DateUtils.isToday(em - DateUtils.DAY_IN_MILLIS) -> getString(R.string.pr_amanha)
                else -> DateFormat.format("EEE", Date(em)).toString()
            }
            "$dia $hora"
        } ?: "")
    }

    /** Filtro noturno (ideia 42): ligado = a chave; o detalhe diz o horário em que ele age. */
    private fun mostrarFiltro() {
        val ligado = Extras.ligado(this, Extras.Chave.FILTRO_NOTURNO)
        tFiltro.ligado = ligado
        tFiltro.detalhe(if (!ligado) "" else TimeText.minuteOfDay(FiltroNoturno.inicio(this)) +
            "–" + TimeText.minuteOfDay(FiltroNoturno.fim(this)))
    }

    private fun mostrarVisita() {
        val ativo = ModoVisita.ativo(this)
        tVisita.ligado = ativo
        tVisita.detalhe(if (ativo) getString(R.string.pr_ligado) else "")
    }

    /** A saída de som em uso: fone/caixa Bluetooth, receiver pelo HDMI ARC, ou a própria TV pelo HDMI. */
    private fun mostrarAudio() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val saidas = try { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() } catch (_: Exception) { return }
        val bt = saidas.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }
        // Só diz algo quando o som sai por um lugar diferente do normal (fone ou caixa Bluetooth, receiver pelo ARC).
        tAudio.ligado = bt != null
        tAudio.detalhe(when {
            bt != null -> bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
            saidas.any { it.type == AudioDeviceInfo.TYPE_HDMI_ARC || it.type == AudioDeviceInfo.TYPE_HDMI_EARC } -> getString(R.string.pr_audio_arc)
            else -> ""
        })
    }

    /**
     * Liga o protetor de tela agora (o nosso, ProtetorTela). App comum não tem API para isso; o shell próprio tem a
     * permissão WRITE_DREAM_STATE e chama IDreamManager.dream() direto (`service call dreams 1`: dream() é a 1ª função
     * da interface do Android 10 ao 14). O `cmd dreams start-dreaming` NÃO serve: exige root (medido na Sala, 11/11/2026,
     * "Must be root to call Dream shell commands") e o painel fechava sem ligar nada.
     *
     * Sem shell, ou se a chamada não respondeu: abre o aviso "Acesso remoto parado" com o botão Parear de novo
     * (SaudeAvisoActivity). Antes abria Settings.ACTION_DREAM_SETTINGS, que NÃO existe no Google TV ("No activity
     * found", Sala 25/11/2026): com o shell fora, o clique não fazia nada e não dizia nada.
     */
    private fun ligarProtetor() {
        val app = applicationContext
        finish()
        // Ação sem efeito (Sofy, 25/11/2026): em 6 s o protetor tem que estar na tela; se não, ela vai atrás do shell.
        br.paulo.tvlauncher.observer.SofyRepairTv.expect(app, "tile:screensaver", setOf(br.paulo.tvlauncher.observer.SofyRepair.Need.SHELL), 6_000) { TvScreensaver.isOpen() }
        Fundo.rodar {
            val r = shell(app, "service call dreams 1", 10_000)
            if (!chamadaRespondeu(r)) ui.post { avisarSemShell(app) }
        }
    }

    /** Tile que precisa do shell e ele está fora: diz isso e oferece parear de novo, em vez de não fazer nada. */
    private fun avisarSemShell(app: android.content.Context) {
        val ctx: android.content.Context = TvAccessibility.service ?: app   // abre tela vindo de segundo plano
        try {
            ctx.startActivity(TvScreens.intent(ctx, TvScreens.HEALTH_WARNING).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(TvScreens.HEALTH_WARNING_EXTRA_SHELL, true)
                .putExtra(TvScreens.HEALTH_WARNING_EXTRA_MINUTES, br.paulo.tvlauncher.privilege.SaudeAcesso.minutosForaShell(app)))
        } catch (e: Exception) { android.util.Log.w("TvLauncher.Painel", "sem shell e sem aviso: $e") }
    }

    // ---------------------------------------------------------------- notificações

    private fun secaoAvisos(): View {
        txtSecao = Estilo.secao(this, getString(R.string.pr_notificacoes))
        linhaSecao = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(txtSecao, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return linhaSecao
    }

    /** "Limpar tudo": pílula no pé do painel, só com notificação para limpar. */
    private fun botaoLimpar(): View {
        limpar = Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.pr_limpar_tudo)).apply {
            isFocusable = true
            isClickable = true
            typeface = Estilo.fonte(500)
            setPaddingRelative(dp(Estilo.E2 - 4), dp(7), dp(Estilo.E2 - 4), dp(7))
            background = Estilo.caixa(this@PainelRapidoActivity)
            setOnClickListener {
                NotificacoesTv.atuais.forEach { OuvinteNotificacoes.dispensar(it.chave) }
                AvisoTv.limparHistorico(this@PainelRapidoActivity)
            }
            setOnFocusChangeListener { v, foco ->
                // Foco do padrão único (26/11/2026): o jeito escolhido (Anel por padrão), não um branco próprio.
                v.background = if (foco) Estilo.fundoFocado(this@PainelRapidoActivity, Estilo.RAIO, Estilo.caixa(this@PainelRapidoActivity)) else Estilo.caixa(this@PainelRapidoActivity)
                (v as TextView).setTextColor(when { !foco -> Estilo.TEXTO_2; Estilo.focoEscurece(this@PainelRapidoActivity) -> Estilo.TEXTO_NO_FOCO; else -> Estilo.TEXTO })
            }
        }
        return limpar
    }

    private var assinaturaAvisos: String? = null

    private fun preencherAvisos() {
        val focoDentro = listaAvisos.hasFocus() || limpar.hasFocus()
        val avisos = NotificacoesTv.atuais
        val daTv = AvisoTv.historico(this)
        val mural = if (Extras.ligado(this, Extras.Chave.MURAL) && !ModoVisita.ativo(this)) Mural.ler(this) else Mural.Conteudo()
        // Mudança em notificação de outro app que não aparece aqui (ou repetida): não redesenha, o foco fica onde está.
        val assinatura = buildString {
            append(OuvinteNotificacoes.conectado)
            avisos.take(12).forEach { append('\u0001').append(it.chave).append('|').append(it.titulo).append('|').append(it.texto) }
            daTv.forEach { append('\u0002').append(it.quando).append('|').append(it.titulo).append('|').append(it.texto) }
            mural.recados.forEach { append('\u0003').append(it).append(mural.lido(it)) }
            mural.compras.forEach { append('\u0004').append(it) }
        }
        if (assinatura == assinaturaAvisos && listaAvisos.childCount > 0) return
        assinaturaAvisos = assinatura
        // Onde estava o foco: a linha (pela marca) e se era o X dela.
        val focado = listaAvisos.findFocus()
        var linhaFocada: View? = focado
        while (linhaFocada != null && linhaFocada.parent !== listaAvisos) linhaFocada = linhaFocada.parent as? View
        val chaveFocada = linhaFocada?.tag as? String
        val indiceFocado = linhaFocada?.let { listaAvisos.indexOfChild(it) } ?: -1
        val noX = focado?.tag == TAG_X
        listaAvisos.removeAllViews()
        txtSecao.text = if (avisos.isEmpty()) getString(R.string.pr_notificacoes)
            else "${getString(R.string.pr_notificacoes)} · ${avisos.size}"
        limpar.visibility = if (avisos.isEmpty() && daTv.isEmpty()) View.GONE else View.VISIBLE
        if (avisos.isEmpty()) {
            listaAvisos.addView(Estilo.texto(this, Estilo.Papel.LEGENDA,
                getString(if (OuvinteNotificacoes.conectado) R.string.pr_sem_notificacoes else R.string.pr_notificacoes_desligadas)))
        }
        val agora = System.currentTimeMillis()
        for ((i, a) in avisos.take(12).withIndex()) {
            listaAvisos.addView(linhaAviso(a, agora), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
        }
        // Central de avisos (ideia 35): os últimos avisos do próprio launcher (chuva, recado, manutenção...), que antes
        // sumiam quando o seguinte chegava. OK mostra de novo na tela; o X tira da lista.
        if (daTv.isNotEmpty()) {
            listaAvisos.addView(Estilo.secao(this, getString(R.string.pr_avisos_tv) + " · ${daTv.size}"))
            val app = "Sofaly"   // nome do produto, não traduz
            for ((i, h) in daTv.withIndex()) {
                val a = NotificacoesTv.Aviso("tv:${h.quando}", packageName, app, h.titulo, h.texto, h.quando)
                listaAvisos.addView(linhaAviso(a, agora,
                    aoAbrir = {
                        AvisoTv.mostrar(this, h.titulo, h.texto, 15, som = false, guardarSeApagada = false, historico = false); true
                    },
                    aoDispensar = { AvisoTv.dispensarDoHistorico(this, h.quando) }),
                    LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
            }
        }
        // Mural na TV (ideia 39): a lista de compras do protetor, aqui com o controle: OK risca o item.
        val compras = mural.compras
        // Ideia 95: os recados fixos, editáveis pela TV: OK marca como lido (sai do protetor), X apaga.
        if (mural.recados.isNotEmpty()) {
            listaAvisos.addView(Estilo.secao(this, getString(R.string.pg_recado) + " · ${mural.recados.size}"))
            for ((i, r) in mural.recados.withIndex())
                listaAvisos.addView(linhaRecado(r, mural.lido(r)), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
        }
        if (compras.isNotEmpty()) {
            listaAvisos.addView(Estilo.secao(this, getString(R.string.pg_compras) + " · ${compras.size}"))
            for ((i, item) in compras.withIndex())
                listaAvisos.addView(linhaCompra(item), LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(Estilo.E1) })
        }
        if (focoDentro) {
            val linhas = (0 until listaAvisos.childCount).map { listaAvisos.getChildAt(it) }
            val focaveis = linhas.map { focavelDaLinha(it) != null }
            val alvo = linhaDoFoco(linhas.map { it.tag as? String }, focaveis, chaveFocada, indiceFocado)?.let { linhas[it] }
            val v = alvo?.let { l -> (if (noX) l.findViewWithTag<View>(TAG_X) else null) ?: focavelDaLinha(l) }
            (v ?: blocosNaTela.lastOrNull() ?: tVisita.casca).requestFocus()
        }
    }

    /** O cartão focável de uma linha da lista (a própria linha, se ela é focável; senão o 1º filho). */
    private fun focavelDaLinha(l: View): View? =
        if (l.isFocusable) l else (l as? ViewGroup)?.getChildAt(0)?.takeIf { it.isFocusable }

    private fun linhaAviso(
        a: NotificacoesTv.Aviso, agora: Long,
        aoAbrir: () -> Boolean = { OuvinteNotificacoes.abrir(a.chave) },
        aoDispensar: () -> Unit = { OuvinteNotificacoes.dispensar(a.chave) },
    ): View {
        val quando = NotificacoesTv.haQuanto(a.quando, agora, getString(R.string.pr_ontem), getString(R.string.pr_agora))
        val icone = ImageView(this).apply {
            setImageDrawable(try { Images.systemIcon("PainelRapidoActivity", packageManager, a.pacote) } catch (_: Exception) { null })
            clipToOutline = true
            outlineProvider = circulo()
        }
        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Estilo.texto(this@PainelRapidoActivity, Estilo.Papel.LEGENDA, "${a.app} · $quando").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(Estilo.texto(this@PainelRapidoActivity, Estilo.Papel.CORPO, a.titulo).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            if (a.texto.isNotBlank()) addView(Estilo.texto(this@PainelRapidoActivity, Estilo.Papel.LEGENDA, a.texto).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        }
        val cartao = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E1 + 4), dp(Estilo.E2 - 4), dp(Estilo.E1 + 4))
            background = Estilo.superficie(this@PainelRapidoActivity, false)
            addView(icone, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(Estilo.E2 - 4) })
            addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { if (aoAbrir()) finish() }
            setOnFocusChangeListener { v, foco ->
                Estilo.focarLinha(v, foco)
                v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
            }
        }
        val dispensar = botaoRedondo(IconeCard(this, "fechar"), getString(R.string.pr_dispensar)) { aoDispensar() }.apply { tag = TAG_X }
        val linha = LinearLayout(this).apply {
            tag = "n:" + a.chave
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            addView(cartao, LinearLayout.LayoutParams(0, -2, 1f))
            addView(dispensar, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(Estilo.E1) })
        }
        // O X é mais baixo que o cartão: com o foco nele, a rolagem só garantia o X à vista e o cartão ficava cortado
        // embaixo (foto do dono, 11/11). Com o foco no cartão ou no X, a rolagem mostra a linha inteira, com folga
        // para o cartão crescer no foco.
        for (v in listOf(cartao, dispensar)) {
            val anterior = v.onFocusChangeListener
            v.setOnFocusChangeListener { alvo, foco ->
                anterior?.onFocusChange(alvo, foco)
                if (foco) linha.post { mostrarLinhaInteira(linha) }
            }
        }
        return linha
    }

    /** Ideia 95: um recado do mural. OK marca/desmarca como lido; o X apaga (o painel e o Claude veem na hora). */
    private fun linhaRecado(recado: String, lido: Boolean): View {
        val texto = Estilo.texto(this, Estilo.Papel.CORPO, if (lido) "\u2713 " + recado else recado).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            alpha = if (lido) 0.6f else 1f
        }
        val cartao = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E1 + 4), dp(Estilo.E2 - 4), dp(Estilo.E1 + 4))
            background = Estilo.superficie(this@PainelRapidoActivity, false)
            addView(texto)
            if (lido) addView(Estilo.texto(this@PainelRapidoActivity, Estilo.Papel.LEGENDA, getString(R.string.mu_ok_nao_lido)))   // "Lido" (sem a dica do OK)
            contentDescription = getString(if (lido) R.string.mu_lido_desc else R.string.mu_nao_lido_desc, recado)
            setOnFocusChangeListener { v, foco ->
                Estilo.focarLinha(v, foco)
                v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
            }
            setOnClickListener {
                fundo.execute {
                    Mural.editar(applicationContext) { Mural.marcarLido(it, recado, !lido) }
                    ui.post { if (!isFinishing) preencherAvisos() }
                }
            }
        }
        val apagar = botaoRedondo(IconeCard(this, "fechar"), getString(R.string.mu_apagar, recado)) {
            fundo.execute {
                Mural.editar(applicationContext) { Mural.remover(it, Mural.Lista.RECADOS, recado) }
                ui.post { if (!isFinishing) preencherAvisos() }
            }
        }.apply { tag = TAG_X }
        return LinearLayout(this).apply {
            tag = "r:$recado"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            addView(cartao, LinearLayout.LayoutParams(0, -2, 1f))
            addView(apagar, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(Estilo.E1) })
        }
    }

    /** Um item da lista de compras. OK risca na hora e tira do mural meio segundo depois (dá para ver o que saiu). */
    private fun linhaCompra(item: String): View = Estilo.texto(this, Estilo.Papel.CORPO, item).apply {
        tag = "c:$item"
        isFocusable = true
        isClickable = true
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        contentDescription = getString(R.string.mural_riscar, item)
        setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E1 + 4), dp(Estilo.E2 - 4), dp(Estilo.E1 + 4))
        background = Estilo.superficie(this@PainelRapidoActivity, false)
        setOnFocusChangeListener { v, foco ->
            Estilo.focarLinha(v, foco)
            v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
        }
        setOnClickListener {
            if (paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG != 0) return@setOnClickListener
            paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
            alpha = 0.6f
            fundo.execute {
                Mural.editar(applicationContext) { Mural.remover(it, Mural.Lista.COMPRAS, item) }
                ui.postDelayed({ if (!isFinishing) preencherAvisos() }, 500)
            }
        }
    }

    /** Rola o painel até a linha caber inteira, com uma folga embaixo (o foco cresce 2% e tem sombra). */
    private fun mostrarLinhaInteira(linha: View) {
        val folga = dp(Estilo.E2)
        linha.requestRectangleOnScreen(android.graphics.Rect(0, -folga, linha.width, linha.height + folga), false)
    }

    // ---------------------------------------------------------------- utilidades

    /** Abre outra tela e fecha o painel (como o do Google: o painel não fica por baixo do que abriu). */
    private fun abrirEFechar(i: Intent) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            br.paulo.tvlauncher.observer.SofyRepairTv.expectScreen(applicationContext, "tile:" + (i.component?.shortClassName ?: i.action ?: "tela"), i)
        }
        catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
        finish()
    }

    private fun circulo() = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
    }

    private fun dp(v: Int) = Estilo.dp(this, v)
}
