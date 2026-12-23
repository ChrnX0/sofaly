package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.player.CatalogActivity.ModoGrade
import br.paulo.tvlauncher.resources.R
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import br.paulo.tvlauncher.home.FundoFicha
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.player.Conforto
import br.paulo.tvlauncher.player.ConfortoRegras
import br.paulo.tvlauncher.player.ElencoTmdb
import br.paulo.tvlauncher.player.Episodio
import br.paulo.tvlauncher.player.FichaSerie
import br.paulo.tvlauncher.player.FimDoVideo
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.InfoExternaCache
import br.paulo.tvlauncher.player.OndeAssistir
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerLista
import br.paulo.tvlauncher.player.PlayerLogos
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.player.Serie
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.ServicosSync
import br.paulo.tvlauncher.player.SincronizarFilmes
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.settings.Fontes
import java.util.Locale
import br.paulo.tvlauncher.ElencoActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.SeriesActivity
import br.paulo.tvlauncher.TrailerLink
import br.paulo.tvlauncher.VodActivity

/** A ficha da série na SeriesActivity: episódios, menus, "Anteriormente", próximo episódio e progresso (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da SeriesActivity, no mesmo pacote. */

/** Episódios vistos no Trakt e ainda não aqui: marca como vistos (visto é união). Na tela, com a ficha aberta. */
internal fun SeriesActivity.trazerEpisodiosVistos(s: Serie, f: FichaSerie, tmdb: Int) {
    Fundo.rodar {
        val fora = ServicosSync.episodiosVistosFora(this, tmdb)
        if (fora.isEmpty()) return@rodar
        val tirada = PlayerArmazem.seriesTiradas(this)[s.chave]
        tela.post {
            if (isDestroyed || aberta !== s) return@post
            val agora = System.currentTimeMillis()
            // Série vista só no Trakt/Simkl: o último episódio visto lá vira o "Continuar" daqui (sem pedido extra: a ficha
            // já está aberta e o que foi visto fora já está guardado). Quem já tem Continuar aqui não muda.
            if (s.chave !in ultimos) Series.ultimoVisto(f, { t, n -> SincronizarFilmes.Ep(t, n) in fora }, agora, tirada)?.let { u ->
                ultimos = ultimos + (s.chave to u)
                val copia = ultimos
                Fundo.rodar { PlayerArmazem.definirUltimosEpisodios(this, copia) }
            }
            val novas = HashMap(posicoes)
            var mudou = false
            for ((t, eps) in f.temporadas) for (ep in eps) {
                if (SincronizarFilmes.Ep(t, ep.numero) !in fora) continue
                val k = ep.chave(s.fonteId)
                if (Vod.finalizado(novas[k], episodio = true)) continue
                val d = novas[k]?.duracao?.takeIf { it > 0 } ?: ((ep.duracaoMin ?: 1) * 60_000L)
                novas[k] = Posicao(d, d, agora); mudou = true
            }
            if (!mudou) return@post
            val antes = posicoes
            posicoes = novas
            val copia = novas
            // Só o que mudou, sobre o disco de agora: o player (outro processo) pode ter gravado depois da última leitura.
            Fundo.rodar { PlayerArmazem.aplicarMudancas(this, antes, copia) }
            atualizarProgresso(s, f)
            desenharFicha()
        }
    }
}

/** Recalcula "vistos / total" com a ficha aberta (só ela tem os episódios) e grava se mudou. */
internal fun SeriesActivity.atualizarProgresso(s: Serie, f: FichaSerie?) {
    f ?: return
    val novo = Series.progressoDaFicha(s, f, posicoes, progresso[s.chave]) ?: return
    if (novo == progresso[s.chave] || (novo.vistos == 0 && s.chave !in progresso)) return   // nada visto: não guarda
    // Guarda só séries que ainda estão no "último episódio" (até 200) mais esta: o arquivo não cresce sem fim.
    progresso = progresso.filterKeys { it in ultimos || it == s.chave } + (s.chave to novo)
    val copia = progresso
    Fundo.rodar { PlayerArmazem.definirProgressoSeries(this, copia) }
    adaptadorGrade.notifyDataSetChanged(); recalcular(ModoGrade.IGUAL)
}

/** OK segurado no pôster (14/11/2026): pôr/tirar dos Interesses ou tirar do Continuar (os episódios se marcam na ficha). */
internal fun SeriesActivity.menuPoster(s: Serie) {
    val opcoes = ArrayList<Pair<String, () -> Unit>>()
    opcoes += getString(if (s.chave in interesses) R.string.coluna_menu_tirar_interesse else R.string.coluna_menu_por_interesse) to { alternarInteresse(s) }
    if (s.chave in ultimos) opcoes += getString(R.string.coluna_menu_tirar_continuar) to {
        val tirado = ultimos[s.chave]
        ultimos = ultimos - s.chave
        val copia = ultimos
        Fundo.rodar {
            tirado?.let { PlayerArmazem.lembrarTirada(this, s.chave, it) }   // o Trakt só a traz de volta se for além
            PlayerArmazem.definirUltimosEpisodios(this, copia)
        }
        adaptadorGrade.notifyDataSetChanged(); recalcular(ModoGrade.MANTER_LUGAR)
        avisoBreve(getString(R.string.coluna_tirado_continuar, Vod.nomeLimpo(s.nome)))
    }
    Estilo.lista(this, Vod.nomeLimpo(s.nome), opcoes.map { it.first }) { i -> opcoes[i].second() }
}

internal fun SeriesActivity.desenharFicha(focarEpisodio: Int? = null) {
    semSpoiler = Conforto.semSpoiler(this)
    val s = aberta ?: return
    val f = fichaAberta
    val focoAntes = painel.findFocus()
    val marcaAntes = focoAntes?.tag as? String
    var focarEp = focarEpisodio
    var epTopo: Int? = null   // a lista não rola sozinha quando a ficha se redesenha: a linha com foco fica na mesma altura
    if (focarEp == null && verEpisodios && marcaAntes == "eps") (focoAntes as? ListView)?.let { focarEp = it.selectedItemPosition.coerceAtLeast(0); epTopo = it.selectedView?.let { v -> v.top - it.paddingTop } }
    if (focarEp != null) verEpisodios = true
    painel.removeAllViews()
    val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPaddingRelative(dp(48), dp(36), dp(48), dp(24)) }
    val ext = externo?.takeIf { it.first === s }?.second
    val sinopse = f?.sinopse?.takeIf { it.isNotEmpty() } ?: ext?.detalhe?.sinopse?.takeIf { it.isNotEmpty() }
    val temEps = f != null && f.temporadas.isNotEmpty()
    if (!temEps) verEpisodios = false

    // ---- ações (esquerda)
    val (colAcoes, acoes) = FichaAcoes.coluna(this)
    var primeiro: View? = null
    if (f != null && temEps) {
        Series.sugestao(f, s.fonteId, ultimos[s.chave], posicoes)?.let { (ep, retomar) ->
            primeiro = (if (retomar) FichaAcoes.acao(this, getString(R.string.series_continuar_curto, ep.rotulo), relogio(posicoes[ep.chave(s.fonteId)]?.ms ?: 0), "continuar") { talvezAnteriormente(s, f, ep, doComeco = false) }
                else FichaAcoes.acao(this, getString(R.string.series_assistir, ep.rotulo), marca = "assistir") { talvezAnteriormente(s, f, ep, doComeco = true) })
                .also { FichaAcoes.adicionar(acoes, it) }
        }
        val nTemp = f.temporadas.size
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.series_episodios), if (nTemp > 1) getString(R.string.series_temporada, temporada) else null, "episodios") {
            verEpisodios = true; desenharFicha(focarEpisodio = 0)
        }.also { if (primeiro == null) primeiro = it })
        if (nTemp > 1) FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.series_trocar_temporada), nTemp.toString(), "temporadas") { escolherTemporada(s, f) })
    }
    // Trailer: o do TMDB (pelo id da série) primeiro; o do servidor só sem ele (18/11/2026).
    TrailerLink.escolher(ext?.detalhe?.linkTrailer, f?.trailer)?.let { link ->
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.trailer), marca = "trailer") { VodActivity.abrirTrailer(this, link) })
    }
    // A mesma série na outra versão do catálogo (dublada x legendada): abre a ficha dela.
    outraVersao(s)?.let { o ->
        val r = if (Idioma.versaoComPar(o.nome, o.grupo, s.nome, s.grupo) == Idioma.Versao.LEGENDADA) R.string.idioma_versao_legendada else R.string.idioma_versao_dublada
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(r), marca = "versao") { verEpisodios = false; abrirSerie(o) })
    }
    // Ideia 84: elenco com foto e o que mais cada pessoa fez que está na lista.
    tmdbDe(s, f)?.takeIf { ElencoActivity.disponivel(it) }?.let { id ->
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.elenco_botao), marca = "elenco") { ElencoActivity.abrir(this, id, serie = true, nome = Vod.nomeLimpo(s.nome)) })
    }
    FichaAcoes.ondeAssistir(this, acoes, s.nome, s.ano, googleTv)
    FichaAcoes.conviteSimkl(this, acoes, "s|" + s.chave)
    val acaoSinopse = sinopse?.let { txt ->
        FichaAcoes.acao(this, getString(R.string.series_sinopse_mais), marca = "sinopse") { FichaAcoes.mostrarSinopse(this, Vod.nomeLimpo(s.nome), txt) }
            .also { FichaAcoes.adicionar(acoes, it); it.visibility = if (verEpisodios || marcaAntes == "sinopse") View.VISIBLE else View.GONE }
    }
    if (acoes.childCount > 0) linha.addView(colAcoes, LinearLayout.LayoutParams(dp(FichaAcoes.LARGURA_DP), -1))

    // ---- direita: título e dados sempre; depois informações ou episódios
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(if (acoes.childCount > 0) dp(36) else 0, 0, 0, 0) }
    val topo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val texto = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    texto.addView(TextView(this).apply { text = Vod.nomeTela(Idioma.semMarca(s.nome), s.ano); textSize = Estilo.Leitura.TITULO; typeface = fonteMedia; setTextColor(papel); maxLines = if (verEpisodios) 1 else 2; ellipsize = TextUtils.TruncateAt.END })
    val dados = listOfNotNull(s.ano?.toString(), f?.temporadas?.size?.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.series_temporadas, it, it) },
        (ext?.let { InfoExterna.notasDe(it).media } ?: notaRapida[s.chave] ?: s.nota)?.let { "★ %.1f".format(Locale.getDefault(), it) },   // a mesma da grade (21/11)
        // Gêneros do TMDB primeiro: vêm no idioma da TV; os do servidor vinham em inglês ("Action & Adventure", Sala 16/11).
        ext?.detalhe?.generos?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: f?.genero?.ifEmpty { null } ?: PlayerLista.nomeExibido(s.grupo).ifEmpty { null },
        when (Idioma.versao(s.nome, s.grupo)) {
            Idioma.Versao.LEGENDADA -> getString(R.string.idioma_legendado)
            Idioma.Versao.DUBLADA -> getString(R.string.idioma_dublado_curto)
            Idioma.Versao.DESCONHECIDA -> null
        }).joinToString("   ·   ")
    texto.addView(TextView(this).apply { text = dados; textSize = Estilo.Leitura.DADOS; setTextColor(suave); setPaddingRelative(0, dp(8), 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
    var txtSinopse: TextView? = null
    if (!verEpisodios) {
        // De fora: nota (Trakt) e "Novo episódio sexta, 21/11 (T2E5)" (TMDB), numa linha, em âmbar.
        val proximo = ext?.detalhe?.proximo?.let {
            InfoExterna.textoProximo(it, java.time.LocalDate.now(), getString(R.string.ext_proximo), getString(R.string.ext_hoje), getString(R.string.ext_amanha))
        }
        listOfNotNull(ext?.let { InfoExterna.notasDe(it) }?.takeIf { !it.vazia }?.let { InfoExterna.textoNotas(it) }, proximo).takeIf { it.isNotEmpty() }?.let { partes ->
            texto.addView(TextView(this).apply { text = partes.joinToString("   ·   "); textSize = Estilo.Leitura.DADOS; setTextColor(ambar); setPaddingRelative(0, dp(6), 0, 0); maxLines = 2 })
        }
        // Atribuição da nota do Simkl na ficha (17/11/2026): "Dados de Simkl (simkl.com)", discreta.
        if (ext?.let { InfoExterna.notasDe(it).simkl } != null)
            texto.addView(TextView(this).apply { text = getString(R.string.sync_fonte_simkl); textSize = Estilo.Leitura.DICA; setTextColor(suave); setPaddingRelative(0, dp(2), 0, 0) })
        // Ideia 82: "Também em: Netflix · Prime Video" (TMDB/JustWatch). DESLIGADO (OndeAssistir.JUSTWATCH_LIBERADO): licença.
        tmdbDe(s, f)?.takeIf { OndeAssistir.JUSTWATCH_LIBERADO && InfoExternaCache.temTmdb() }?.let { id ->
            val linhaOnde = TextView(this).apply { textSize = Estilo.Leitura.DADOS; setTextColor(suave); setPaddingRelative(0, dp(6), 0, 0); visibility = View.GONE; maxLines = 1 }
            texto.addView(linhaOnde)
            Fundo.rodar { InfoExternaCache.provedores(id, serie = true).takeIf { it.isNotEmpty() }?.let { p ->
                tela.post { linhaOnde.text = getString(R.string.onde_tambem_em, p.joinToString(" · ")); linhaOnde.visibility = View.VISIBLE }
            } }
        }
        // A série inteira: barra + "20 de 62 episódios" (13/11/2026), quando já tem episódio visto.
        progresso[s.chave]?.takeIf { it.total > 0 && it.vistos > 0 }?.let { p ->
            texto.addView(BarraTempo.Linha(this).apply {
                mostrar(BarraTempo.fracao(p.vistos.toLong(), p.total.toLong()), BarraTempo.textoEpisodios(context, p.vistos, p.total))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
    }
    // A cópia guardada está na tela e o servidor não respondeu: a ficha diz isso, em vez de passar por atualizada.
    if (f != null && fichaFalhou) texto.addView(FichaAcoes.avisoCopia(this))
    topo.addView(texto, LinearLayout.LayoutParams(0, -2, 1f))
    if (!verEpisodios) {
        val capa = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(Estilo.BORDA) }; clipToOutline = true
        }
        PlayerLogos.carregar(this, s.capa, capa, lado = 600)
        topo.addView(capa, LinearLayout.LayoutParams(dp(140), dp(210)).apply { marginStart = dp(24) })
    }
    col.addView(topo)

    var lista: ListView? = null
    when {
        f == null -> col.addView(TextView(this).apply { text = getString(if (fichaFalhou) R.string.rede_erro else R.string.filmes_ficha_carregando); textSize = Estilo.Leitura.AVISO; setTextColor(apagado); setPaddingRelative(0, dp(14), 0, 0) })
        !temEps -> col.addView(TextView(this).apply { text = getString(R.string.series_sem_episodios); textSize = Estilo.Leitura.AVISO; setTextColor(suave); setPaddingRelative(0, dp(14), 0, 0) })
        verEpisodios -> {
            // "Temporada 2 · 6 de 13 vistos" e os episódios dela.
            val eps = f.temporadas[temporada].orEmpty()
            val vistosT = eps.count { Vod.finalizado(posicoes[it.chave(s.fonteId)], episodio = true) }
            col.addView(TextView(this).apply {
                text = getString(R.string.series_temporada, temporada) + (if (eps.isNotEmpty() && vistosT > 0) "   ·   " + BarraTempo.textoEpisodios(context, vistosT, eps.size) else "")
                textSize = Estilo.Leitura.DADOS; typeface = fonteMedia; setTextColor(papel); setPaddingRelative(dp(12), dp(16), 0, dp(4))
            })
            val l = ListView(this).apply { estiloLista(this); tag = "eps" }
            l.adapter = object : BaseAdapter() {
                override fun getCount() = eps.size
                override fun getItem(p: Int) = eps[p]
                override fun getItemId(p: Int) = p.toLong()
                override fun getView(p: Int, reuso: View?, pai: ViewGroup?): View = linhaEpisodio(s, eps[p], reuso)
            }
            l.setOnItemClickListener { _, _, p, _ -> eps.getOrNull(p)?.let { ep ->
                tocar(s, ep, doComeco = !Vod.deveRetomar(posicoes[ep.chave(s.fonteId)], episodio = true))
            } }
            // OK segurado num episódio: marcar como visto até aqui, ou como não visto (11/11/2026, visto no 1 Play).
            l.setOnItemLongClickListener { _, _, p, _ -> eps.getOrNull(p)?.let { ep -> menuEpisodio(s, f, ep, p) }; true }
            col.addView(l, LinearLayout.LayoutParams(-1, 0, 1f))
            lista = l
        }
        else -> sinopse?.let {
            txtSinopse = TextView(this).apply { text = it; textSize = Estilo.Leitura.SINOPSE; setTextColor(papel); setLineSpacing(0f, 1.25f); maxLines = 5; ellipsize = TextUtils.TruncateAt.END; setPaddingRelative(0, dp(16), 0, 0) }
            col.addView(txtSinopse)
        }
    }
    linha.addView(col, LinearLayout.LayoutParams(0, -1, 1f))
    painel.addView(linha, FrameLayout.LayoutParams(-1, -1))
    FundoFicha.por(this, painel, f?.cenas?.firstOrNull())   // a cena que a lista manda, atrás da ficha (18/11/2026)
    painel.visibility = View.VISIBLE
    // "Sinopse inteira" só aparece quando a sinopse não coube (dá para saber só depois de desenhada).
    val ts = txtSinopse
    if (ts != null && acaoSinopse != null) ts.post { if (FichaAcoes.cortada(ts)) acaoSinopse.visibility = View.VISIBLE }
    val l = lista
    when {
        l != null && focarEp != null -> painel.post { l.requestFocus(); l.setSelectionFromTop(focarEp.coerceIn(0, (l.count - 1).coerceAtLeast(0)), epTopo ?: 0) }
        else -> (marcaAntes?.let { t -> acoes.findViewWithTag<View>(t)?.takeIf { it.visibility == View.VISIBLE } } ?: primeiro)?.requestFocus() ?: painel.requestFocus()
    }
    if (telaDeTras.visibility != View.INVISIBLE) telaDeTras.visibility = View.INVISIBLE   // o foco já está na ficha
}

internal fun SeriesActivity.menuEpisodio(s: Serie, f: FichaSerie, ep: Episodio, posicao: Int) {
    val semResumo = prefsPlayer().getBoolean(SeriesActivity.ANTERIORMENTE_OFF, false)
    val opcoes = listOf(getString(R.string.series_visto_ate_aqui, ep.rotulo), getString(R.string.series_nao_visto)) +
        listOfNotNull(getString(R.string.anteriormente_ligar).takeIf { semResumo })
    Estilo.lista(this, "${ep.rotulo} · ${Series.tituloCurto(s.nome, ep.titulo)}", opcoes) { i ->
        if (i == 2) { prefsPlayer().edit().putBoolean(SeriesActivity.ANTERIORMENTE_OFF, false).apply(); return@lista }
        val antes = posicoes
        posicoes = if (i == 0) Series.marcarVistosAte(f, s.fonteId, ep, posicoes, System.currentTimeMillis())
            else Series.desmarcar(s.fonteId, ep, posicoes)
        val copia = posicoes
        Fundo.rodar { PlayerArmazem.aplicarMudancas(this, antes, copia) }
        atualizarProgresso(s, f)
        desenharFicha(focarEpisodio = posicao)
    }
}

internal fun SeriesActivity.linhaEpisodio(s: Serie, ep: Episodio, reuso: View?): View {
    val v = (reuso as? LinearLayout) ?: LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(12), dp(8), dp(12), dp(8))
        val topo = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        topo.addView(TextView(context).apply { textSize = Estilo.Leitura.ITEM; typeface = Fontes.nunito(600); setTextColor(ambar) }, LinearLayout.LayoutParams(dp(48), -2))
        topo.addView(TextView(context).apply { textSize = Estilo.Leitura.ITEM; typeface = fonteMedia; setTextColor(papel); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        topo.addView(TextView(context).apply { textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(apagado) })
        addView(topo)
        addView(TextView(context).apply { textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(suave); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPaddingRelative(dp(48), dp(3), 0, 0) })
        addView(BarraTempo.Barra(context), LinearLayout.LayoutParams(-1, dp(BarraTempo.ESPESSURA_DP)).apply { topMargin = dp(6); marginStart = dp(48) })
    }
    val topo = v.getChildAt(0) as LinearLayout
    (topo.getChildAt(0) as TextView).text = ep.numero.toString()
    (topo.getChildAt(1) as TextView).text = Series.tituloCurto(s.nome, ep.titulo)
    val pos = posicoes[ep.chave(s.fonteId)]
    // Esconder spoiler (16/11/2026, ideia do Stremio): episódio nunca aberto não mostra o resumo, se a chave estiver ligada.
    val escondido = ep.sinopse.isNotEmpty() && ConfortoRegras.esconderResumo(semSpoiler, pos != null)
    (v.getChildAt(1) as TextView).apply {
        text = if (escondido) getString(R.string.cf_resumo_escondido) else ep.sinopse
        visibility = if (ep.sinopse.isEmpty()) View.GONE else View.VISIBLE
    }
    val barra = v.getChildAt(2) as BarraTempo.Barra
    if (pos != null && pos.duracao > 0) { barra.visibility = View.VISIBLE; barra.fracao = BarraTempo.fracao(pos.ms, pos.duracao) }
    else barra.visibility = View.INVISIBLE
    // À direita do nome: "faltam 35 min · termina às 17:28" se começou, "visto" se acabou, senão a duração.
    (topo.getChildAt(2) as TextView).text = when {
        pos != null && pos.duracao > 0 && Vod.deveRetomar(pos, episodio = true) -> (pos.duracao - pos.ms).coerceAtLeast(0).let { r ->
            BarraTempo.textoFaltam(this, r, System.currentTimeMillis() + r) }
        Vod.finalizado(pos, episodio = true) -> getString(R.string.tempo_visto)
        else -> ep.duracaoMin?.let { "$it min" }.orEmpty()
    }
    return v
}

/**
 * Ideia 83 "Anteriormente" (14/11/2026): série parada há mais de 3 semanas, antes do próximo episódio um cartão com o
 * resumo do anterior (TMDB no idioma da TV; sem ele, a sinopse da lista). Sem resumo, ou desligado, toca direto.
 */
internal fun SeriesActivity.talvezAnteriormente(s: Serie, f: FichaSerie, ep: Episodio, doComeco: Boolean) {
    val todos = Series.emOrdem(f)
    val ant = if (prefsPlayer().getBoolean(SeriesActivity.ANTERIORMENTE_OFF, false)) null
        else ElencoTmdb.anterior(todos, ep, ElencoTmdb.ultimaVez(todos, s.fonteId, posicoes, ultimos[s.chave]), System.currentTimeMillis())
    if (ant == null) { tocar(s, ep, doComeco); return }
    val id = tmdbDe(s, f)
    Fundo.rodar {
        val deFora = id?.let { InfoExternaCache.episodio(it, ant.temporada, ant.numero) }
        val resumo = deFora?.second ?: ant.sinopse.trim().takeIf { it.isNotEmpty() }
        val nome = deFora?.first?.takeIf { it.isNotBlank() } ?: Series.tituloCurto(s.nome, ant.titulo)
        tela.post {
            if (isDestroyed || aberta !== s) return@post
            if (resumo == null) tocar(s, ep, doComeco) else mostrarAnteriormente(s, ep, doComeco, "${ant.rotulo} · $nome", resumo)
        }
    }
}

internal fun SeriesActivity.mostrarAnteriormente(s: Serie, ep: Episodio, doComeco: Boolean, titulo: String, resumo: String) {
    val d = br.paulo.tvlauncher.JanelaTv(this)
    val nunca = Estilo.botao(this, getString(R.string.anteriormente_pular_sempre), primario = false)
    val ver = Estilo.botao(this, getString(R.string.anteriormente_assistir, ep.rotulo))
    nunca.setOnClickListener {
        d.dismiss(); prefsPlayer().edit().putBoolean(SeriesActivity.ANTERIORMENTE_OFF, true).apply()
        avisoBreve(getString(R.string.anteriormente_desligado)); tocar(s, ep, doComeco)
    }
    ver.setOnClickListener { d.dismiss(); tocar(s, ep, doComeco) }
    Estilo.vestir(d, Estilo.dialogo(this, getString(R.string.anteriormente_titulo, Vod.nomeLimpo(s.nome)), titulo, resumo, listOf(nunca, ver)))
    d.setOnShowListener { ver.requestFocus() }
    d.show()
}

/**
 * Ideia 19: cartão por cima da ficha antes do próximo episódio. [perguntar] = false: "Assistir agora · 10 s" contando
 * (os segundos vêm das Configurações desde 16/11/2026, [Conforto.contagem]) e
 * começa sozinho no zero; VOLTAR ou "Cancelar" fica na ficha. [perguntar] = true: "Ainda está assistindo?" sem contagem.
 */
internal fun SeriesActivity.avisarProximo(s: Serie, prox: Episodio, perguntar: Boolean) {
    avisoProximo?.dismiss()
    val d = br.paulo.tvlauncher.JanelaTv(this)
    var resta = Conforto.contagem(this).takeIf { it > 0 } ?: FimDoVideo.CONTAGEM_S
    val parar = Estilo.botao(this, getString(R.string.vod_proximo_cancelar), primario = false)
    val ver = Estilo.botao(this, if (perguntar) getString(R.string.vod_proximo_continuar) else getString(R.string.vod_proximo_agora, resta))
    val tique = object : Runnable {
        override fun run() {
            if (!d.isShowing) return
            resta--
            if (resta <= 0) { d.dismiss(); tocar(s, prox, doComeco = true); return }
            ver.text = getString(R.string.vod_proximo_agora, resta)
            tela.postDelayed(this, 1_000)
        }
    }
    parar.setOnClickListener { d.dismiss() }
    ver.setOnClickListener { d.dismiss(); if (perguntar) seguidos = 0; tocar(s, prox, doComeco = true) }
    val titulo = "${prox.rotulo} · ${Series.tituloCurto(s.nome, prox.titulo)}"
    Estilo.vestir(d, Estilo.dialogo(this, getString(if (perguntar) R.string.vod_ainda_assistindo else R.string.vod_proximo_episodio),
        titulo, if (perguntar) getString(R.string.vod_ainda_assistindo_texto) else null, listOf(parar, ver)))
    d.setOnShowListener { ver.requestFocus() }
    d.setOnDismissListener { tela.removeCallbacks(tique); if (avisoProximo === d) avisoProximo = null }
    avisoProximo = d
    d.show()
    if (!perguntar) tela.postDelayed(tique, 1_000)
}
