package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.alarm.Aniversarios
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.home.HomeCardsTv
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.home.atualizarIlha
import br.paulo.tvlauncher.player.ContaIptv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.home.IlhaCanal
import br.paulo.tvlauncher.home.programasDeAgora
import br.paulo.tvlauncher.home.ultimoLiberado
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.settings.Extras
import java.util.Locale
import br.paulo.tvlauncher.listen.TocandoAgoraTv

/*
 * As pílulas da HOME (avisos, vencimento, cartões, tocando agora, aniversário, jogo, alarme) que saíram da MainActivity
 * (Refatoração G, frente A, passo 2, 02/12/2026). As views e o estado continuam na activity.
 */

private const val TAG_PILULAS = "TvLauncher.Pilulas"

/**
 * Pílula que não deu para montar: o resultado segue igual (some a pílula), mas o motivo vai para o log. Antes o
 * getOrNull() engolia o erro e "sem aviso de vencimento" era igual a "não consegui ler o vencimento" (achado no #2199).
 */
internal fun <T> Result<T>.logarPilula(nome: String): Result<T> =
    logFailure(TAG_PILULAS, "pílula $nome")   // só o tipo do erro: a mensagem pode trazer o conteúdo lido

/** Pílula de vidro do topo: o componente padrão do sistema de design (Estilo.pilula), com o foco padrão. */
internal fun MainActivity.pilula(icone: android.graphics.drawable.Drawable? = null, vidro: Boolean = true): LinearLayout =
    Estilo.pilula(this, icone, vidro = vidro)

/** A cápsula dos avisos só aparece com pelo menos um deles (vazia, sobrava uma bolha de vidro sem nada). */
internal fun MainActivity.atualizarAvisos() {
    val algum = (0 until pilulas.avisos.childCount).any { pilulas.avisos.getChildAt(it).visibility == View.VISIBLE }
    pilulas.avisos.visibility = if (algum) View.VISIBLE else View.GONE
}

/** Lê o vencimento das listas fora da tela (decifra as contas) e mostra/esconde a pílula. */
internal fun MainActivity.atualizarPilulaVencimento() {
    // A conta existe? é um arquivo: perguntado no fundo, como o resto (DiscoNaTelaTest, 04/12/2026; antes, a cada onResume na tela).
    Fundo.rodar {
        val texto = if (!PlayerArmazem.temContas(this)) null else runCatching { ContaIptv.avisoVencimento(PlayerArmazem.vencimentos(this), System.currentTimeMillis(),
            t = ContaIptv.Textos(venceHoje = getString(R.string.cl_ci_vence_hoje), venceuCurto = getString(R.string.ci_venceu),
                venceAmanha = getString(R.string.ci_vence_amanha), venceEmDias = { d -> getString(R.string.ci_vence_em, d) })) }.logarPilula("vencimento").getOrNull()
        ui.post {
            if (isDestroyed) return@post
            if (texto == null) { if (pilulas.vencimento.hasFocus()) focoPadrao(); pilulas.vencimento.visibility = View.GONE }
            else { pilulas.txtVencimento.text = texto; pilulas.vencimento.visibility = View.VISIBLE }
            atualizarAvisos()
        }
    }
}

/**
 * As pílulas dos cartões próprios: lê o guardado (rápido) e mostra; depois, fora da tela, busca a cotação e testa os
 * serviços (cada um tem o seu intervalo) e, se algo mudou, mostra de novo.
 */
internal fun MainActivity.atualizarPilulasCartoes(buscar: Boolean = false) {
    Fundo.rodar("cartoes") {
        if (buscar) {
            val mudou = runCatching { HomeCardsTv.atualizarCotacoes(this) }.logarPilula("cotações").getOrDefault(false) or
                runCatching { HomeCardsTv.testarServicos(this) }.logarPilula("serviços").getOrDefault(false)
            if (mudou) ui.post { if (!isDestroyed) atualizarPilulasCartoes() }
            runCatching { HomeCardsTv.avisarLembretes(this) }.logarPilula("avisar lembretes")
        }
        val cotacao = runCatching { HomeCardsTv.textoCotacao(this) }.logarPilula("cotação").getOrNull()
        val lembretes = runCatching { HomeCardsTv.textosLembretes(this) }.logarPilula("lembretes").getOrDefault(emptyList())
        val contagem = runCatching { HomeCardsTv.textoContagem(this) }.logarPilula("contagem").getOrNull()
        val servico = runCatching { HomeCardsTv.textoServicoFora(this) }.logarPilula("serviço fora").getOrNull()
        val jogo = runCatching { if (Extras.ligado(this, Extras.Chave.CARTAO_PLACAR)) LembretesTv.proximoJogo(this) else null }.logarPilula("jogo (cartão)").getOrNull()
        ui.post {
            if (isDestroyed) return@post
            pilulas.cortadas.clear()   // de novo com todos; o ajuste da barra (esquerda) corta o que não couber
            fun mostrar(p: LinearLayout, t: TextView, texto: String?) {
                if (texto == null) { if (p.hasFocus()) focoPadrao(); p.visibility = View.GONE }
                else { t.text = texto; p.visibility = View.VISIBLE }
            }
            mostrar(pilulas.cotacao, pilulas.txtCotacao, cotacao)
            mostrar(pilulas.lembreteCasa, pilulas.txtLembreteCasa, lembretes.firstOrNull()?.let { it + if (lembretes.size > 1) "  +${lembretes.size - 1}" else "" })
            mostrar(pilulas.contagem, pilulas.txtContagem, contagem)
            mostrar(pilulas.servico, pilulas.txtServico, servico)
            atualizarAvisos()
            atualizarIlha()
            if (jogo != extrasCruz.jogo) { extrasCruz.jogo = jogo; atualizarCruz() }
        }
    }
}

internal fun MainActivity.mostrarTocando(p: TocandoAgoraTv.Pilula?, icone: android.graphics.drawable.Drawable?) {
    ui.removeCallbacks(tarefasPilulas.tocando)
    // Plugin de fundo que pediu "tocando agora" (24/11/2026): título e artista, nada mais (nem o pacote).
    (fundo as? br.paulo.tvlauncher.screensaver.WallpaperPluginView)?.tocando(p?.tocando == true, p?.titulo, p?.subtitulo)
    val ouvindo = p?.takeIf { it.nosso && it.tocando }?.let { it.tipoNosso.ifEmpty { "radio" } to it.titulo }
    if (ouvindo != tocando.ouvindoCruz) {
        tocando.ouvindoCruz = ouvindo; atualizarCruz()
        // "Por último" do cartão Rádio: continuarCruz.radio só era relido ao voltar para a HOME, então zapear pela pílula (ou
        // tocar de qualquer outro lugar com a HOME na frente) deixava a estação ANTERIOR no texto. Relê o ultima_radio.json,
        // que o OuvirServico (outro processo) grava logo depois de tocar: 1 s de espera para a gravação chegar.
        if (cruz != null) ui.postDelayed({ if (!isDestroyed) filaContinuar.execute { lerContinuarCruz(); ui.post { if (!isDestroyed) atualizarCruz() } } }, 1_000)
    }
    if (p == null) {
        if (tocando.pilula.hasFocus()) focoPadrao()   // o foco não pode ficar numa pílula invisível
        tocando.capsula.visibility = View.GONE
        tocando.barras.tocando = false
        tocando.pacote = null; tocando.capaDe = null; tocando.capa.setImageDrawable(null); tocando.nosso = false
        return
    }
    tocando.pacote = p.pacote
    tocando.nosso = p.nosso; tocando.tipoNosso = p.tipoNosso
    tocando.titulo.text = p.titulo
    tocando.sub.text = p.subtitulo
    tocando.barras.tocando = p.tocando
    val de = p.pacote + "\u0000" + p.titulo + (if (p.capa != null) "" else "\u0000icone")
    if (de != tocando.capaDe) {
        tocando.capaDe = de
        if (p.capa != null) tocando.capa.setImageBitmap(p.capa) else tocando.capa.setImageDrawable(icone)
    }
    // Pausada, o leitor de tela diz "Pausado", não "Tocando agora" (caça 03/12/2026: as barras paravam, a fala não).
    tocando.pilula.contentDescription = getString(if (p.tocando) R.string.l75_pilula else R.string.l75_pilula_paused, p.titulo, p.subtitulo)
    tocando.capsula.visibility = View.VISIBLE
    // Pausada: some sozinha depois do prazo. A nossa rádio: confere também tocando (se o ":player" cair, não há aviso).
    // Só com a HOME na frente: por trás de um app não há pílula para conferir, e o onResume confere de novo.
    if ((!p.tocando || p.nosso) && homeNaFrente) ui.postDelayed(tarefasPilulas.tocando, 60_000)
    atualizarIlha()   // pausar/continuar não muda o tamanho de nada: a Ilha não veria pela arrumação da tela
}

/** Ideia 93: aniversário hoje ou amanhã (lista da TV). Mais de um: o primeiro e "+N". */
internal fun MainActivity.atualizarPilulaAniversario() {
    Fundo.rodar {
        val textos = runCatching { Aniversarios.textos(this) }.logarPilula("aniversário").getOrDefault(emptyList())
        ui.post {
            if (isDestroyed) return@post
            if (textos.isEmpty()) { if (pilulas.aniversario.hasFocus()) focoPadrao(); pilulas.aniversario.visibility = View.GONE }
            else {
                pilulas.txtAniversario.text = "\uD83C\uDF82 " + textos.first() + if (textos.size > 1) "  +${textos.size - 1}" else ""
                pilulas.aniversario.visibility = View.VISIBLE
            }
            atualizarAvisos()
        }
    }
}

/** Ideia 12: lê os lembretes fora da tela e mostra/esconde a pílula do próximo jogo do "Meu time" (LembretesTv). */
internal fun MainActivity.atualizarPilulaJogo() {
    Fundo.rodar {
        val texto = runCatching { LembretesTv.proximoJogo(this) }.logarPilula("jogo").getOrNull()
        ui.post {
            if (isDestroyed) return@post
            if (texto == null) { if (pilulas.jogo.hasFocus()) focoPadrao(); pilulas.jogo.visibility = View.GONE }
            else { pilulas.txtJogo.text = texto; pilulas.jogo.visibility = View.VISIBLE }
            atualizarAvisos()
        }
    }
}

/** O próximo despertador na pílula: "hoje 18:30", "amanhã 6:30" ou "sáb 7:00". Sem alarme, a pílula some. */
internal fun MainActivity.atualizarPilulaAlarme() {
    val prox = runCatching { Despertador.proximo(this) }.logarPilula("alarme").getOrNull()
    if (prox == null) { alarmeEm = null; if (pilulas.alarme.hasFocus()) focoPadrao(); pilulas.alarme.visibility = View.GONE; atualizarAvisos(); return }
    val quando = java.util.Calendar.getInstance().apply { timeInMillis = prox.second }
    val hoje = java.util.Calendar.getInstance()
    val dias = ((java.time.LocalDate.of(quando.get(java.util.Calendar.YEAR), quando.get(java.util.Calendar.MONTH) + 1, quando.get(java.util.Calendar.DAY_OF_MONTH)).toEpochDay()) -
        java.time.LocalDate.of(hoje.get(java.util.Calendar.YEAR), hoje.get(java.util.Calendar.MONTH) + 1, hoje.get(java.util.Calendar.DAY_OF_MONTH)).toEpochDay())
    val hora = TimeText.clock(prox.second)   // segue o 12/24 h do relógio (caça 02/12)
    val dia = when (dias) {
        0L -> getString(R.string.home_alarme_hoje)
        1L -> getString(R.string.home_alarme_amanha)
        else -> java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(prox.second)).trimEnd('.')
    }
    alarmeEm = prox.second
    pilulas.txtAlarme.text = "$dia $hora"
    pilulas.alarme.visibility = View.VISIBLE
    atualizarAvisos()
}

/**
 * "Voltar para <canal>" (IlhaCanal, 15/12/2026): saiu do player com BACK há menos de 2 min, a ilha oferece a volta num
 * toque. Segue o interruptor da ilha útil e as mesmas regras do Continuar (canal oculto ou bloqueado não aparece).
 */
internal fun MainActivity.atualizarPilulaVoltar() {
    Fundo.rodar {
        val texto = try { textoVoltar() } catch (e: Exception) { Log.w("TvLauncher.Pilulas", "pílula Voltar falhou: ${e::class.java.simpleName}"); null }
        ui.post {
            if (isDestroyed) return@post
            if (texto == null) { if (pilulas.voltar.hasFocus()) focoPadrao(); pilulas.voltar.visibility = View.GONE }
            else { pilulas.txtVoltar.text = texto; pilulas.voltar.visibility = View.VISIBLE }
            atualizarAvisos()
        }
    }
}

private fun MainActivity.textoVoltar(): String? {
    val (id, em) = PlayerArmazem.saida(this) ?: return null
    // Com saída marcada, diz no log por que a pílula não aparece (prova na Sala, 15/12/2026: sem isso não dá para saber
    // se faltou a marca, o último canal, a janela de 2 min, o interruptor ou o controle dos pais). Só ids, sem nomes.
    fun nao(motivo: String): String? { Log.i("TvLauncher.Pilulas", "voltar: nao ($motivo, ha ${System.currentTimeMillis() - em} ms)"); return null }
    // Sem interruptor (15/12/2026): a volta é só da sessão atual (2 min depois de sair do player, só o canal que a pessoa
    // acabou de ver). Ligá-la ao "Quanto falta no protetor de tela" a escondia de quem desligou uma opção do descanso.
    val u = PlayerArmazem.ultimo(this) ?: return nao("sem ultimo canal")
    if (!IlhaCanal.voltaValida(id, em, u.id, System.currentTimeMillis())) return nao(if (id != u.id) "saida de outro canal" else "fora da janela")
    if (!ultimoLiberado(u)) return nao("canal oculto ou bloqueado")
    val agora = System.currentTimeMillis()
    val prog = programasDeAgora(u).programas.firstOrNull { it.inicio <= agora && agora < it.fim }?.titulo?.takeIf { it.isNotBlank() }
    return if (prog == null) getString(R.string.ilha_voltar_canal, u.nome)
    else getString(R.string.ilha_voltar_canal_prog, u.nome, prog)
}

/** OK na pílula: abre o último canal (o player já sabe qual) e apaga a marca, para a pílula não voltar. */
internal fun MainActivity.voltarAoCanal() {
    if (pilulas.voltar.hasFocus()) focoPadrao()
    pilulas.voltar.visibility = View.GONE
    atualizarAvisos()
    Fundo.rodar { runCatching { PlayerArmazem.limparSaida(this) } }
    abrirTv()
}

/**
 * "Começa em X min · <programa> · <canal>" (IlhaCanal, proposta D): 10 min antes de um programa de canal favorito ou
 * dos mais vistos, uma vez por programa. Lê só o guia em cache (nunca baixa). Segue o interruptor da ilha útil.
 */
internal fun MainActivity.atualizarPilulaComeca() {
    Fundo.rodar {
        val achado = try { avisoComeca() } catch (e: Exception) { Log.w("TvLauncher.Pilulas", "pílula Começa falhou: ${e::class.java.simpleName}"); null }
        ui.post {
            if (isDestroyed) return@post
            if (achado == null) {
                pilulas.comecaCanal = null; pilulas.comecaChave = null
                if (pilulas.comeca.hasFocus()) focoPadrao(); pilulas.comeca.visibility = View.GONE
            } else {
                val (aviso, texto) = achado
                pilulas.comecaCanal = aviso.canal.id; pilulas.comecaChave = aviso.chave
                pilulas.txtComeca.text = texto; pilulas.comeca.visibility = View.VISIBLE
            }
            atualizarAvisos()
        }
    }
}

private fun MainActivity.prefsIlhaCanal() = getSharedPreferences("ilha_canal", android.content.Context.MODE_PRIVATE)

private fun MainActivity.avisoComeca(): Pair<IlhaCanal.Aviso, String>? {
    if (!SleepingHome.islandOption(this, SleepingHome.KEY_ISLAND_COUNTDOWN)) return null
    if (!PlayerArmazem.temContas(this)) return null
    val favoritos = PlayerArmazem.favoritos(this)
    val recentes = PlayerArmazem.recentes(this)
    if (favoritos.isEmpty() && recentes.isEmpty()) return null
    val canais = PlayerCarga.canaisDoCache(this)
    val ocultas = PlayerFiltro.ocultasEfetivas(canais, PlayerArmazem.gruposEscondidos(this), PlayerArmazem.gruposLiberados(this))
    val cands = IlhaCanal.candidatos(canais, favoritos, recentes, ocultas, PlayerArmazem.parental(this))
    if (cands.isEmpty()) return null
    val agora = System.currentTimeMillis()
    val guia = PlayerCarga.guiaDoCache(this, cands.map { it.guiaId }.toSet())
    val dispensados = prefsIlhaCanal().getStringSet("dispensados", emptySet()).orEmpty()
    val aviso = IlhaCanal.proximoAviso(cands, { guia.proximos(it.guiaId, agora, 3) }, agora, dispensados) ?: return null
    val texto = getString(R.string.ilha_comeca, IlhaCanal.minutosFaltam(aviso.programa.inicio, agora), aviso.programa.titulo, aviso.canal.nome)
    return aviso to texto
}

/** OK na pílula: abre o canal do programa e não avisa de novo do mesmo programa. */
internal fun MainActivity.abrirCanalQueComeca() {
    val id = pilulas.comecaCanal ?: return
    val chave = pilulas.comecaChave
    if (pilulas.comeca.hasFocus()) focoPadrao()
    pilulas.comeca.visibility = View.GONE
    atualizarAvisos()
    if (chave != null) Fundo.rodar {
        val p = prefsIlhaCanal()
        p.edit().putStringSet("dispensados", IlhaCanal.dispensar(p.getStringSet("dispensados", emptySet()).orEmpty(), chave, System.currentTimeMillis())).apply()
    }
    try { startActivity(android.content.Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_CANAL, id)) }
    catch (e: Exception) { android.util.Log.w("TvLauncher.Player", "não abriu o player: ${e.javaClass.simpleName}") }
}
