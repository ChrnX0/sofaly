package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.rotuloModo
import br.paulo.tvlauncher.*
import android.view.View
import android.widget.LinearLayout
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.alarm.SonsDeDormir
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.screensaver.SleepingLookNomes
import br.paulo.tvlauncher.screensaver.VideosProtetor
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.linhasAoLigar
import br.paulo.tvlauncher.listen.TocandoAgoraTv

/** Aba Tela e energia (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

internal fun ConfigLauncherActivity.abaEnergia(c: LinearLayout) {
    // OK passa para a próxima opção da lista e grava na hora.
    val opcoes = listOf(60_000, 5 * 60_000, 10 * 60_000, 15 * 60_000, 30 * 60_000, Int.MAX_VALUE)
    fun rotuloTempo(ms: Int) = if (ms == Int.MAX_VALUE) getString(R.string.cfg_nunca) else getString(R.string.cfg_min, ms / 60_000)
    // Bloco "Descanso de tela" (Paulo, 03/12/2026): parada na home, depois do 1º tempo somem os itens (fica o papel de
    // parede) e entra a ilha do descanso; o papel de parede escurece até o 2º tempo, quando a TV desliga. Os dois tempos
    // ficam juntos, um embaixo do outro.
    secao(c, getString(R.string.ds_secao))
    lateinit var linhaDescanso: LinhaCfg
    linhaDescanso = linha(getString(R.string.cl_protetor), getString(R.string.cl_protetor_det),
        valor = rotuloTempo(TvOwner.screenTimeout(this))) {
        val atual = TvOwner.screenTimeout(this)
        // Próxima opção depois da atual; se o valor atual não estiver na lista (mudado por fora), começa da primeira.
        val proximo = opcoes[(opcoes.indexOf(atual) + 1) % opcoes.size]
        if (TvOwner.setScreenTimeout(this, proximo)) linhaDescanso.valor(rotuloTempo(proximo))
        else linhaDescanso.detalhe(getString(R.string.cfg_nao_gravou_do))
    }
    // Home que vai escurecendo (Paulo, 28/11/2026) ou o descanso de tela de antes. OK alterna e grava na hora.
    fun rotuloModo(dim: Boolean) = getString(if (dim) R.string.sh_modo_escurecer else R.string.sh_modo_descanso)
    lateinit var linhaModo: LinhaCfg
    var mostrarTempo: (Boolean) -> Unit = {}
    lateinit var linhaFundo: LinhaCfg   // declarada aqui: o modo (abaixo) mostra ou esconde a linha do fundo
    linhaModo = linha(getString(R.string.sh_modo), getString(R.string.sh_modo_det),
        valor = rotuloModo(SettingsHost.homeDims(this))) {
        val novo = !SettingsHost.homeDims(this)
        SettingsHost.setHomeDims(this, novo); linhaModo.valor(rotuloModo(novo))
        linhaFundo.visibility = if (novo) View.GONE else View.VISIBLE
        mostrarTempo(novo)
    }
    c.addView(linhaModo, lp())
    // 1º tempo na home que escurece: o "Ocioso depois de" (CruzOnda3), que antes morava em Tela inicial.
    fun rotuloComecar() = getString(R.string.rw_min, CruzOnda3.AMBIENTE_MINUTOS.getOrElse(Extras.numero(this, CruzOnda3.CHAVE_AMBIENTE_MIN, 1)) { 2 })
    lateinit var linhaComecar: LinhaCfg
    linhaComecar = linha(getString(R.string.ds_comecar), getString(R.string.ds_comecar_det), valor = rotuloComecar()) {
        val n = CruzOnda3.AMBIENTE_MINUTOS.size
        Extras.definirNumero(this, CruzOnda3.CHAVE_AMBIENTE_MIN, (Extras.numero(this, CruzOnda3.CHAVE_AMBIENTE_MIN, 1).coerceIn(0, n - 1) + 1) % n)
        linhaComecar.valor(rotuloComecar())
    }
    c.addView(linhaComecar, lp())
    // No descanso de tela do Android o 1º tempo é o do protetor.
    c.addView(linhaDescanso, lp())
    mostrarTempo = { dim ->
        linhaComecar.visibility = if (dim) View.VISIBLE else View.GONE
        linhaDescanso.visibility = if (dim) View.GONE else View.VISIBLE
    }
    mostrarTempo(SettingsHost.homeDims(this))
    // Desligar sozinha (AutoDesligar): depois de X min sem ninguém apertar o controle, avisa por 60 s e apaga a TV.
    fun rotuloDesligar(m: Int) = if (m == 0) getString(R.string.cfg_nunca) else if (m % 60 == 0) "${m / 60} h" else "$m min"
    lateinit var linhaDesligar: LinhaCfg
    linhaDesligar = linha(getString(R.string.cl_desligar), getString(R.string.ds_desligar_det),
        valor = rotuloDesligar(AutoDesligar.minutos(this))) {
        val o = AutoDesligar.OPCOES
        val proximo = o[(o.indexOf(AutoDesligar.minutos(this)) + 1) % o.size]
        AutoDesligar.definir(this, proximo)
        linhaDesligar.valor(rotuloDesligar(proximo))
    }
    c.addView(linhaDesligar, lp())
    // Home que adormece (SleepingHome, 21/11/2026): a faixa de baixo roda sozinha (15 s, 30 s, 1 min ou desligado) e o
    // vidro atrás dela é opcional. Substituem as escolhas do protetor antigo (relógios, widgets, 14 liga/desliga).
    fun rotuloRodar(sg: Int) = when (sg) { 0 -> getString(R.string.sh_rodar_desl); 60 -> getString(R.string.sh_rodar_min); else -> getString(R.string.sh_rodar_s, sg) }
    lateinit var linhaRodar: LinhaCfg
    linhaRodar = linha(getString(R.string.sh_rodar), getString(R.string.sh_rodar_det), valor = rotuloRodar(SleepingHome.rotateSeconds(this))) {
        val novo = SleepingHome.nextRotate(SleepingHome.rotateSeconds(this))
        SleepingHome.setRotate(this, novo); linhaRodar.valor(rotuloRodar(novo))
    }
    c.addView(linhaRodar, lp())
    // Fundo do descanso (Paulo, 22/11/2026: "deixar o user fazer o que ele quiser"): o da home (padrão), outro tema só
    // no descanso, uma foto/GIF/vídeo só do descanso, ou fotos e vídeos passando (painel, pasta da rede, pastas da TV).
    fun rotuloFundo(v: String) = when (v) {
        SleepingHome.BG_HOME -> getString(R.string.sh_fundo_home)
        SleepingHome.BG_PHOTOS -> getString(R.string.sh_fundo_fotos)
        SleepingHome.BG_FILE -> SleepingHome.file(this)?.name ?: getString(R.string.sh_fundo_arquivo)
        else -> runCatching { br.paulo.tvlauncher.settings.Tema.valueOf(v).nome }.getOrDefault(v)
    }
    linhaFundo = linha(getString(R.string.sh_fundo), getString(R.string.sh_fundo_det), valor = rotuloFundo(SleepingHome.background(this))) {
        val opcoes = SleepingHome.backgroundOptions(this)
        val nomes = opcoes.map { if (it == SleepingHome.BG_FILE) getString(R.string.sh_fundo_arquivo) else rotuloFundo(it) }
        Estilo.lista(this, getString(R.string.sh_fundo), nomes, marcadas = listOf(opcoes.indexOf(SleepingHome.background(this)))) { i ->
            val escolha = opcoes.getOrNull(i) ?: return@lista
            if (escolha != SleepingHome.BG_FILE) { SleepingHome.setBackground(this, escolha); linhaFundo.valor(rotuloFundo(escolha)); return@lista }
            // Um arquivo só do descanso: as mesmas pastas do "Meu fundo" (fotos, GIFs e vídeos).
            trabalho.execute {
                val arquivos = br.paulo.tvlauncher.home.FundoMeuDados.candidatos()
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (arquivos.isEmpty()) { aviso(getString(R.string.fm_vazio)); return@runOnUiThread }
                    val repetidos = arquivos.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
                    val nomesArq = arquivos.map { f -> if (f.name in repetidos) "${f.parentFile?.name ?: "?"}/${f.name}" else f.name }
                    Estilo.lista(this, getString(R.string.sh_fundo_arquivo), nomesArq,
                        marcadas = listOf(arquivos.indexOfFirst { it == SleepingHome.file(this) })) { k ->
                        val f = arquivos.getOrNull(k) ?: return@lista
                        SleepingHome.setFile(this, f); SleepingHome.setBackground(this, SleepingHome.BG_FILE)
                        linhaFundo.valor(rotuloFundo(SleepingHome.BG_FILE))
                    }
                }
            }
        }
    }
    // O fundo do descanso só vale no "Descanso de tela" (o DreamService). Na "home que vai escurecendo" quem desenha é a
    // própria home, então a escolha não faria nada: a linha some enquanto esse modo está ligado (03/12/2026, Sala: "Fotos
    // e vídeos passando" não fazia nada nele).
    linhaFundo.visibility = if (SettingsHost.homeDims(this)) View.GONE else View.VISIBLE
    c.addView(linhaFundo, lp())
    lateinit var linhaVidro: LinhaCfg
    linhaVidro = linha(getString(R.string.sh_vidro), getString(R.string.sh_vidro_det), chave = SleepingHome.glass(this)) {
        SleepingHome.setGlass(this, !SleepingHome.glass(this)); linhaVidro.ligado(SleepingHome.glass(this))
    }
    c.addView(linhaVidro, lp())
    // "Tocando agora" no descanso (sob a hora no Clássico, na fila nos jeitos da ilha): desligado por padrão, só aparece
    // enquanto toca algo.
    lateinit var linhaTocando: LinhaCfg
    linhaTocando = linha(getString(R.string.sh_tocando), getString(R.string.sh_tocando_det), chave = SleepingHome.nowPlaying(this)) {
        SleepingHome.setNowPlaying(this, !SleepingHome.nowPlaying(this)); linhaTocando.ligado(SleepingHome.nowPlaying(this))
        // Sem o ouvinte de notificações o Android não mostra as sessões de mídia dos outros apps (Spotify, YouTube Music):
        // ligar a linha liga o ouvinte também (antes só a chave da pílula da HOME ligava). Desligar não o tira: o painel
        // rápido e outras opções também o usam (TocandoAgoraTv.ajustar confere quem ainda precisa).
        if (SleepingHome.nowPlaying(this) && !TvNotifications.connected) {
            if (NotificationConsent.given(this)) { val app = applicationContext; Fundo.rodar { TocandoAgoraTv.ajustar(app, true) } } else NotificationConsent.ask(this)
        }
    }
    c.addView(linhaTocando, lp())
    // A ilha do descanso mais útil (03/12/2026, 3 propostas), só no descanso. Clima e amanhã só entram na fila da ilha:
    // no Clássico não fazem nada e somem (vieses rodada 3, 15/12/2026); a contagem fica, a pílula da HOME também a usa.
    val soIlha = mutableListOf<android.view.View>()
    for ((chave, titulo, det) in listOf(
        Triple(SleepingHome.KEY_ISLAND_WEATHER, R.string.sh_ilha_clima, R.string.sh_ilha_clima_det),
        Triple(SleepingHome.KEY_ISLAND_COUNTDOWN, R.string.sh_ilha_contagem, R.string.sh_ilha_contagem_det),
        Triple(SleepingHome.KEY_ISLAND_TOMORROW, R.string.sh_ilha_amanha, R.string.sh_ilha_amanha_det))) {
        lateinit var l: LinhaCfg
        l = linha(getString(titulo), getString(det), chave = SleepingHome.islandOption(this, chave)) {
            SleepingHome.setIslandOption(this, chave, !SleepingHome.islandOption(this, chave)); l.ligado(SleepingHome.islandOption(this, chave))
        }
        c.addView(l, lp())
        if (chave != SleepingHome.KEY_ISLAND_COUNTDOWN) soIlha += l
    }
    // Jeito dos widgets do descanso (25/11/2026): a hora (7 jeitos), o que passa embaixo e o canto (SleepingLook).
    fun linhaLook(titulo: Int, det: Int, chave: String, nomes: List<Int>, atual: () -> Int, valores: List<String>,
                  mudou: (String) -> Unit = {}): LinhaCfg {
        lateinit var l: LinhaCfg
        l = linha(getString(titulo), getString(det), valor = getString(nomes[atual()])) {
            Estilo.lista(this, getString(titulo), nomes.map { getString(it) }, marcadas = listOf(atual())) { i ->
                val v = valores.getOrNull(i) ?: return@lista
                SleepingLook.set(this, chave, v); l.valor(getString(nomes[i])); mudou(v)
            }
        }
        c.addView(l, lp())
        return l
    }
    // Só valem no Clássico (a faixa que roda, o vidro dela, a hora, o cartão e o canto): com um jeito da ilha elas somem
    // da lista (não fazem nada lá; caça r26: mudavam e nada mudava na tela). "Tocando agora" fica: ela decide a música
    // em todos os jeitos, na ilha também (caça r29).
    val soClassico = mutableListOf<android.view.View>(linhaRodar, linhaVidro)
    fun mostrarClassico(ilha: String) {
        val v = if (ilha == SleepingLook.Island.CLASSIC.name) android.view.View.VISIBLE else android.view.View.GONE
        soClassico.forEach { it.visibility = v }
        soIlha.forEach { it.visibility = if (v == android.view.View.VISIBLE) android.view.View.GONE else android.view.View.VISIBLE }
    }
    // O descanso igual à Ilha (02/12/2026): troca o desenho inteiro e decide quais linhas aparecem.
    // Vieses rodada 3 (15/12/2026): sobe para logo depois de "Modo" (antes ficava no meio da lista, abaixo de linhas
    // que ele mesmo esconde); a escolha que muda a tela vem antes dos detalhes dela.
    val linhaJeito = linhaLook(R.string.slk_ilha, R.string.slk_ilha_det, SleepingLook.KEY_ISLAND, SleepingLookNomes.ISLAND,
        { SleepingLook.island(this).ordinal }, SleepingLook.Island.entries.map { it.name }) { mostrarClassico(it) }
    c.removeView(linhaJeito)
    c.addView(linhaJeito, c.indexOfChild(linhaModo) + 1)
    soClassico += linhaLook(R.string.slk_hora, R.string.slk_hora_det, SleepingLook.KEY_CLOCK, SleepingLookNomes.CLOCK,
        { SleepingLook.clock(this).ordinal }, SleepingLook.Clock.entries.map { it.name })
    soClassico += linhaLook(R.string.slk_cartao, R.string.slk_cartao_det, SleepingLook.KEY_CARD, SleepingLookNomes.CARD,
        { SleepingLook.card(this).ordinal }, SleepingLook.Card.entries.map { it.name })
    soClassico += linhaLook(R.string.slk_lugar, R.string.slk_lugar_det, SleepingLook.KEY_PLACE, SleepingLookNomes.PLACE,
        { SleepingLook.place(this).ordinal }, SleepingLook.Place.entries.map { it.name })
    mostrarClassico(SleepingLook.island(this).name)
    // (11/11/2026) Saiu a linha "Estilo do protetor": o protetor é um só (o da Galeria) e o TEMA decide o fundo
    // (pintura na Galeria, wallpaper escuro no Escuro). O "clássico" escolhido por engano deixava o Escuro diferente.
    // Sons para dormir: ruído gerado no aparelho que toca enquanto o timer de sono corre (o timer é o da voz/IA e do menu).
    fun rotuloSom(n: Int) = when (n) { 1 -> getString(R.string.cl_sono_branco); 2 -> getString(R.string.cl_sono_rosa); 3 -> getString(R.string.cl_sono_marrom); else -> getString(R.string.al_desligado) }
    lateinit var linhaSom: LinhaCfg
    linhaSom = linha(getString(R.string.cl_sono_titulo), getString(R.string.cl_sono_det), valor = rotuloSom(SonsDeDormir.escolha(this))) {
        val proximo = (SonsDeDormir.escolha(this) + 1) % 4
        SonsDeDormir.definir(this, proximo)
        linhaSom.valor(rotuloSom(proximo))
    }
    c.addView(linhaSom, lp())
    linhasAoLigar(c)   // "Ao ligar a TV" (StartupApp): o que abre quando a TV acende
    // Fotos e vídeos do descanso, escolhidos na TV (21/12/2026); o QR do painel virou opção dentro da lista.
    lateinit var linhaFotos: LinhaCfg
    lateinit var linhaVideos: LinhaCfg
    val contarMidias = {
        val app = applicationContext
        foraDaTela({ FotosProtetor.listar(app).size to VideosProtetor.listar(app).size }) { n ->
            if (n != null) { linhaFotos.valor("${n.first}"); linhaVideos.valor("${n.second}") }
        }
    }
    linhaFotos = linha(getString(R.string.tvf_fotos), getString(R.string.tvf_de_onde), valor = "", seta = true) { midiasNaTv(video = false, aoMudar = contarMidias) }
    linhaVideos = linha(getString(R.string.tvf_videos), getString(R.string.tvf_de_onde), valor = "", seta = true) { midiasNaTv(video = true, aoMudar = contarMidias) }
    c.addView(linhaFotos, lp())
    c.addView(linhaVideos, lp())
    contarMidias()
    // Mural na TV (15/12/2026, "TV primeiro, celular dentro"): abre a lista aqui; o QR do painel virou botão dentro.
    c.addView(linha(getString(R.string.tvm_mural_titulo), getString(R.string.qrd_mural_det), seta = true) { muralNaTv() }, lp())
    // Aniversários, contagens, lembretes da casa, serviços e moedas (21/12/2026): só existiam no painel; agora aqui também.
    c.addView(linha(getString(R.string.tvl_titulo), getString(R.string.tvl_titulo_det), seta = true) { listasDaCasaNaTv() }, lp())
    // Calibração da imagem voltou para Extras › Ferramentas (11/12/2026, vieses fase 2): é ferramenta de uma vez só; quem
    // procura acha pela busca ("brilho", "cor": elv_aj_kw_imagem) e pela porta de Extras em Sistema.
    extrasDaAba(c, ExtrasAbas.Aba.ENERGIA)
}

/**
 * Watts da TV e tarifa da luz para a energia da Retrospectiva da semana (Sofy, ideia 30; caça 03/12/2026: só o adb
 * `energy` gravava, e a linha "≈ X kWh (R$)" nunca aparecia). Os watts ficam em 0 até a casa dizer: o consumo da TV não
 * é inventado. A tarifa é em centavos por kWh (o mesmo número do adb) e aparece na moeda do idioma da TV.
 */
internal fun ConfigLauncherActivity.linhasEnergia(c: LinearLayout) {
    fun rotuloWatts(w: Int) = if (w <= 0) getString(R.string.energy_not_set) else "$w W"
    fun rotuloPreco(cents: Int) = if (cents <= 0) getString(R.string.energy_not_set)
        else java.text.NumberFormat.getCurrencyInstance().format(cents / 100.0) + "/kWh"
    fun linhaNumero(titulo: Int, det: Int, chave: String, max: Int, ok: (Int) -> Boolean, rotulo: (Int) -> String) {
        lateinit var l: LinhaCfg
        l = linha(getString(titulo), getString(det), valor = rotulo(Extras.numero(this, chave, 0))) {
            pedirNumero(getString(titulo), Extras.numero(this, chave, 0), max) { n ->
                if (n == null || !ok(n)) { aviso(getString(R.string.energy_range, max)); return@pedirNumero }
                Extras.definirNumero(this, chave, n); l.valor(rotulo(n))
            }
        }
        c.addView(l, lp())
    }
    linhaNumero(R.string.energy_watts, R.string.energy_watts_det, Extras.KEY_ENERGY_WATTS, Extras.ENERGY_WATTS_MAX,
        { Extras.energyWattsOk(it) }, ::rotuloWatts)
    linhaNumero(R.string.energy_price, R.string.energy_price_det, Extras.KEY_ENERGY_CENTS_KWH, Extras.ENERGY_CENTS_MAX,
        { Extras.energyCentsOk(it) }, ::rotuloPreco)
}
