package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.resources.R
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.PlaybackException
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.observer.Falhas
import br.paulo.tvlauncher.observer.FalhasTv
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.PausaAoVivo
import br.paulo.tvlauncher.player.PlayerAcessivel
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerBar
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerLista
import br.paulo.tvlauncher.player.PlayerLogos
import br.paulo.tvlauncher.player.QualidadeTv
import br.paulo.tvlauncher.settings.Fontes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvDeVolta
import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.TimeText

/** A TV ao vivo por dentro: carregar a lista de canais, a faixa de informação do canal e o aviso de falha (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da PlayerActivity, no mesmo pacote. */

internal fun PlayerActivity.carregar() {
    recarregandoGuia = true   // o guia já vem logo abaixo: a troca de canal não dispara outro download junto
    Fundo.rodar {
        // Quem espera é a pessoa olhando "Carregando os canais…": o Fundo.rodar põe a thread em prioridade de segundo
        // plano, e na TV de 4 núcleos fracos ela só roda quando a thread da tela (montando o player) dá folga. #1595:
        // ~1,3 s da abertura a frio sem dono nos logs. Volta ao normal só nesta tarefa (o Fundo põe de novo a cada uma).
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT) }
        val t0 = android.os.SystemClock.elapsedRealtime()
        // Abre com a lista do cache mesmo vencida e atualiza depois, em segundo plano (#1595: baixar parava a abertura por segundos).
        val vencida = PlayerCarga.listaVencida(this)
        val lidos = PlayerCarga.canais(this, aceitarVencida = true)   // "lidos", não "lista": lista é a tela de canais
        android.util.Log.i("TvLauncher.Player", "carregar: ${lidos.size} canais em ${android.os.SystemClock.elapsedRealtime() - t0} ms")   // #1595: onde vai a espera do "Carregando os canais…"
        PlayerArmazem.migrarIdsAntigos(this, lidos)   // player-8: favoritos com a URL como id viram o id estável
        val perfil = Perfil.chaveDados(this)
        val fav = PlayerArmazem.favoritos(this)
        val rec = PlayerArmazem.recentes(this)
        val cat = PlayerArmazem.categoria(this) ?: PlayerLista.TODOS
        val esc = PlayerArmazem.gruposEscondidos(this)
        val lib = PlayerArmazem.gruposLiberados(this)
        val par = PlayerArmazem.parental(this)
        val ultimo = PlayerArmazem.ultimoCanal(this)   // lido aqui, fora da tela (DiscoNasTelasTest, 04/12/2026)
        val t1 = android.os.SystemClock.elapsedRealtime()
        tela.post {
            val t2 = android.os.SystemClock.elapsedRealtime()
            android.util.Log.i("TvLauncher.Player", "abrir: preparo ${t1 - t0} ms, fila da tela ${t2 - t1} ms")
            if (isDestroyed) return@post
            canais = lidos
            favoritos = fav; perfilCarregado = perfil; recentes = rec
            // Modo simples: abre sempre em Favoritos (sem eles, Recentes), e o ▲▼ zapeia só por ali.
            categoria = if (simples) PlayerAcessivel.entradaSimples(listOf(PlayerLista.FAVORITOS to fav.size, PlayerLista.RECENTES to rec.size), PlayerLista.TODOS) else cat
             escondidos = esc; liberados = lib; parental = par
            refiltrar()
            if (visiveis.isEmpty()) { mostrarAviso(getString(R.string.player_sem_canais)); return@post }
            // Canais lidos: some o "Carregando os canais…" (13/11/2026, visto na Sala: ficava na tela por minutos em
            // cima da lista quando o canal não chegava a tocar). Se o canal demorar, o aviso dele aparece em 1,5 s.
            esconderAviso()
            // Abre no último canal só se ele ainda passa no filtro (um canal de categoria oculta não abre sem PIN).
            // Canal pedido de fora que não pode tocar: avisa em vez de cair em outro canal.
            val externo = intent.getStringExtra(PlayerActivity.EXTRA_CANAL)?.ifEmpty { null }
            if (externo != null) { if (!tocarPedido(externo)) mostrarAviso(getString(R.string.player_bloqueado)); return@post }
            val pedido = (Gravacoes.atual?.canalId ?: ultimo)?.let { familias.representante(it) }   // gravando: abre no que grava
            sintonizar(visiveis.firstOrNull { it.id == pedido } ?: visiveis.first(), guardarAnterior = false)
            juntoPendente?.let { juntoPendente = null; juntoCanal(it) }
        }
        // O guia vem depois: pode levar alguns segundos (arquivo grande) e o canal já está tocando.
        // Enquanto isso vale o guia guardado: antes a tela dizia "Sem guia de programação" até o download acabar.
        val guardado = runCatching { PlayerCarga.guiaGuardado(this) }.getOrNull() ?: Guia(emptyList())
        tela.post { if (!isDestroyed) usarGuia(guardado) }
        val g = PlayerCarga.guia(this, lidos)
        val falhou = PlayerCarga.guiaNaoCarregou(this, g)
        tela.post { recarregandoGuia = false; if (!isDestroyed) usarGuia(g, falhou); esperarInternetSeFalhou() }
        // Lista vencida: baixa a nova agora que o canal já toca; só troca se algo mudou (mesmos ids na mesma ordem = nada a fazer).
        if (vencida) {
            val novos = PlayerCarga.canais(this)
            if (novos.map { it.id } != lidos.map { it.id }) tela.post { if (!isDestroyed) { canais = novos; refiltrar() } }
        }
    }
}

internal fun PlayerActivity.avisarFalha(c: Canal, erro: PlaybackException) {
    if (falhaAvisadaEm == c.id || Gravacoes.atual != null) return
    falhaAvisadaEm = c.id
    var x: Throwable? = erro
    var codigo: Int? = null
    while (x != null && codigo == null) { codigo = (x as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode; x = x.cause }
    Fundo.rodar("falha-canal") {
        val agora = System.currentTimeMillis()
        val v = runCatching { PlayerArmazem.vencimentos(this) }.getOrDefault(emptyList())
        val vencida = v.isNotEmpty() && v.all { it.second * 1000 < agora }
        // 403 com a conta em ordem (ativa, no prazo, tela livre) é recusa do provedor, não lista vencida (1 pergunta, só no 403).
        val contaEmOrdem = if (codigo == 403 && !vencida) runCatching {
            TvDeVolta.origem(emCurso(c).url)?.let { o ->
                PlayerCarga.situacaoDaConta(o.conta)?.let { s -> Xtream.motivoSemSinal(s, agora / 1000) == null }
            }
        }.getOrNull() else null
        val tipo = Falhas.doPlayer(codigo, vencida, contaEmOrdem)
        tela.post {
            if (isDestroyed || atual?.id != c.id) return@post
            caixaFalha = FalhasTv.mostrar(this, tipo) { abrirLista() }
        }
    }
}

internal fun PlayerActivity.montarInfo(): View {
    // B9 (20/11/2026): a mesma peça dos filmes e séries (PlayerBar). Aqui entram número e logo do canal no começo da
    // linha e, à direita, "● AO VIVO" (vermelho, como na HOME) e "faltam X min · hora".
    val b = PlayerBar.montar(this, "")
    info = b.raiz.apply { visibility = View.GONE }
    val linha = b.linha
    infoNumero = TextView(this).apply {
        textSize = 22f; typeface = Fontes.nunito(600); setTextColor(Estilo.FUNDO); gravity = Gravity.CENTER
        background = Estilo.fundo(context, ambar, Estilo.RAIO_PEQUENO)
        // Largura conforme o número: canal 1655 quebrava em "165 / 5" na caixa fixa de 48 dp (visto na Sala, 14/11/2026).
        maxLines = 1; minWidth = dp(48); setPaddingRelative(dp(8), 0, dp(8), 0)
    }
    linha.addView(infoNumero, 0, LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(14) })
    infoLogo = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
    linha.addView(infoLogo, 1, LinearLayout.LayoutParams(dp(64), dp(44)).apply { marginEnd = dp(14) })
    infoTitulo = b.titulo
    infoLinha = b.detalhe
    vivo = b.estado.apply { text = "● " + getString(R.string.player_ao_vivo); setTextColor(Estilo.ERRO); visibility = View.VISIBLE }
    (vivo.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10)
    infoHora = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { textSize = Estilo.Leitura.ITEM_DETALHE }
    linha.addView(infoHora)
    infoProgresso = b.progresso
    infoTeclas = b.teclas
    return info
}

internal fun PlayerActivity.atualizarInfo(previa: Canal? = null) {
    atualizarSelo()
    val c = previa ?: atual ?: return
    val hora = SimpleDateFormat(TimeText.pattern(), Locale.getDefault())
    // Pausado, a linha dizia "OK lista de canais", mas o OK continua (visto na Sala, 17/11/2026).
    // No passado (TV de volta) as teclas já vão na linha de baixo (tvv_teclas): a linha fixa some.
    infoTeclas.visibility = View.GONE   // Paulo, 26/11/2026: dicas de teclas saem dos players
    if (previa == null) arquivo?.let { a -> infoDoArquivo(c, a, hora); return }
    vivo.text = "● " + getString(R.string.player_ao_vivo)
    vivo.setTextColor(Estilo.ERRO)
    if (previa != null) { vivo.text = getString(R.string.elv_zap_solte); vivo.setTextColor(Estilo.ACENTO); infoTeclas.visibility = View.GONE }
    Gravacoes.atual?.takeIf { it.canalId == c.id }?.let { vivo.text = "● " + getString(R.string.grv_selo, TimeText.clock(it.fim)) }
    if (previa == null && pausa.ativa) {   // pausado ou atrasado: âmbar, como o passado do TV de volta
        vivo.text = if (pausa.pausado) getString(R.string.pausa_selo)
            else PausaAoVivo.textoAtraso(pausa.atrasoMs, getString(R.string.pausa_atrasado_min), getString(R.string.pausa_atrasado_seg))
        vivo.setTextColor(Estilo.ATENCAO)
    }
    if (previa == null) gravarUltimo(c)   // o guia pode ter acabado de carregar, ou o programa ter mudado
    val agora = System.currentTimeMillis()
    val prog = programasDe(c, agora, 2)
    val atualProg = prog.firstOrNull()?.takeIf { agora >= it.inicio }
    infoNumero.text = c.numero.toString()
    // Logo do canal já na tecla (elevação 5.1): do cache em memória na hora; baixado, entra quando chegar.
    if (infoLogo.tag != c.logo) PlayerLogos.carregar(this, c.logo, infoLogo)
    infoLogo.visibility = if (c.logo.isEmpty()) View.GONE else View.VISIBLE
    infoTitulo.text = atualProg?.titulo ?: c.nome
    // Sem programa agora o título já é o nome do canal: não repetir embaixo ("TV Globo HD / TV Globo HD").
    val partes = if (atualProg != null) mutableListOf(c.nome) else mutableListOf()
    atualProg?.let { partes += "${hora.format(Date(it.inicio))} – ${hora.format(Date(it.fim))}" }
    prog.getOrNull(if (atualProg != null) 1 else 0)?.let { partes += getString(R.string.player_a_seguir, it.titulo) }
    // Canal com variantes: a qualidade que está tocando ("Full HD"; com "manual" quando o usuário escolheu).
    if (familias.variantes.containsKey(c.id)) nivelTocando?.let { n ->
        partes += rotuloNivel(n) + if (QualidadeTv.manual(this, c.id) != null) "" else " · " + getString(R.string.qual_auto_curto)
    }
    infoLinha.text = partes.joinToString("  ·  ")
    infoLinha.visibility = if (partes.isEmpty()) View.GONE else View.VISIBLE
    // Quanto falta do programa de agora, como no card TV da HOME.
    infoHora.text = atualProg?.let { BarraTempo.faltam(this, minutosTexto(((it.fim - agora + 59_999) / 60_000).toInt())) + "  ·  " }
        .orEmpty() + hora.format(Date(agora))
    infoProgresso.visibility = if (atualProg != null) View.VISIBLE else View.INVISIBLE
    atualProg?.let { infoProgresso.progress = (guia.progresso(it, agora) * 1000).toInt() }
}
