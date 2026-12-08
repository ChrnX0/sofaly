package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.alarm.Aniversarios
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.home.CapaFoco
import br.paulo.tvlauncher.home.FundoVivo
import br.paulo.tvlauncher.home.Grade
import br.paulo.tvlauncher.home.HomeCardsTv
import br.paulo.tvlauncher.home.IconeApp
import br.paulo.tvlauncher.home.IconeLinha
import br.paulo.tvlauncher.home.LayoutHome
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.home.criarFundo
import br.paulo.tvlauncher.home.espelho
import br.paulo.tvlauncher.home.ilhaNoCanto
import br.paulo.tvlauncher.listen.BarrasSom
import br.paulo.tvlauncher.listen.OuvirEstado
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.screensaver.RelogioTela
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.weather.IconeEclipse
import br.paulo.tvlauncher.MainActivity.Companion.ALTURA_TOPO
import br.paulo.tvlauncher.MainActivity.Companion.TOPO_PALCO
import br.paulo.tvlauncher.listen.TocandoAgoraTv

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
    val blocoHora = pilula(vidro = false).apply {
        addView(RelogioTela(this@montarTela, data = false).apply {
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
        addView(br.paulo.tvlauncher.home.DataDuasLinhas(this@montarTela,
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

    // Pílula do clima: [ícone] 24° · chuva 20% (ou a condição de agora). O ícone pode ser imagem, texto ou o eclipse.
    climaViews.txtIcone = texto(16f, Color.WHITE).apply { gravity = Gravity.CENTER; includeFontPadding = false }
    climaViews.imgIcone = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
    climaViews.iconeEclipse = IconeEclipse(this).apply { visibility = View.GONE }
    val caixaIcone = FrameLayout(this).apply {
        addView(climaViews.txtIcone, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        addView(climaViews.imgIcone, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(climaViews.iconeEclipse, FrameLayout.LayoutParams(MATCH, MATCH))
    }
    climaViews.txtTemp = texto(15f, Color.WHITE, fonteUi).apply { includeFontPadding = false; text = "…" }
    // Máxima e mínima não aparecem mais na HOME (estão na tela do clima); os campos ficam para o código que os preenche.
    climaViews.txtMax = texto(Estilo.Leitura.DICA, textoClaro).apply { visibility = View.GONE }
    climaViews.txtMin = texto(Estilo.Leitura.DICA, textoClaro).apply { visibility = View.GONE }
    climaViews.txtChuva = texto(Estilo.Leitura.DICA, textoClaro).apply {
        includeFontPadding = false
        // Uma linha de verdade: só com maxLines o Android quebrava na palavra e cortava sem "…" ("Chuva" sozinho na
        // asa da barra única, Sala 30/11/2026). Com o foco no clima o texto rola (marquee) e se lê inteiro.
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        marqueeRepeatLimit = -1
        maxWidth = dp(320)   // 200 cortava "Poucas nuvens - Chuva 51% em 3 h" (Sala, 07/11); encolhe se faltar espaço (abaixo)
    }
    climaViews.linhaChuva = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(texto(Estilo.Leitura.DICA, textoClaro).apply { text = " · "; includeFontPadding = false })
        addView(climaViews.txtChuva)
        climaViews.iconeChance = ImageView(this@montarTela).apply {
            setImageDrawable(IconeLinha(IconeLinha.Tipo.CHUVA, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.CHUVA, textoClaro)))
            visibility = View.GONE
        }
        addView(climaViews.iconeChance, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(4) })
        climaViews.txtChance = texto(Estilo.Leitura.DICA, textoClaro).apply { includeFontPadding = false; visibility = View.GONE }
        addView(climaViews.txtChance)
        // Sem texto de chuva, o " · " ficava solto ("… ·" na pílula do clima; crítica de design 19/11/2026).
        visibility = View.GONE
    }
    climaViews.txtChuva.addTextChangedListener(espelho { if (!climaEstado.chuvaSoCurta) climaViews.linhaChuva.visibility = if (climaViews.txtChuva.text.isNullOrBlank()) View.GONE else View.VISIBLE })
    val blocoClima = pilula(vidro = false).apply {
        addView(caixaIcone, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(6) })
        addView(climaViews.txtTemp)
        addView(climaViews.linhaChuva)
        setOnClickListener { abrirPrevisao() }
        ouvintesJanela.focus { _, _ ->
            val foco = hasFocus()
            if (climaViews.txtChuva.isSelected != foco) {
                climaViews.txtChuva.ellipsize = if (foco) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
                climaViews.txtChuva.isSelected = foco
            }
        }
    }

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
    // Ideia 75 (14/11/2026): "Tocando agora", cápsula própria depois do clima (chave Tocando agora, em Extras). Capa do
    // que toca (ou o ícone do app), barrinhas que mexem só tocando, título e artista/app. OK pausa ou continua; segurar
    // OK abre o app. Some sem nada tocando e 10 min depois de pausar (ver mostrarTocando).
    tocando.capa = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(5).toFloat())
        }
        clipToOutline = true
    }
    tocando.barras = BarrasSom(this)
    val corSub = 0xB3FFF3E6.toInt()
    tocando.titulo = texto(Estilo.Leitura.DICA, Estilo.TEXTO, Typeface.create(fonteUi, Typeface.BOLD)).apply {
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(220)
    }
    tocando.sub = texto(Estilo.Leitura.DICA, corSub).apply {
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(130)
    }
    tocando.pilula = pilula(vidro = false).apply {
        setPaddingRelative(dp(6), 0, dp(14), 0)   // a capa encosta mais na borda que um ícone
        addView(tocando.capa, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) })
        addView(tocando.barras, LinearLayout.LayoutParams(dp(11), dp(12)).apply { marginEnd = dp(8) })
        addView(tocando.titulo)
        addView(texto(Estilo.Leitura.DICA, corSub).apply { text = " · "; includeFontPadding = false })
        addView(tocando.sub)
        setOnClickListener {
            tocando.barras.tocando = !tocando.barras.tocando   // resposta na hora; o aviso da sessão confirma
            filaApps.execute { runCatching { TocandoAgoraTv.controlar(this@montarTela, "alternar") } }
        }
        setOnLongClickListener {
            // A nossa rádio (Ouvir, 17/11/2026): abrir a tela dela ou parar. Outro app: abre o app, como antes.
            if (tocando.nosso) Estilo.lista(this@montarTela, tocando.titulo.text, listOf(getString(if (tocando.tipoNosso == "podcast") R.string.pod_abrir_tela else R.string.ouv_abrir), getString(R.string.ra_parar))) { i ->
                if (i == 0) runCatching { startActivity(Intent(this@montarTela, if (tocando.tipoNosso == "podcast") PodcastsActivity::class.java else RadioActivity::class.java)) }
                else { OuvirEstado.comandar(this@montarTela, OuvirEstado.PARAR); mostrarTocando(null, null) }
            } else tocando.pacote?.let { abrir(it) }
            true
        }
    }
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

    // Timer (05/11/2026): mais uma pílula na mesma linha, depois do despertador. OK nela cancela. Some sem timer
    // (ver HomePillTasks.timer).
    pilulas.txtTimer = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.timer = pilula(IconeApp(IconeApp.Tipo.TIMER), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtTimer)
        setOnClickListener {
            // Ideia 31: OK cancela o timer que acaba primeiro; sem timer, para o cronômetro e mostra quanto marcou.
            if (Timer.cancelarProximo(this@montarTela)) AvisoTv.rapido(this@montarTela, getString(R.string.tm_titulo_timer), getString(R.string.tm_timer_cancelado), 4)
            else Timer.pararCronometro(this@montarTela)?.let { AvisoTv.rapido(this@montarTela, getString(R.string.tm_crono), getString(R.string.tm_crono_marcou, it), 4) }
            ui.removeCallbacks(tarefasPilulas.timer); ui.post(tarefasPilulas.timer)
        }
    }
    pilulas.avisos.addView(pilulas.timer, lpPilula())

    // Lista de TV perto de vencer (11/11/2026, visto no 1 Play): "Playon vence em 3 dias". OK abre a área Conta.
    // Some quando nenhuma lista vence nos próximos 7 dias (ver atualizarPilulaVencimento).
    pilulas.txtVencimento = texto(Estilo.Leitura.DICA, Estilo.ATENCAO, fonteUi).apply { includeFontPadding = false }
    pilulas.vencimento = pilula(vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtVencimento)
        setOnClickListener { startActivity(Intent(this@montarTela, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, ConfigLauncherActivity.ABA_CONTA)) }
    }
    pilulas.avisos.addView(pilulas.vencimento, lpPilula())
    // Ideia 12: o próximo jogo do "Meu time" (24 h) na mesma cápsula, sem fileira nova. OK abre a busca ("Hoje na TV").
    pilulas.txtJogo = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.jogo = pilula(IconeApp(IconeApp.Tipo.TV), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtJogo)
        setOnClickListener { abrirBusca() }
    }
    pilulas.avisos.addView(pilulas.jogo, lpPilula())
    // Ideia 93: "🎂 Hoje é aniversário de tia Rosa · 80 anos" (véspera e dia, lista do painel). OK mostra todos num aviso.
    pilulas.txtAniversario = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.aniversario = pilula(vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtAniversario)
        setOnClickListener {
            val todos = Aniversarios.textos(this@montarTela)
            if (todos.isNotEmpty()) AvisoTv.rapido(this@montarTela, getString(R.string.an_rotulo), todos.joinToString("\n"), 8)
        }
    }
    pilulas.avisos.addView(pilulas.aniversario, lpPilula())
    // Cartões próprios (HomeCards, 18/11/2026): lembrete da casa no dia e contagem regressiva na última semana.
    pilulas.txtLembreteCasa = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.lembreteCasa = pilula(IconeLinha(IconeLinha.Tipo.RECADO), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtLembreteCasa)
        setOnClickListener {
            Fundo.rodar { val t = HomeCardsTv.textosLembretes(this@montarTela); ui.post { if (t.isNotEmpty()) AvisoTv.rapido(this@montarTela, getString(R.string.hc_lembrete_rotulo), t.joinToString("\n"), 8) } }
        }
    }
    pilulas.avisos.addView(pilulas.lembreteCasa, lpPilula())
    pilulas.txtContagem = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.contagem = pilula(IconeLinha(IconeLinha.Tipo.CALENDARIO), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtContagem)
    }
    pilulas.avisos.addView(pilulas.contagem, lpPilula())
    // Ideia 88: "Sem internet · Funcionam: pendrive, Na rede, Gravações". Primeira da cápsula (é o que mais importa
    // quando aparece). OK abre o Diagnóstico, que explica a queda em uma frase. Ver avaliarSemInternet.
    semRede.txt = texto(Estilo.Leitura.DICA, Estilo.ATENCAO, fonteUi).apply { includeFontPadding = false }
    semRede.pilula = pilula(IconeApp(IconeApp.Tipo.SEM_REDE, Estilo.ATENCAO), vidro = false).apply {
        visibility = View.GONE
        addView(semRede.txt)
        setOnClickListener { startActivity(Intent(this@montarTela, DiagnosticoActivity::class.java)) }
    }
    pilulas.avisos.addView(semRede.pilula, 0, lpPilula())
    // Status do seu serviço (HomeCards): só aparece quando um endereço cadastrado para de responder. OK mostra todos.
    pilulas.txtServico = texto(Estilo.Leitura.DICA, Estilo.ATENCAO, fonteUi).apply { includeFontPadding = false }
    pilulas.servico = pilula(IconeApp(IconeApp.Tipo.SEM_REDE, Estilo.ATENCAO), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtServico)
        setOnClickListener {
            Fundo.rodar {
                HomeCardsTv.testarServicos(this@montarTela, forcar = true)
                val fora = HomeCardsTv.foraDoArTodos(this@montarTela)
                // Contas de TV cujo servidor não responde (07/12/2026): a frase inteira, com o que fazer.
                val listas = runCatching { br.paulo.tvlauncher.player.ServidorSaude.avisos(this@montarTela) }.getOrDefault(emptyList())
                    .map { br.paulo.tvlauncher.player.FaixaServidorFora.texto(this@montarTela, it) }
                val linhas = listas + fora.map { getString(R.string.hc_servico_fora, it) }
                ui.post { atualizarPilulasCartoes(); if (linhas.isNotEmpty()) AvisoTv.rapido(this@montarTela, getString(R.string.hc_servico_rotulo), linhas.joinToString("\n"), 8) }
            }
        }
    }
    pilulas.avisos.addView(pilulas.servico, 1, lpPilula())
    atualizarAvisos()

    raiz.addView(topo, FrameLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(MainActivity.TOPO_PALCO) })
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
