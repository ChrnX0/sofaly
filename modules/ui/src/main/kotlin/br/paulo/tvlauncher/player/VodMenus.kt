package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.resources.R
import android.content.Intent
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import br.paulo.tvlauncher.input.EfeitosSom
import br.paulo.tvlauncher.listen.SomNoFone
import br.paulo.tvlauncher.network.BetweenTvs
import br.paulo.tvlauncher.player.EstiloLegenda
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.IdiomaPlayer
import br.paulo.tvlauncher.player.InfoTecnica
import br.paulo.tvlauncher.player.LegendaBaixar
import br.paulo.tvlauncher.player.LegendaTraduzida
import br.paulo.tvlauncher.player.MixDialogo
import br.paulo.tvlauncher.player.PlayerAcessivel
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerImagem
import br.paulo.tvlauncher.player.PlayerMenu
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.player.RenderizadoresPlayer
import br.paulo.tvlauncher.player.SegundaLegenda
import br.paulo.tvlauncher.player.TaxaQuadros
import br.paulo.tvlauncher.player.alternarInfo
import br.paulo.tvlauncher.player.alternarSom
import br.paulo.tvlauncher.player.apagarAbertura
import br.paulo.tvlauncher.player.avisoBreve
import br.paulo.tvlauncher.player.buscaLegenda
import br.paulo.tvlauncher.player.buscarLegenda
import br.paulo.tvlauncher.player.escolherAtraso
import br.paulo.tvlauncher.player.escolherImagem
import br.paulo.tvlauncher.player.escolherTamanhoLegenda
import br.paulo.tvlauncher.player.escolherVelocidade
import br.paulo.tvlauncher.player.lembrarSerie
import br.paulo.tvlauncher.player.marcarAbertura
import br.paulo.tvlauncher.player.nomeEstiloLegenda
import br.paulo.tvlauncher.player.pintarLegenda
import br.paulo.tvlauncher.player.rotuloAtraso
import br.paulo.tvlauncher.player.rotuloTamanho
import br.paulo.tvlauncher.player.salvar
import java.util.Locale
import br.paulo.tvlauncher.ElencoActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.FfNativo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.VodActivity

/** Os menus do player de vídeo (faixas de áudio e legenda, versão dublada/legendada, capítulos, segunda legenda, atraso do áudio, imagem e som, mais opções). Saíram da VodActivity na refatoração G (02/12/2026); o corpo de cada um é o mesmo. */

internal fun VodActivity.rotuloCapitulo(i: Int): String {
    val c = capitulos[i]
    return "${relogio(c.inicioMs)} · " + (c.titulo ?: getString(R.string.vod_capitulo_n, i + 1))
}

internal fun VodActivity.escolherCapitulo(voltar: (() -> Unit)? = null) {
    val p = player ?: return
    val atual = capitulos.indexOfLast { it.inicioMs <= p.currentPosition }
    Estilo.lista(this, getString(R.string.vod_capitulos_titulo), capitulos.indices.map { rotuloCapitulo(it) },
        listOfNotNull(atual.takeIf { it >= 0 }), aoVoltar = voltar) { i -> p.seekTo(capitulos[i].inicioMs); mostrarBarra() }
}

/** Segunda legenda: as faixas de texto (menos a que já está embaixo e as ASS) ou "Desligada". */
/** Nome da segunda legenda ligada, ou "Desligada". */
internal fun VodActivity.nomeSegunda(): String {
    val id = segunda.id ?: return getString(R.string.vod_segunda_desligada)
    val p = player ?: return getString(R.string.vod_segunda_desligada)
    for (g in p.currentTracks.groups) for (i in 0 until g.length) g.getTrackFormat(i).takeIf { it.id == id }?.let { return nomeFaixa(it) }
    return getString(R.string.vod_segunda_desligada)
}

internal fun VodActivity.escolherSegunda(voltar: (() -> Unit)? = null) {
    val p = player ?: return
    val faixas = ArrayList<Pair<String, String>>()   // id, rótulo
    for (grupo in p.currentTracks.groups) {
        for (i in 0 until grupo.length) {
            val f = grupo.getTrackFormat(i)
            val id = f.id ?: continue
            if (!SegundaLegenda.aceita(f) || (grupo.type == C.TRACK_TYPE_TEXT && grupo.isTrackSelected(i))) continue
            faixas += id to nomeFaixa(f)
        }
    }
    val rotulos = listOf(getString(R.string.vod_segunda_desligada)) + faixas.map { it.second }
    val marcada = faixas.indexOfFirst { it.first == segunda.id }.let { if (it < 0) 0 else it + 1 }
    Estilo.lista(this, getString(R.string.vod_segunda_titulo), rotulos, listOf(marcada), aoVoltar = voltar) { i ->
        segunda.id = if (i == 0) null else faixas[i - 1].first
        if (segunda.id == null) legenda2.visibility = View.GONE
        seletor?.atualizar()
    }
}

internal fun VodActivity.nomeFaixa(f: androidx.media3.common.Format): String {
    // "und"/"mul"/"zxx" (idioma não marcado no arquivo) apareciam crus: "Áudio: und" na Sala (16/11/2026).
    val idioma = f.language?.takeUnless { it.isBlank() || it.lowercase() in VodActivity.SEM_IDIOMA }
        ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()).ifEmpty { it } }
        // Áudio sem idioma: o formato diz mais que "Faixa" ("Áudio: Faixa" na Sala, 17/11/2026), ex. "AAC estéreo".
        ?: f.takeIf { it.channelCount > 0 }?.let {
            InfoTecnica.formato(it.sampleMimeType, it.codecs) + " " + InfoTecnica.canais(it.channelCount, rotulosInfo)
        }
        ?: getString(R.string.vod_faixa)
    return listOfNotNull(idioma, f.label?.takeIf { it.isNotBlank() && it != idioma }).joinToString(" · ")
}

internal fun VodActivity.alternarDialogo() {
    val ligou = EfeitosSom.alternar(this, MixDialogo.PREF)
    avisoBreve(getString(if (ligou) R.string.vod_dialogo_ligado else R.string.vod_dialogo_desligado))
    refazerPlayer()
}

internal fun VodActivity.rotuloAtrasoAudio(ms: Int) = if (ms == 0) getString(R.string.vod_atraso_audio_zero)
    else getString(if (ms > 0) R.string.vod_atraso_audio_mais else R.string.vod_atraso_audio_menos, kotlin.math.abs(ms))

internal fun VodActivity.escolherAtrasoAudio(voltar: (() -> Unit)? = null) {
    val v = RenderizadoresPlayer.ATRASOS
    val atual = EfeitosSom.atrasoMs(this)
    val titulo = getString(R.string.vod_atraso_audio_titulo, EfeitosSom.caixaBluetooth(this) ?: getString(R.string.vod_atraso_audio_tv))
    Estilo.lista(this, titulo, v.map { rotuloAtrasoAudio(it) }, listOf(v.indexOf(atual).coerceAtLeast(0)), aoVoltar = voltar) { i ->
        if (v[i] == atual) return@lista
        EfeitosSom.gravarAtraso(this, v[i])
        refazerPlayer()
    }
}

/**
 * ▼ do player: Áudio e legenda (20/11/2026, "bonito, mas complicado de usar"). A lista de cima tem poucos itens, cada
 * um dizendo à direita o valor de agora; o resto fica uma lista abaixo. Regras do ✓ e das chaves em [PlayerMenu].
 */
internal fun VodActivity.escolherFaixas() {
    player ?: return
    PlayerMenu.abrir(this, getString(R.string.vod_faixas)) {
        val itens = ArrayList<PlayerMenu.Item>()
        itens += PlayerMenu.abre(getString(R.string.vod_audio), faixaEscolhida(C.TRACK_TYPE_AUDIO) ?: "") { menuAudio() }
        itens += PlayerMenu.abre(getString(R.string.vod_legenda), faixaEscolhida(C.TRACK_TYPE_TEXT) ?: getString(R.string.vod_segunda_desligada)) { menuLegenda() }
        itemVersao()?.let { itens += it }
        itens += PlayerMenu.abre(getString(R.string.pm_imagem_som), null) { menuImagemSom() }
        itens += PlayerMenu.abre(getString(R.string.pm_mais), null) { menuMais() }
        itens
    }
}

/** Nome da faixa de áudio ou de legenda que está tocando (null = nenhuma). */
internal fun VodActivity.faixaEscolhida(tipo: Int): String? {
    val p = player ?: return null
    for (g in p.currentTracks.groups) {
        if (g.type != tipo) continue
        for (i in 0 until g.length) if (g.isTrackSelected(i)) return nomeFaixa(g.getTrackFormat(i))
    }
    return null
}

/** A outra versão do filme ou do episódio (dublada/legendada): é outro arquivo, troca no mesmo ponto (18/11/2026). */
internal fun VodActivity.itemVersao(): PlayerMenu.Item? = outraVersao()?.let { (v, _) ->
    PlayerMenu.acao(getString(if (v == Idioma.Versao.LEGENDADA) R.string.pm_versao_legendada else R.string.pm_versao_dublada),
        getString(R.string.pm_versao_info)) { trocarVersao() }
}

/** Faixas de um tipo, uma por linha, com o ✓ na que está tocando. */
internal fun VodActivity.faixas(tipo: Int, aoEscolher: (androidx.media3.common.Format, androidx.media3.common.TrackGroup, Int) -> Unit): List<PlayerMenu.Item> {
    val p = player ?: return emptyList()
    val itens = ArrayList<PlayerMenu.Item>()
    for (grupo in p.currentTracks.groups) {
        if (grupo.type != tipo) continue
        for (i in 0 until grupo.length) {
            if (!grupo.isTrackSupported(i)) continue
            val f = grupo.getTrackFormat(i); val g = grupo.mediaTrackGroup; val indice = i
            itens += PlayerMenu.escolha(nomeFaixa(f), grupo.isTrackSelected(i)) { aoEscolher(f, g, indice) }
        }
    }
    return itens
}

internal fun VodActivity.usarFaixa(tipo: Int, g: androidx.media3.common.TrackGroup, indice: Int) {
    val p = player ?: return
    if (tipo == C.TRACK_TYPE_TEXT) { paramsAntesRepetir = null; repetindoAte = -1L }   // escolha da pessoa vence
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(tipo, false)
        .setOverrideForType(TrackSelectionOverride(g, indice)).build()
}

internal fun VodActivity.menuAudio(): Unit = PlayerMenu.abrir(this, getString(R.string.vod_audio), voltar = { escolherFaixas() }) {
    faixas(C.TRACK_TYPE_AUDIO) { f, g, i ->
        // Trocar o áudio na mão vira a escolha deste filme (ou da série toda): da próxima vez já abre assim.
        Idioma.prefDaEscolha(IdiomaPlayer.faixa(f), idiomaTv)?.let { pref ->
            prefIdioma = pref
            Fundo.rodar { IdiomaPlayer.lembrar(this, chaveIdioma, pref) }
        }
        usarFaixa(C.TRACK_TYPE_AUDIO, g, i)
    } + listOfNotNull(itemVersao())
}

internal fun VodActivity.menuLegenda(): Unit = PlayerMenu.abrir(this, getString(R.string.vod_legenda), voltar = { escolherFaixas() }) {
    val p = player
    val itens = ArrayList<PlayerMenu.Item>()
    // Passada na TV (12/11): sem legenda ligada, nada da lista aparecia marcado na parte da legenda.
    val comLegenda = legendaArquivo != null || p?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected } == true
    itens += PlayerMenu.escolha(getString(R.string.vod_segunda_desligada), !comLegenda) { desligarLegenda() }
    itens += faixas(C.TRACK_TYPE_TEXT) { f, g, i ->
        if (f.id != null && f.id == segunda.id) { segunda.id = null; legenda2.visibility = View.GONE; seletor?.atualizar() }
        // Faixa sem idioma: não há o que lembrar, mas "Desligada" deixa de valer (senão a faixa sumia ao refazer o player).
        val l = Idioma.normalizar(f.language)
        if (l != null || legendaRecusada) lembrarSerie { it.copy(legenda = l) }
        usarFaixa(C.TRACK_TYPE_TEXT, g, i)
    }
    // "O que ele disse?" (proposta C, etapa 1): volta 10 s com legenda só nesse trecho.
    if (!comLegenda && temLegendaNoArquivo()) itens += PlayerMenu.acao(getString(R.string.seg_repetir), getString(R.string.seg_repetir_info)) { repetirFala() }
    // Legenda da internet (OpenSubtitles, com a conta do dono).
    itens += PlayerMenu.acao(getString(R.string.legenda_buscar)) { buscarLegenda() }
    itens += PlayerMenu.abre(getString(R.string.pm_leg_ajustes), null) { menuAjustesLegenda() }
    itens
}

internal fun VodActivity.desligarLegenda() {
    val p = player ?: return
    paramsAntesRepetir = null; repetindoAte = -1L
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    lembrarSerie { it.copy(legenda = "") }
    // A baixada também sai: antes ela voltava na próxima vez que o filme abria (Sala, 17/11/2026). O "já tentei a
    // automática" fica, então ela não é baixada de novo sozinha; "Buscar legenda" continua trazendo outra.
    // A tradução em andamento para aqui (24/12/2026): ela só parava ao trocar de legenda ou fechar, e o próximo pedaço
    // ligava a legenda de novo. A marca "pela metade" sai junto: com ela, a próxima abertura traduziria outra vez.
    pararTraducao.set(true)
    val k = chave
    val tinha = legendaArquivo != null
    legendaArquivo = null; legendaTraduzida = false
    Fundo.rodar {
        synchronized(LegendaBaixar.TRAVA) {
            if (tinha || LegendaTraduzida.ehTraducao(this, k)) { LegendaTraduzida.esquecer(this, k); LegendaBaixar.apagar(this, k) }
        }
    }
}

internal fun VodActivity.temLegendaNoArquivo() = player?.currentTracks?.groups?.any { g ->
    g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSupported(it) } } == true

internal fun VodActivity.estiloLegenda() =
    EstiloLegenda.de(EfeitosSom.ligado(this, PlayerAcessivel.LEGENDA_FUNDO), EfeitosSom.ligado(this, PlayerAcessivel.LEGENDA_AMARELA))

internal fun VodActivity.rotuloPosicao() =
    getString(if (EfeitosSom.ligado(this, PlayerAcessivel.LEGENDA_ALTO)) R.string.elv_leg_em_cima else R.string.elv_leg_embaixo)

/** Como a legenda aparece e de onde vem quando falta (vale para todos os vídeos). */
internal fun VodActivity.menuAjustesLegenda() {
    val voltar = { menuAjustesLegenda() }
    PlayerMenu.abrir(this, getString(R.string.pm_leg_ajustes), voltar = { menuLegenda() }) {
        val p = player
        val prefs = getSharedPreferences(Prefs.PLAYER, android.content.Context.MODE_PRIVATE)
        val itens = ArrayList<PlayerMenu.Item>()
        itens += PlayerMenu.abre(getString(R.string.pm_leg_tamanho), rotuloTamanho(tamLegendaSp)) { escolherTamanhoLegenda(voltar) }
        // Elevação 6.5: três estilos prontos (as mesmas duas chaves de antes); cada OK passa para o próximo.
        itens += PlayerMenu.Item(getString(R.string.pm_leg_estilo), PlayerMenu.Tipo.CHAVE, nomeEstiloLegenda(estiloLegenda())) {
            val novo = EstiloLegenda.proximo(estiloLegenda())
            EfeitosSom.definir(this, PlayerAcessivel.LEGENDA_FUNDO, novo.fundoPreto)
            EfeitosSom.definir(this, PlayerAcessivel.LEGENDA_AMARELA, novo.amarela)
            pintarLegenda()
        }
        itens += PlayerMenu.Item(getString(R.string.pm_leg_posicao), PlayerMenu.Tipo.CHAVE, rotuloPosicao()) {
            EfeitosSom.alternar(this, PlayerAcessivel.LEGENDA_ALTO); pintarLegenda()
        }
        if (legendaArquivo != null)
            itens += PlayerMenu.abre(getString(R.string.pm_leg_atraso), rotuloAtraso(atrasoLegenda)) { escolherAtraso(voltar) }
        // Ideia 6: segunda legenda (em cima). Só aparece se houver outra faixa de texto para mostrar.
        if (p != null && p.currentTracks.groups.any { g -> (0 until g.length).any { SegundaLegenda.aceita(g.getTrackFormat(it)) } })
            itens += PlayerMenu.abre(getString(R.string.vod_segunda_opcao), nomeSegunda()) { escolherSegunda(voltar) }
        val auto = prefs.getBoolean(VodActivity.LEGENDA_AUTO, true)
        itens += PlayerMenu.chave(this, getString(R.string.pm_leg_auto), auto) {
            prefs.edit().putBoolean(VodActivity.LEGENDA_AUTO, !auto).apply()
        }
        if (LegendaTraduzida.suporta(idiomaTv)) {
            val trad = prefs.getBoolean(VodActivity.LEGENDA_TRADUZIR, true)
            itens += PlayerMenu.chave(this, getString(R.string.pm_leg_traduzir), trad) {
                prefs.edit().putBoolean(VodActivity.LEGENDA_TRADUZIR, !trad).apply()
                if (trad) pararTraducao.set(true)
            }
        }
        itens
    }
}

/** Velocidade, imagem e os ajustes de som (para quem ouve pior, caixas de som, Bluetooth). */
internal fun VodActivity.menuImagemSom() {
    val voltar = { menuImagemSom() }
    PlayerMenu.abrir(this, getString(R.string.pm_imagem_som), voltar = { escolherFaixas() }) {
        val p = player
        val itens = ArrayList<PlayerMenu.Item>()
        // 11/11/2026 (visto no 1 Play): velocidade e proporção da imagem, no mesmo ▼ para não criar outra tecla
        if (p != null) itens += PlayerMenu.abre(getString(R.string.pm_velocidade), PlayerImagem.rotuloVelocidade(p.playbackParameters.speed)) { escolherVelocidade(voltar) }
        itens += PlayerMenu.abre(getString(R.string.pm_proporcao), PlayerImagem.rotulo(this, modoImagem)) { escolherImagem(voltar) }
        // Para quem enxerga e ouve pior (14/11/2026): valem para todos os vídeos e canais.
        if (EfeitosSom.disponivel()) {
            itens += PlayerMenu.chave(this, getString(R.string.acess_volume), EfeitosSom.volumeIgual(this)) { alternarSom(PlayerAcessivel.VOLUME_IGUAL) }
            itens += PlayerMenu.chave(this, getString(R.string.acess_voz), EfeitosSom.vozClara(this)) { alternarSom(PlayerAcessivel.VOZ_CLARA) }
        }
        // Ideia 2: diálogo mais alto (5.1/7.1 tocando em 2 caixas). Ideia 4: atraso do áudio, um por saída de som.
        if (FfNativo.disponivel) itens += PlayerMenu.chave(this, getString(R.string.vod_dialogo_opcao), EfeitosSom.dialogoAlto(this)) { alternarDialogo() }
        itens += PlayerMenu.abre(getString(R.string.pm_atraso_audio), rotuloAtrasoAudio(EfeitosSom.atrasoMs(this))) { escolherAtrasoAudio(voltar) }
        itens += PlayerMenu.chave(this, getString(R.string.pm_quadros), TaxaQuadros.ligada(this)) {
            val ligou = TaxaQuadros.alternar(this)
            if (ligou) player?.videoFormat?.frameRate?.takeIf { it > 0f }?.let { TaxaQuadros.aplicar(this, it) } else TaxaQuadros.soltar(this)
        }
        itens += PlayerMenu.abre(getString(R.string.fone_menu), getString(if (SomNoFone.ligado) R.string.pm_ligado else R.string.pm_desligado)) { SomNoFone.janela(this) }
        itens
    }
}

/** O que não é áudio, legenda nem imagem: capítulos, elenco, abertura, desligar no fim, outras TVs. */
internal fun VodActivity.menuMais(): Unit = PlayerMenu.abrir(this, getString(R.string.pm_mais), voltar = { escolherFaixas() }) {
    val p = player
    val itens = ArrayList<PlayerMenu.Item>()
    // Ideia 5: capítulos do arquivo (MKV, MP4, WMV). ⏭ ⏮ do controle também pulam entre eles.
    if (capitulos.size >= 2) itens += PlayerMenu.abre(getString(R.string.vod_capitulos_opcao, capitulos.size), null) { escolherCapitulo({ menuMais() }) }
    // Ideia 84 "Quem é esse ator?": o elenco por cima do vídeo (pausa; volta com VOLTAR).
    if (p != null) buscaLegenda().tmdb?.takeIf { ElencoActivity.disponivel(it) }?.let { id ->
        itens += PlayerMenu.acao(getString(R.string.elenco_opcao_player)) {
            p.pause(); ElencoActivity.abrir(this, id, serie, intent.getStringExtra(VodActivity.EXTRA_TITULO).orEmpty().substringBefore(" · "))
        }
    }
    // Arquivo de pasta da rede/pendrive: segue no Chromecast de outra TV, no mesmo ponto, com a legenda ao lado.
    if (p != null && podeTransmitir()) {
        val d = br.paulo.tvlauncher.network.CastToTv.destino
        itens += PlayerMenu.acao(if (br.paulo.tvlauncher.network.CastToTv.transmitindo && d != null) getString(R.string.cast_parar, d.name) else getString(R.string.cast_menu)) { transmitirParaTv() }
    }
    itens += PlayerMenu.chave(this, getString(R.string.vod_desligar_ao_fim), desligarAoFim) { desligarAoFim = !desligarAoFim }
    // Ideia 8: informações técnicas por cima do vídeo.
    itens += PlayerMenu.chave(this, getString(R.string.vod_info_opcao), EfeitosSom.ligado(this, InfoTecnica.PREF)) { alternarInfo() }
    // Ideia 24: marcar a abertura da série (vale para os próximos episódios). Só em episódio com a chave da série.
    if (serie && p != null) {
        val agora = relogio(p.currentPosition)
        itens += PlayerMenu.acao(getString(R.string.abertura_marcar_inicio, agora)) { marcarAbertura(inicio = true) }
        itens += PlayerMenu.acao(getString(R.string.abertura_marcar_fim, agora)) { marcarAbertura(inicio = false) }
        if (abertura != null) itens += PlayerMenu.acao(getString(R.string.abertura_apagar)) { apagarAbertura() }
    }
    if (BetweenTvs.on(this) && p != null) {
        val titulo = intent.getStringExtra(VodActivity.EXTRA_TITULO).orEmpty()
        itens += PlayerMenu.acao(getString(R.string.junto_menu)) { junto?.menu(titulo, BetweenTvs.forTogether(this)) }
        itens += PlayerMenu.acao(getString(R.string.cont_menu)) {
            junto?.enviarPara(titulo, BetweenTvs.forTogether(this), p.currentPosition, intent.getStringExtra(VodActivity.EXTRA_URL))
        }
    }
    itens
}

internal fun VodActivity.outraVersao(): Pair<Idioma.Versao, String>? {
    val id = intent.getStringExtra(VodActivity.EXTRA_ALT_ID)?.takeIf { it.isNotEmpty() } ?: return null
    val v = intent.getStringExtra(VodActivity.EXTRA_ALT_VERSAO)?.let { n -> Idioma.Versao.entries.firstOrNull { it.name == n } } ?: return null
    if (v == Idioma.Versao.DESCONHECIDA) return null
    return v to id
}

/** Abre a outra versão no mesmo ponto e fecha esta. A escolha vira a preferência deste filme (as duas chaves). */
internal fun VodActivity.trocarVersao() {
    val (v, altId) = outraVersao() ?: return
    val p = player ?: return
    val pos = p.currentPosition
    // A posição vai junto para a outra versão e sai desta (debug 20/11/2026): antes ficava nas duas, a grade e o
    // Continuar mostravam o mesmo filme duas vezes e retomar pela versão velha voltava ao ponto antigo.
    val altFonte = intent.getStringExtra(VodActivity.EXTRA_ALT_FONTE).orEmpty()
    val tipo = intent.getStringExtra(VodActivity.EXTRA_TIPO) ?: VodActivity.TIPO_FILME
    val chaveVelha = chave
    if (VodActivity.chave(tipo, altFonte, altId) != chaveVelha) {
        saiuPelaTroca = true
        val nova = Posicao(pos, p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L, System.currentTimeMillis())
        val chaveNova = VodActivity.chave(tipo, altFonte, altId)
        Fundo.rodar("trocar-versao-posicao") {
            PlayerArmazem.definirPosicao(this, chaveVelha, null)
            if (pos > 0) PlayerArmazem.definirPosicao(this, chaveNova, nova)
        }
    } else salvar()
    val pref = if (v == Idioma.Versao.LEGENDADA) Idioma.Pref.ORIGINAL else Idioma.Pref.DUBLADO
    // Episódio: só a chave da série (uma por episódio trocado enchia o limite de 500 e expulsava escolhas reais).
    val chaves = if (tipo == VodActivity.TIPO_EPISODIO) listOf(chaveIdioma) else listOf(chaveIdioma, VodActivity.chave(tipo, altFonte, altId)).distinct()
    Fundo.rodar("trocar-versao") { chaves.forEach { IdiomaPlayer.lembrar(this, it, pref) } }
    val atual = intent.getStringExtra(VodActivity.EXTRA_LEG_VERSAO)?.let { n -> Idioma.Versao.entries.firstOrNull { it.name == n } } ?: Idioma.Versao.DESCONHECIDA
    val nova = Intent(intent)
        .putExtra(VodActivity.EXTRA_FONTE, altFonte).putExtra(VodActivity.EXTRA_ID, altId)
        .putExtra(VodActivity.EXTRA_EXT, intent.getStringExtra(VodActivity.EXTRA_ALT_EXT).orEmpty())
        .putExtra(VodActivity.EXTRA_TITULO, intent.getStringExtra(VodActivity.EXTRA_ALT_TITULO).orEmpty())
        .putExtra(VodActivity.EXTRA_LEG_VERSAO, v.name)
        .putExtra("inicio_ms", pos).putExtra(TvScreens.VOD_EXTRA_FROM_START, false)
        .putExtra(VodActivity.EXTRA_ALT_FONTE, intent.getStringExtra(VodActivity.EXTRA_FONTE).orEmpty()).putExtra(VodActivity.EXTRA_ALT_ID, intent.getStringExtra(VodActivity.EXTRA_ID).orEmpty())
        .putExtra(VodActivity.EXTRA_ALT_EXT, intent.getStringExtra(VodActivity.EXTRA_EXT).orEmpty())
        .putExtra(VodActivity.EXTRA_ALT_TITULO, intent.getStringExtra(VodActivity.EXTRA_TITULO).orEmpty()).putExtra(VodActivity.EXTRA_ALT_VERSAO, atual.name)
    if (tipo == VodActivity.TIPO_EPISODIO) {
        // Episódio: a chave de idioma é a da série (a escolha vale para os próximos), e o "terminou" desta nova
        // VodActivity tem de chegar à SeriesActivity para o próximo episódio seguir.
        nova.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT)
    } else nova.removeExtra(VodActivity.EXTRA_IDIOMA)   // filme: a chave de idioma é a do próprio arquivo
    startActivity(nova)
    finish()
}
