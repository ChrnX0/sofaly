package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.alarm.Aniversarios
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.home.HomeCards
import br.paulo.tvlauncher.home.HomeCardsTv
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency

/**
 * Datas e listas da casa direto na TV (21/12/2026; Paulo, 14/12: "nada o que eu faça no celular pode faltar na TV").
 * Porquê: aniversários, contagem regressiva, lembretes da casa, serviços vigiados e moedas da cotação só se editavam no
 * painel web, embora a TV tivesse a chave que liga cada um. Para quê: pôr, mudar e tirar com o controle. Como: as mesmas
 * operações do painel (PainelIdeias, rotas "aniversarios" e "cartoes"), numa porta só com o total de cada lista; data e
 * hora saem de listas (PickersOnTv.kt). O que se grava aqui aparece na Ilha, na pílula da tela inicial e no descanso.
 */
internal fun ConfigLauncherActivity.listasDaCasaNaTv() {
    val app = applicationContext
    trabalho.execute {
        val aniversarios = Aniversarios.ler(app).size
        val contagens = HomeCardsTv.contagens(app).size
        val lembretes = HomeCardsTv.lembretes(app).size
        val servicos = HomeCardsTv.servicos(app).size
        val moedas = HomeCardsTv.moedas(app).joinToString(", ")
        ui.post {
            if (isDestroyed) return@post
            // Mesmo plano que mostra os cartões (HomeCardsTv.ligado): sem ele, a lista seria preenchida à toa.
            fun comPlano(abrir: () -> Unit) { if (PlanosTv.pedir(this, Planos.Recurso.CARTOES_HOME)) abrir() }
            listaNaTv(getString(R.string.tvl_titulo), listOf(
                OpcaoTv(getString(R.string.tvl_aniversarios, aniversarios)) { aniversariosNaTv() },
                OpcaoTv(getString(R.string.tvl_contagens, contagens)) { comPlano { contagensNaTv() } },
                OpcaoTv(getString(R.string.tvl_lembretes, lembretes)) { comPlano { lembretesDaCasaNaTv() } },
                OpcaoTv(getString(R.string.tvl_servicos, servicos)) { comPlano { servicosNaTv() } },
                OpcaoTv(getString(R.string.hc_cotacao_rotulo), moedas) { comPlano { moedasNaTv() } },
            ))
        }
    }
}

/** Lê fora da tela e mostra: "Adicionar…" no topo, um item por linha. Todas as listas daqui têm a mesma cara. */
private fun <T> ConfigLauncherActivity.mostrarLista(
    titulo: Int, destino: DestinoPainel, max: Int, ler: () -> List<T>, linhaDe: (T) -> Pair<String, String?>,
    adicionar: () -> Unit, abrir: (T) -> Unit,
) {
    trabalho.execute {
        val itens = ler()
        val linhas = itens.map(linhaDe)
        ui.post {
            if (isDestroyed) return@post
            val nome = getString(titulo, itens.size)
            val cheia = itens.size >= max
            val novo = OpcaoTv(getString(R.string.tvm_adicionar), if (cheia) getString(R.string.tvm_cheia) else null) {
                if (cheia) { aviso(getString(R.string.tvm_cheia)); mostrarLista(titulo, destino, max, ler, linhaDe, adicionar, abrir) }
                else adicionar()
            }
            listaNaTv(nome, listOf(novo) + itens.mapIndexed { i, item -> OpcaoTv(linhas[i].first, linhas[i].second) { abrir(item) } },
                neutro = getString(R.string.cfg_no_celular) to { abrirQrPainel(destino, nome) })
        }
    }
}

/** Um item aberto: mudar ou apagar. */
private fun ConfigLauncherActivity.mudarOuApagar(nome: String, mudar: () -> Unit, apagar: () -> Unit) {
    listaNaTv(nome, listOf(OpcaoTv(getString(R.string.tvl_mudar), null, mudar), OpcaoTv(getString(R.string.cl_apagar), null, apagar)))
}

/** Grava fora da tela, avisa e volta para a lista já atualizada. */
private fun ConfigLauncherActivity.gravarLista(voltar: () -> Unit, gravar: () -> Unit) {
    trabalho.execute {
        gravar()
        ui.post { if (!isDestroyed) { aviso(getString(R.string.tvm_salvo)); voltar() } }
    }
}

// ---------------------------------------------------------------- aniversários

private fun ConfigLauncherActivity.aniversariosNaTv() {
    val app = applicationContext
    mostrarLista(R.string.tvl_aniversarios, DestinoPainel.ANIVERSARIOS, Aniversarios.MAX, { Aniversarios.ler(app) },
        { p -> p.nome to diaEMes(p.dia, p.mes) + (p.ano?.let { " · $it" } ?: "") },
        adicionar = { editarAniversario(null) },
        abrir = { p ->
            mudarOuApagar(p.nome, { editarAniversario(p) }) {
                gravarLista({ aniversariosNaTv() }) { Aniversarios.editar(app) { l -> Aniversarios.remover(l, p.nome) } }
            }
        })
}

private fun ConfigLauncherActivity.editarAniversario(antes: Aniversarios.Pessoa?) {
    val app = applicationContext
    textoNaTv(getString(R.string.tvl_nome), getString(R.string.tvl_nome), antes?.nome, Aniversarios.MAX_NOME) { nome ->
        val hoje = LocalDate.now()
        diaEMesNaTv(null, antes?.mes ?: hoje.monthValue, antes?.dia ?: hoje.dayOfMonth) { dia, mes ->
            fun salvar(ano: Int?) {
                val p = Aniversarios.criar(nome, dia, mes, ano)
                if (p == null || (ano != null && p.ano == null)) { aviso(getString(R.string.tvl_invalido)); aniversariosNaTv(); return }
                gravarLista({ aniversariosNaTv() }) {
                    Aniversarios.editar(app) { l -> Aniversarios.adicionar(if (antes != null) Aniversarios.remover(l, antes.nome) else l, p) }
                }
            }
            listaNaTv(getString(R.string.tvl_ano), listOf(
                OpcaoTv(getString(R.string.tvl_ano_escrever), getString(R.string.tvl_ano_det)) {
                    textoNaTv(getString(R.string.tvl_ano), getString(R.string.tvl_ano_escrever), antes?.ano?.toString(), 4, numero = true) {
                        salvar(it.toIntOrNull() ?: 0)
                    }
                },
                OpcaoTv(getString(R.string.tvl_sem_ano)) { salvar(null) },
            ), foco = if (antes != null && antes.ano == null) 1 else 0)
        }
    }
}

/** "25 de dezembro" na ordem e na língua da TV. 2000 é bissexto: 29/02 existe. */
private fun diaEMes(dia: Int, mes: Int): String {
    val l = java.util.Locale.getDefault()
    val modelo = android.text.format.DateFormat.getBestDateTimePattern(l, "dMMMM")
    return LocalDate.of(2000, mes, dia).format(DateTimeFormatter.ofPattern(modelo, l))
}

// ---------------------------------------------------------------- contagem regressiva

private fun ConfigLauncherActivity.contagensNaTv() {
    val app = applicationContext
    mostrarLista(R.string.tvl_contagens, DestinoPainel.CARTOES_HOME, HomeCards.MAX_ITENS, { HomeCardsTv.contagens(app) },
        { it.nome to it.data.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) },
        adicionar = { editarContagem(null) },
        abrir = { c ->
            mudarOuApagar(c.nome, { editarContagem(c) }) {
                gravarLista({ contagensNaTv() }) { HomeCardsTv.editarContagens(app) { l -> HomeCards.removerContagem(l, c.nome) } }
            }
        })
}

private fun ConfigLauncherActivity.editarContagem(antes: HomeCards.Contagem?) {
    val app = applicationContext
    textoNaTv(getString(R.string.tvl_nome), getString(R.string.tvl_nome), antes?.nome, HomeCards.MAX_NOME) { nome ->
        val hoje = LocalDate.now()
        val base = antes?.data ?: hoje
        val anos = (listOf(base.year) + (hoje.year..hoje.year + 10)).distinct().sorted()
        Estilo.lista(this, getString(R.string.tvl_ano), anos.map { it.toString() }, focoInicial = anos.indexOf(base.year)) { i ->
            diaEMesNaTv(anos[i], base.monthValue, base.dayOfMonth) { dia, mes ->
                val c = HomeCards.criarContagem(nome, anos[i], mes, dia)
                // Data passada: a lista a jogaria fora sem dizer nada (adicionarContagem tira as que já passaram).
                if (c == null || c.data.isBefore(hoje)) { aviso(getString(R.string.tvl_invalido)); contagensNaTv() }
                else gravarLista({ contagensNaTv() }) {
                    HomeCardsTv.editarContagens(app) { l ->
                        HomeCards.adicionarContagem(if (antes != null) HomeCards.removerContagem(l, antes.nome) else l, c, hoje)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- lembretes da casa

private fun ConfigLauncherActivity.lembretesDaCasaNaTv() {
    val app = applicationContext
    mostrarLista(R.string.tvl_lembretes, DestinoPainel.CARTOES_HOME, HomeCards.MAX_ITENS, { HomeCardsTv.lembretes(app) },
        { l ->
            l.texto to PickersOnTv.nomeDias(this, CuidarDeLonge.diasDeSegunda(l.dias)) + " · " +
                (l.minuto?.let { TimeText.minuteOfDay(it) } ?: getString(R.string.tvl_dia_todo))
        },
        adicionar = { editarLembreteDaCasa(null) },
        abrir = { l ->
            mudarOuApagar(l.texto, { editarLembreteDaCasa(l) }) {
                gravarLista({ lembretesDaCasaNaTv() }) { HomeCardsTv.editarLembretes(app) { t -> HomeCards.removerLembrete(t, l.texto) } }
            }
        })
}

private fun ConfigLauncherActivity.editarLembreteDaCasa(antes: HomeCards.LembreteCasa?) {
    val app = applicationContext
    textoNaTv(getString(R.string.tvl_texto), getString(R.string.tvl_texto), antes?.texto, CuidarDeLonge.MAX_TEXTO) { texto ->
        diasNaTv(antes?.let { CuidarDeLonge.diasDeSegunda(it.dias) } ?: CuidarDeLonge.TODO_DIA) { dias ->
            horaNaTv(antes?.minuto, diaTodo = true) { minuto ->
                val novo = HomeCards.criarLembrete(texto, CuidarDeLonge.diasParaSegunda(dias), minuto)
                if (novo == null) { aviso(getString(R.string.tvl_invalido)); lembretesDaCasaNaTv(); return@horaNaTv }
                trabalho.execute {
                    // A lista é a mesma do Cuidar de longe (CuidarDeLonge.MAX_LEMBRETES): cheia lá, não entra aqui.
                    val cabe = antes != null || CuidarDeLongeTv.lembretes(app).size < CuidarDeLonge.MAX_LEMBRETES
                    if (cabe) HomeCardsTv.editarLembretes(app) { t ->
                        HomeCards.adicionarLembrete(if (antes != null) HomeCards.removerLembrete(t, antes.texto) else t, novo)
                    }
                    ui.post {
                        if (isDestroyed) return@post
                        aviso(getString(if (cabe) R.string.tvm_salvo else R.string.tvm_cheia))
                        lembretesDaCasaNaTv()
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- seus serviços

private fun ConfigLauncherActivity.servicosNaTv() {
    val app = applicationContext
    mostrarLista(R.string.tvl_servicos, DestinoPainel.CARTOES_HOME, HomeCards.MAX_ITENS, { HomeCardsTv.servicos(app) },
        { it.nome to it.url },
        adicionar = { editarServico(null) },
        abrir = { s ->
            mudarOuApagar(s.nome, { editarServico(s) }) {
                gravarLista({ servicosNaTv() }) { HomeCardsTv.editarServicos(app) { l -> HomeCards.removerServico(l, s.nome) } }
            }
        })
}

private fun ConfigLauncherActivity.editarServico(antes: HomeCards.Servico?) {
    val app = applicationContext
    textoNaTv(getString(R.string.tvl_nome), getString(R.string.tvl_nome), antes?.nome, HomeCards.MAX_NOME) { nome ->
        textoNaTv(getString(R.string.tvl_url), "https://", antes?.url ?: "https://", max = 300, endereco = true) { url ->
            val s = HomeCards.criarServico(nome, url)
            if (s == null) { aviso(getString(R.string.tvl_invalido)); servicosNaTv() }
            else gravarLista({ servicosNaTv() }) {
                HomeCardsTv.editarServicos(app) { l -> HomeCards.adicionarServico(if (antes != null) HomeCards.removerServico(l, antes.nome) else l, s) }
            }
        }
    }
}

// ---------------------------------------------------------------- moedas da cotação

/** OK marca e desmarca, até [HomeCards.MAX_COTACOES]; tirar a última volta às moedas de fábrica (HomeCards.escolhidas). */
private fun ConfigLauncherActivity.moedasNaTv(foco: Int = 0) {
    val app = applicationContext
    trabalho.execute {
        val casa = HomeCardsTv.moedaDaCasa()
        val opcoes = HomeCards.ATIVOS.filter { it != casa }
        val escolhidas = HomeCardsTv.moedas(app)
        ui.post {
            if (isDestroyed) return@post
            Estilo.lista(this, getString(R.string.hc_cotacao_rotulo), opcoes.map { nomeDaMoeda(it) },
                marcadas = opcoes.indices.filter { opcoes[it] in escolhidas }, focoInicial = foco,
                rodape = getString(R.string.tvl_moedas_max, HomeCards.MAX_COTACOES)) { i ->
                val m = opcoes[i]
                if (m !in escolhidas && escolhidas.size >= HomeCards.MAX_COTACOES) {
                    aviso(getString(R.string.tvl_moedas_max, HomeCards.MAX_COTACOES)); moedasNaTv(i)
                } else trabalho.execute {
                    HomeCardsTv.definirMoedas(app, (if (m in escolhidas) escolhidas - m else escolhidas + m).joinToString(","))
                    ui.post { if (!isDestroyed) moedasNaTv(i) }
                }
            }
        }
    }
}

/** "Dólar americano (USD)" na língua da TV; as criptos não estão na tabela do Java. */
private fun nomeDaMoeda(codigo: String): String = when (codigo) {
    "BTC" -> "Bitcoin (BTC)"
    "ETH" -> "Ethereum (ETH)"
    else -> Currency.getInstance(codigo).displayName.replaceFirstChar { it.titlecase() } + " ($codigo)"
}
