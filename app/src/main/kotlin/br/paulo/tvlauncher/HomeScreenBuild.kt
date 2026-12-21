package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.resources.R
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.home.CapaFoco
import br.paulo.tvlauncher.home.FundoVivo
import br.paulo.tvlauncher.home.Grade
import br.paulo.tvlauncher.home.HomeCardsTv
import br.paulo.tvlauncher.home.IconeApp
import br.paulo.tvlauncher.home.IconeLinha
import br.paulo.tvlauncher.home.LayoutHome
import br.paulo.tvlauncher.home.criarFundo
import br.paulo.tvlauncher.home.ilhaNoCanto
import br.paulo.tvlauncher.home.montarPilulaClima
import br.paulo.tvlauncher.home.montarPilulaTocando
import br.paulo.tvlauncher.home.montarPilulasDeAviso
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.screensaver.RelogioTela
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.home.HomeConstants.ALTURA_TOPO
import br.paulo.tvlauncher.home.HomeConstants.TOPO_PALCO

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** A montagem da tela da HOME (fundo vivo, capa do foco, cruz, véus e camadas) e o segurar do botão central para cima (refatoração G, frente A passo 8, 03/12/2026). Só mudou de arquivo: são extensões da MainActivity, no mesmo pacote. */

internal fun MainActivity.montarTela(): View {
    // Laterais em Grade.MARGEM; a barra de cima em TOPO_PALCO e a cruz (montarCruz) no resto da tela.
    val raiz = FrameLayout(this).apply {
        clipChildren = false   // a bolinha e o card focado crescem um pouco alem da propria caixa
        clipToPadding = false
    }

    val topo = FrameLayout(this).apply {
        clipChildren = false
        clipToPadding = false
    }

    // ---- Topo no estilo da barra do Google TV (12/11/2026, dono: "apenas o estilo, E NÃO sumir com as nossas coisas").
    // Esquerda: a bolinha do perfil solta; uma cápsula de vidro com a lupa (a busca única, que era o card Buscar), o
    // microfone (Gemini) e o clima; e uma 2ª cápsula pequena só quando há despertador, timer ou lista vencendo. Direita:
    // a hora solta, sem fundo, com a data em duas linhas ao lado. Tudo continua botão: OK na hora abre o despertador; na
    // data, a agenda; no clima, a previsão; na bolinha, o painel rápido. Foco = pílula branca (Estilo.pilula).
    // Abertura a frio, parte `relogio` (11/12/2026). Porquê: cada TextClock custa no 1º quadro (criar, registrar o aviso
    // de minuto, formatar a hora; amostragem da Sala: ~30-40 ms nos relógios da HOME) e 3 dos 6 relógios da HOME nunca
    // aparecem: a ilha mora sempre no canto (montarCruz, no fim desta função) e montarAsas esconde a hora e a data em duas
    // linhas desta barra (a hora vai para a ilha, a data vira o número do dia). Para quê: 1º quadro antes, sem mudar o que
    // se vê. Como: com a parte ligada, as duas cápsulas nascem sem esses relógios (montarAsas só esconde o que existe).
    // Desliga com `EXTRAS --es o abertura_ab --es desligar relogio` (ColdOpenDefer).
    val comRelogiosOcultos = !br.paulo.tvlauncher.observer.ColdOpenDefer.ligada("relogio")
    val blocoHora = pilula(vidro = false).apply {
        if (comRelogiosOcultos) addView(RelogioTela(this@montarTela, data = false).apply {
            format12Hour = "HH:mm"
            format24Hour = "HH:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(Color.WHITE)
            typeface = fonteUi
            letterSpacing = -0.01f
            includeFontPadding = false
        })
        setOnClickListener { startActivity(Intent(this@montarTela, AlarmesActivity::class.java)) }
    }
    // Data em duas linhas pequenas ao lado da hora ("Quinta-feira" / "12 de novembro"), no lugar do "| Google TV" do
    // launcher do Google (dono, 12/11/2026: a barra no estilo da do Google, sem sumir com nada nosso).
    val blocoData = pilula(vidro = false).apply {
        if (comRelogiosOcultos) addView(br.paulo.tvlauncher.home.DataDuasLinhas(this@montarTela,
            android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEMMMd")).apply {
            orientation = LinearLayout.VERTICAL
            for (fmt in listOf(R.string.fmt_data_dia, R.string.fmt_data_mes)) addView(RelogioTela(this@montarTela, data = true).apply {
                format12Hour = getString(fmt)
                format24Hour = getString(fmt)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, Estilo.Leitura.DICA)
                maxLines = 1
                setTextColor(textoClaro)
                typeface = fonteUi
                includeFontPadding = false
                setLineSpacing(0f, 1.1f)
            })
        })
        // No modo visita a agenda (do perfil ativo) não abre.
        setOnClickListener { if (!ModoVisita.ativo(this@montarTela)) startActivity(Intent(this@montarTela, CalendarioActivity::class.java)) }
    }

    // A pílula do clima ([ícone] 24° · chuva 20%): HomeTopPills.kt.
    val blocoClima = montarPilulaClima()

    // Pílula do despertador: o próximo toque ("⏰ amanhã 6:30"). Some se não houver alarme (ver atualizarPilulaAlarme).
    pilulas.txtAlarme = texto(Estilo.Leitura.DICA, textoClaro).apply { includeFontPadding = false }
    pilulas.alarme = pilula(IconeLinha(IconeLinha.Tipo.DESPERTADOR), vidro = false).apply {
        addView(pilulas.txtAlarme)
        setOnClickListener { startActivity(Intent(this@montarTela, AlarmesActivity::class.java)) }
    }

    // Pílulas de 32 dp dentro de cápsulas de 48 (8 de folga em cima e embaixo: com menos a pílula focada encostava na
    // borda, visto na Sala, 12/11).
    val alturaPilula = dp(ALTURA_TOPO - 16)
    fun capsula() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        background = Estilo.vidro(this@montarTela, Estilo.RAIO)   // caixa, não pílula (26/11/2026)
        setPaddingRelative(dp(8), 0, dp(8), 0)
    }
    fun lpPilula() = LinearLayout.LayoutParams(WRAP, alturaPilula).apply { marginEnd = dp(2) }
    // Pílula só de ícone (lupa, microfone): redonda, sem o espaço que a pílula deixa para um texto depois do ícone.
    fun pilulaIcone(icone: android.graphics.drawable.Drawable, descricao: String, acao: () -> Unit) = pilula(icone, vidro = false).apply {
        (getChildAt(0).layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        setPaddingRelative(dp(8), 0, dp(8), 0)
        contentDescription = descricao   // o MCP e a acessibilidade acham o botão pelo nome
        setOnClickListener { acao() }
    }
    val lupa = pilulaIcone(IconeApp(IconeApp.Tipo.BUSCA), getString(R.string.home_busca)) { abrirBusca() }
    val voz = pilulaIcone(IconeApp(IconeApp.Tipo.MICROFONE), getString(R.string.home_falar)) { abrirBuscaPorVoz() }

    val bolinha = botaoPerfil().also { bolinhaPerfil = it }
    topo.addView(bolinha, FrameLayout.LayoutParams(dp(ALTURA_TOPO - 4), dp(ALTURA_TOPO - 4), Gravity.CENTER_VERTICAL or Gravity.START).apply {
        marginStart = dp(Grade.MARGEM)
    })
    // Duas cápsulas (13/11/2026, pedido do dono): uma só com a busca e a voz, outra só com o clima. Juntas numa cápsula
    // só, a busca parecia parte do clima.
    val busca = capsula().apply {
        addView(lupa, LinearLayout.LayoutParams(alturaPilula, alturaPilula).apply { marginEnd = dp(2) })
        addView(voz, LinearLayout.LayoutParams(alturaPilula, alturaPilula))
    }
    // Cotação do dia (HomeCards, 18/11/2026): na mesma cápsula do clima, depois dele. OK mostra todas as escolhidas.
    pilulas.txtCotacao = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false; maxLines = 1 }
    pilulas.cotacao = pilula(vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtCotacao)
        setOnClickListener {
            Fundo.rodar { val t = HomeCardsTv.textoCotacoesCompleto(this@montarTela); ui.post { AvisoTv.rapido(this@montarTela, getString(R.string.hc_cotacao_rotulo), t, 10) } }
        }
    }
    val capsulaClima = capsula().apply {
        addView(blocoClima, LinearLayout.LayoutParams(WRAP, alturaPilula))
        addView(pilulas.cotacao, LinearLayout.LayoutParams(WRAP, alturaPilula))
    }
    // A pílula do "Tocando agora" (capa, barrinhas, título e app): HomeTopPills.kt. A cápsula dela fica aqui.
    montarPilulaTocando()
    tocando.capsula = capsula().apply {
        visibility = View.GONE
        addView(tocando.pilula, LinearLayout.LayoutParams(WRAP, alturaPilula))
    }
    // Avisos: despertador, timer e lista vencendo. A cápsula some quando os três somem (ver atualizarAvisos).
    pilulas.avisos = capsula().apply { addView(pilulas.alarme, lpPilula()) }
    val esquerda = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(busca, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)))
        addView(capsulaClima, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)).apply { marginStart = dp(8) })
        addView(tocando.capsula, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)).apply { marginStart = dp(8) })
        addView(pilulas.avisos, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)).apply { marginStart = dp(8) })
    }
    topo.addView(esquerda, FrameLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)).apply {
        marginStart = dp(Grade.MARGEM + ALTURA_TOPO - 4 + 12)
    })

    // Direita: a hora e a data soltas, sem vidro. A pílula tem 14 dp de respiro no fim: a margem desconta, para o texto
    // terminar na mesma linha das laterais (Grade.MARGEM).
    val direita = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(blocoHora, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO - 8)))
        addView(blocoData, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO - 8)))
    }
    topo.addView(direita, FrameLayout.LayoutParams(WRAP, dp(ALTURA_TOPO), Gravity.END).apply { marginEnd = dp(Grade.MARGEM - 14) })
    // O texto do clima usa só o espaço que sobra até a hora (com despertador e timer na linha ele encolhe e ganha "…";
    // sem eles, cabe inteiro). Esquerda e direita são independentes no FrameLayout e podiam se sobrepor.
    esquerda.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
        if (direita.width > 0) {
            val resto = v.width - climaViews.txtChuva.width                       // tudo da esquerda menos o texto do clima
            // Ilha com asas (barra única, 30/11/2026): a asa da esquerda termina antes da ilha do centro, não da hora.
            val limite = ilha.pilula?.takeIf { ilhaNoCanto() && it.width > 0 }?.let { (it.parent as View).left + it.left } ?: direita.left
            val livre = limite - dp(24) - v.left - resto
            val alvo = livre.coerceIn(dp(80), dp(320))
            if (climaViews.txtChuva.maxWidth != alvo) climaViews.txtChuva.post { climaViews.txtChuva.maxWidth = alvo }
            // Cartões da tela inicial (19/11/2026, visto na Sala: "Feriado em 1 dia" passava por baixo da hora). Se nem
            // com o clima no mínimo cabe, a barra deixa de mostrar um cartão por vez: primeiro os que a Ilha também
            // mostra (contagem, lembrete), por último a cotação, que só existe aqui (visto na Sala 19/11: com
            // despertador + feriado a cotação sumia). Cortado só daqui: a Ilha continua vendo o texto.
            // Na barra única a cotação mora na asa da direita (HomeIsland.montarAsas): falta de espaço aqui não a corta.
            if (livre < dp(80)) listOfNotNull(pilulas.contagem, pilulas.lembreteCasa, pilulas.cotacao.takeUnless { ilhaNoCanto() })
                .firstOrNull { it.visibility == View.VISIBLE }
                ?.let { p -> p.post { if (p.hasFocus()) focoPadrao(); pilulas.cortadas += p; p.visibility = View.GONE } }
        }
    }

    // As pílulas da cápsula de avisos (timer, vencimento, jogo, aniversário, cartões, sem internet, serviço): HomeAlertPills.kt.
    montarPilulasDeAviso(::lpPilula)
    atualizarAvisos()

    raiz.addView(topo, FrameLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(HomeConstants.TOPO_PALCO) })
    topoRaiz = topo

    // Sem decoração (arco do sol/lua, etiqueta da obra): o lugar dela é da cruz.
    // Fundo mais rico (BackgroundStyle, 21/11/2026): "cor sólida" troca o fundo inteiro; senão, cor por cima e desfoque.
    val camera = br.paulo.tvlauncher.settings.BackgroundStyle.camera(this).takeIf { it.isNotEmpty() && CasaHA.configurado(this) }
    // Barra única (24/11/2026): a foto escolhida (Vale de fábrica) no lugar do fundo do tema; "do tema" = null.
    val fotoDaBarra = br.paulo.tvlauncher.home.StripBackground.choice(this)
        .takeIf { it != br.paulo.tvlauncher.home.StripBackground.Choice.THEME }
    val vivo = if (br.paulo.tvlauncher.settings.BackgroundStyle.tint(this) == br.paulo.tvlauncher.settings.BackgroundStyle.Tint.SOLID)
        br.paulo.tvlauncher.settings.BackgroundStyle.solido(this)
    else (if (camera != null) br.paulo.tvlauncher.home.CameraBackground(this, camera) { bloco -> rede.execute { bloco() } }
          else if (fotoDaBarra != null) br.paulo.tvlauncher.home.PhotoBackground(this, fotoDaBarra) { bloco -> rede.execute { bloco() } }
          else criarFundo(this, tema, decoracao = false) { bloco -> rede.execute { bloco() } })
        .also { br.paulo.tvlauncher.settings.BackgroundStyle.vestir(this, it) }
    fundo = vivo
    br.paulo.tvlauncher.settings.BackgroundStyle.proximoFundo = { (fundo as? FundoVivo)?.proximo() ?: false }
    // Sem fundo preto aqui (nem na janela, ver onCreate): o fundo vivo já cobre a tela inteira e é opaco. Cada camada
    // de tela cheia a mais é a GPU pintando 1920x1080 de novo A CADA QUADRO (medido: 3 camadas, 22 ms por quadro).
    capa = CapaFoco(this).apply { desligada = !LayoutHome.temArte(this@montarTela, tema) }   // Galeria ou a foto da barra: a obra é o fundo, sem brilho por cima
    montarCruz(raiz)
    conteudo = raiz
    // A raiz só deixa subir ao leitor de tela o aviso de mudança que ele enxerga (ReaderQuiet; caça TalkBack lento,
    // 02/12/2026): o fundo vivo, a capa e o que está escondido (barra recolhida, gaveta fechada) mudam sem avisar.
    br.paulo.tvlauncher.home.ReaderQuiet.decorative(vivo)
    br.paulo.tvlauncher.home.ReaderQuiet.decorative(capa)
    return br.paulo.tvlauncher.home.ReaderQuiet.Frame(this).apply {
        clipChildren = false   // a tela que sobe (Continuar) desenha o que estava abaixo da borda
        addView(vivo, FrameLayout.LayoutParams(MATCH, MATCH))
        // Alto contraste (crítica de design 19/11/2026): véu quase preto sobre o fundo vivo e sem a capa do foco, para
        // o texto ficar sobre fundo chapado. Só existe com o tema ligado (é uma camada de tela cheia a mais).
        if (Estilo.altoContraste) { capa.desligada = true; addView(View(this@montarTela).apply { setBackgroundColor(0xE6000000.toInt()) }, FrameLayout.LayoutParams(MATCH, MATCH)) }
        // A capa do foco: alto à direita, do tamanho do esboço (680 x 330 dp), atrás do topo e dos apps. Desenhada em
        // METADE da resolução e ampliada 2x (06/11: a capa cheia custava ~5 ms de GPU por quadro na Sala; é uma imagem
        // de fundo escurecida, a perda de nitidez não aparece). A ampliação parte do canto de cima à direita.
        // Esboço do dono (06/11 noite): de volta ao alto à direita, atrás do topo e do destaque, sumindo antes dos apps.
        // 12/11/2026: 600 x 400 dp (era 680 x 330), o tamanho da arte de filme/série aprovada no teste do dono.
        addView(capa, FrameLayout.LayoutParams(dp(300), dp(200), Gravity.TOP or Gravity.END))
        capa.escalaBase = 2f
        capa.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width.toFloat(); v.pivotY = 0f }
        addView(raiz, FrameLayout.LayoutParams(MATCH, MATCH))
    }
}

/**
 * Central ao segurar ▲ (como a Central de Controle da Apple TV e o painel rápido da Samsung): o toque curto abre a barra,
 * como sempre; segurado, a primeira repetição da tecla abre o painel rápido. As repetições seguintes e o soltar são
 * engolidos, para o foco não continuar subindo.
 */
internal fun MainActivity.centralAoSegurarCima(event: KeyEvent): Boolean {
    if (event.keyCode != KeyEvent.KEYCODE_DPAD_UP) return false
    if (event.action == KeyEvent.ACTION_UP) {
        val engole = ilha.centralAberta
        ilha.cimaDaCruz = false; ilha.centralAberta = false
        return engole
    }
    if (event.repeatCount == 0) { ilha.centralAberta = false; return false }
    if (!ilha.cimaDaCruz) return false
    if (!ilha.centralAberta) { ilha.centralAberta = true; abrirPopup() }
    return true
}
