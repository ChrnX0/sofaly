package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.view.KeyEvent
import android.view.View
import androidx.media3.common.C
import br.paulo.tvlauncher.alarm.Datas
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastPlan
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.network.CastToTv
import br.paulo.tvlauncher.input.AvancoSegurado
import br.paulo.tvlauncher.input.EfeitosSom
import br.paulo.tvlauncher.listen.SomNoFone
import br.paulo.tvlauncher.network.BetweenTvs
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.GravacaoDestino
import br.paulo.tvlauncher.player.GravacaoRegras
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.PlayerAcessivel
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerImagem
import br.paulo.tvlauncher.player.PlayerMenu
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.QualidadeTv
import br.paulo.tvlauncher.player.VariantesCanal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Menus e teclas da TV ao vivo que saíram da PlayerActivity (Refatoração G, frente E, 02/12/2026): opções do canal,
 * gravação, TV de volta (programas do passado) e pausa curta no ao vivo. O estado continua na activity; aqui só o
 * que se faz com ele.
 */

/** Opções do canal: TV de volta (se o canal tiver), proporção da imagem e, no passado, voltar ao ao vivo. */
internal fun PlayerActivity.opcoes() {
    val c = atual ?: return
    info.visibility = View.GONE
    val itens = ArrayList<Pair<String, () -> Unit>>()
    if (arquivo != null) {
        val p = player
        if (p != null) itens += getString(if (p.isPlaying) R.string.tvv_pausar else R.string.tvv_continuar) to {
            p.playWhenReady = !p.isPlaying; mostrarInfo()
        }
        itens += getString(R.string.tvv_ao_vivo) to { sintonizar(c, guardarAnterior = false) }
    } else if (player != null) {
        if (pausa.ativa) itens += getString(R.string.pausa_ao_vivo) to { voltarAoVivo() }   // 1º: ▶ e OK = ao vivo
        itens += getString(if (pausa.pausado) R.string.pausa_continuar else R.string.pausa_pausar) to { alternarPausa() }
    }
    val origem = if (c.arquivoDias > 0) TvDeVolta.origem(c.url) else null
    if (origem != null && Gravacoes.atual == null) itens += getString(R.string.tvv_abrir) to { abrirTvDeVolta(c, origem) }
    if (arquivo == null) opcoesGravacao(c, itens)
    // Mesma regra do menu dos filmes (PlayerMenu, 20/11/2026): ações fecham; o que abre outra lista ou liga/desliga
    // mostra à direita o valor de agora, e o ✓ some daqui (antes marcava as chaves ligadas, igual a uma escolha).
    PlayerMenu.abrir(this, c.nome) {
        val menu = ArrayList<PlayerMenu.Item>()
        itens.forEach { (nome, acao) -> menu += PlayerMenu.acao(nome, acao = acao) }
        if (arquivo == null && familias.variantes.containsKey(c.id)) {
            val manual = QualidadeTv.manual(this, c.id)
            menu += PlayerMenu.abre(getString(R.string.pm_qualidade), manual?.let { rotuloNivel(it) } ?: getString(R.string.qual_auto)) { escolherQualidade(c) }
        }
        menu += PlayerMenu.abre(getString(R.string.pm_proporcao), PlayerImagem.rotulo(this, modoImagem)) { escolherImagem() }
        // Para quem ouve pior (14/11/2026). Só aparece se o aparelho tem o efeito.
        if (EfeitosSom.disponivel()) {
            menu += PlayerMenu.chave(this, getString(R.string.acess_volume), EfeitosSom.volumeIgual(this)) { alternarSom(c, PlayerAcessivel.VOLUME_IGUAL) }
            menu += PlayerMenu.chave(this, getString(R.string.acess_voz), EfeitosSom.vozClara(this)) { alternarSom(c, PlayerAcessivel.VOZ_CLARA) }
        }
        menu += PlayerMenu.abre(getString(R.string.fone_menu), getString(if (SomNoFone.ligado) R.string.pm_ligado else R.string.pm_desligado)) { SomNoFone.janela(this) }
        // Transmitir para um Chromecast / TV com Cast da casa (só o ao vivo daqui; filmes e fotos vêm depois).
        if (arquivo == null && player != null) {
            val d = CastToTv.destino
            val item = PlayerMenu.acao(if (CastToTv.transmitindo && d != null) getString(R.string.cast_parar, d.name) else getString(R.string.cast_menu)) { transmitir(c) }
            if (CastToTv.transmitindo) menu.add(0, item) else menu += item   // transmitindo, "Parar" fica no topo (pedido da Design 2)
        }
        if (BetweenTvs.on(this)) {
            menu += PlayerMenu.acao(getString(R.string.junto_menu)) { junto?.menu(c.nome, BetweenTvs.forTogether(this)) }
            menu += PlayerMenu.acao(getString(R.string.cont_menu)) { junto?.enviarPara(c.nome, BetweenTvs.forTogether(this), 0L, null) }
        }
        menu
    }
}

/** "Transmitir para a TV": para a transmissão em curso ou procura os aparelhos Cast e deixa escolher para onde mandar o canal. */
internal fun PlayerActivity.transmitir(c: Canal) {
    if (CastToTv.transmitindo) { CastToTv.parar(); voltarAoVivo(); mostrarAvisoBreve(getString(R.string.cast_parou)); return }   // o canal volta a tocar aqui
    val atualC = emCurso(c)
    val logo = c.logo.takeIf { it.startsWith("https://") }
    val plano = CastPlan.of(atualC.url, userAgent = c.agenteUsuario, live = true, title = c.nome, imageUrl = logo)
    if (plano !is CastPlan.Result.Ok) { mostrarAvisoBreve(getString(R.string.cast_nao_da), 6_000); return }
    mostrarAviso(getString(R.string.cast_buscando))
    CastToTv.procurar(this) { aparelhos ->
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (aparelhos.isEmpty()) { mostrarAvisoBreve(getString(R.string.cast_nenhuma), 6_000); return@runOnUiThread }
            esconderAviso()
            Estilo.lista(this, getString(R.string.cast_escolha), aparelhos.map { it.name }) { i -> enviarParaCast(aparelhos[i], plano.job) }
        }
    }
}

private fun PlayerActivity.enviarParaCast(d: CastDevice, job: CastSession.Job) {
    mostrarAviso(getString(R.string.cast_enviando, d.name))
    player?.playWhenReady = false   // o som fica só na TV de destino
    var tocou = false
    CastToTv.enviar(this, d, job) { st, identidadeMudou ->
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            when {
                st is CastSession.State.Playing && !tocou -> { tocou = true; mostrarAvisoBreve(getString(R.string.cast_tocando, d.name)) }
                st is CastSession.State.Failed -> { voltarAoVivo(); mostrarAvisoBreve(getString(if (identidadeMudou) R.string.cast_identidade else R.string.cast_falhou, d.name), 8_000) }
                // Acabou do lado de lá (vídeo terminou, alguém fechou na outra TV ou outro app tomou o aparelho): o canal volta a
                // tocar aqui. Antes o player ficava pausado e calado (03/12/2026). O "Parar" do menu não passa por aqui (CastToTv.parar).
                st == CastSession.State.Ended || st == CastSession.State.Finished -> { voltarAoVivo(); mostrarAvisoBreve(getString(R.string.cast_parou)) }
            }
        }
    }
}

/** A outra TV está no canal [nome] (normalizado): procura pelo nome aqui (o id muda de lista para lista). */
internal fun PlayerActivity.juntoCanal(nome: String) {
    if (visiveis.isEmpty()) { juntoPendente = nome; return }
    val c = visiveis.firstOrNull { JuntoRegras.normalizarCanal(it.nome) == nome }
        // A outra TV pode estar na variante "Globo HD": aqui ela virou "Globo" (sem o marcador de qualidade).
        ?: VariantesCanal.chave(nome).takeIf { it.isNotEmpty() }?.let { k -> visiveis.firstOrNull { VariantesCanal.chave(it.nome) == k } }
    if (c == null) { mostrarAviso(getString(R.string.junto_sem_canal)); return }
    if (c.id != atual?.id) { grade.fechar(); lista.fechar(); sintonizar(c) }
}

/**
 * Liga/desliga volume parecido ou voz mais clara. Se mudar entre "som direto para a TV" e "som decodificado aqui"
 * (EfeitosSom.fabrica), o player é refeito e o canal volta a tocar; senão, só o efeito é trocado.
 */
internal fun PlayerActivity.alternarSom(c: Canal, chave: String) {
    val antes = PlayerAcessivel.precisaEfeito(EfeitosSom.volumeIgual(this), EfeitosSom.vozClara(this))
    val ligou = EfeitosSom.alternar(this, chave)
    val depois = PlayerAcessivel.precisaEfeito(EfeitosSom.volumeIgual(this), EfeitosSom.vozClara(this))
    mostrarAvisoBreve(getString(when (chave) {
        PlayerAcessivel.VOLUME_IGUAL -> if (ligou) R.string.acess_volume_ligado else R.string.acess_volume_desligado
        else -> if (ligou) R.string.acess_voz_ligado else R.string.acess_voz_desligado
    }))
    val p = player ?: return
    if (antes != depois && arquivo == null) {
        efeitos.soltar(); pausa.descartar(); sessao.soltar(); tunel.release(); p.release(); player = null
        tocar(emCurso(c))
    } else efeitos.aplicar(p.audioSessionId, EfeitosSom.volumeIgual(this), EfeitosSom.vozClara(this))
}

internal fun PlayerActivity.opcoesGravacao(c: Canal, itens: MutableList<Pair<String, () -> Unit>>) {
    val g = Gravacoes.atual
    val agora = System.currentTimeMillis()
    if (g?.canalId == c.id) {
        itens += getString(R.string.grv_parar_ate, TimeText.clock(g.fim)) to { Gravacoes.parar(this) }
        itens += getString(R.string.grv_mais_1h) to { Gravacoes.gravarAgora(this, emCurso(c), g.programa, g.fim + 60 * 60_000L); mostrarAvisoBreve(getString(R.string.grv_ate, g.canalNome, TimeText.clock(g.fim + 60 * 60_000L))) }
        return
    }
    if (g != null) return
    val p = c.guiaId.takeIf { it.isNotEmpty() }?.let { guia.agora(it, agora) }
    if (p != null && p.fim > agora) itens += getString(R.string.grv_programa, p.titulo, TimeText.clock(p.fim)) to {
        gravar(c, p.titulo, p.fim + GravacaoRegras.FOLGA_DEPOIS_MS)
    }
    itens += getString(R.string.grv_1h) to { gravar(c, "", agora + 60 * 60_000L) }
    itens += getString(R.string.grv_2h) to { gravar(c, "", agora + 2 * 60 * 60_000L) }
}

internal fun PlayerActivity.gravar(c: Canal, programa: String, fim: Long) {
    // 20/11/2026: com mais de um lugar (pendrives, pastas do Na rede), pergunta onde.
    GravacaoDestino.perguntar(this) { onde ->
        if (onde == null) {
            // Diz o motivo de verdade: pendrive em NTFS ou cheio, em vez de só "sem lugar" (15/11/2026)
            mostrarAvisoBreve(GravacaoDestino.problemaPendrive(this) ?: getString(R.string.grv_sem_destino), 10_000)
        } else if (!isDestroyed) gravarEm(c, programa, fim, onde.id)
    }
}

internal fun PlayerActivity.gravarEm(c: Canal, programa: String, fim: Long, destino: String) {
    pausa.descartar()
    player?.stop()   // solta a conexão: daqui em diante quem baixa o canal é o gravador, e o player lê dele
    // Sem confirmação (caça 02/12/2026), como as outras ações do menu do player que dá para desfazer (Parar gravação no
    // mesmo menu; só apagar, que não volta, pergunta). Em troca, o começo fica claro: o aviso diz até quando e como parar
    // (mudouGravacao), e a falha volta ao canal na hora dizendo o motivo.
    gravacaoPedida = c.id; Gravacoes.naoComecou = null
    val vez = ++gravacaoPedidaVez
    Gravacoes.gravarAgora(this, emCurso(c), programa, fim, destino)   // grava a variante que está tocando (vai pela memória)
    mostrarAviso(getString(R.string.grv_comecando))
    // Rede de segurança: o serviço não respondeu nada em 20 s. Volta ao canal direto e avisa.
    tela.postDelayed({
        // Um pedido mais novo do mesmo canal (a pessoa tentou de novo) tem a sua própria rede de segurança: este não
        // mexe nele nem no canal que ele entregou ao serviço.
        val minha = vez == gravacaoPedidaVez
        // O serviço já pegou ou não vai pegar: o canal (com a senha da lista) sai da memória.
        if (minha || gravacaoPedida != c.id) Gravacoes.esquecerPedido(c.id)
        if (!minha || gravacaoPedida != c.id) return@postDelayed
        // Solta o pedido mesmo com outro canal na tela: antes ficava preso, e o "Gravando até" aparecia atrasado
        // quando a pessoa voltava a este canal.
        gravacaoPedida = null
        if (!isDestroyed && visivel && atual?.id == c.id && arquivo == null && Gravacoes.atual == null) {
            tocar(emCurso(c)); mostrarAvisoBreve(getString(R.string.grv_nao_comecou))
        }
    }, 20_000)
}

internal fun PlayerActivity.conflitoGravacao(c: Canal, g: Gravacoes.Sessao) {
    val gc = canais.firstOrNull { it.id == g.canalId }
    val itens = ArrayList<Pair<String, () -> Unit>>()
    if (gc != null) itens += getString(R.string.grv_ver, g.canalNome) to { if (atual?.id != gc.id) sintonizar(gc) }
    itens += getString(R.string.grv_parar_e_ver, c.nome) to {
        depoisDeParar = c
        mostrarAviso(getString(R.string.player_carregando_canal))
        Gravacoes.parar(this)
    }
    Estilo.lista(this, getString(R.string.grv_conflito, g.canalNome, TimeText.clock(g.fim)), itens.map { it.first }) { i -> itens[i].second() }
}

internal fun PlayerActivity.escolherImagem() = PlayerImagem.escolher(this, modoImagem, voltar = { opcoes() }) { m ->
    modoImagem = m
    tamanhoVideo?.let { v -> PlayerImagem.aplicar(video, modoImagem, v.width, v.height, v.pixelWidthHeightRatio) }
}

/** Baixa (fora da tela) os programas guardados do canal e mostra a lista: o mais novo primeiro. */
internal fun PlayerActivity.abrirTvDeVolta(c: Canal, origem: TvDeVolta.Origem) {
    if (arquivoCanal == c.id && arquivoLista.isNotEmpty()) { listarArquivo(c); return }
    mostrarAviso(getString(R.string.tvv_carregando))
    Fundo.rodar {
        val r = PlayerCarga.tvDeVolta(origem)
        tela.post {
            if (isDestroyed || atual?.id != c.id) return@post
            esconderAviso()
            if (r == null) { mostrarAvisoBreve(getString(R.string.tvv_sem_resposta)); return@post }
            arquivoLista = r.first; arquivoFuso = r.second; arquivoCanal = c.id
            listarArquivo(c)
        }
    }
}

internal fun PlayerActivity.listarArquivo(c: Canal) {
    val agora = System.currentTimeMillis()
    val lista = TvDeVolta.assistiveis(arquivoLista, agora, c.arquivoDias).take(400)
    if (lista.isEmpty()) { mostrarAvisoBreve(getString(R.string.tvv_vazio)); return }
    val rotulos = lista.map { p ->
        if (TvDeVolta.passandoAgora(p, agora)) getString(R.string.tvv_do_inicio, p.titulo)
        else "${diaCurto(p.inicio)}  ${TimeText.clock(p.inicio)}   ${p.titulo}"
    }
    Estilo.lista(this, getString(R.string.tvv_titulo, c.nome), rotulos) { i -> tocarArquivo(lista[i], 0) }
}

/** "Hoje", "Ontem" ou "seg 10/11". */
internal fun PlayerActivity.diaCurto(ms: Long): String = when (Datas.diasAte(ms, System.currentTimeMillis())) {
    0L -> getString(R.string.tvv_hoje)
    -1L -> getString(R.string.tvv_ontem)
    else -> SimpleDateFormat("EEE dd/MM", Locale.getDefault()).format(Date(ms))
}

/** Toca o programa do passado no lugar do ao vivo, a partir de `posicao` ms do começo dele. */
internal fun PlayerActivity.tocarArquivo(p: TvDeVolta.Programa, posicao: Long) {
    val c = atual ?: return
    val o = TvDeVolta.origem(c.url) ?: return
    arquivo = p; atualizarSelo()
    tocar(c, TvDeVolta.urlArquivo(o, p.inicio, p.fim, arquivoFuso))
    if (posicao > 0) player?.seekTo(posicao)
    mostrarInfo()
}

/** Acabou o programa do passado: emenda o seguinte; se o seguinte é o ao vivo, volta para ele. */
internal fun PlayerActivity.fimDoArquivo() {
    val c = atual ?: return
    val a = arquivo ?: return
    val prox = TvDeVolta.seguinte(arquivoLista, a, System.currentTimeMillis())
    if (prox != null) tocarArquivo(prox, 0) else { sintonizar(c, guardarAnterior = false); mostrarAvisoBreve(getString(R.string.tvv_voltou)) }
}

/** Teclas no passado: ◀ ▶ andam 30 s (segurado acelera aos poucos, ver AvancoSegurado); ▲ ▼ e VOLTAR voltam ao ao vivo
 *  (o ▲▼ ainda troca de canal, que é ao vivo). */
internal fun PlayerActivity.teclaArquivo(keyCode: Int, event: KeyEvent): Boolean {
    val p = player ?: return false
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
            val passo = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 30_000L else -30_000L
            val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
            val ir = avanco.apertou(p.currentPosition, dur, passo, event.repeatCount, event.eventTime, event.downTime)
            if (ir >= 0) p.seekTo(ir)
            mostrarInfo()
        }
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { p.playWhenReady = !p.isPlaying; mostrarInfo() }
        KeyEvent.KEYCODE_BACK -> {
            if (digitado.isNotEmpty() || info.visibility == View.VISIBLE) return false
            atual?.let { sintonizar(it, guardarAnterior = false) }
        }
        else -> return false
    }
    return true
}

/** Teclas no ao vivo pausado ou atrasado: ⏯ pausa/continua; ▶▶ volta ao vivo; ▶ abre as opções direto (Ao vivo). */
internal fun PlayerActivity.teclaPausa(keyCode: Int): Boolean {
    when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> alternarPausa()
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (pausa.ativa) voltarAoVivo() else return false
        KeyEvent.KEYCODE_DPAD_RIGHT -> if (pausa.ativa) opcoes() else return false
        else -> return false
    }
    return true
}

internal fun PlayerActivity.alternarPausa() {
    val p = player ?: return
    if (pausa.pausado) { continuarPausa(); return }
    if (!p.isPlaying) return   // carregando ou sem sinal: nada para segurar
    val estoura = pausa.pausar(p)
    tela.removeCallbacks(pausaEstourou)
    tela.postDelayed(pausaEstourou, estoura)
    mostrarInfo()
}

internal fun PlayerActivity.continuarPausa() {
    val p = player ?: return
    tela.removeCallbacks(pausaEstourou)
    if (pausa.continuar(p)) mostrarInfo() else { voltarAoVivo(); mostrarAvisoBreve(getString(R.string.pausa_voltou)) }
}

/** Ao vivo de novo, no mesmo canal: recomeça a mídia (o tocar descarta o que estava na memória). */
internal fun PlayerActivity.voltarAoVivo() { atual?.let { tocar(emCurso(it)); mostrarInfo() } }

internal fun PlayerActivity.infoDoArquivo(c: Canal, a: TvDeVolta.Programa, hora: SimpleDateFormat) {
    vivo.text = getString(R.string.tvv_selo)
    vivo.setTextColor(Estilo.ATENCAO)   // passado: âmbar, para não confundir com o vermelho do ao vivo
    infoNumero.text = c.numero.toString()
    infoTitulo.text = a.titulo
    infoLinha.text = listOf(c.nome, "${diaCurto(a.inicio)} ${hora.format(Date(a.inicio))} – ${hora.format(Date(a.fim))}")
        .joinToString("  ·  ")   // sem as teclas: Paulo, 26/11/2026: "essas dicas são absolutamente idiotas. remove de tudo" (as teclas ficam em Configurações > Ajuda)
    infoLinha.visibility = View.VISIBLE
    val pos = avanco.alvo.takeIf { it >= 0 } ?: player?.currentPosition ?: 0   // segurando ◀ ▶: mostra para onde vai
    infoHora.text = hora.format(Date(a.inicio + pos))
    infoProgresso.visibility = View.VISIBLE
    infoProgresso.progress = ((pos.toDouble() / (a.fim - a.inicio).coerceAtLeast(1)) * 1000).toInt().coerceIn(0, 1000)
}
