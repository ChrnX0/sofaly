package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.MidiaRedeActivity.Campo
import br.paulo.tvlauncher.MidiaRedeActivity.FichaPasta
import br.paulo.tvlauncher.MidiaRedeActivity.LigarCatalogo
import br.paulo.tvlauncher.MidiaRedeActivity.Linha
import br.paulo.tvlauncher.MidiaRedeActivity.Nivel
import br.paulo.tvlauncher.MidiaRedeActivity.Origem
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import br.paulo.tvlauncher.home.BibliotecaIndice
import br.paulo.tvlauncher.home.BibliotecaUnica
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.input.LeitorNomes
import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.player.CatalogoPasta
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.InfoExternaCache

// Biblioteca única (elevação 7.1) e a pasta que vira catálogo (elevação 8.2) da MidiaRedeActivity, separadas do
// arquivo principal (fase 5 da refatoração G). Extensões da tela: mesmo comportamento, só mudou de arquivo.

// ---------------------------------------------------------------- elevação 7.1: biblioteca única

/**
 * Os vídeos vistos aqui entram no índice da busca única (só na TV): título, ano, qualidade e o endereço do arquivo
 * quando ele não leva senha nem chave (BibliotecaIndice.enderecoGuardavel). Jellyfin/Plex/Emby entram sem endereço:
 * a busca abre a procura no servidor.
 */
internal fun MidiaRedeActivity.anotarNaBiblioteca(origem: Origem, entradas: List<Upnp.Entrada>, lidos: Map<Upnp.Entrada, LeitorNomes.Lido>) {
    val (tipo, onde) = when (origem) {
        is Origem.Pasta -> (if (origem.c.tipo in setOf(ContaMidia.ONEDRIVE, ContaMidia.DROPBOX, ContaMidia.BOX, ContaMidia.GDRIVE))
            BibliotecaUnica.Origem.NUVEM else BibliotecaUnica.Origem.PASTA) to origem.c.nome
        is Origem.Local -> BibliotecaUnica.Origem.PASTA to origem.raiz.name
        is Origem.Dav -> BibliotecaUnica.Origem.NUVEM to origem.c.nome
        is Origem.Dlna -> BibliotecaUnica.Origem.SERVIDOR to origem.s.nome
        is Origem.Jelly -> BibliotecaUnica.Origem.SERVIDOR to origem.c.nome
        is Origem.PlexO -> BibliotecaUnica.Origem.SERVIDOR to origem.c.nome
        is Origem.Link -> return
    }
    val servidor = origem is Origem.Jelly || origem is Origem.PlexO
    val app = applicationContext
    if (capas.isShutdown) return
    capas.execute {   // a leitura dos nomes que faltam também sai da thread da tela (rodada 15)
    val fontes = entradas.filter { !it.pasta && it.tipo == Upnp.Tipo.VIDEO }.mapNotNull { e ->
        val l = lidos[e] ?: LeitorNomes.ler(e.titulo).takeIf { it.nome.isNotBlank() && !it.extra } ?: return@mapNotNull null
        BibliotecaUnica.Fonte(tipo, onde, l.nome, l.ano, l.serie, qualidade = BibliotecaUnica.qualidadeDoNome(e.titulo),
            versao = Idioma.versao(e.titulo, ""), abrir = if (servidor || l.serie) "" else e.url.orEmpty())
    }.distinctBy { listOf(it.titulo, it.serie, it.abrir) }   // série: uma linha por série (cada episódio não vira título)
    if (fontes.isNotEmpty()) BibliotecaIndice.anotar(app, fontes)
    }
}

// ---------------------------------------------------------------- elevação 8.2: a pasta vira catálogo

internal fun MidiaRedeActivity.linhaCatalogo(): Linha = Linha(IconeMidia.Tipo.VIDEO, getString(R.string.elv_cat_titulo), getString(R.string.elv_cat_explica),
    getString(if (CatalogoPasta.ligado(this)) R.string.elv_cat_ligado else R.string.elv_cat_desligado), LigarCatalogo)

internal fun MidiaRedeActivity.alternarCatalogo(pos: Int) {
    CatalogoPasta.definir(this, !CatalogoPasta.ligado(this))
    val nivel = pilha.lastOrNull() ?: return
    pilha[pilha.lastIndex] = Nivel(nivel.titulo, nivel.origem, nivel.itens.toMutableList().also { it[pos] = linhaCatalogo() }, pos, nivel.lidos)
    desenhar(aviso.text.toString())
}

/** "Breaking Bad · T2 E5", "Frieren · Episódio 7", "Duna (2021)". */
internal fun MidiaRedeActivity.rotulo(l: LeitorNomes.Lido): String = when {
    l.temporada != null && l.episodio != null -> getString(R.string.elv_cat_ep, l.nome, l.temporada, l.episodio) +
        (if (l.episodios.size > 1) "–" + l.episodios.last() else "")
    l.episodio != null -> getString(R.string.elv_cat_so_ep, l.nome, l.episodio)
    l.temporada != null -> getString(R.string.elv_cat_temporada, l.nome, l.temporada)
    l.data != null -> "${l.nome} · ${l.data}"
    l.ano != null -> getString(R.string.elv_cat_filme_ano, l.nome, l.ano)
    else -> l.nome
}

/** Ficha de um vídeo de pasta: pôster, sinopse (do episódio, se for série) e temporadas, pelo cache do TMDB. */
internal fun MidiaRedeActivity.fichaDaPasta(lido: LeitorNomes.Lido) {
    val b = CatalogoPasta.busca(lido, CatalogoPasta.nomeCorrigido(this, lido))
    if (b == null) { ficha.visibility = View.GONE; capaPedida = null; return }
    val chave = b.chave + (lido.temporada?.let { ":$it" } ?: "") + (lido.episodio?.let { "x$it" } ?: "")
    ficha.visibility = View.VISIBLE
    fichaTitulo.text = rotulo(lido)
    capaPedida = chave
    if (fichasPasta.containsKey(chave)) { mostrarFichaPasta(fichasPasta[chave]); return }
    fichaTexto.text = getString(R.string.elv_cat_procurando); fichaTexto.visibility = View.VISIBLE
    fichaCapa.setImageDrawable(null); fichaCapa.visibility = View.GONE
    if (capas.isShutdown) return
    val app = applicationContext
    capas.execute {
        if (capaPedida != chave) return@execute   // o foco já andou: não pergunta
        val f = runCatching {
            val g = InfoExternaCache.resolver(app, b.chave, b.nome, b.ano, b.serie, null)
            val d = g.detalhe ?: return@runCatching null
            val t = lido.temporada; val n = lido.episodio
            val ep = if (b.serie && t != null && n != null) InfoExternaCache.episodio(d.tmdb, t, n) else null
            val temporadas = if (d.temporadas > 0) getString(R.string.elv_cat_n_temporadas, d.temporadas) else null
            val texto = listOfNotNull(ep?.first?.takeIf { it.isNotBlank() }, ep?.second ?: d.sinopse.takeIf { it.isNotBlank() }, temporadas).joinToString("\n\n")
            FichaPasta(rotulo(lido), texto, d.poster)
        }.getOrNull()
        if (f != null && f.poster.isNotEmpty() && capaGuardada(f.poster) == null)
            runCatching { baixarCapa(null, f.poster) }.getOrNull()?.let { bmp -> tela.post { guardarCapa(f.poster, bmp); if (capaPedida == chave) mostrarFichaPasta(f) } }
        tela.post {
            if (isDestroyed) return@post
            fichasPasta[chave] = f
            if (capaPedida == chave) mostrarFichaPasta(f)
        }
    }
}

internal fun MidiaRedeActivity.mostrarFichaPasta(f: FichaPasta?) {
    fichaTexto.visibility = View.VISIBLE
    fichaTexto.text = f?.texto?.ifBlank { null } ?: getString(R.string.elv_cat_nada)
    val bmp = f?.poster?.takeIf { it.isNotEmpty() }?.let { capaGuardada(it) }
    fichaCapa.visibility = if (bmp == null) View.GONE else View.VISIBLE
    if (bmp != null) fichaCapa.setImageBitmap(bmp) else fichaCapa.setImageDrawable(null)
}

/** Segurar OK num vídeo lido: corrigir o casamento ("não é este" ou escrever o nome certo). */
internal fun MidiaRedeActivity.corrigirCasamento(pos: Int) {
    val nivel = pilha.lastOrNull() ?: return
    val e = (nivel.itens.getOrNull(pos) as? Linha)?.alvo as? Upnp.Entrada ?: return
    val lido = nivel.lidos[e] ?: return
    val b = CatalogoPasta.busca(lido, CatalogoPasta.nomeCorrigido(this, lido))
    fun esquecer() { fichasPasta.keys.removeAll { b != null && it.startsWith(b.chave) } }
    abrirPainel(600) { p ->
        p.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(R.string.elv_cat_corrigir_titulo, rotulo(lido))).apply { textSize = 22f })
        p.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.elv_cat_corrigir_explica)).apply {
            setLineSpacing(0f, 1.2f); setPaddingRelative(0, dp(Estilo.E1), 0, dp(Estilo.E3))
        })
        val cancelar = Estilo.botao(this, getString(R.string.rede_cancelar), primario = false).apply { setOnClickListener { fecharPainel() } }
        val escrever = Estilo.botao(this, getString(R.string.elv_cat_escrever), primario = false).apply {
            setOnClickListener {
                val inicial = CatalogoPasta.nomeCorrigido(this@corrigirCasamento, lido) ?: listOfNotNull(lido.nome, lido.ano?.toString()).joinToString(" ")
                formulario(getString(R.string.elv_cat_corrigir_titulo, rotulo(lido)), getString(R.string.elv_cat_corrigir_explica),
                    listOf(Campo(getString(R.string.elv_cat_campo), inicial = inicial)), getString(R.string.elv_cat_salvar)) { v, fim ->
                    esquecer()
                    CatalogoPasta.corrigirNome(this@corrigirCasamento, lido, v[0])
                    fim(null); atualizarFicha()
                }
            }
        }
        val naoE = Estilo.botao(this, getString(R.string.elv_cat_nao_e), primario = true).apply {
            isEnabled = b != null
            setOnClickListener {
                if (b == null) return@setOnClickListener
                val app = applicationContext
                capas.execute { InfoExternaCache.recusar(app, b.chave); tela.post { if (!isDestroyed) { esquecer(); fecharPainel(); atualizarFicha() } } }
            }
        }
        p.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END
            addView(cancelar)
            addView(escrever, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
            addView(naoE, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
        })
        (if (b != null) naoE else escrever).requestFocus()
    }
}
