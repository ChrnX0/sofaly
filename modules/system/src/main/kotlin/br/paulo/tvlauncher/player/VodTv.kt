package br.paulo.tvlauncher.player

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.mcp.ComandosIa

/**
 * A parte Android de Filmes e Séries no catálogo de ações (14/11/2026, ideia 60; a lógica pura está no [VodBusca]):
 *  - [resolver]: lê do disco as listas (só o cache: nada de baixar a lista inteira no meio de um pedido), tira as
 *    categorias ocultas (VodFiltro, as mesmas travas das telas) e escolhe o título; a ficha da série vem da rede;
 *  - [tocar]: abre o player e grava o episódio como "último aberto", como a tela de Séries faz.
 */
object VodTv {
    private const val TAG = "TvLauncher.VodIa"

    /** Chamar FORA da thread da tela: lê arquivos e pode baixar a ficha de uma série. */
    fun resolver(app: Context, plano: ComandosIa.Plano): ComandosIa.Plano {
        if (plano.acoes.none { it is ComandosIa.Acao.TocarTitulo || it is ComandosIa.Acao.Continuar ||
                it is ComandosIa.Acao.ProximoEpisodio || it is ComandosIa.Acao.OQueEstavaVendo ||
                it is ComandosIa.Acao.TirarDoContinuar }) return plano
        val dados = try {
            val escondidas = PlayerArmazem.gruposEscondidos(app)
            val liberadas = PlayerArmazem.gruposLiberados(app)
            val parental = PlayerArmazem.parental(app)
            val filmes = PlayerCarga.filmes(app, soCache = true)
            val series = PlayerCarga.series(app, soCache = true)
            val ocultasF = VodFiltro.ocultas(filmes.map { it.grupo }, escondidas, liberadas, parental)
            val ocultasS = VodFiltro.ocultas(series.map { it.grupo }, escondidas, liberadas, parental)
            // Modo infantil com idade máxima: a mesma regra das telas Filmes e Séries (caça 02/12/2026).
            VodBusca.Dados(
                IdadesTmdb.filmesVisiveis(app, filmes) ?: VodFiltro.visiveis(filmes, ocultasF) { it.grupo },
                IdadesTmdb.seriesVisiveis(app, series) ?: VodFiltro.visiveis(series, ocultasS) { it.grupo },
                PlayerArmazem.posicoes(app), PlayerArmazem.ultimosEpisodios(app),
            ) { s -> PlayerCarga.fichaSerie(app, s) }
        } catch (e: Exception) {
            Log.w(TAG, "listas: ${e.javaClass.simpleName}")
            null
        }
        return VodBusca.resolver(plano, dados) { l ->
            if (l.isEmpty()) ComandosIa.t(R.string.acao_vendo_nada) else ComandosIa.t(R.string.acao_vendo, l.joinToString(", "))
        }
    }

    /**
     * Tira do Continuar o título já resolvido (28/11/2026): filme = apaga o ponto salvo; série = esquece o último episódio
     * aberto. É o mesmo que o "Tirar do Continuar" das telas Filmes e Séries faz. Null = deu certo.
     */
    fun tirarDoContinuar(app: Context, alvo: VodBusca.NoContinuar?): String? {
        if (alvo == null) return "título não conferido"
        if (alvo.serie) {
            val atuais = PlayerArmazem.ultimosEpisodios(app)
            atuais[alvo.chave]?.let { PlayerArmazem.lembrarTirada(app, alvo.chave, it) }   // o Trakt só a traz de volta se for além
            PlayerArmazem.definirUltimosEpisodios(app, atuais - alvo.chave)
        }
        else {
            PlayerArmazem.definirPosicao(app, alvo.chave, null)
            // O destaque da HOME (último filme aberto) também deixa de mostrar este filme; se for outro, nada muda.
            PlayerArmazem.tirarCapaHome(app, serie = false, chave = alvo.chave)
        }
        return null
    }

    /** Abre o player no título já resolvido. Null = deu certo. */
    fun tocar(app: Context, alvo: VodBusca.Alvo?): String? {
        if (alvo == null) return "título não conferido"
        val ep = alvo.episodio
        if (ep != null) Fundo.rodar {
            val u = Series.registrarUltimo(PlayerArmazem.ultimosEpisodios(app), alvo.serieChave,
                UltimoEpisodio(ep.id, ep.temporada, ep.numero, ep.titulo, ep.extensao, System.currentTimeMillis()))
            PlayerArmazem.definirUltimosEpisodios(app, u)
        }
        app.startActivity(TvScreens.vodIntent(app, alvo.tipo, alvo.fonteId, alvo.id, alvo.extensao, alvo.titulo, alvo.doComeco))
        return null
    }
}
