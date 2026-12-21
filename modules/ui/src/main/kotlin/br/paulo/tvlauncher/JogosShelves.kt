package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Intent
import android.text.format.DateUtils
import br.paulo.tvlauncher.JogosActivity.Companion.COR_JOGAR
import br.paulo.tvlauncher.JogosActivity.Companion.P_JOGOS
import br.paulo.tvlauncher.JogosActivity.Companion.P_OPCOES
import br.paulo.tvlauncher.JogosActivity.Companion.P_SOFA
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.games.TurmaDiscord
import br.paulo.tvlauncher.games.TurmaDiscordTv
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.IconeOuvir

// Prateleiras da JogosActivity (jogados por último, uma por console do pen drive, no sofá, mais opções), o cartão
// "Esta semana" e os textos delas. Saiu da JogosActivity.kt na fase 5 da refatoração G (09/12/2026): extensões da
// tela, mesmo comportamento.

internal fun JogosActivity.prateleiraJogos(): CruzOuvir.Prateleira {
    val itens = ArrayList<CruzOuvir.Item>()
    if (!carregou) return CruzOuvir.Prateleira(P_JOGOS, getString(R.string.jogos_recentes), IconeOuvir.Tipo.CONTROLE,
        listOf(CruzOuvir.Item("carregando", getString(R.string.pp_carregando), "", icone = IconeOuvir.Tipo.CONTROLE, cor = COR_JOGAR)))
    val pronta = (turma as? TurmaDiscordTv.Estado.Pronta)?.turma
    for (j in jogos) {
        val v = visuais[j.pacote]
        // "Lucas e Mari jogando": quem da turma está neste jogo agora vai na linha de baixo.
        val daTurma = pronta?.let { TurmaDiscord.noApp(it, j.nome) }.orEmpty()
        val sub = listOf(subtitulo(j), if (daTurma.isEmpty()) "" else getString(R.string.turma_jogando, juntar(daTurma), j.nome))
            .filter { it.isNotEmpty() }.joinToString("\n")
        itens += CruzOuvir.Item(j.pacote, j.nome, sub, imagem = v?.icone, cor = v?.cor ?: COR_JOGAR,
            monograma = CapaOuvir.iniciais(j.nome), abrir = { abrirJogo(j) }, opcoes = { escolherGrupo(j) })
    }
    if (jogos.isEmpty()) {
        // Sem jogos: as sugestões, que abrem a página na Play Store.
        for (s in Jogos.SUGESTOES.filter { !JogosTv.instalado(this, it.pacote) }.take(6)) {
            itens += CruzOuvir.Item("loja:" + s.pacote, s.nome, nomeGrupo(s.grupo),
                icone = IconeOuvir.Tipo.CONTROLE, cor = COR_JOGAR, abrir = { abrirNaLoja(s.pacote) })
        }
    }
    itens += CruzOuvir.Item("mais", getString(R.string.jogos_mais_jogos), getString(R.string.jogos_loja_explica),
        icone = IconeOuvir.Tipo.ADICIONAR, abrir = { mostrarLoja() })
    // Sem jogos instalados a prateleira é "Para começar" (as sugestões); com jogos, "Jogados por último".
    val nome = getString(if (jogos.isEmpty()) R.string.jogos_para_comecar else R.string.jogos_recentes)
    return CruzOuvir.Prateleira(P_JOGOS, nome, IconeOuvir.Tipo.CONTROLE, itens)
}

/**
 * Uma prateleira por console da biblioteca retrô. Capa desenhada pelo Sofaly (cor do console + iniciais): não
 * baixamos capa de caixa (sem licença). O último item lembra que o Sofaly não traz jogos (Play: "use os seus").
 */
internal fun JogosActivity.prateleirasRetro(): List<CruzOuvir.Prateleira> {
    val todos = retroTodos()
    if (todos.isEmpty()) return emptyList()
    val recentes = RetroLibrary.continuar(todos, retroUltima, max = 5).map { it.caminho }.toSet()
    return RetroLibrary.porConsole(todos).map { (console, qtd) ->
        val doConsole = todos.filter { it.console == console }
        val ordem = doConsole.filter { it.caminho in recentes }.sortedByDescending { retroUltima[it.caminho] } +
            doConsole.filter { it.caminho !in recentes }
        val cor = Estilo.corCapa(console.name)   // capa desenhada do console: grafite e laranja
        val itens = ordem.map { j ->
            val sub = listOfNotNull(
                retroUltima[j.caminho]?.let { quando -> val agora = System.currentTimeMillis()
                    // Menos de 1 min dava "Há 0 minuto" (teste 100%, 23/11/2026)
                    if (ClockAge.of(quando, agora) < DateUtils.MINUTE_IN_MILLIS) getString(R.string.pv_agora)
                    // abreviado como na tela inicial ("há 14 h", não "Há 14 horas"; teste 100%, 24/11/2026)
                    else DateUtils.getRelativeTimeSpanString(quando, agora, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString() },
                getString(R.string.retro_portugues).takeIf { j.portugues },
            ).joinToString(" · ")
            CruzOuvir.Item("retro:" + j.caminho, j.nome, sub, cor = cor, monograma = CapaOuvir.iniciais(j.nome),
                abrir = { abrirRetro(j) })
        } + CruzOuvir.Item("retro_aviso:" + console.name, getString(R.string.retro_aviso_legal), "", icone = IconeOuvir.Tipo.OPCOES)
        CruzOuvir.Prateleira("retro:" + console.name,
            console.nome + "\n" + resources.getQuantityString(R.plurals.jogos_qtd, qtd, qtd), IconeOuvir.Tipo.CONTROLE, itens)
    }
}

/** OK num jogo do pen drive: sem RetroArch, a página dele na Play; com, prepara e abre (fora da thread da tela). */
internal fun JogosActivity.abrirRetro(j: RetroLibrary.Jogo) {
    if (!JogosTv.instalado(this, RetroLibrary.RETROARCH)) {
        AvisoTv.rapido(this, getString(R.string.retro_titulo), getString(R.string.retro_sem_retroarch))
        abrirNaLoja(RetroLibrary.RETROARCH); return
    }
    if (retroCopiando) return   // uma cópia por vez
    AvisoTv.rapido(this, j.nome, getString(R.string.retro_abrindo), segundos = 3)
    val app = applicationContext
    retroCopiando = true; retroCancelar = false
    Fundo.rodar("jogos-retro") {
        var ultimo = -1
        val r = try {
            RetroLibraryTv.abrir(app, j, progresso = { p ->
                // Só avisa quando o número muda de 10 em 10 (o aviso é uma janela: sem enxurrada de redesenho).
                if (p / 10 != ultimo / 10) {
                    ultimo = p
                    runOnUiThread { if (!isDestroyed) AvisoTv.rapido(app, j.nome, getString(R.string.retro_copiando, p), segundos = 4) }
                }
            }, cancelado = { retroCancelar })
        } finally { retroCopiando = false }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            when (r) {
                RetroLibraryTv.Resultado.ABRIU -> { retroUltima = RetroLibraryTv.ultimaVez(app); montar() }
                RetroLibraryTv.Resultado.CANCELADO -> AvisoTv.rapido(app, j.nome, getString(R.string.retro_cancelado), segundos = 4)
                // Sem núcleo o RetroArch já abriu: o aviso diz o que baixar lá (vai para a frente dele).
                else -> AvisoTv.rapido(app, j.nome, getString(R.string.retro_nao_abriu, j.console.nome), segundos = 8)
            }
        }
    }
}

/** Um item por controle ligado (número do jogador na cor dele, bateria) e "Parear um controle". */
internal fun JogosActivity.prateleiraSofa(): CruzOuvir.Prateleira? {
    val lidos = controles ?: return null   // 1ª leitura ainda não chegou
    val itens = ArrayList<CruzOuvir.Item>()
    val c = lidos.take(4)
    for ((i, k) in c.withIndex()) {
        val fraca = (k.bateria ?: 100) < 20   // sem leitura = não avisa (a classe mora no :system: sem smart cast)
        val sub = getString(if (fraca) R.string.jogos_controle_carregar else R.string.jogos_controle_pronto) + (k.bateria?.let { " · $it%" } ?: "")
        itens += CruzOuvir.Item("controle:$i:${k.nome}", k.nome, sub, cor = Estilo.corCapa("jogador${i + 1}"),
            monograma = "${i + 1}", abrir = { parear() })
    }
    itens += CruzOuvir.Item("parear", getString(R.string.jogos_parear_um),
        if (c.isEmpty()) getString(R.string.jogos_sem_controle) else "", icone = IconeOuvir.Tipo.ADICIONAR, abrir = { parear() })
    if (c.isNotEmpty()) itens += CruzOuvir.Item("teste-controle", getString(R.string.teste_controle),
        getString(R.string.teste_controle_sub), icone = IconeOuvir.Tipo.CONTROLE, cor = COR_JOGAR, abrir = { testarControle() })
    return CruzOuvir.Prateleira(P_SOFA, getString(R.string.jogos_no_sofa), IconeOuvir.Tipo.SOFA, itens)
}

internal fun JogosActivity.prateleiraOpcoes(): CruzOuvir.Prateleira {
    val m = rede
    val itens = listOf(
        CruzOuvir.Item("rede", getString(R.string.jogos_testar_rede), m?.let { textoRede(it) } ?: getString(R.string.jogos_medindo),
            icone = IconeOuvir.Tipo.REDE, abrir = { testarRede(avisar = true) }),
        CruzOuvir.Item("pc", getString(R.string.jogos_jogar_pc), getString(R.string.jogos_desc_pc),
            icone = IconeOuvir.Tipo.PC, abrir = { jogarNoPc(escolhido?.takeIf { it.grupo == Jogos.Grupo.PC }?.pacote) }),
        CruzOuvir.Item("baixar", getString(R.string.jogos_baixar), getString(R.string.jogos_loja_explica),
            icone = IconeOuvir.Tipo.ADICIONAR, abrir = { mostrarLoja() }),
        CruzOuvir.Item("escolher", getString(R.string.jogos_escolher), getString(R.string.jogos_escolher_sub),
            icone = IconeOuvir.Tipo.OPCOES, abrir = {
                startActivity(Intent(this, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_JOGOS))
            }),
    )
    return CruzOuvir.Prateleira(P_OPCOES, getString(R.string.jogos_mais_opcoes), IconeOuvir.Tipo.OPCOES, itens)
}

/** Cartão de cima à direita: ESTA SEMANA, a rede e quanto se jogou (o "—" de antes virou frase). */
internal fun JogosActivity.cartaoSemana(): CruzOuvir.Tocando {
    val m = rede
    val titulo = if (m == null) getString(R.string.jogos_chip_medindo) else getString(when (m.rede) {
        Jogos.Rede.BOA -> R.string.jogos_chip_boa
        Jogos.Rede.OK -> R.string.jogos_chip_ok
        Jogos.Rede.FRACA -> R.string.jogos_chip_fraca
        Jogos.Rede.SEM -> R.string.jogos_chip_sem
    }) // sem "· 16 ms": número de rede é jargão para quem joga no sofá (crítica de design 19/11/2026)
    val sem = semana
    val linhas = listOfNotNull(
        sem?.ms?.takeIf { it > 0 }?.let { duracao(it) + " · " + getString(R.string.jogos_semana_jogado) },
        sem?.topo?.takeIf { (sem.ms) > 0 }?.let { getString(R.string.jogos_semana_mais) + ": " + it },
    ).joinToString("\n")
    // pausado = true só deixa o rótulo em cinza: é um estado, não algo tocando, e laranja é só marca e seleção
    // (passada de design das telas raras, 03/12/2026).
    return CruzOuvir.Tocando(titulo, linhas, "", COR_JOGAR, "", false, null, null, true,
        // O rótulo diz o que está embaixo: "ESTA SEMANA" só quando há horas jogadas; senão o cartão é só a rede.
        aoVivo = getString(if (linhas.isNotEmpty()) R.string.jogos_semana else R.string.cfg_sec_rede))
}

internal fun JogosActivity.textoRede(m: JogosTv.Medida): String = getString(when (m.rede) {
    Jogos.Rede.BOA -> R.string.jogos_rede_boa
    Jogos.Rede.OK -> R.string.jogos_rede_ok
    Jogos.Rede.FRACA -> R.string.jogos_rede_fraca
    Jogos.Rede.SEM -> R.string.jogos_rede_sem
}) + (m.ms?.let { " ($it ms)" } ?: "")

/** "Na nuvem · hoje". */
internal fun JogosActivity.subtitulo(j: JogosTv.App): String {
    val quando = uso[j.pacote]?.takeIf { it > 0 }?.let {
        DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString().lowercase()
    }
    return listOfNotNull(nomeGrupo(j.grupo), quando).joinToString(" · ")
}

/** "3 h 20 min" / "45 min" / "menos de 1 min". */
internal fun JogosActivity.duracao(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> getString(R.string.jogos_menos_de_1_min)
        min < 60 -> getString(R.string.jogos_min, min)
        else -> getString(R.string.jogos_h_min, min / 60, min % 60)
    }
}
