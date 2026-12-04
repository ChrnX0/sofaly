package br.paulo.tvlauncher.screensaver

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.DicasClima
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.TocandoAgora
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.home.MovimentoAdaptativo
import br.paulo.tvlauncher.image.BakedGradient
import br.paulo.tvlauncher.home.FundoMeu
import br.paulo.tvlauncher.home.criarFundo
import br.paulo.tvlauncher.observer.SofyDrawable
import br.paulo.tvlauncher.observer.SofyPolicy
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.weather.RainChance
import br.paulo.tvlauncher.weather.ArcoSol
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.Forecast
import br.paulo.tvlauncher.weather.ForecastData
import br.paulo.tvlauncher.weather.ForecastText
import br.paulo.tvlauncher.weather.IconesClima
import br.paulo.tvlauncher.weather.Lua
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * A home que adormece (21/11/2026, Paulo: "a tela de descanso nada mais é do que a tela de clima, mas mais simplificada").
 *
 * Porquê: o descanso antigo era outro mundo (pintura, fotos da NASA, 14 liga/desliga). O Paulo quer uma coisa só: a
 * mesma tela inicial, com o MESMO fundo, que só troca a cruz pela hora e pelo tempo quando ninguém mexe.
 * Para quê: quem passa pela sala lê de longe a hora, a temperatura e a frase do dia; quem quer mais aperta ↑/↓ (ou
 * espera) e a faixa de baixo passa por horas, dias, dicas, medidas, ar, sol, lua e agenda, uma linha por vez.
 * Fino e calmo (Paulo: "nada gritante ou bruto"): pesos leves, sem maiúsculas, sem laranja (o fio que contava o tempo saiu em 25/11/2026).
 * Como: um FrameLayout com o fundo do tema ([criarFundo]), um véu leve para o texto ler em qualquer fundo, o topo
 * (o widget de hora e tempo, no formato do relógio clássico do Android) e a faixa, que começa pela frase do dia. A faixa roda sozinha a cada [rotateSeconds] (0 = só o controle). Contra marcar
 * a tela: depois de [ESCURECER_MS] sem tecla tudo escurece devagar até ficar pálido, e a informação anda uns dp a cada
 * 2 min. Protótipo aprovado: https://claude.ai/artifact/59oNVmEGdFx7FMevpSoW8F (versão 3).
 * Referências: modo ambiente do Google TV/Apple TV, resumo em uma frase do Google Weather, dicas do AccuWeather; tempos
 * do transitions.dev (troca da faixa 450 ms, curva suave 0.22,1,0.36,1; escurecer em 6 s).
 */
class SleepingHome(private val ctx: Context) {

    /** O que uma tecla faz no descanso (fora do companion para ser SleepingHome.Acao). */
    enum class Acao { ANTERIOR, PROXIMA, PASSAR, FECHAR }

    companion object {
        /** Prefs "launcher" (entram no backup). */
        const val KEY_ROTATE = "sleeping_rotate_s"
        const val KEY_GLASS = "sleeping_glass"
        /** "Tocando agora" sob a hora (desligado por padrão): só aparece enquanto toca algo ([TocandoAgora.linhaDescanso]). */
        const val KEY_NOW_PLAYING = "sleeping_now_playing"
        /** A ilha do descanso mais útil (03/12/2026, as 3 propostas; desligadas por padrão): o tempo mudando, quanto falta
         *  para o compromisso e, à noite, o 1º compromisso de amanhã ([SleepingIsland.ler] com idle). */
        const val KEY_ISLAND_WEATHER = "sleeping_island_weather"
        const val KEY_ISLAND_COUNTDOWN = "sleeping_island_countdown"
        const val KEY_ISLAND_TOMORROW = "sleeping_island_tomorrow"
        val ROTATE_OPTIONS = listOf(15, 30, 60, 0)
        const val ESCURECER_MS = 10 * 60_000L
        const val ESCURECER_ANIM_MS = 6_000L
        const val ESCURO_ALFA = 0.55f
        const val DESLOCAR_MS = 2 * 60_000L
        const val ATUALIZAR_MS = 15 * 60_000L
        /** De quanto em quanto a ilha do descanso relê a fila (campainha, despertador, lembrete, tocando...). */
        const val ILHA_MS = 20_000L
        /** De quanto em quanto o fundo vivo (Céu, Galeria) recebe a hora de agora: o mesmo minuto da HOME. */
        const val CEU_ANDA_MS = 60_000L
        const val TROCA_MS = 450L
        /** Marca a janela da faixa (o teste de telas acha as linhas por ela). */
        const val TAG_JANELA = "sleeping-strip"

        fun rotateSeconds(ctx: Context): Int = prefs(ctx).getInt(KEY_ROTATE, 15).let { if (it in ROTATE_OPTIONS) it else 15 }
        fun nextRotate(atual: Int): Int = ROTATE_OPTIONS[(ROTATE_OPTIONS.indexOf(atual).coerceAtLeast(0) + 1) % ROTATE_OPTIONS.size]
        fun setRotate(ctx: Context, s: Int) = prefs(ctx).edit().putInt(KEY_ROTATE, s).apply()
        /**
         * O fundo do descanso (Paulo, 22/11/2026: "a priori é o mesmo da home, mas nas configs o user pode escolher se passa
         * várias imagens/vídeos ou se quer uma imagem na home e outra no descanso... deixar o user fazer o que quiser"):
         *  - [BG_HOME] (padrão): o tema da home;
         *  - o nome de um [Tema]: outro tema só no descanso;
         *  - [BG_FILE]: uma foto, GIF ou vídeo só do descanso ([KEY_FILE]);
         *  - [BG_PHOTOS]: fotos e vídeos passando (painel, pasta da rede e as pastas da TV), por cima do tema da home.
         * Um valor que não vale mais (tema sem arquivo, arquivo apagado) cai na home.
         */
        const val KEY_BACKGROUND = "sleeping_background"
        const val KEY_FILE = "sleeping_file"
        const val BG_HOME = "home"
        const val BG_FILE = "file"
        const val BG_PHOTOS = "photos"
        fun file(ctx: Context): java.io.File? = prefs(ctx).getString(KEY_FILE, null)?.let { java.io.File(it) }?.takeIf { it.isFile && it.canRead() }
        fun setFile(ctx: Context, f: java.io.File?) = prefs(ctx).edit().putString(KEY_FILE, f?.path).apply()
        fun backgroundOptions(ctx: Context): List<String> =
            listOf(BG_HOME) + Tema.disponiveis(ctx).map { it.name } + listOf(BG_FILE, BG_PHOTOS)
        fun background(ctx: Context): String {
            val v = prefs(ctx).getString(KEY_BACKGROUND, BG_HOME) ?: BG_HOME
            return when {
                v == BG_FILE -> if (file(ctx) != null) v else BG_HOME
                v in backgroundOptions(ctx) -> v
                else -> BG_HOME
            }
        }
        fun setBackground(ctx: Context, v: String) = prefs(ctx).edit().putString(KEY_BACKGROUND, v).apply()
        /** O tema que o descanso desenha embaixo de tudo (no "arquivo só do descanso", ele fica no lugar). */
        fun backgroundTheme(ctx: Context): Tema = background(ctx).let { v -> Tema.disponiveis(ctx).firstOrNull { it.name == v } } ?: Tema.atual(ctx)
        fun glass(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_GLASS, false)
        fun setGlass(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_GLASS, v).apply()
        fun nowPlaying(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NOW_PLAYING, false)
        fun setNowPlaying(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean(KEY_NOW_PLAYING, v).apply()
        fun islandOption(ctx: Context, key: String): Boolean = prefs(ctx).getBoolean(key, false)
        fun setIslandOption(ctx: Context, key: String, v: Boolean) = prefs(ctx).edit().putBoolean(key, v).apply()
        private fun prefs(ctx: Context) = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)

        /** O que uma tecla faz no descanso. Pura (SleepingHomeTest). */
        fun acao(keyCode: Int): Acao = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> Acao.ANTERIOR
            KeyEvent.KEYCODE_DPAD_DOWN -> Acao.PROXIMA
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> Acao.PASSAR   // volume não acorda
            else -> Acao.FECHAR   // HOME, VOLTAR e as outras acordam a TV e devolvem a cruz
        }

        /**
         * Quanto falta até a próxima meia-noite do fuso, mais [folga] (a leitura cai já no dia novo). A faixa do Clássico
         * relê aniversário, jogo e agenda nessa hora: o [ATUALIZAR_MS] de 15 min deixava "Ana faz anos amanhã" na tela até
         * 00:15 do aniversário (caça r26). Pura (SleepingHomeTest).
         */
        fun msAteMeiaNoite(agora: Long, fuso: java.util.TimeZone = java.util.TimeZone.getDefault(), folga: Long = 5_000L): Long {
            val z = fuso.toZoneId()
            val meiaNoite = java.time.Instant.ofEpochMilli(agora).atZone(z).toLocalDate().plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
            return meiaNoite - agora + folga
        }

        /** Próxima linha da faixa, em carrossel (da última volta à primeira). Pura. */
        fun girar(atual: Int, passo: Int, total: Int): Int = if (total <= 0) 0 else ((atual + passo) % total + total) % total
    }

    private val ui = Handler(Looper.getMainLooper())
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d + 0.5f).toInt()
    private val suave = Estilo.TEXTO_2
    private val azulChuva = 0xD98EC5FF.toInt()
    private val curva = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    val raiz = FrameLayout(ctx).apply { setBackgroundColor(DesignTokens.NIGHT_DEEP) }
    /** O que anda contra marcar a tela (o fundo fica parado). */
    val camadaInfo = FrameLayout(ctx)
    private val escuro = View(ctx).apply { setBackgroundColor(Color.BLACK); alpha = 0f }
    private val topoDireita = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.START }
    /** Roboto Thin/Light do sistema: o traço fino do widget de referência. Onde não houver, o Android cai na padrão. */
    private val fina: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val leve: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val lugar = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); setTextColor(br.paulo.tvlauncher.home.COR_DICA_DESCANSO); typeface = leve; visibility = View.GONE; maxLines = 1
        setShadowLayer(10 * ctx.resources.displayMetrics.density, 0f, ctx.resources.displayMetrics.density, 0x59000000)
    }
    /** "Tocando agora": mesma letra e sombra da dica sob a data; some (GONE) quando a opção está desligada ou nada toca. */
    private val tocando = TextView(ctx).apply {
        tamanho(this, 20f); setTextColor(br.paulo.tvlauncher.home.COR_DICA_DESCANSO); typeface = leve; sombra(this)
        visibility = View.GONE; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = (360 * d).toInt()
    }
    private val faixa = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val janela = FrameLayout(ctx).apply { clipChildren = true; tag = TAG_JANELA }
    private var sofy: SofyDrawable? = null
    /** A hora no jeito escolhido ([SleepingLook.Clock]). */
    private var relogio: SleepingClock? = null
    /** Os pontinhos do cartão vivo (um por linha da faixa; o aceso é a que está na tela). */
    private val pontos = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    /** O movimento do céu da noite na faixa (parado junto com a Sofy). */
    private var ceuMov: NightSkyMotion? = null

    private class Linha(val nome: String, val view: View)
    private var linhas: List<Linha> = emptyList()
    private var atual = 0
    private var passo = 0
    private var escurecido = false
    private var solto = false

    // ------------------------------------------------------------------ montar

    /**
     * O fundo desenhado embaixo de tudo, para receber o tempo (plano "Clima", PR 3, 01/12/2026). Antes ninguém chamava o
     * [br.paulo.tvlauncher.home.FundoVivo.atualizar] dele no descanso: o Céu ficava no grafite e a Galeria sem a pintura.
     */
    private var fundoVivo: View? = null

    /** O último tempo passado ao fundo (para o teste de telas conferir que chegou). */
    var ultimoCeu: br.paulo.tvlauncher.home.EstadoCeu? = null
        private set

    fun montar(): View {
        val noFundo: (() -> Unit) -> Unit = { bloco -> Fundo.rodar("descanso-fundo") { bloco() } }
        val arquivoProprio = if (background(ctx) == BG_FILE) file(ctx) else null
        // "Igual à tela inicial" com a barra única: a mesma foto da barra (Vale, Serra, Noite), não o tema por baixo dela
        // (Paulo, 25/11/2026: "o fundo da home não é igual ao fundo do descanso"). "Do tema" na barra continua no tema.
        val v = background(ctx)
        val fotoDaBarra = br.paulo.tvlauncher.home.StripBackground.choice(ctx).takeIf {
            // Fileiras também (28/11/2026: a home nas Fileiras mostra a foto, o descanso caía no fundo escuro do tema)
            (v == BG_HOME || v == BG_PHOTOS) &&
                it != br.paulo.tvlauncher.home.StripBackground.Choice.THEME
        }
        val fundo = when {
            arquivoProprio != null -> FundoMeu(ctx, noFundo, arquivoProprio).apply { setBackgroundColor(Color.BLACK) }
            fotoDaBarra != null -> br.paulo.tvlauncher.home.PhotoBackground(ctx, fotoDaBarra, noFundo)
            else -> criarFundo(ctx, backgroundTheme(ctx), decoracao = false, noFundo)
        }
        fundoVivo = fundo
        raiz.addView(fundo, FrameLayout.LayoutParams(-1, -1))
        // Fotos e vídeos passando: um palco por cima do fundo e por baixo do véu e do texto. Só no descanso de tela: o
        // SleepingHome só é montado pelo ProtetorTela (o DreamService). A "home que vai escurecendo" não passa por aqui (ela
        // segura a tela acesa e o descanso não entra), por isso a linha do fundo some das Configurações nesse modo e o
        // painel avisa como trocar (PanelScreensaver, caça r25).
        if (v == BG_PHOTOS) montarPalco()
        // Véu: só luz, não caixa. Escurece um pouco em cima e embaixo, onde mora o texto, para ler em qualquer fundo.
        raiz.addView(View(ctx).apply {
            // Fita pronta e esticada (BakedGradient): o descanso fica horas na tela; degradê calculado a cada quadro pesava.
            background = BakedGradient.of("screensaver/SleepingHome", ctx.resources, GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x73000000, 0x1A000000, 0x1A000000, 0x8C000000.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))

        val coluna = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(48), dp(30), dp(48), dp(22)) }
        // Topo: o widget clássico de hora e tempo do Android (referência que o Paulo mandou, 21/11/2026): hora,
        // data e a dica do guarda-chuva, um fio vertical, e o tempo ao lado (ícone, temperatura, máxima/mínima).
        // A hora tem 7 jeitos e o conjunto vai para o canto que a pessoa escolher (SleepingLook, 25/11/2026).
        val lugarEscolhido = SleepingLook.place(ctx)
        val estiloCartao = SleepingLook.card(ctx)
        val hora = SleepingClock(ctx, SleepingLook.clock(ctx), fina, leve, !semMovimento()).also { relogio = it }
        val ladoTopo = gravidadeDoLado(lugarEscolhido.side)
        val topo = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        topo.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.START
            addView(hora.relogio, LinearLayout.LayoutParams(-2, -2))
            if (hora.mostraData) addView(TextClock(ctx).apply {
                format12Hour = ctx.getString(R.string.fmt_data_longa); format24Hour = ctx.getString(R.string.fmt_data_longa)
                tamanho(this, 20f); setTextColor(Estilo.TEXTO); typeface = leve; sombra(this)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
            addView(lugar, LinearLayout.LayoutParams(-2, -2))
            addView(tocando, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            hora.extra?.let { addView(it, LinearLayout.LayoutParams(hora.larguraExtra(), -2).apply { topMargin = dp(12) }) }
        }, LinearLayout.LayoutParams(-2, -2))
        topo.addView(View(ctx).apply { setBackgroundColor(0x8CFFFFFF.toInt()) },
            LinearLayout.LayoutParams(dp(1), -1).apply { marginStart = dp(22); marginEnd = dp(22); topMargin = dp(6); bottomMargin = dp(6) })
        topo.addView(topoDireita, LinearLayout.LayoutParams(-2, -2))

        // Embaixo: a faixa de sempre (LINE), o cartão vivo (CARD, vidro com pontinhos) ou a pilha (STACK, vidro que
        // troca subindo, do lado oposto). Sem fileira de nomes (Paulo, 21/11) e sem o fio laranja (25/11/2026).
        val larguraTela = ctx.resources.displayMetrics.widthPixels - dp(96)
        val lpFaixa: LinearLayout.LayoutParams = when (estiloCartao) {
            SleepingLook.Card.LINE -> {
                if (glass(ctx)) faixa.background = Estilo.vidro(ctx).also { faixa.setPaddingRelative(dp(20), dp(10), dp(20), dp(6)) }
                LinearLayout.LayoutParams(-1, -2)
            }
            SleepingLook.Card.CARD, SleepingLook.Card.STACK -> {
                faixa.background = Estilo.vidro(ctx, 22)
                faixa.setPaddingRelative(dp(22), dp(14), dp(22), dp(10))
                val fr = if (estiloCartao == SleepingLook.Card.CARD) 0.64f else 0.58f
                LinearLayout.LayoutParams((larguraTela * fr).toInt(), -2).apply { gravity = gravidadeDoLado(SleepingLook.cardSide(estiloCartao, lugarEscolhido)) }
            }
        }
        faixa.addView(janela, LinearLayout.LayoutParams(-1, dp(92)))   // 3 linhas (nome, valor, detalhe) com folga para a sombra
        if (estiloCartao == SleepingLook.Card.CARD) faixa.addView(pontos, LinearLayout.LayoutParams(-2, dp(10)).apply { gravity = Gravity.END; topMargin = dp(4) })
        val lpTopo = LinearLayout.LayoutParams(-2, -2).apply { gravity = ladoTopo }
        val meio = View(ctx)   // o meio é do fundo
        if (lugarEscolhido.top) {
            coluna.addView(topo, lpTopo); coluna.addView(meio, LinearLayout.LayoutParams(-1, 0, 1f)); coluna.addView(faixa, lpFaixa)
        } else {
            coluna.addView(faixa, lpFaixa); coluna.addView(meio, LinearLayout.LayoutParams(-1, 0, 1f)); coluna.addView(topo, lpTopo)
        }
        // O descanso "igual à ilha" (02/12/2026): um dos cinco jeitos no lugar da hora, do tempo e da faixa de baixo. As peças
        // do Clássico continuam montadas, mas fora da janela: o preencher para depois do tempo da ilha (não monta faixa, Sofy
        // nem roda), as teclas ↑/↓ giram a ilha e os desenhos que andam do relógio só correm na janela (caça r26).
        val estiloIlha = SleepingLook.island(ctx)
        if (estiloIlha != SleepingLook.Island.CLASSIC) {
            val il = SleepingIslandLayout(ctx, estiloIlha, fina, leve, !semMovimento()).also { ilha = it }
            camadaInfo.addView(il.view, FrameLayout.LayoutParams(-1, -1))
        } else camadaInfo.addView(coluna, FrameLayout.LayoutParams(-1, -1))
        raiz.addView(camadaInfo, FrameLayout.LayoutParams(-1, -1))
        raiz.addView(escuro, FrameLayout.LayoutParams(-1, -1))

        // Antes dos dados chegarem: o que a TV sabe sem rede (o topo guardado pela HOME, sol, lua e agenda).
        preencher(Forecast.recente())
        Fundo.rodar("descanso-previsao") {
            val f = Forecast.recenteOuBusca(ctx)
            val agenda = lerAgenda()
            val rs = lerResumos()
            val c = lerCeu()
            val rc = lerRecados()
            ui.post { if (!solto) { this.agenda = agenda; resumos = rs; ceu = c; recados = rc; preencher(f) } }
        }
        ui.postDelayed(escurecer, ESCURECER_MS)
        ui.postDelayed(deslocar, DESLOCAR_MS)
        ui.postDelayed(atualizar, ATUALIZAR_MS)
        if (ilha != null) { ui.post(lerIlha); ui.postDelayed(girarIlha, BarraIlha.RODIZIO_MS) }
        else {
            // Sem perguntar a cada 20 s (cada pergunta trazia a capa inteira pelo binder): o Vigia avisa quando o que toca muda.
            if (nowPlaying(ctx)) vigiaTocando = br.paulo.tvlauncher.listen.TocandoAgoraTv.Vigia(ctx, exigeChave = false) { conferirTocando() }.also { it.ligar() }
            ui.postDelayed(virada, msAteMeiaNoite(System.currentTimeMillis()))
        }
        if (fundoVivo is br.paulo.tvlauncher.home.FundoVivo) ui.postDelayed(ceuAnda, CEU_ANDA_MS)
        return raiz
    }

    // ------------------------------------------------------------------ dados

    private var agenda: List<Triple<String, String, String>> = emptyList()   // ícone, título, quando

    /**
     * Céu da noite (24/11/2026, Paulo: "útil e BONITO"): só quando há evento de verdade daqui, com céu limpo
     * ([br.paulo.tvlauncher.weather.NightSky]). Entra meia hora antes como a PRIMEIRA linha da faixa (a faixa pula
     * para ela) e sai no fim; fora disso não ocupa lugar. Fora da thread da tela (a órbita da Estação pode baixar).
     */
    private var ceu: br.paulo.tvlauncher.weather.NightSky.Event? = null
    private var ultimaPrevisao: ForecastData? = null
    private fun lerCeu() = runCatching { br.paulo.tvlauncher.weather.NightSkyTv.hoje(ctx) }.getOrNull()
    /** Repinta a faixa na hora exata em que o céu entra ou sai (o [atualizar] só passa a cada 15 min). */
    private val viradaDoCeu = Runnable { if (!solto) preencher(ultimaPrevisao) }

    /**
     * Retrospectiva da semana e "Sua TV no ano" (24/11/2026, teste 100%): eram cartões do protetor antigo e ficaram sem
     * tela quando ele virou a home que adormece; as chaves continuavam prometendo "no protetor". Agora são linhas da
     * faixa, como as outras (título, linha 1, linha 2). Fora da thread da tela: o resumo do ano consulta o uso.
     */
    private var resumos: List<Triple<String, String, String>> = emptyList()
    private fun lerResumos(): List<Triple<String, String, String>> = listOfNotNull(
        // Modo visita: sem os resumos de uso da casa (apps, horas, canal favorito), como na ilha (SleepingIsland.resumo).
        runCatching { if (br.paulo.tvlauncher.family.ModoVisita.ativo(ctx)) null else br.paulo.tvlauncher.Retrospectiva.cartao(ctx) }.getOrNull(),
        runCatching { if (br.paulo.tvlauncher.family.ModoVisita.ativo(ctx)) null else br.paulo.tvlauncher.family.RetrospectivaAno.cartao(ctx) }.getOrNull(),
        // Os mesmos dois avisos passivos da Ilha da home (Ideias 93 e 12), que a doc prometia "para a HOME e o protetor":
        // aniversário de hoje/amanhã e o próximo jogo do "Meu time" (só com o cartão de placar ligado).
        runCatching { br.paulo.tvlauncher.alarm.Aniversarios.resumo(br.paulo.tvlauncher.alarm.Aniversarios.textos(ctx)) }.getOrNull()
            ?.let { Triple(ctx.getString(R.string.an_rotulo), it, "") },
        runCatching { if (br.paulo.tvlauncher.settings.Extras.ligado(ctx, br.paulo.tvlauncher.settings.Extras.Chave.CARTAO_PLACAR)) br.paulo.tvlauncher.LembretesTv.proximoJogo(ctx) else null }.getOrNull()
            ?.let { Triple(ctx.getString(R.string.cpr_jogo), it, "") })

    /**
     * Recados da família não lidos (Brainstorm item 10, 26/11/2026): o README promete o mural no descanso e ele não
     * aparecia. Viram a PRIMEIRA linha da faixa (quem passa pela sala vê "Ana: Dentista quinta") até alguém marcar
     * como lido no painel rápido. Mural desligado ou modo visita: nada.
     */
    private var recados: List<String> = emptyList()
    private fun lerRecados(): List<String> =
        runCatching { br.paulo.tvlauncher.family.Mural.visiveis(ctx).naoLidos.takeLast(3).reversed() }.getOrDefault(emptyList())

    private fun lerAgenda(): List<Triple<String, String, String>> {
        val agora = System.currentTimeMillis()
        val saida = mutableListOf<Triple<String, String, String>>()
        try {
            Agenda.eventosDaTv(ctx, agora, agora + 2 * 86_400_000L).filter { it.fim > agora }.take(3).forEach { e ->
                saida += Triple("calendar", e.titulo, quando(e.inicio, e.diaInteiro))
            }
        } catch (_: Exception) {}
        try {
            Despertador.proximo(ctx)?.let { (a, ms) ->
                if (ms - agora < 2 * 86_400_000L) saida += Triple("alarm", a.nome.ifBlank { ctx.getString(R.string.lbl_despertador) }, quando(ms, false))
            }
        } catch (_: Exception) {}
        return saida.take(3)
    }

    /**
     * Quantos dias de calendário de [agora] até [ms] (0 = hoje, 1 = amanhã), no fuso da TV. Antes punha as duas horas ao
     * meio-dia mas deixava os minutos: às 17:23, um compromisso de amanhã às 14:00 dava 23 h 37 min = "hoje" (teste 100%,
     * Sala, 23/11/2026: "Oftalmo · Hoje, 14:00" no descanso, sendo amanhã).
     */
    fun diasAte(agora: Long, ms: Long, fuso: java.util.TimeZone = java.util.TimeZone.getDefault()): Int {
        val z = fuso.toZoneId()
        val a = java.time.Instant.ofEpochMilli(agora).atZone(z).toLocalDate()
        val b = java.time.Instant.ofEpochMilli(ms).atZone(z).toLocalDate()
        return java.time.temporal.ChronoUnit.DAYS.between(a, b).toInt()
    }

    /**
     * "hoje, 21:00" / "amanhã, 9:00" / "segunda, 21:00". Evento que começou num dia anterior e ainda não acabou (viagem de
     * 3 dias, feriado prolongado) é "hoje", sem hora: antes caía no dia da semana do INÍCIO e na terça aparecia
     * "Viagem · segunda", como se fosse na segunda que vem.
     */
    fun quando(ms: Long, diaInteiro: Boolean, agora: Long = System.currentTimeMillis(),
                        fuso: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val dias = diasAte(agora, ms, fuso)
        val dia = when {
            dias <= 0 -> ctx.getString(R.string.pv_hoje)
            dias == 1 -> ctx.getString(R.string.pr_amanha)
            else -> SimpleDateFormat("EEEE", Locale.getDefault()).apply { timeZone = fuso }.format(Date(ms))
        }
        return if (diaInteiro || dias < 0) dia else "$dia, ${android.text.format.DateFormat.getTimeFormat(ctx).format(Date(ms))}"
    }

    private fun preencher(f: ForecastData?) {
        ultimaPrevisao = f
        val topo = Forecast.topo(ctx)
        f?.usarTopo(topo.temp, topo.umidade, topo.codigo)
        val (lat, lon) = f?.ponto?.let { it.lat to it.lon } ?: br.paulo.tvlauncher.weather.SavedWeather.place(ctx)
        val chovendo = topo.chovendo
        val tempAgora = topo.temp ?: f?.let { Math.round(it.temp).toInt() }
        val codigo = f?.codigo ?: topo.codigo
        val agoraMs = System.currentTimeMillis()
        val eDia = Astronomia.eDia(agoraMs, lat, lon, f?.eDia ?: true)
        // O fundo recebe o mesmo tempo que a HOME passa ao dela (MainActivity.atualizarFundo): sem dado, código -1.
        // A foto "Com o tempo" usa só a hora daqui: a cena sai do clima salvo (StripBackground.savedInput), a mesma
        // entrada da HOME, do vidro e do painel (revisão do #827). Com a HOME pausada ninguém renova esse clima: quando o
        // topo já passou dos 90 min e o céu daqui é o do modelo, o descanso grava a leitura da previsão que buscou, e a
        // entrada única fica com a mais nova (senão a Serra de uma chuva de manhã ficava até o pôr do sol).
        if (f != null && topo.codigo == null)
            br.paulo.tvlauncher.home.StripBackground.saveForecastReading(ctx, f.codigoModelo, false, f.buscadaEm)
        br.paulo.tvlauncher.home.EstadoCeu(agoraMs, lat, lon, codigo ?: -1, chovendo).let { e ->
            (fundoVivo as? br.paulo.tvlauncher.home.FundoVivo)?.let { it.atualizar(e); ultimoCeu = e }
        }

        // ---- topo direito: ícone do céu, temperatura, máxima/mínima; e a dica do guarda-chuva embaixo da data
        topoDireita.removeAllViews(); sofy?.stop(); sofy = null; ceuMov?.stop(); ceuMov = null
        val entrada = if (f != null && tempAgora != null) f.entrada(tempAgora, chovendo) else null
        val fr = entrada?.let { DicasClima.frase(it) }
        // Embaixo da data, a dica que mais pesa no dia (Paulo: "tipo se vai chover?"): a do guarda-chuva, em creme (a paleta é grafite, creme e laranja; o azul só nos números de chuva).
        val dicaTopo = entrada?.let { "${ctx.getString(R.string.cl_d_guarda)}: ${ForecastText.dica(ctx, DicasClima.guardaChuva(it)).replaceFirstChar { c -> c.lowercase(ctx.resources.configuration.locales[0]) }}" }
        lugar.text = dicaTopo ?: ""; lugar.visibility = if (dicaTopo == null) View.GONE else View.VISIBLE
        ilha?.clima(
            if (tempAgora != null && codigo != null) IconesClima.imagem(ctx, IconesClima.comFaseDaLua(IconesClima.chave(codigo, eDia, chovendo || fr?.tipo == DicasClima.TipoFrase.CHUVA_AGORA), lat)) else null,
            tempAgora?.let { "$it°" },
            entrada?.let { SleepingIsland.chanceDeChuva(it) }?.let { RainChance.texto(ctx, it) })
        // Na ilha o resto (topo, faixa, relógio do Clássico) não vai para a tela: não monta linhas nem a Sofy e não liga a
        // roda, que animava linhas fora da janela a cada 15 s (caça r26).
        if (ilha != null) return
        if (tempAgora != null) {
            if (codigo != null) topoDireita.addView(IconesClima.imagem(ctx, IconesClima.comFaseDaLua(IconesClima.chave(codigo, eDia, chovendo || fr?.tipo == DicasClima.TipoFrase.CHUVA_AGORA), lat)),
                LinearLayout.LayoutParams(dp(44), dp(44)))
            topoDireita.addView(texto(44f, Estilo.TEXTO, leve).apply { text = "$tempAgora°"; includeFontPadding = false },
                LinearLayout.LayoutParams(-2, -2))   // sem isto a coluna vertical dá MATCH_PARENT e o texto fica da largura do ícone
            if (f != null) {
                val maxHoje = max(Math.round(f.dMax[0]).toInt(), tempAgora); val minHoje = min(Math.round(f.dMin[0]).toInt(), tempAgora)
                topoDireita.addView(texto(20f, Estilo.TEXTO, leve).apply { text = "$maxHoje°/$minHoje°" }, LinearLayout.LayoutParams(-2, -2))
            }
        }

        // ---- as linhas da faixa (só as que têm dado)
        val l = mutableListOf<Linha>()
        ui.removeCallbacks(viradaDoCeu)
        var ceuAgora: String? = null
        ceu?.let { e ->
            if (br.paulo.tvlauncher.weather.NightSky.noDescanso(e, agoraMs)) {
                val (titulo, nota) = br.paulo.tvlauncher.weather.NightSkyTv.celula(ctx, e)
                ceuAgora = titulo
                l += Linha(titulo, linhaBase().apply {
                    // O ícone do evento à esquerda, no lugar da Sofy das outras linhas (arte de 24/11/2026).
                    // O que vai acontecer, em movimento (estudo de 24/11/2026); sem animações no sistema, o ícone parado.
                    val mov = if (semMovimento()) null else NightSkyMotion(e.kind, Estilo.TEXTO, Estilo.FUNDO, e.pass?.alturaMax ?: 60)
                    addView(ImageView(ctx).apply {
                        setImageDrawable(mov ?: br.paulo.tvlauncher.home.NightSkyGlyph(e.kind, Estilo.TEXTO)); alpha = 0.85f
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(if (mov != null) 96 else 40), dp(if (mov != null) 48 else 40)).apply { marginEnd = dp(16) })
                    ceuMov?.stop(); ceuMov = mov?.also { it.start() }
                    addView(celula(ctx.getString(R.string.ns_titulo), titulo, nota), LinearLayout.LayoutParams(0, -2, 1f))
                })
                ui.postDelayed(viradaDoCeu, (e.end - agoraMs).coerceAtLeast(1_000L))
            } else if (e.end > agoraMs) {
                ui.postDelayed(viradaDoCeu, (e.start - br.paulo.tvlauncher.weather.NightSky.DESCANSO_ANTES_MS - agoraMs).coerceAtLeast(1_000L))
            }
        }
        if (recados.isNotEmpty()) l += Linha(ctx.getString(R.string.mur_descanso), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.RECADO, linhaItens(recados.map { r ->
            br.paulo.tvlauncher.family.Mural.partes(r).let { (quem, texto) -> Triple("", quem, texto) }
        })))
        if (fr != null) l += Linha("resumo", linhaResumo(ForecastText.frase(ctx, fr), when {
            chovendo || fr.tipo in setOf(DicasClima.TipoFrase.CHUVA_AS, DicasClima.TipoFrase.CHUVA_AGORA) -> SofyPolicy.Expression.WORRIED
            fr.tipo == DicasClima.TipoFrase.CALOR || fr.tipo == DicasClima.TipoFrase.FRIO -> SofyPolicy.Expression.SURPRISED
            !eDia -> SofyPolicy.Expression.SLEEPING
            else -> SofyPolicy.Expression.HAPPY
        }))
        if (f != null && tempAgora != null && entrada != null) {
            l += Linha(ctx.getString(R.string.sh_horas), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.RELOGIO, linhaHoras(f, tempAgora)))
            l += Linha(ctx.getString(R.string.sh_dias), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.CALENDARIO, linhaDias(f, tempAgora)))
            l += Linha(ctx.getString(R.string.sh_dicas), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.CHUVA, linhaDicas(entrada)))
            l += Linha(ctx.getString(R.string.pv_agora), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.SOL, linhaAgora(f, tempAgora)))
            l += Linha(ctx.getString(R.string.sh_ar), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.FOLHA, linhaAr(f)))
        }
        linhaSol(agoraMs, lat, lon)?.let { l += Linha(ctx.getString(R.string.pt_sol), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.HORIZONTE, it)) }
        // A chave "Fase da lua" (CARTAO_LUA) vale aqui também, não só na Previsão (Brainstorm item 20).
        if (br.paulo.tvlauncher.settings.Extras.ligado(ctx, br.paulo.tvlauncher.settings.Extras.Chave.CARTAO_LUA))
            l += Linha(ctx.getString(R.string.pt_lua), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.LUA, linhaLua(agoraMs, lat)))
        if (agenda.isNotEmpty()) l += Linha(ctx.getString(R.string.lbl_agenda), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.CALENDARIO, linhaItens(agenda)))
        for ((titulo, a, b) in resumos) l += Linha(titulo, linhaBase().apply { addView(celula(titulo, a, b.ifEmpty { null }), LinearLayout.LayoutParams(0, -2, 1f)) })
        val nomeAntes = linhas.getOrNull(atual)?.nome
        linhas = l
        // O céu acabou de entrar: a faixa vai para ele (é o que vale olhar agora); depois segue a roda normal.
        atual = if (ceuAgora != null && nomeAntes != ceuAgora) 0 else l.indexOfFirst { it.nome == nomeAntes }.takeIf { it >= 0 } ?: 0
        janela.removeAllViews()
        l.forEachIndexed { i, x -> janela.addView(x.view, FrameLayout.LayoutParams(-1, -1)); x.view.visibility = if (i == atual) View.VISIBLE else View.INVISIBLE }
        pintarPontos()
        relogio?.let { h ->
            val por = (Astronomia.nascerEPor(agoraMs, lat, lon)?.second?.takeIf { it > agoraMs }
                ?: Astronomia.nascerEPor(agoraMs + 86_400_000L, lat, lon)?.second)
            val desp = runCatching { Despertador.proximo(ctx) }.getOrNull()?.takeIf { it.second - agoraMs < 2 * 86_400_000L }?.let { quando(it.second, false) }
            h.atualizar(f, tempAgora, desp, fr?.let { ForecastText.frase(ctx, it) }, por)
        }
        reiniciarRoda()
    }

    /** Um pontinho por linha no cartão vivo; o aceso é o da linha na tela. */
    private fun pintarPontos() {
        if (SleepingLook.card(ctx) != SleepingLook.Card.CARD) return
        pontos.removeAllViews()
        if (linhas.size < 2) return
        linhas.indices.forEach { i ->
            pontos.addView(View(ctx).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (i == atual) Estilo.TEXTO else 0x59FFF3E6) }
            }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginStart = dp(6) })
        }
    }

    /** Lado escolhido -> gravidade horizontal (-1 começo, 0 centro, 1 fim; segue a direção da língua). */
    private fun gravidadeDoLado(lado: Int) = when (lado) { -1 -> Gravity.START; 0 -> Gravity.CENTER_HORIZONTAL; else -> Gravity.END }

    // ------------------------------------------------------------------ linhas

    private fun linhaBase() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    /**
     * O selo do tema no começo de cada linha da faixa (Paulo, 28/11/2026: o tema vale também no descanso, "de um jeito
     * que se perceba"). É o mesmo azulejo dos ícones das Configurações ([Estilo.azulejoDoIcone]): vidro com desenho
     * creme no Vidro, vidro com o desenho na cor do ícone no Vidro colorido, caixa quente com desenho colorido no
     * Aconchego e azulejo cheio na cor do ícone, desenho escuro, nos Azulejos.
     */
    @androidx.annotation.VisibleForTesting
    internal fun comSelo(tipo: br.paulo.tvlauncher.home.IconeLinha.Tipo, conteudo: View): View = linhaBase().apply {
        val (placa, traco) = Estilo.azulejoDoIcone(tipo.name)
        val tema = br.paulo.tvlauncher.settings.SystemLook.atual
        addView(ImageView(ctx).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = if (tema.vidro) Estilo.fundo(ctx, placa, 12, br.paulo.tvlauncher.home.CardSkin.VIDRO_FIO)
                else Estilo.fundo(ctx, placa, 12)
            setImageDrawable(br.paulo.tvlauncher.home.IconeLinha(tipo, corDada = traco))
            val m = dp(9); setPaddingRelative(m, m, m, m)
        }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(18) })
        addView(conteudo, LinearLayout.LayoutParams(0, -2, 1f))
    }

    /** Uma célula de 3 andares: rótulo pequeno, valor grande, nota pequena (a nota pode ter cor de alerta/chuva). */
    private fun celula(rot: String, valor: String, nota: String?, corNota: Int = suave, centro: Boolean = false, gota: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = if (centro) Gravity.CENTER_HORIZONTAL else Gravity.START
        addView(texto(18f, suave, Estilo.fonte(400)).apply { text = rot; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        addView(texto(24f, Estilo.TEXTO, Estilo.fonte(400)).apply { text = valor; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        if (nota != null) addView(texto(18f, corNota, Estilo.fonte(400)).apply {
            text = nota; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            // A nota das horas e dos dias é a chance de chuva: a gota diz isso (sem ela o "72%" podia ser umidade).
            if (gota) IconesClima.gotaAntes(this, dp(16), dp(3))
        })
    }

    /** O resumo do dia: a Sofy pequena, reagindo ao tempo, e a frase (a mesma da 1ª tela do Clima). */
    private fun linhaResumo(fraseDia: String, cara: SofyPolicy.Expression): View = linhaBase().apply {
        val s = SofyDrawable(ctx, cara)
        addView(ImageView(ctx).apply { setImageDrawable(s); alpha = 0.85f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(dp(40), dp(37)).apply { marginEnd = dp(16) })
        addView(texto(23f, Estilo.TEXTO, Estilo.fonte(500)).apply { text = fraseDia; maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, -2, 1f))
        if (!semMovimento()) s.start()
        sofy = s
    }

    /** Cartão vivo e pilha têm ~60% da largura: cada linha mostra menos células para nada sair cortado
     *  (Sala, 25/11/2026: "Nascer …", "Duração…" com 5 células num cartão de 64%). */
    private fun compacto() = SleepingLook.card(ctx) != SleepingLook.Card.LINE

    private fun linhaHoras(f: ForecastData, tempAgora: Int): View = linhaBase().apply {
        val i0 = f.i0
        for (k in 0 until if (compacto()) 5 else 8) {
            val i = i0 + k; if (i >= f.hTempo.size) break
            val rot = if (k == 0) ctx.getString(R.string.pv_agora) else ForecastText.hora(ctx, f.hTempo[i].substring(11, 13).toInt())
            val t = if (k == 0) tempAgora else Math.round(f.hTemp[i]).toInt()
            addView(celula(rot, "$t°", RainChance.texto(ctx, f.hChuva[i]), azulChuva, centro = true, gota = true), LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun linhaDias(f: ForecastData, tempAgora: Int): View = linhaBase().apply {
        val fmt = SimpleDateFormat("EEE", Locale.getDefault()); val ler = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (i in 0 until min(if (compacto()) 4 else 7, f.dData.size)) {
            val nome = if (i == 0) ctx.getString(R.string.pv_hoje)
                else fmt.format(ler.parse(f.dData[i]) ?: Date()).trimEnd('.').replaceFirstChar { it.titlecase(Locale.getDefault()) }
            // Hoje: a máxima/mínima contam a temperatura de agora, como no topo e na tela do Clima (Sala, 25/11/2026: "30°"
            // agora e "Hoje 27° 22°" na faixa dos dias; o modelo diário ficou abaixo do que já fez).
            val mx = Math.round(f.dMax[i]).toInt().let { if (i == 0) max(it, tempAgora) else it }
            val mn = Math.round(f.dMin[i]).toInt().let { if (i == 0) min(it, tempAgora) else it }
            addView(celula(nome, "$mx° $mn°", RainChance.texto(ctx, f.dChuva[i]), azulChuva, centro = true, gota = true),
                LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun item(icone: String?, titulo: String, nota: String) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        // O alpha é do ícone e só existe com ícone: a linha da agenda (linhaItens) passa null, e o getChildAt(0) fora do
        // if dava NPE que derrubava o launcher inteiro ao abrir o descanso (6 vezes na Sala entre 22 e 23/11/2026).
        if (icone != null) addView(IconesClima.imagem(ctx, IconesClima.PREFIXO + "3d/" + icone).apply { alpha = 0.9f },
            LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(texto(21f, Estilo.TEXTO, Estilo.fonte(500)).apply { text = titulo; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(texto(18f, suave).apply { text = nota; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun linhaDicas(e: DicasClima.Entrada): View = linhaBase().apply {
        listOf(
            // Sem o guarda-chuva: ele já fica sempre embaixo da data (dicaTopo), e aqui repetia a mesma frase (02/12/2026).
            Triple("wind_face", R.string.cl_d_varal, DicasClima.varal(e)),
            Triple("sun", R.string.cl_d_sair, DicasClima.sair(e)),
        ).forEach { (ic, rot, dica) -> addView(item(ic, ctx.getString(rot), ForecastText.dica(ctx, dica)), LinearLayout.LayoutParams(0, -2, 1f)) }
    }

    @androidx.annotation.VisibleForTesting
    fun linhaItens(itens: List<Triple<String, String, String>>): View = linhaBase().apply {
        // Sem ícone: os ícones 3D são do tempo (não há calendário nem relógio); o título e o "quando" bastam.
        itens.forEach { (_, t, q) -> addView(item(null, t, q), LinearLayout.LayoutParams(0, -2, 1f)) }
        repeat(3 - itens.size) { addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
    }

    private fun linhaAgora(f: ForecastData, tempAgora: Int): View = linhaBase().apply {
        val i0 = f.i0
        val sens = Math.round(f.sensacao + (tempAgora - f.temp)).toInt()
        val sensTexto = ctx.getString(when { sens > tempAgora + 1 -> R.string.pv_mais_quente; sens < tempAgora - 1 -> R.string.pv_mais_frio; else -> R.string.pv_igual })
        val uv = f.hUv.getOrElse(i0) { 0.0 }
        val lp = { LinearLayout.LayoutParams(0, -2, 1f) }
        addView(celula(ctx.getString(R.string.pv_chuva_hoje), "${f.dChuva[0]}%", "${"%.1f".format(Locale.getDefault(), f.dChuvaMm)} mm", azulChuva), lp())
        addView(celula(ctx.getString(R.string.pv_sensacao), "$sens°", sensTexto), lp())
        if (compacto()) return@apply   // chuva e sensação; o resto fica para a faixa inteira
        addView(celula(ctx.getString(R.string.pt_umidade), "${f.umidade}%",
            ctx.getString(R.string.sh_orvalho, Math.round(f.orvalho()).toInt())), lp())
        addView(celula(ctx.getString(R.string.pv_vento), "${Math.round(f.vento).toInt()} km/h", ForecastText.rosa(ctx, f.ventoDir)), lp())
        addView(celula(ctx.getString(R.string.pv_uv), "${Math.round(uv).toInt()}", ForecastText.uv(ctx, uv),
            if (ForecastText.uvAlto(uv)) DesignTokens.ORANGE else suave), lp())
    }

    private fun linhaAr(f: ForecastData): View = linhaBase().apply {
        // Topo, não centro: só "Qualidade do ar" tem a 3ª linha (a nota), e centrada ela empurrava Pressão e Visibilidade
        // meia linha para baixo (rótulos fora da mesma altura; varredura de design 02/12/2026, foto descanso-en-7).
        gravity = Gravity.TOP
        val lp = { LinearLayout.LayoutParams(0, -2, 1f) }
        f.aqi?.let { a -> val (rot, cor) = ForecastText.aqi(ctx, a); addView(celula(ctx.getString(R.string.pv_ar), "$a", rot, cor), lp()) }
        addView(celula(ctx.getString(R.string.pv_pressao), "${Math.round(f.pressao).toInt()} hPa", null), lp())
        val vis = f.hVisib.getOrElse(f.i0) { 10000.0 } / 1000
        addView(celula(ctx.getString(R.string.pv_visib), if (vis >= 10) "10+ km" else "${"%.1f".format(Locale.getDefault(), vis)} km", null), lp())
        if (f.nuvens >= 0 && !compacto()) addView(celula(ctx.getString(R.string.sh_nuvens), "${f.nuvens}%", null), lp())
    }

    private fun linhaSol(agoraMs: Long, lat: Double, lon: Double): View? {
        val (nasce, poe) = Astronomia.nascerEPor(agoraMs, lat, lon) ?: return null
        val hf = android.text.format.DateFormat.getTimeFormat(ctx)
        val durMin = ((poe - nasce) / 60_000L).toInt()
        val fracao = ((agoraMs - nasce).toFloat() / (poe - nasce)).coerceIn(-0.05f, 1.05f)
        return linhaBase().apply {
            addView(celula(ctx.getString(R.string.sh_nascer), hf.format(Date(nasce)), null), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ArcoSol(ctx, fracao), LinearLayout.LayoutParams(dp(150), dp(56)).apply { marginEnd = dp(24) })
            addView(celula(ctx.getString(R.string.sh_por), hf.format(Date(poe)), null), LinearLayout.LayoutParams(0, -2, 1f))
            if (compacto()) return@apply   // nascer, arco e pôr; duração e hora dourada só na faixa inteira
            addView(celula(ctx.getString(R.string.sh_duracao), ctx.getString(R.string.sh_horas_min, durMin / 60, durMin % 60), null), LinearLayout.LayoutParams(0, -2, 1f))
            // Hora dourada: a última hora antes do pôr do sol (luz baixa e quente; regra usual de fotografia).
            addView(celula(ctx.getString(R.string.sh_dourada), hf.format(Date(poe - 60 * 60_000L)), null), LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun linhaLua(agoraMs: Long, lat: Double): View = linhaBase().apply {
        // resumo = "🌔  Crescente gibosa  ·  63%  ·  cheia em 5 d"
        val p = Lua.resumo(agoraMs, lat).split("  ·  ")
        addView(IconesClima.imagem(ctx, Lua.chaveIcone(agoraMs, lat)), LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(16) })
        addView(celula(ctx.getString(R.string.sh_fase), p[0].substringAfter("  ").trim(), ctx.getString(R.string.sh_iluminada, p.getOrElse(1) { "" })),
            LinearLayout.LayoutParams(0, -2, 1.4f))
        // Instante verdadeiro do evento (Lua.proxima, Meeus): o ciclo médio pôs a lua nova de 8/12/2026 em 9/12 (Sala, 25/11).
        fun evento(rot: Int, cheia: Boolean): View {
            val quando = Lua.proxima(agoraMs, cheia)
            return celula(ctx.getString(rot), diaMes(quando),
                ctx.getString(R.string.sh_em_dias, Lua.diasNoCalendario(agoraMs, (quando - agoraMs) / 86_400_000.0)))
        }
        addView(evento(R.string.sh_cheia, true), LinearLayout.LayoutParams(0, -2, 1f))
        if (!compacto()) addView(evento(R.string.sh_nova, false), LinearLayout.LayoutParams(0, -2, 1f))
    }

    /** "26/11" no formato da língua (dia e mês, sem o ano). */
    private fun diaMes(ms: Long): String =
        SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dM"), Locale.getDefault()).format(Date(ms))

    // ------------------------------------------------------------------ nomes, troca e roda

    fun mover(passoFaixa: Int) {
        // Na ilha, ↑/↓ passam a fila dela (antes giravam a faixa do Clássico, fora da tela: nada mudava) e o rodízio recomeça.
        ilha?.let { il ->
            il.girar(passoFaixa)
            ui.removeCallbacks(girarIlha)
            if (!solto) ui.postDelayed(girarIlha, BarraIlha.RODIZIO_MS)
            return
        }
        if (linhas.size < 2) return
        val antes = linhas[atual].view
        atual = girar(atual, passoFaixa, linhas.size)
        val depois = linhas[atual].view
        val h = janela.height.toFloat().coerceAtLeast(dp(92).toFloat())
        val estilo = SleepingLook.card(ctx)
        pintarPontos()
        if (semMovimento()) {
            antes.visibility = View.INVISIBLE; depois.visibility = View.VISIBLE; depois.translationY = 0f; depois.alpha = 1f
        } else {
            // Faixa: sobe 60% e esmaece; cartão vivo: só esmaece (fica no lugar); pilha: a de cima sai inteira e a
            // próxima sobe de baixo (como a pilha de widgets do iPhone).
            val dir = if (passoFaixa > 0) 1 else -1
            val curso = when (estilo) { SleepingLook.Card.LINE -> 0.6f; SleepingLook.Card.CARD -> 0f; SleepingLook.Card.STACK -> 1.1f }
            antes.animate().cancel(); depois.animate().cancel()
            antes.animate().translationY(-dir * h * curso).alpha(0f).setDuration(TROCA_MS).setInterpolator(curva)
                .withEndAction { antes.visibility = View.INVISIBLE; antes.translationY = 0f; antes.alpha = 1f }.start()
            depois.translationY = dir * h * curso; depois.alpha = 0f; depois.visibility = View.VISIBLE
            depois.animate().translationY(0f).alpha(1f).setDuration(TROCA_MS).setInterpolator(curva).start()
        }
        reiniciarRoda()
    }

    private val rodar = Runnable { mover(1) }

    private fun reiniciarRoda() {
        ui.removeCallbacks(rodar)
        val s = rotateSeconds(ctx)
        if (s <= 0 || linhas.size < 2) return
        ui.postDelayed(rodar, s * 1000L)
    }

    // ------------------------------------------------------------------ teclas, escurecer, deslocar

    /** Qualquer tecla (que não fecha) clareia de novo e reinicia a conta do escurecer. */
    fun tecla() {
        ui.removeCallbacks(escurecer); ui.postDelayed(escurecer, ESCURECER_MS)
        if (escurecido) { escurecido = false; escuro.animate().cancel(); escuro.animate().alpha(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_SLOW).start() }
    }

    private val escurecer = Runnable {
        escurecido = true
        // Devagar (6 s) para ninguém perceber o salto: a tela vai ficando pálida.
        escuro.animate().alpha(ESCURO_ALFA).setDuration(if (semMovimento()) 0 else ESCURECER_ANIM_MS).start()
    }

    private val deslocar = object : Runnable {
        override fun run() {
            // Caminho em "oito": 8 posições ao longo de 16 min, até ±10 dp. withLayer: a camada anda como textura
            // (sem isso a GPU guardava cada quadro da sombra da hora; medido na Sala em 12/11/2026).
            passo = (passo + 1) % 8
            val dx = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)[passo] * dp(10)
            val dy = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)[passo] * dp(6)
            camadaInfo.animate().translationX(dx.toFloat()).translationY(dy.toFloat()).setDuration(2000).withLayer().start()
            ui.postDelayed(this, DESLOCAR_MS)
        }
    }

    /**
     * Só a ilha, sem fundo nem véu, para a HOME que escurece ([br.paulo.tvlauncher.home.HomeDimmer], o padrão): ela põe a
     * ilha por cima do próprio fundo e do próprio véu, e anda com ela contra marcar a tela. Mesma fila, mesmo rodízio e o
     * mesmo tempo do descanso de tela. null no Clássico (fica o relógio do canto). Quem chama desliga com [soltar].
     */
    fun montarIlhaSobreHome(): View? {
        val estilo = SleepingLook.island(ctx)
        if (estilo == SleepingLook.Island.CLASSIC) return null
        val il = SleepingIslandLayout(ctx, estilo, fina, leve, !semMovimento()).also { ilha = it }
        preencher(Forecast.recente())
        Fundo.rodar("descanso-previsao") {
            val f = Forecast.recenteOuBusca(ctx)
            ui.post { if (!solto) preencher(f) }
        }
        ui.postDelayed(atualizar, ATUALIZAR_MS)
        ui.post(lerIlha); ui.postDelayed(girarIlha, BarraIlha.RODIZIO_MS)
        return il.view
    }

    /** O descanso "igual à ilha" ([SleepingLook.Island]); null no Clássico. */
    private var ilha: SleepingIslandLayout? = null
    /** Para o teste de tela pôr uma fila conhecida (campainha, música) sem depender das fontes. */
    val ilhaNaTela: SleepingIslandLayout? get() = ilha

    /** Lê a fila da ilha (fora da thread da tela) a cada [ILHA_MS]: campainha, despertador, lembrete, tocando... */
    private val lerIlha: Runnable = object : Runnable {
        override fun run() {
            if (solto) return
            Fundo.rodar("descanso-ilha") {
                val l = runCatching { SleepingIsland.ler(ctx, idle = true) }.getOrNull()
                if (l != null) ui.post {
                    // O que chegou fica os 6 s inteiros na tela: o rodízio recomeça dele.
                    if (!solto && ilha?.fila(l) == true) { ui.removeCallbacks(girarIlha); ui.postDelayed(girarIlha, BarraIlha.RODIZIO_MS) }
                }
            }
            ui.postDelayed(this, ILHA_MS)
        }
    }

    /** A última campainha que a ilha já leu ([br.paulo.tvlauncher.network.CasaHA.campainhaEm]). */
    private var campainhaLida = br.paulo.tvlauncher.network.CasaHA.campainhaEm

    /**
     * O rodízio da ilha, no ritmo da HOME. A cada passo confere se a campainha tocou (um campo em memória, sem custo): se
     * tocou, lê a fila na hora em vez de esperar os 20 s da leitura (caça r26).
     */
    private val girarIlha: Runnable = object : Runnable {
        override fun run() {
            if (solto) return
            val campainha = br.paulo.tvlauncher.network.CasaHA.campainhaEm
            if (campainha != campainhaLida) { campainhaLida = campainha; ui.removeCallbacks(lerIlha); ui.post(lerIlha) }
            ilha?.girar()
            ui.postDelayed(this, BarraIlha.RODIZIO_MS)
        }
    }

    /** Avisa quando o que toca muda (sessão nova, play/pausa, outro título). Só existe com a opção ligada. */
    private var vigiaTocando: br.paulo.tvlauncher.listen.TocandoAgoraTv.Vigia? = null

    /**
     * Pergunta ao sistema o que toca (fora da thread da tela) e mostra ou esconde a linha. Pelo [TocandoAgoraTv.paraDescanso]:
     * vale sem a chave da pílula da HOME e não traz a capa.
     */
    private fun conferirTocando() {
        if (solto) return
        Fundo.rodar("descanso-tocando") {
            val p = runCatching { br.paulo.tvlauncher.listen.TocandoAgoraTv.paraDescanso(ctx) }.getOrNull()
            val linha = TocandoAgora.linhaDescanso(true, p?.titulo.orEmpty(), p?.subtitulo.orEmpty(), p?.tocando == true)
            ui.post { if (!solto) { tocando.text = linha ?: ""; tocando.visibility = if (linha == null) View.GONE else View.VISIBLE } }
        }
    }

    private val atualizar = object : Runnable {
        override fun run() {
            recarregar()
            ui.postDelayed(this, ATUALIZAR_MS)
        }
    }

    /** Relê previsão, agenda, resumos (aniversário, jogo), céu e recados fora da thread da tela e repinta. */
    private fun recarregar() {
        Fundo.rodar("descanso-previsao") {
            val f = try { Forecast.load(ctx) } catch (_: Exception) { null } ?: Forecast.recente()
            val ag = lerAgenda()
            val rs = lerResumos()
            val c = lerCeu()
            val rc = lerRecados()
            ui.post { if (!solto) { agenda = ag; resumos = rs; ceu = c; recados = rc; preencher(f) } }
        }
    }

    /** Na virada do dia o "hoje/amanhã" da faixa (aniversário, agenda) muda: relê na hora, sem esperar o [atualizar]. */
    private val virada = object : Runnable {
        override fun run() {
            if (solto) return
            recarregar()
            ui.postDelayed(this, msAteMeiaNoite(System.currentTimeMillis()))
        }
    }

    /**
     * O céu anda com o relógio, como na HOME (MainActivity passa o tempo ao fundo a cada minuto): repassa o último tempo
     * com a hora de agora. Sem isso o Céu só mudava a cada 15 min (com o cache dele, até 30) e um tempo que chegava
     * enquanto o primeiro desenho ainda rodava era descartado (o fundo ignora pedidos durante o desenho).
     */
    private val ceuAnda = object : Runnable {
        override fun run() {
            ultimoCeu?.let { e -> (fundoVivo as? br.paulo.tvlauncher.home.FundoVivo)?.atualizar(e.copy(agoraMs = System.currentTimeMillis())) }
            ui.postDelayed(this, CEU_ANDA_MS)
        }
    }

    // ------------------------------------------------- fotos e vídeos passando (painel, pasta da rede, pastas da TV)
    private var palco: FrameLayout? = null
    private var midias: List<java.io.File> = emptyList()
    private var naTela: View? = null
    private var indiceMidia = -1
    /**
     * O vídeo deste descanso já foi contado no barramento (HOUSE `sleep_video`): uma vez por descanso. Antes saía um evento a
     * cada vídeo que entrava (um por minuto), e horas de descanso só com vídeos enchiam o registro de 500 linhas, empurrando
     * para fora o `tv_ligou`, o PIN e os alarmes (caça 02/12/2026).
     */
    private var videoContado = false

    private fun montarPalco() {
        videoContado = false
        val p = FrameLayout(ctx)
        raiz.addView(p, 1, FrameLayout.LayoutParams(-1, -1))
        palco = p
        Fundo.rodar("descanso-midias") {
            val todas = (FotosProtetor.listar(ctx) + VideosProtetor.listar(ctx) + br.paulo.tvlauncher.panel.FotosRede.listar(ctx) +
                br.paulo.tvlauncher.home.FundoMeuDados.candidatos()).let { br.paulo.tvlauncher.home.FundoMeuRegras.semRepetidas(it) }
            val (clipes, imagens) = todas.partition { br.paulo.tvlauncher.home.FundoMeuRegras.tipo(it.name) == br.paulo.tvlauncher.home.FundoMeuRegras.Tipo.VIDEO }
            val l = br.paulo.tvlauncher.home.FundoMeuRegras.ordemDoPalco(imagens, clipes)
            android.util.Log.i("TvLauncher.Descanso", "palco: ${imagens.size} fotos, ${clipes.size} vídeos")
            runCatching { br.paulo.tvlauncher.observer.SofyBusTv.emit(ctx, br.paulo.tvlauncher.observer.SofyBus.Source.HOUSE, "sleep_stage", detail = "videos=${clipes.size}") }
            ui.post { if (!solto && palco != null) { midias = l; ui.post(trocarMidia) } }
        }
    }

    /**
     * Passa para o próximo item (foto, GIF ou vídeo sem som, pelo [FundoMeu]).
     *  - Foto para foto: a próxima é decodificada POR CIMA da atual (invisível, alpha 0) e só quando está pronta faz a
     *    fusão direta de 1,5 s, como a Apple TV e a Google TV; nunca fica preto parado esperando a decodificação. A antiga
     *    é solta logo depois da fusão. São ~8 MB a mais por ~2 s (a foto fica em 1920x1080, sem perder nitidez).
     *  - Com vídeo na troca (SurfaceView não esmaece por alpha de outra view): a atual esmaece até o preto em 1 s, é solta,
     *    e SÓ ENTÃO o próximo entra, como antes (preto de cinema, um item por vez na memória).
     */
    private val trocarMidia = object : Runnable {
        override fun run() {
            val p = palco ?: return
            if (solto || midias.isEmpty()) return
            ui.postDelayed(this, FotosProtetor.TROCA_MS)
            val sai = naTela
            if (sai == null) { entrarMidia(p, null); return }
            val proxima = midias[(indiceMidia + 1) % midias.size]
            val comVideo = (sai as? FundoMeu)?.temVideo == true ||
                br.paulo.tvlauncher.home.FundoMeuRegras.tipo(proxima.name) == br.paulo.tvlauncher.home.FundoMeuRegras.Tipo.VIDEO
            if (!comVideo) { entrarMidia(p, sai); return }
            naTela = null
            sai.animate().alpha(0f).setDuration(1000).withEndAction {
                p.removeView(sai); (sai as? br.paulo.tvlauncher.home.FundoVivo)?.soltar()
                if (!solto && palco === p) entrarMidia(p, null)
            }.start()
        }
    }

    /** [antiga] != null: fusão direta (a nova vem por cima e a antiga sai quando a fusão acaba). */
    private fun entrarMidia(p: FrameLayout, antiga: View?) {
        indiceMidia = (indiceMidia + 1) % midias.size
        val f = midias[indiceMidia]
        android.util.Log.i("TvLauncher.Descanso", "passa ${f.name}" + if (antiga != null) " (fusão)" else "")
        val entra = FundoMeu(ctx, { bloco -> Fundo.rodar("descanso-midia") { bloco() } }, f).apply { alpha = 0f }
        // Conta quando o 1º quadro APARECEU, não ao criar a camada pelo nome do arquivo: um vídeo que o decodificador recusava
        // contava como tocado e a lição SLEEP_VIDEO_NEVER_PLAYED nunca via o defeito (caça 02/12/2026).
        if (entra.temVideo) entra.aoVideoTocou = {
            if (!videoContado && !solto) {
                videoContado = true
                Fundo.rodar("descanso-video") {
                    runCatching { br.paulo.tvlauncher.observer.SofyBusTv.emit(ctx, br.paulo.tvlauncher.observer.SofyBus.Source.HOUSE, "sleep_video") }
                }
            }
        }
        p.addView(entra, FrameLayout.LayoutParams(-1, -1))
        naTela = entra
        var clareou = false
        fun clarear() {
            if (clareou || solto || palco !== p) return
            clareou = true
            // Vídeo (SurfaceView) não esmaece por alpha do pai: entra inteiro e o próprio VideoLayer clareia do preto.
            if (entra.temVideo) entra.alpha = 1f
            else entra.animate().alpha(1f).setDuration(1500).withEndAction {
                if (antiga != null && palco === p) { p.removeView(antiga); (antiga as? br.paulo.tvlauncher.home.FundoVivo)?.soltar() }
            }.start()
            if (entra.temVideo && antiga != null) { p.removeView(antiga); (antiga as? br.paulo.tvlauncher.home.FundoVivo)?.soltar() }
        }
        if (entra.temVideo) clarear() else {
            entra.aoPronto = { clarear() }
            ui.postDelayed({ clarear() }, 10_000)   // decodificação travada: não deixa a foto de antes parada para sempre
        }
        if (indiceMidia == 0 && fundoVivo != null) ui.postDelayed({ soltarFundoDeBaixo() }, 2500)
    }

    /**
     * A mídia já cobre a tela: o fundo de baixo (foto da barra, tema, céu animado) não aparece mais e só ocupava memória
     * (Sala 02/12/2026: StripBackground 17 MB e gráficos 123 MB no descanso). Tira a camada e solta o que o cache guarda.
     * Sem mídia nenhuma (pasta vazia) o fundo continua, como antes.
     */
    private fun soltarFundoDeBaixo() {
        if (solto) return
        val f = fundoVivo ?: return
        fundoVivo = null
        ui.removeCallbacks(ceuAnda)
        raiz.removeView(f)
        (f as? br.paulo.tvlauncher.home.FundoVivo)?.soltar()   // a foto da barra (8 MB) não espera o GC
        raiz.setBackgroundColor(Color.BLACK)
        br.paulo.tvlauncher.home.GlassBackground.soltar()
    }

    fun soltar() {
        solto = true
        ui.removeCallbacksAndMessages(null)
        vigiaTocando?.desligar(); vigiaTocando = null
        palco?.let { p -> for (i in 0 until p.childCount) (p.getChildAt(i) as? br.paulo.tvlauncher.home.FundoVivo)?.soltar(); p.removeAllViews() }
        palco = null; naTela = null
        relogio?.parar()
        sofy?.stop(); ceuMov?.stop()
    }

    // ------------------------------------------------------------------ utilidades

    private fun semMovimento(): Boolean {
        val sistema = runCatching {
            android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
        if (sistema || Estilo.altoContraste) return true
        return runCatching { MovimentoAdaptativo.atual(ctx, sistema) == MovimentoAdaptativo.Nivel.PARADO }.getOrDefault(false)
    }

    private fun tamanho(t: TextView, sp: Float) = t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    private fun sombra(t: TextView) = t.setShadowLayer(10 * d, 0f, 1 * d, 0x59000000)

    private fun texto(sp: Float, cor: Int, fonte: Typeface? = null) = TextView(ctx).apply {
        tamanho(this, sp); setTextColor(cor); typeface = fonte ?: Estilo.fonte(500); sombra(this)
    }
}
