package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.resources.R
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.home.FrasesApps
import br.paulo.tvlauncher.home.HomeAppArt
import br.paulo.tvlauncher.home.IconeApp
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerLogos

/*
 * As capas da HOME (refatoração G, frente A passo 3, 02/12/2026: saiu da MainActivity só mudando de arquivo): a linha
 * de baixo de cada app, a capa do app em foco e a arte dos atalhos TV, Séries e Filmes. Extensões da MainActivity no
 * mesmo pacote. A carga do Continuar (último canal com o programa de agora, Séries/Filmes) mora em
 * home/HomeContinueLoad.kt desde 08/12/2026.
 */

/** "T1 E2" (como fica gravado) vira "Temporada 1, episódio 2": sigla é jargão (crítica de design 19/11/2026). */
internal fun MainActivity.epLegivel(e: String): String {
    val m = Regex("""^T(\d+) ?E(\d+)$""").find(e.trim()) ?: return e
    return getString(R.string.serie_ep_longo, m.groupValues[1].toInt(), m.groupValues[2].toInt())
}

internal fun MainActivity.duracaoTexto(min: Int): String {
    val h = min / 60; val m = min % 60
    return when { h == 0 -> "$m min"; m == 0 -> "$h h"; else -> "$h h $m min" }
}

/**
 * Linha de baixo de um app (dono, 10/11/2026, opção A): uma frase curta escrita à mão para os apps desta TV
 * ([DESCRICAO_APPS]); para app novo, a categoria que ele declara no idioma da TV (ex.: "Vídeo"); sem nada, "App".
 * (Medido: YouTube, Netflix e cia. não declaram categoria, por isso a tabela.)
 */
internal fun MainActivity.subApp(pacote: String, nome: String): String {
    // Ideia 13 (14/11/2026): entre a frase à mão e a categoria, a ficha do painel (FrasesApps decide).
    val c = categoria(pacote)
    val frase = FrasesApps.escolher(pacote, nome, HomeConstants.DESCRICAO_APPS[pacote]?.let { getString(it) }, HomeConstants.fichasHome,
        resources.configuration.locales[0].language == "pt",
        if (c >= 0) ApplicationInfo.getCategoryTitle(this, c)?.toString() else null) ?: getString(R.string.home_destaque_app)
    // A mão da Sofy no cartão (ideia 15): pronto para abrir (ela preparou a memória) ou ligando só quando abrir.
    val mao = when (br.paulo.tvlauncher.observer.AppProfileTv.hand[pacote]) {
        br.paulo.tvlauncher.observer.AppProfileTv.Hand.READY -> getString(R.string.sofy_hand_ready)
        br.paulo.tvlauncher.observer.AppProfileTv.Hand.ON_DEMAND -> getString(R.string.sofy_hand_on_demand)
        br.paulo.tvlauncher.observer.AppProfileTv.Hand.HOUR -> getString(R.string.sofy_hand_hour)
        null -> null
    }
    return if (mao == null) frase else "$frase · $mao"
}

/** Lê o banner (ou a cor do ícone) de um app. Roda em qualquer thread; o resultado vai para [capas]. */
internal fun MainActivity.lerCapa(pacote: String, icone: Drawable?): Pair<Bitmap?, IntArray> =
    HomeAppArt.cover(this, pacote, icone).also { capasDaHome.porPacote[pacote] = it }   // HomeAppArt (HOME passo 2)

internal fun MainActivity.mostrarCapaDoApp(pacote: String, icone: Drawable?) {
    capasDaHome.pedida = pacote
    synchronized(capasDaHome.recentes) { br.paulo.tvlauncher.home.CoverKeep.touch(capasDaHome.recentes, pacote) }
    val pronta = capasDaHome.porPacote[pacote]
    if (pronta != null) { capa.mostrar(pronta.first, if (pronta.first == null) pronta.second else null); return }
    // Ainda não lida (app novo, a leitura antecipada não chegou nele, ou a capa saiu por apararCapas): lê fora e mostra
    // se o foco ainda for dele.
    filaApps.execute {
        val (img, cores) = lerCapa(pacote, icone)
        ui.post { if (!isDestroyed && capasDaHome.pedida == pacote) capa.mostrar(img, if (img == null) cores else null) }
        apararCapas()
    }
}

/**
 * Solta as capas com imagem que não ficam (04/12/2026, CoverKeep: as últimas em foco, as mais usadas e a do jogo do
 * card Jogos). Só a imagem pesa: capa sem banner (só as cores) fica. Roda na fila dos apps, depois dos ícones da cruz,
 * que desenham o banner a partir da capa (preencherApps lê de novo as que faltam antes de fazê-los).
 */
internal fun MainActivity.apararCapas() {
    val manter = synchronized(capasDaHome.recentes) {
        br.paulo.tvlauncher.home.CoverKeep.keep(capasDaHome.recentes.toList(), capasDaHome.porUso, extrasCruz.ultimoJogo?.first)
    }
    for ((p, c) in capasDaHome.porPacote) if (c.first != null && p !in manter) capasDaHome.porPacote.remove(p)
}

/**
 * Baixa (ou lê do cache de disco do player) a arte de um card: a 1ª cena (backdrop, larga) ou o pôster. Roda na fila
 * dos apps. Só refaz quando o endereço muda (outro filme/série). Pronta, troca o fundo se o card estiver em foco.
 */
internal fun MainActivity.carregarArte(tipo: IconeApp.Tipo, c: PlayerArmazem.CapaHome?) {
    val url = c?.cenas?.firstOrNull() ?: c?.poster.orEmpty()
    if (url.isEmpty()) { capasDaHome.arteAtalho.remove(tipo); return }
    if (capasDaHome.arteAtalho[tipo]?.first == url) return
    // 640 px: a capa é desenhada em 300 dp (metade, ampliada 2x) e escurecida; mais que isso só gasta memória.
    val img = PlayerLogos.bitmapAgora(this, url, HomeConstants.LARGURA_ARTE, opaco = true) ?: return
    capasDaHome.arteAtalho[tipo] = url to img
    // Em foco é o item da cruz (a cruz é uma view só): a tag de view que isto lia sumiu com a HOME de fileiras e a arte
    // que chegava depois do foco só aparecia ao sair e voltar (caça r26, home_split-1).
    ui.post { if (!isDestroyed && !capa.desligada && cruz?.itemAtual()?.let { tipoDaCapa(it.id) } == tipo) mostrarCapaAtalho(tipo) }
}

/**
 * O card de Assistir por trás de um item da cruz (o do Continuar de cada mundo também), ou null quando a capa é outra
 * (app, jogo, degradê). Uma regra só para [arteDoItem] e para a arte que fica pronta depois ([carregarArte]).
 */
internal fun tipoDaCapa(idCruz: String): IconeApp.Tipo? = when (idCruz.removePrefix(br.paulo.tvlauncher.home.PREFIXO_CONTINUAR)) {
    "tv", "c:tv" -> IconeApp.Tipo.TV
    "series", "c:serie" -> IconeApp.Tipo.SERIES
    "filmes", "c:filme" -> IconeApp.Tipo.FILMES
    "rede" -> IconeApp.Tipo.REDE
    "central" -> IconeApp.Tipo.JOGOS
    else -> null
}

/** Fundo de um card de Assistir: o ícone grande, ou o degradê da cor enquanto ele não fica pronto. Parado, sem zoom. */
internal fun MainActivity.mostrarCapaAtalho(tipo: IconeApp.Tipo) {
    capasDaHome.pedida = null
    // Jogos: o banner (logo oficial) do jogo usado por último, como o de um app em foco. Sem jogo usado, o controle.
    if (tipo == IconeApp.Tipo.JOGOS) extrasCruz.ultimoJogo?.first?.let { p -> capasDaHome.porPacote[p]?.first?.let { capa.mostrar(it, null); return } }
    // Séries e Filmes: a arte do último título, grande à direita (12/11/2026). Sem arte, o ícone como os outros.
    capasDaHome.arteAtalho[tipo]?.second?.let { capa.mostrar(it, null, arte = true); return }
    // Sem arte não vai o ícone gigante esmaecido atrás do foco (crítica de design 19/11/2026: cruzava o eixo
    // e encostava no mundo da direita). Fica o fundo limpo.
    capa.esconder()
}
