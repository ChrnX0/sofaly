package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.SeriesActivity.Companion.MAX_NOVIDADES
import br.paulo.tvlauncher.player.CatalogActivity.Companion.BUSCA
import br.paulo.tvlauncher.player.CatalogActivity.Companion.INTERESSES
import br.paulo.tvlauncher.player.CatalogActivity.ModoGrade
import br.paulo.tvlauncher.player.EtiquetaSerie
import br.paulo.tvlauncher.player.IdadesTmdb
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.IdiomaPlayer
import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.InfoExternaCache
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.Serie
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.ServidorSaude
import br.paulo.tvlauncher.player.atualizarProgresso
import br.paulo.tvlauncher.player.fichaSerie
import br.paulo.tvlauncher.player.seriesParaTela
import br.paulo.tvlauncher.player.vazioDoCatalogo
import br.paulo.tvlauncher.search.BuscaUnica

// Fase 5 da refatoração G (09/12/2026): a carga do catálogo de séries e a conferência de episódios novos, tiradas de
// SeriesActivity.kt sem mudar o código.

// ---------------------------------------------------------------- carga do catálogo

internal fun SeriesActivity.carregar() {
    Fundo.rodar {
        // Pelo cache na hora (vencido: atualiza em segundo plano) e a tela de Filmes vai para a memória junto.
        val s = PlayerCarga.seriesParaTela(this) { conferirServidor() }
        // Categorias ocultas: a mesma regra do player (adultas, escondidas) + as bloqueadas no controle parental.
        val oc = PlayerArmazem.gruposOcultos(this, s.map { it.grupo })
        val fi = IdadesTmdb.filtro(this, s.map { it.grupo }, serie = true)
        val u = PlayerArmazem.ultimosEpisodios(this)
        val p = PlayerArmazem.posicoes(this)
        val i = PlayerArmazem.interesses(this, series = true)
        val pr = PlayerArmazem.progressoSeries(this)
        val px = proximosGuardados(s)
        val pi = IdiomaPlayer.prefs(this)
        val marco = prefsPlayer().getLong(chavePref("marco"), 0L)
        val ultima = prefsPlayer().getString(chavePref("ultima"), null)
        conferirServidor()
        // Lista vazia: se a conta tem o servidor fora do ar, a tela vazia diz isso (e não "adicione uma lista").
        val fora = if (s.isEmpty()) runCatching { ServidorSaude.avisos(this) }.getOrDefault(emptyList()) else emptyList()
        tela.post {
            if (isDestroyed) return@post
            catalogo = s; ocultas = oc; porIdade = fi; ultimos = u; posicoes = p; interesses = i; progresso = pr; prefsIdioma = pi; proximos = px
            marcoNovos = marco; ultimaSalva = ultima
            conferirNovidades()
            if (s.isEmpty()) {
                aviso.visibility = View.GONE
                vazioMostrado = true
                val vazio = vazioDoCatalogo(this, getString(R.string.series_vazio), fora)
                (aviso.parent as FrameLayout).addView(vazio, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                vazio.getFocusables(View.FOCUS_DOWN).firstOrNull()?.requestFocus()   // o botão "Adicionar lista" já vem focado
                return@post
            }
            // Aberta pela busca única da HOME (12/11/2026): já entra com o termo buscado.
            intent.getStringExtra(BuscaUnica.EXTRA_TERMO)?.trim()?.takeIf { it.isNotEmpty() }?.let { t -> termo = t; chave = BUSCA }
            // Aberta pelo cartão "Para ver" da HOME (#1583): já entra na lista de interesses.
            if (intent.getBooleanExtra(br.paulo.tvlauncher.player.ParaVer.EXTRA_INTERESSES, false) && termo.isEmpty()) chave = INTERESSES
            // A 1ª conta (ocultas, contagens, ordem) também sai da thread da tela; o "Carregando" fica até ela chegar.
            recalcular(ModoGrade.NOVA, inicialPedido = true) { aviso.visibility = View.GONE; grade.requestFocus() }
            sincronizarFora(s, forcar = false)
            classificarIdades(s)
            // O índice das versões sai depois da grade na tela (é a parte demorada; a ficha funciona sem ele).
            Fundo.rodar {
                val idx = Idioma.indice(s, { it.nome }, { it.grupo })
                tela.post { if (!isDestroyed && catalogo === s) indiceVersoes = idx }
            }
        }
    }
}

// ---------------------------------------------------------------- novidades

/**
 * Série concluída que o servidor atualizou (last_modified) desde a conta: relê a ficha dela em segundo plano para
 * dizer QUANTOS episódios novos ("3 episódios novos", "Nova temporada"). Só as dos Interesses e do Continuar, no
 * máximo [MAX_NOVIDADES] por visita (cada uma é um pedido ao servidor).
 */
/** Fora da tela (a primeira leitura do arquivo de fichas de fora vai ao disco). */
internal fun SeriesActivity.proximosGuardados(series: List<Serie>): Map<String, InfoExterna.ProximoEp> {
    if (!InfoExternaCache.temFicha()) return emptyMap()
    val r = HashMap<String, InfoExterna.ProximoEp>()
    for (s in series) InfoExternaCache.guardado(this, s.chave)?.detalhe?.proximo?.let { r[s.chave] = it }
    return r
}

internal fun SeriesActivity.conferirNovidades() {
    val alvo = catalogo.filter { s -> (s.chave in interesses || s.chave in ultimos) && Series.etiqueta(s, progresso[s.chave]) == EtiquetaSerie.Novos(0) }
        .take(MAX_NOVIDADES)
    if (alvo.isEmpty()) return
    Fundo.rodar("series-novidades") {
        val fichas = alvo.mapNotNull { s -> runCatching { PlayerCarga.fichaSerie(this, s) }.getOrNull()?.let { s to it } }
        tela.post { if (!isDestroyed) fichas.forEach { (s, f) -> atualizarProgresso(s, f) } }
    }
}
