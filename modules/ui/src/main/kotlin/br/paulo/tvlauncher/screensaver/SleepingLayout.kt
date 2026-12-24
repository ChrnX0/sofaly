package br.paulo.tvlauncher.screensaver

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.image.BakedGradient
import br.paulo.tvlauncher.home.FundoMeu
import br.paulo.tvlauncher.home.criarFundo
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.ATUALIZAR_MS
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.BG_FILE
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.BG_HOME
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.BG_PHOTOS
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.CEU_ANDA_MS
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.DESLOCAR_MS
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.ESCURECER_MS
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.background
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.backgroundTheme
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.file
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.glass
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.msAteMeiaNoite
import br.paulo.tvlauncher.screensaver.SleepingHome.Companion.nowPlaying
import br.paulo.tvlauncher.weather.Forecast

// A montagem do descanso (fase 5 da refatoração G, saída de SleepingHome.kt sem mudar comportamento): fundo, véu, topo
// com a hora e o tempo, a faixa (ou a ilha) e os relógios que a tela liga ao abrir. O estado e o resto ficam em SleepingHome.

internal fun SleepingHome.montarDescanso(): View {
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
    preencher(Forecast.recente(ctx))
    Fundo.rodar("descanso-previsao") {
        val f = Forecast.recenteOuBusca(ctx)
        val agenda = lerAgenda()
        val rs = lerResumos()
        val c = lerCeu()
        val rc = lerRecados()
        ui.post { if (!solto) { this@montarDescanso.agenda = agenda; resumos = rs; ceu = c; recados = rc; preencher(f) } }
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
