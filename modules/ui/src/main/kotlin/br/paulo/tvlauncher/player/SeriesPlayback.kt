package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.SeriesActivity
import br.paulo.tvlauncher.SeriesActivity.Companion.CODIGO_VIDEO
import br.paulo.tvlauncher.VodActivity
import br.paulo.tvlauncher.player.CatalogActivity.Companion.ESPERA_EXTERNO_MS
import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.view.View
import br.paulo.tvlauncher.player.CatalogActivity.ModoGrade

// Abrir a ficha de uma série, trocar de temporada e mandar um episódio ao player, tirados do SeriesActivity.kt sem
// mudar nada do que fazem.

/**
 * [trocar]: veio da grade. Se a pessoa prefere a outra versão e ela existe, a ficha já abre nela (com um botão para
 * voltar). Não troca série já começada: quem vinha vendo dublada continua nela.
 */
internal fun SeriesActivity.abrirSerie(s0: Serie, trocar: Boolean = false) {
    val s = if (!trocar || ultimos[s0.chave] != null) s0 else outraVersao(s0)
        ?.takeIf { Idioma.versaoComPar(it.nome, it.grupo, s0.nome, s0.grupo) == Idioma.versaoDesejada(prefsIdioma.para(s0.chave)) } ?: s0
    if (aberta !== s) verEpisodios = false
    aberta = s; fichaAberta = null; fichaFalhou = false; outraFicha = null
    // A ficha abre já com o foco nela (a grade de trás não mexe mais), mas o "carregando" só aparece se a ficha do
    // servidor demorar: antes eram 3 desenhos seguidos ao abrir (carregando, servidor, TMDB), cada um com quadros
    // de 50-110 ms na TV (medido em 15/11/2026). Agora os que chegam juntos viram um só.
    // O painel segura o foco enquanto a ficha carrega (e fica com ele se a ficha não tem ação): o nó leva o nome da
    // série, senão o TalkBack não dizia nada (árvore de acessibilidade, caça de 03/12/2026).
    painel.contentDescription = Vod.nomeTela(Idioma.semMarca(s.nome), s.ano)
    painel.removeAllViews(); painel.visibility = View.VISIBLE; painel.requestFocus()
    telaDeTras.visibility = View.INVISIBLE
    pedirDesenho(250)
    val externoVem = InfoExternaCache.temFicha()
    // A cópia guardada aparece sem esperar o servidor (SavedDetails, 23/12/2026); sem cópia, tudo como antes. À parte: o
    // pen drive pode parar segundos (gravando) e o servidor não espera por ele.
    Fundo.rodar {
        val guardada = PlayerCarga.fichaSerieGuardada(this, s) ?: return@rodar
        val vindas = HistoricoEstavel.episodios(this, s, guardada)
        tela.post {
            if (isDestroyed || aberta !== s) return@post
            if (vindas.isNotEmpty()) posicoes = posicoes + vindas
            if (fichaAberta == null) { fichaAberta = guardada; temporada = temporadaDeAbrir(s, guardada) }
            else if (vindas.isEmpty()) return@post   // o servidor chegou antes e nada mudou
            pedirDesenho()
        }
    }
    Fundo.rodar {
        val nova = PlayerCarga.fichaSerieDaRede(this, s)
        val f = nova ?: PlayerCarga.fichaSerieGuardada(this, s)
        // O que outra conta já viu desta série vale aqui (mesma temporada e número); já gravado no disco.
        val vindas = if (f != null) HistoricoEstavel.episodios(this, s, f) else emptyMap()
        tela.post {
            if (isDestroyed || aberta !== s) return@post
            val r = SavedDetails.answer(fichaAberta ?: f.takeIf { nova == null }, nova)
            val primeira = fichaAberta == null
            val progressoAntes = progresso[s.chave]
            fichaAberta = r.info; fichaFalhou = r.failed
            if (vindas.isNotEmpty()) posicoes = posicoes + vindas
            atualizarProgresso(s, r.info)
            // Já escolhida pela pessoa enquanto a cópia estava na tela: a temporada não muda sozinha.
            if (primeira || r.info?.temporadas?.containsKey(temporada) != true) temporada = temporadaDeAbrir(s, r.info)
            // A ficha de fora chega 50-400 ms depois (mais com MDBList/Simkl): espera por ela para desenhar uma vez só.
            if (r.redraw || vindas.isNotEmpty() || progresso[s.chave] != progressoAntes)
                pedirDesenho(if (externoVem && externo?.first !== s) ESPERA_EXTERNO_MS else 0)
        }
        // Ficha de fora, depois da do servidor; sem chave nenhuma, não faz nada.
        if (externoVem) {
            val g = InfoExternaCache.resolver(this, s.chave, s.nome, s.ano, true, f?.tmdb ?: s.tmdb)
            tela.post {
                if (isDestroyed || aberta !== s) return@post
                // Reaberta (volta do vídeo): a mesma ficha de fora de antes não muda nada na tela, não redesenha.
                val mudou = externo?.let { it.first !== s || it.second != g } ?: true
                externo = s to g
                if (mudou || desenhoMarcado) pedirDesenho()
            }
            val id = g.tmdb
            if (f != null && id != null) tela.post { if (!isDestroyed && aberta === s) trazerEpisodiosVistos(s, f, id) }
        }
        // A outra versão (dublada/legendada): os episódios dela, para trocar no player sem voltar à ficha. Por último:
        // antes vinha antes da ficha de fora e a ida ao servidor atrasava ela (a ficha piscava; debug 20/11/2026).
        outraVersao(s)?.let { o -> PlayerCarga.fichaSerie(this, o)?.let { fo -> tela.post { if (!isDestroyed && aberta === s) outraFicha = o to fo } } }
    }
}

/** A temporada em que a ficha abre: a do último episódio visto, senão a primeira. */
private fun SeriesActivity.temporadaDeAbrir(s: Serie, f: FichaSerie?): Int =
    ultimos[s.chave]?.temporada?.takeIf { f?.temporadas?.containsKey(it) == true } ?: f?.temporadas?.keys?.firstOrNull() ?: 1

/** "Trocar temporada": a lista das temporadas com onde parou ("✓" toda vista, "6/13" começada); escolher abre os episódios. */
internal fun SeriesActivity.escolherTemporada(s: Serie, f: FichaSerie) {
    val ts = f.temporadas.keys.toList()
    val rotulos = ts.map { t ->
        val daTemp = f.temporadas[t].orEmpty()
        val vistosT = daTemp.count { Vod.finalizado(posicoes[it.chave(s.fonteId)], episodio = true) }
        getString(R.string.series_temporada, t) + when { daTemp.isEmpty() || vistosT == 0 -> ""; vistosT >= daTemp.size -> "   ✓"; else -> "   $vistosT/${daTemp.size}" }
    }
    Estilo.lista(this, getString(R.string.series_trocar_temporada), rotulos, listOf(ts.indexOf(temporada)).filter { it >= 0 }) { i ->
        temporada = ts[i]; desenharFicha(focarEpisodio = 0)
    }
}

internal fun SeriesActivity.tmdbDe(s: Serie, f: FichaSerie?): Int? = s.tmdb ?: f?.tmdb ?: externo?.takeIf { it.first.chave == s.chave }?.second?.tmdb

internal fun SeriesActivity.tocar(s: Serie, ep: Episodio, doComeco: Boolean) {
    tocando = ep
    indoAoVideo = true
    val agora = System.currentTimeMillis()
    // Começar um episódio conclui o anterior, se ele estava começado (14/11/2026).
    fichaAberta?.let { f ->
        val novas = Series.concluirAnterior(f, s.fonteId, ep, posicoes, agora)
        if (novas !== posicoes) {
            val mudou = novas.keys.firstOrNull { novas[it] != posicoes[it] }
            posicoes = novas
            if (mudou != null) { val p = novas[mudou]; Fundo.rodar { PlayerArmazem.definirPosicao(this, mudou, p) } }
        }
    }
    ultimos = Series.registrarUltimo(ultimos, s.chave, UltimoEpisodio(ep.id, ep.temporada, ep.numero, ep.titulo, ep.extensao, agora))
    val copia = ultimos
    // Capa e cena do card Séries na HOME: só de série de categoria visível (nada de adulto/oculto na HOME).
    val paraHome = s.grupo.trim() !in ocultas
    val capa = s.capa
    val cenas = fichaAberta?.cenas.orEmpty()
    // A ficha curta vai junto, para o destaque da HOME: série, "T1 E4" e a sinopse do episódio (12/11/2026).
    val fichaHome = PlayerArmazem.FichaHome(Vod.nomeTela(Idioma.semMarca(s.nome), s.ano), episodio = "T${ep.temporada} E${ep.numero}", nota = notaMostrada(s),
        ano = s.ano, genero = fichaAberta?.genero.orEmpty(), duracaoMin = ep.duracaoMin,
        sinopse = ep.sinopse.ifEmpty { fichaAberta?.sinopse.orEmpty() }, chave = ep.chave(s.fonteId))
    Fundo.rodar {
        PlayerArmazem.definirUltimosEpisodios(this, copia)
        if (paraHome) PlayerArmazem.definirCapaHome(this, serie = true, poster = capa, cenas = cenas, ficha = fichaHome)
    }
    // Dublado x legendado: com a outra versão carregada, o ▼ do player troca no mesmo ponto. Se a pessoa já trocou
    // nesta série (a escolha fica guardada na chave dela), os próximos episódios abrem direto na versão escolhida.
    val titulo = "${Vod.nomeTela(Idioma.semMarca(s.nome), s.ano)} · ${ep.rotulo} · ${Series.tituloCurto(s.nome, ep.titulo)}"
    val outra = outraFicha?.takeIf { it.first.chave == outraVersao(s)?.chave }
    val epOutra = outra?.let { Series.mesmoEpisodio(it.second, ep) }
    val vOutra = outra?.let { Idioma.versaoComPar(it.first.nome, it.first.grupo, s.nome, s.grupo) } ?: Idioma.Versao.DESCONHECIDA
    val vEsta = outra?.let { Idioma.versaoComPar(s.nome, s.grupo, it.first.nome, it.first.grupo) } ?: Idioma.versao(s.nome, s.grupo)
    val naOutra = epOutra != null && prefsIdioma.titulos[s.chave]?.let { Idioma.versaoDesejada(it) == vOutra } == true
    val (srcSerie, srcEp) = if (naOutra) outra!!.first to epOutra!! else s to ep
    val prox = fichaAberta?.let { Series.proximo(it, ep) }
    val temProximo = prox != null
    // Na outra versão (dublado/legendado), o id do seguinte é o daquela ficha: sem ele à mão, não prepara.
    val proximoEp = prox?.takeIf { !naOutra }
    val contagem = Conforto.contagem(this)
    VodActivity.abrirComResultado(this, CODIGO_VIDEO, VodActivity.TIPO_EPISODIO, srcSerie.fonteId, srcEp.id, srcEp.extensao,
        titulo, doComeco, chaveIdioma = s.chave,
        busca = LegendaExterna.Busca(LegendaExterna.nomeDeBusca(s.nome), temporada = ep.temporada, episodio = ep.numero,
            tmdb = s.tmdb ?: externo?.takeIf { it.first.chave == s.chave }?.second?.tmdb, versao = if (naOutra) vOutra else vEsta)) { i ->
        // Proposta C, etapa 1: com episódio seguinte, o player oferece "Próximo episódio" já nos créditos.
        if (temProximo) i.putExtra(VodActivity.EXTRA_PROXIMO_CONTAGEM, contagem)
        // Item 11: o seguinte vai junto para o player preparar marcas e legenda antes do fim (mesma versão/fonte).
        proximoEp?.let { n -> i.putExtra(VodActivity.EXTRA_PROXIMO_EP, "${n.id}|${n.temporada}|${n.numero}") }
        // Zero tela preta: abre sobre a cena da série com "Série · T1 E2" e o nome do episódio, não sobre o preto.
        VodActivity.comCortina(i, cenas.firstOrNull() ?: capa, "${Vod.nomeTela(Idioma.semMarca(s.nome), s.ano)} · T${ep.temporada} E${ep.numero}",
            Series.tituloCurto(s.nome, ep.titulo))
        when {
            epOutra == null -> i
            naOutra -> VodActivity.comOutraVersao(i, s.fonteId, ep.id, ep.extensao, titulo, vEsta)
            else -> VodActivity.comOutraVersao(i, outra!!.first.fonteId, epOutra.id, epOutra.extensao, titulo, vOutra)
        }
    }
}

/** A volta do player (onActivityResult de um episódio): relê as posições e decide o que vem depois (próximo, pergunta ou nada). */
internal fun SeriesActivity.voltarDoVideo(resultCode: Int, data: Intent?) {
    // Zero tela preta, parte 2 (20/11/2026): o próximo episódio já foi escolhido no player. Sem isto a ficha da série
    // piscava entre um episódio e o outro; agora um véu escuro cobre a tela já no primeiro quadro desta volta, e a
    // cortina do próximo episódio entra por cima. Sai sozinho quando o player cobre a tela (onStop) ou em 4 s.
    if (resultCode == Activity.RESULT_OK && data?.getBooleanExtra(VodActivity.RESULTADO_PROXIMO_JA, false) == true) cobrirPonte()
    val s = aberta; val f = fichaAberta; val ep = tocando
    // Posições mudaram: relê e redesenha a ficha (barras e botão principal).
    Fundo.rodar {
        // O que se viu agora vai para o livro do histórico (HistoricoEstavel) antes de a tela voltar a ler.
        if (s != null && f != null) HistoricoEstavel.episodios(this, s, f)
        val p = PlayerArmazem.posicoes(this)
        // A troca de versão no player grava a escolha: relê para o próximo episódio já sair na versão escolhida.
        val pi = IdiomaPlayer.prefs(this)
        tela.post {
            if (isDestroyed) return@post
            posicoes = p; prefsIdioma = pi
            if (s != null && f != null) atualizarProgresso(s, f)
            val terminou = resultCode == Activity.RESULT_OK && data?.getBooleanExtra(VodActivity.RESULTADO_TERMINOU, false) == true
            val teclou = data?.getBooleanExtra(VodActivity.RESULTADO_TECLA, true) ?: true
            val desligou = data?.getBooleanExtra(VodActivity.RESULTADO_DESLIGOU, false) == true
            seguidos = FimDoVideo.seguidos(seguidos, teclou || !terminou)
            val prox = if (terminou && s != null && f != null && ep != null) Series.proximo(f, ep) else null
            // Ideia 19 (14/11/2026): antes o próximo começava na hora. Agora: contagem de 10 s com cancelar; depois de
            // 3 seguidos sem tecla, pergunta "ainda está assistindo?"; e nada segue se era para desligar ao fim.
            val contagem = Conforto.contagem(this)
            val passo = FimDoVideo.depois(terminou, prox != null, desligou, seguidos, contagem)
            // "Próximo episódio" já escolhido nos créditos (OK ou contagem no player): começa sem contar de novo.
            val ja = data?.getBooleanExtra(VodActivity.RESULTADO_PROXIMO_JA, false) == true
            if (prox != null && s != null && ja && passo == FimDoVideo.Passo.PROXIMO_CONTANDO) {
                temporada = prox.temporada; desenharFicha(); tocar(s, prox, doComeco = true)
            }
            else if (prox != null && s != null && passo != FimDoVideo.Passo.NADA && passo != FimDoVideo.Passo.DESLIGAR) {
                temporada = prox.temporada; desenharFicha()
                avisarProximo(s, prox, perguntar = passo == FimDoVideo.Passo.PERGUNTAR)
            }
            else { adaptadorGrade.notifyDataSetChanged(); recalcular(ModoGrade.IGUAL); if (aberta != null) desenharFicha() }
        }
    }
}
