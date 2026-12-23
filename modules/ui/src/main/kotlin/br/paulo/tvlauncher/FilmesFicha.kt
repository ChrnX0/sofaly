package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.FundoFicha
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.player.FichaFilme
import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.FilmesFiltro
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.InfoExternaCache
import br.paulo.tvlauncher.player.LegendaExterna
import br.paulo.tvlauncher.player.OndeAssistir
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.fichaFilmeDaRede
import br.paulo.tvlauncher.player.fichaFilmeGuardada
import br.paulo.tvlauncher.player.SavedDetails
import br.paulo.tvlauncher.player.PlayerLista
import br.paulo.tvlauncher.player.PlayerLogos
import br.paulo.tvlauncher.player.Vod
import java.util.Locale
import br.paulo.tvlauncher.player.FichaAcoes
import br.paulo.tvlauncher.FilmesActivity.Companion.COLECAO
import br.paulo.tvlauncher.player.CatalogActivity.Companion.ESPERA_EXTERNO_MS
import br.paulo.tvlauncher.player.CatalogActivity.ModoGrade

// Ficha do filme (fase 5 da refatoração G, 09/12/2026): o desenho da ficha e o que ela aciona (assistir, versão, peças
// de texto), tirados de FilmesActivity.kt sem mudar o comportamento. Desde a mesma data também abrir/fechar a ficha, a
// carga dos dados dela (servidor, coleção, ficha de fora) e a coleção; o estado da ficha continua em FilmesActivity.kt.

/**
 * Ficha no estilo C "Botões grandes" (15/11/2026): à esquerda as ações uma embaixo da outra, em letra grande (▲▼ anda,
 * nada sai cortado da tela nem é empurrado quando um dado chega depois); à direita título, dados, pôster e sinopse.
 * Os dados chegam aos poucos (servidor, coleção, TMDB) e cada um redesenha: o foco fica na mesma ação.
 */
internal fun FilmesActivity.desenharFicha(f: Filme, info: FichaFilme?, manterFoco: Boolean) {
    val focoAntes = if (manterFoco) (painelFicha.findFocus()?.tag as? String) else null
    painelFicha.removeAllViews()
    val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPaddingRelative(dp(48), dp(36), dp(48), dp(28)) }
    val ext = externo?.takeIf { it.first === f }?.second
    val pos = posicoes[f.chave]

    // ---- ações (coluna da esquerda)
    val (colAcoes, acoes) = FichaAcoes.coluna(this)
    val primeiro: View
    if (Vod.deveRetomar(pos)) {
        primeiro = FichaAcoes.acao(this, getString(R.string.filmes_continuar), getString(R.string.ficha_continuar_de, ponto(pos!!.ms)), marca = "continuar") { tocar(f, doComeco = false) }
        FichaAcoes.adicionar(acoes, primeiro)
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.filmes_do_comeco), marca = "comeco") { tocar(f, doComeco = true) })
        // 28/11/2026: o "Tirar do Continuar" também na ficha, não só no OK segurado no pôster (que pouca gente descobre).
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.coluna_menu_tirar_continuar), marca = "tirarcontinuar") {
            mudarPosicoes(f, { Vod.esquecer(it, f.chave) }, R.string.coluna_tirado_continuar)
            // Saiu do Continuar: o destaque da HOME (último filme aberto) também deixa de mostrar este filme.
            val chaveF = f.chave
            Fundo.rodar { PlayerArmazem.tirarCapaHome(this, serie = false, chave = chaveF) }
            desenharFicha(f, fichaInfo, manterFoco = false)
        })
    } else {
        primeiro = FichaAcoes.acao(this, getString(R.string.filmes_assistir), marca = "assistir") { tocar(f, doComeco = true) }
        FichaAcoes.adicionar(acoes, primeiro)
    }
    // Trailer: o do TMDB (pelo id do filme) primeiro; o do servidor só sem ele (18/11/2026: o do IPTV às vezes é de outro filme).
    TrailerLink.escolher(ext?.detalhe?.linkTrailer, info?.trailer)?.let { link ->
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.trailer), marca = "trailer") { VodActivity.abrirTrailer(this, link) })
    }
    // Ideia 84: elenco com foto e o que mais cada pessoa fez que está na lista.
    (f.tmdb ?: info?.tmdb ?: ext?.tmdb)?.takeIf { ElencoActivity.disponivel(it) }?.let { id ->
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.elenco_botao), marca = "elenco") { ElencoActivity.abrir(this, id, serie = false, nome = Vod.nomeLimpo(f.nome)) })
    }
    FichaAcoes.ondeAssistir(this, acoes, f.nome, f.ano ?: info?.lancamento?.take(4)?.toIntOrNull(), googleTv)
    FichaAcoes.conviteSimkl(this, acoes, "f|" + f.chave)
    // O mesmo filme na outra versão do catálogo (dublado x legendado): abre a ficha dela.
    outraVersao(f)?.let { o ->
        val r = if (Idioma.versaoComPar(o.nome, o.grupo, f.nome, f.grupo) == Idioma.Versao.LEGENDADA) R.string.idioma_versao_legendada else R.string.idioma_versao_dublada
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(r), marca = "versao") { abrirFicha(o) })
    }
    // Ideia 23: os outros filmes com o mesmo nome-base (sequências, dublado e legendado) viram uma categoria na grade.
    colecaoFicha?.takeIf { it.first === f && it.second.size > 1 }?.second?.let { lista ->
        // O número conta FILMES, não versões: Duna, Duna LEG e Duna 4K são um só (Sala, 17/11/2026: "Coleção 6" ao
        // lado de "Duna · 2 de 3 na sua lista" confundia). A categoria aberta continua com todas as versões.
        val filmes = FilmesFiltro.quantosFilmes(lista)
        FichaAcoes.adicionar(acoes, FichaAcoes.acao(this, getString(R.string.filmes_colecao), filmes.toString(), "colecao") { abrirColecao(lista) })
    }
    val sinopse = info?.sinopse?.takeIf { it.isNotEmpty() } ?: ext?.detalhe?.sinopse?.takeIf { it.isNotEmpty() }
    val acaoSinopse = sinopse?.let { txt ->
        FichaAcoes.acao(this, getString(R.string.series_sinopse_mais), marca = "sinopse") { FichaAcoes.mostrarSinopse(this, Vod.nomeLimpo(f.nome), txt) }
            .also { FichaAcoes.adicionar(acoes, it); it.visibility = if (focoAntes == "sinopse") View.VISIBLE else View.GONE }   // com o foco nela, não some
    }
    // Achado pela busca do nome (a lista não mandou o id): "Não é este filme" refaz a busca sem ele.
    if (ext?.tmdb != null && f.tmdb == null && info?.tmdb == null) FichaAcoes.adicionar(acoes,
        FichaAcoes.acao(this, getString(R.string.ext_nao_e_este), marca = "naoeeste") {
            externo = null; sagaExterna = null
            Fundo.rodar { InfoExternaCache.recusar(this, f.chave); buscarExterno(f, fichaInfo) }
            desenharFicha(f, fichaInfo, manterFoco = false)
        })
    linha.addView(colAcoes, LinearLayout.LayoutParams(dp(FichaAcoes.LARGURA_DP), -1))

    // ---- informações (direita): título e dados ao lado do pôster, sinopse embaixo
    val direita = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(36), 0, 0, 0) }
    val topo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val texto = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    texto.addView(TextView(this).apply { text = Vod.nomeTela(Idioma.semMarca(f.nome), f.ano); textSize = Estilo.Leitura.TITULO; typeface = fonteMedia; setTextColor(papel); maxLines = 3; ellipsize = TextUtils.TruncateAt.END })
    val dados = listOfNotNull(
        (f.ano?.toString() ?: info?.lancamento?.take(4)?.takeIf { it.isNotEmpty() }),
        info?.duracaoMin?.let { duracaoCurta(it) },
        // Mesma nota da faixa da grade (notaRapida, do cache do Trakt/Simkl) quando a ficha de fora não veio agora:
        // antes a grade dizia ★ 8,1 e a ficha do mesmo filme ★ 7,8 (Sala, 21/11/2026).
        (ext?.let { InfoExterna.notasDe(it).media } ?: notaRapida[f.chave] ?: f.nota)?.let { "★ %.1f".format(Locale.getDefault(), it) },
        // Gêneros do TMDB primeiro (no idioma da TV); os do servidor costumam vir em inglês.
        ext?.detalhe?.generos?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: info?.genero?.ifEmpty { null } ?: PlayerLista.nomeExibido(f.grupo).ifEmpty { null },
        rotuloVersao(Idioma.versao(f.nome, f.grupo)),
    ).joinToString("   ·   ")
    texto.addView(TextView(this).apply { text = dados; textSize = Estilo.Leitura.DADOS; setTextColor(suave); setPaddingRelative(0, dp(10), 0, 0) })
    // Nota de fora (Trakt): "Trakt 78%", em âmbar como a estrela.
    ext?.let { InfoExterna.notasDe(it) }?.takeIf { !it.vazia }?.let { n ->
        texto.addView(TextView(this).apply { text = InfoExterna.textoNotas(n); textSize = Estilo.Leitura.DADOS; setTextColor(ambar); setPaddingRelative(0, dp(6), 0, 0) })
        // Atribuição da nota do Simkl na ficha (17/11/2026): "Dados de Simkl (simkl.com)", discreta.
        if (n.simkl != null) texto.addView(TextView(this).apply { text = getString(R.string.sync_fonte_simkl); textSize = Estilo.Leitura.DICA; setTextColor(suave); setPaddingRelative(0, dp(2), 0, 0) })
    }
    // Ideia 82: "Também em: Netflix · Prime Video" (TMDB/JustWatch). DESLIGADO (OndeAssistir.JUSTWATCH_LIBERADO): licença.
    (f.tmdb ?: info?.tmdb ?: ext?.tmdb)?.takeIf { OndeAssistir.JUSTWATCH_LIBERADO && InfoExternaCache.temTmdb() }?.let { id ->
        val linhaOnde = TextView(this).apply { textSize = Estilo.Leitura.DADOS; setTextColor(suave); setPaddingRelative(0, dp(6), 0, 0); visibility = View.GONE; maxLines = 2 }
        texto.addView(linhaOnde)
        Fundo.rodar { InfoExternaCache.provedores(id, serie = false).takeIf { it.isNotEmpty() }?.let { p ->
            tela.post { linhaOnde.text = getString(R.string.onde_tambem_em, p.joinToString(" · ")); linhaOnde.visibility = View.VISIBLE }
        } }
    }
    sagaExterna?.takeIf { it.first === f }?.second?.let { (nome, tem, total) ->
        texto.addView(TextView(this).apply { text = getString(R.string.ext_saga, nome, tem, total); textSize = Estilo.Leitura.DADOS; setTextColor(suave); setPaddingRelative(0, dp(6), 0, 0) })
    }
    // Começou e não terminou: barra de onde parou + "faltam 1 h 01 · termina às 22:41" (13/11/2026).
    if (Vod.deveRetomar(pos) && pos!!.duracao > 0) {
        val resta = (pos.duracao - pos.ms).coerceAtLeast(0)
        texto.addView(BarraTempo.Linha(this).apply {
            mostrar(BarraTempo.fracao(pos.ms, pos.duracao), BarraTempo.textoFaltam(context, resta, System.currentTimeMillis() + resta))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
    }
    // A cópia guardada está na tela e o servidor não respondeu: a ficha diz isso, em vez de passar por atualizada.
    if (info != null && fichaFalhou) texto.addView(FichaAcoes.avisoCopia(this))
    topo.addView(texto, LinearLayout.LayoutParams(0, -2, 1f))
    val capa = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(Estilo.BORDA) }
        clipToOutline = true
    }
    PlayerLogos.carregar(this, f.capa, capa, lado = 600)
    topo.addView(capa, LinearLayout.LayoutParams(dp(140), dp(210)).apply { marginStart = dp(24) })
    direita.addView(topo)

    val corpo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(0, dp(16), 0, 0) }
    if (info == null) corpo.addView(TextView(this).apply { text = getString(if (fichaFalhou) R.string.rede_erro else R.string.filmes_ficha_carregando); textSize = Estilo.Leitura.AVISO; setTextColor(apagado) })
    val txtSinopse = sinopse?.let {
        TextView(this).apply { text = it; textSize = Estilo.Leitura.SINOPSE; setTextColor(papel); setLineSpacing(0f, 1.25f); maxLines = 5; ellipsize = TextUtils.TruncateAt.END }
            .also { t -> corpo.addView(t) }
    }
    // Direção: só a da ficha (Trakt ou TMDB). A do servidor do IPTV errou três vezes na Sala (17/11 Duna: "Cliff
    // Lanning"; Getúlio: "Gigi Soares"; 20/11 Duna: Parte Dois 4K: "Tarik Afifi", com a ficha desligada). Sem ficha,
    // a linha não aparece: melhor faltar do que mostrar o nome de outra pessoa.
    ext?.detalhe?.diretor?.takeIf { it.isNotEmpty() }?.let { corpo.addView(rotuloValor(getString(R.string.filmes_direcao), it).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }) }
    (info?.elenco?.takeIf { it.isNotEmpty() } ?: ext?.detalhe?.elenco?.takeIf { it.isNotEmpty() }?.joinToString(", "))
        ?.let { corpo.addView(rotuloValor(getString(R.string.filmes_elenco), it).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }) }
    direita.addView(corpo, LinearLayout.LayoutParams(-1, 0, 1f))
    linha.addView(direita, LinearLayout.LayoutParams(0, -1, 1f))

    painelFicha.addView(linha, FrameLayout.LayoutParams(-1, -1))
    FundoFicha.por(this, painelFicha, info?.fundo)   // a cena que a lista manda, atrás da ficha (18/11/2026)
    painelFicha.visibility = View.VISIBLE
    // "Sinopse inteira" só aparece quando a sinopse não coube (dá para saber só depois de desenhada).
    if (txtSinopse != null && acaoSinopse != null) txtSinopse.post { if (FichaAcoes.cortada(txtSinopse)) acaoSinopse.visibility = View.VISIBLE }
    (focoAntes?.let { t -> acoes.findViewWithTag<View>(t)?.takeIf { it.visibility == View.VISIBLE } } ?: primeiro).requestFocus()
    if (telaDeTras.visibility != View.INVISIBLE) telaDeTras.visibility = View.INVISIBLE   // o foco já está na ficha
}

private fun FilmesActivity.rotuloVersao(v: Idioma.Versao): String? = when (v) {
    Idioma.Versao.LEGENDADA -> getString(R.string.idioma_legendado)
    Idioma.Versao.DUBLADA -> getString(R.string.idioma_dublado_curto)
    Idioma.Versao.DESCONHECIDA -> null
}

private fun FilmesActivity.tocar(f: Filme, doComeco: Boolean) {
    indoAoVideo = true
    // Capa e cena do card Filmes na HOME: só de filme de categoria visível (nada de adulto/oculto na HOME).
    val paraHome = f.grupo.trim() !in ocultas
    val capa = f.capa
    val info = fichaInfo?.takeIf { ficha === f }   // o "Assistir" mora na ficha: quase sempre já carregou
    val cenas = info?.cenas.orEmpty()
    // A ficha curta vai junto, para o destaque da HOME (nota, gênero, ano, duração, sinopse; 12/11/2026).
    val fichaHome = PlayerArmazem.FichaHome(Vod.nomeTela(Idioma.semMarca(f.nome), f.ano), nota = notaMostrada(f), ano = f.ano, genero = info?.genero.orEmpty(),
        duracaoMin = info?.duracaoMin, sinopse = info?.sinopse.orEmpty(), chave = f.chave)
    if (paraHome) Fundo.rodar { PlayerArmazem.definirCapaHome(this, serie = false, poster = capa, cenas = cenas, ficha = fichaHome) }
    VodActivity.abrir(this, VodActivity.TIPO_FILME, f.fonteId, f.id, f.extensao, Vod.nomeTela(Idioma.semMarca(f.nome), f.ano), doComeco,
        busca = LegendaExterna.Busca(LegendaExterna.nomeDeBusca(f.nome), f.ano,
            tmdb = f.tmdb ?: externo?.takeIf { it.first === f }?.second?.tmdb, versao = Idioma.versao(f.nome, f.grupo))) { i ->
        // Zero tela preta: abre sobre a cena do filme (ou o pôster) com o ano e o nome, não sobre o preto.
        VodActivity.comCortina(i, cenas.firstOrNull() ?: capa.ifEmpty { null }, f.ano?.toString().orEmpty(), Vod.nomeTela(Idioma.semMarca(f.nome), f.ano))
        // A outra versão (dublada/legendada) vai junto: o ▼ do player troca no mesmo ponto (18/11/2026).
        outraVersao(f)?.let { o -> VodActivity.comOutraVersao(i, o.fonteId, o.id, o.extensao, Vod.nomeTela(Idioma.semMarca(o.nome), o.ano), Idioma.versaoComPar(o.nome, o.grupo, f.nome, f.grupo)) } ?: i
    }
}

private fun FilmesActivity.rotuloValor(r: String, v: String) = TextView(this).apply {
    text = "$r: $v"; textSize = Estilo.Leitura.CREDITOS; setTextColor(suave); setPaddingRelative(0, dp(12), 0, 0); setLineSpacing(0f, 1.15f)
}

// ---------------------------------------------------------------- peças

/**
 * Ponto onde parou, em minutos ("19 min", "1 h 05 min"). Antes era "19:26", que de longe parece a hora do dia
 * (crítica de design 19/11/2026). Arredonda para baixo: volta um pouco antes, nunca depois.
 */
private fun FilmesActivity.ponto(ms: Long): String {
    val min = (ms / 60_000).coerceAtLeast(1)
    return if (min < 60) "$min min" else String.format(Locale.ROOT, "%d h %02d min", min / 60, min % 60)
}

// ---------------------------------------------------------------- abrir e fechar a ficha (dados, coleção, ficha de fora)

/**
 * [trocar]: veio da grade. Se a pessoa prefere a outra versão e ela existe, a ficha já abre nela (com um botão para
 * voltar). Não troca se este filme já foi começado: quem começou dublado continua de onde parou.
 */
internal fun FilmesActivity.abrirFicha(f0: Filme, manterFoco: Boolean = false, trocar: Boolean = false) {
    val f = if (!trocar || Vod.deveRetomar(posicoes[f0.chave])) f0 else outraVersao(f0)
        ?.takeIf { Idioma.versaoComPar(it.nome, it.grupo, f0.nome, f0.grupo) == Idioma.versaoDesejada(prefsIdioma.para(f0.chave)) } ?: f0
    // Outro filme: as cenas da ficha antiga não valem. A cópia que a faixa da grade já leu entra no 1º desenho (23/12/2026).
    if (ficha !== f) fichaInfo = fichasRapidas[f.chave]
    fichaFalhou = false   // vai tentar de novo: volta a dizer "Carregando" até a resposta chegar
    ficha = f
    // A mesma ficha reaberta (volta do vídeo ou do Elenco) fica como estava até a ficha nova chegar: sem piscar.
    desenharFicha(f, fichaInfo, manterFoco)
    // Coleção (ideia 23): o nome-base de cada filme do catálogo visível, fora da tela (dezenas de milhares de nomes).
    if (colecaoFicha?.first !== f) {
        colecaoFicha = null
        val vis = filmes
        Fundo.rodar {
            val col = FilmesFiltro.colecao(vis, f)
            // Com um desenho já marcado, a coleção entra nele (os dados são lidos na hora de desenhar).
            tela.post { if (!isDestroyed && ficha === f) { colecaoFicha = f to col; if (col.size > 1 && !desenhoMarcado) pedirDesenho() } }
        }
    }
    val externoVem = InfoExternaCache.temFicha()
    val naTela = fichaInfo
    // Guardada no disco e ainda não na memória: aparece sem esperar o servidor. À parte: o pen drive pode parar segundos
    // (gravando) e o servidor não espera por ele.
    if (naTela == null) Fundo.rodar {
        val g = PlayerCarga.fichaFilmeGuardada(this, f) ?: return@rodar
        tela.post { if (!isDestroyed && ficha === f && fichaInfo == null) { fichaInfo = g; pedirDesenho() } }
    }
    Fundo.rodar {
        val nova = PlayerCarga.fichaFilmeDaRede(this, f)
        val copia = if (nova == null) naTela ?: PlayerCarga.fichaFilmeGuardada(this, f) else null
        tela.post {
            if (isDestroyed || ficha !== f) return@post
            val r = SavedDetails.answer(fichaInfo ?: copia, nova)
            fichaInfo = r.info; fichaFalhou = r.failed
            if (nova != null) fichasRapidas[f.chave] = nova
            // A ficha de fora chega 50-400 ms depois (mais com MDBList/Simkl): espera por ela para desenhar uma vez só.
            if (r.redraw) pedirDesenho(if (externoVem && externo?.first !== f) ESPERA_EXTERNO_MS else 0)
        }
        buscarExterno(f, nova ?: copia)
    }
}

/**
 * Ficha de fora (fatia 2, 14/11/2026): TMDB (sinopse no idioma da TV quando a lista não tem, elenco, saga) e as notas
 * do Trakt (já guardada de madrugada). Roda fora da tela, depois da ficha do servidor; sem chave nenhuma, não faz nada.
 */
internal fun FilmesActivity.buscarExterno(f: Filme, info: FichaFilme?) {
    if (!InfoExternaCache.temFicha()) return
    val g = InfoExternaCache.resolver(this, f.chave, f.nome, f.ano ?: info?.lancamento?.take(4)?.toIntOrNull(), false, info?.tmdb ?: f.tmdb)
    val saga = g.detalhe?.colecao?.let { c ->
        val partes = InfoExternaCache.colecao(c.id).takeIf { it.size > 1 } ?: return@let null
        val vis = catalogo
        val ids = vis.mapNotNullTo(HashSet()) { it.tmdb }
        val nomes = vis.mapTo(HashSet()) { InfoExterna.chaveNomeAno(Vod.nomeLimpo(it.nome), it.ano) }
        val (tem, total) = InfoExterna.contarNaLista(partes, ids, nomes)
        Triple(c.nome, tem, total)
    }
    tela.post {
        if (isDestroyed || ficha !== f) return@post
        // Reaberta (volta do vídeo ou do Elenco): a mesma ficha de fora de antes não muda nada na tela, não redesenha.
        val mudou = externo?.let { it.first !== f || it.second != g } != false || sagaExterna?.second != saga
        externo = f to g
        sagaExterna = saga?.let { f to it }
        if (mudou || desenhoMarcado) pedirDesenho()
    }
}

/** Os dados que chegam juntos (servidor, coleção, TMDB) viram um desenho só da ficha, mantendo o foco (15/11/2026). */
// Cada desenho refaz a ficha inteira (16-27 ms de tela na TV da Sala, atrace de 16/11/2026): servidor e TMDB chegando
// 40-50 ms um do outro eram dois desenhos e um tranco a mais. [espera]: adia o desenho; um pedido novo substitui.

internal fun FilmesActivity.fecharFicha() {
    cancelarDesenho()
    ficha = null; painelFicha.visibility = View.GONE; painelFicha.removeAllViews()
    telaDeTras.visibility = View.VISIBLE
    if (naGrade.isNotEmpty()) grade.requestFocus() else coluna.focar()
}

internal fun FilmesActivity.abrirColecao(lista: List<Filme>) {
    colecao = Vod.nomeLimpo(lista.first().nome) to lista
    chave = COLECAO
    fecharFicha()
    recalcular(ModoGrade.NOVA) { if (naGrade.isNotEmpty()) grade.requestFocus() }
}
