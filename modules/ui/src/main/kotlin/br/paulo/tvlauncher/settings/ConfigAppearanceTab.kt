package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.recreateOnce

import android.content.Intent
import android.widget.LinearLayout
import br.paulo.tvlauncher.AppsEscolhaActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.PainelBlocosActivity
import br.paulo.tvlauncher.PluginsActivity
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.VindoDoProjectivyActivity
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.FundoMeuDados
import br.paulo.tvlauncher.home.FundoMeuRegras
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.LayoutHome
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.home.PacoteIcones
import br.paulo.tvlauncher.home.PacoteIconesRegras
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.home.StripHome
import br.paulo.tvlauncher.weather.RainChance
import br.paulo.tvlauncher.weather.AvisoChuva
import br.paulo.tvlauncher.weather.AvisoOficial
import br.paulo.tvlauncher.weather.AvisoTemperatura
import br.paulo.tvlauncher.weather.LocalClima

/** Aba Aparência das Configurações. Saiu da ConfigLauncherActivity na refatoração de 21/11/2026. */

internal fun ConfigLauncherActivity.abaAparencia(c: LinearLayout) {
    linhaVisuaisProntos(c)   // visuais prontos PRIMEIRO (onda B, 25/11/2026); só na barra única
    if (VindoDoProjectivyActivity.instalado(this)) c.addView(linha(getString(R.string.vp_titulo), getString(R.string.vp_cfg_det), seta = true) {
        reconstruirAoVoltar = true
        startActivity(Intent(this, VindoDoProjectivyActivity::class.java))
    }, lp())
    // Plugins (degrau 3, PluginsTv): cartões de outros apps na linha Assistir. Ligar um plugin pede o PIN parental.
    // 14/12/2026 (Paulo): o celular é só facilitador; a linha abre a tela da TV, o painel faz o mesmo (linhaCelular).
    c.addView(linhaCelular(getString(R.string.plg_titulo), getString(R.string.wp_cfg_det), DestinoPainel.PLUGINS) {
        // Título padrão ("PIN do controle parental"): só "Plugins" sobre um campo vazio não dizia o que digitar (Sala, 17/11).
        pedirPinParental {
            reconstruirAoVoltar = true
            startActivity(Intent(this, PluginsActivity::class.java))
        }
    }, lp())
    secao(c, getString(R.string.cfg_sec_tema))
    lateinit var linhaTema: LinhaCfg
    linhaTema = linha(getString(R.string.cl_tema), getString(R.string.cfg_tema_det), valor = Tema.atual(this).nome) {
        Tema.proximo(this)
        linhaTema.valor(Tema.atual(this).nome)
        // A MainActivity só relê o tema no onCreate: ela mesma percebe a troca e se recria ao voltar (ver onResume lá).
    }
    c.addView(linhaTema, lp())
    linhasAjusteFino(c)   // letra, formato e cor da hora (ConfigFineTuneRows.kt)
    // "Meu fundo" (degrau 1, 15/11/2026; FundoMeu.kt): escolher o arquivo já põe o tema; brilho e contraste em degraus.
    fun rotuloMeu() = FundoMeuDados.arquivo(this)?.name ?: getString(R.string.pi_nenhum)
    lateinit var linhaMeu: LinhaCfg
    linhaMeu = linha(getString(R.string.fm_titulo), getString(R.string.fm_det), valor = rotuloMeu()) {
        trabalho.execute {
            val arquivos = FundoMeuDados.candidatos()
            ui.post {
                if (isDestroyed) return@post
                if (arquivos.isEmpty()) { aviso(getString(R.string.fm_vazio)); return@post }
                val atual = FundoMeuDados.arquivo(this)
                // Mesmo nome em pastas diferentes (ex.: Download/v1.png e Pictures/v1.png): mostra a pasta junto,
                // senão a lista tem duas linhas iguais e não dá para saber qual é qual (visto na Sala, 17/11/2026).
                val repetidos = arquivos.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
                val nomes = arquivos.map { f -> if (f.name in repetidos) "${f.parentFile?.name ?: "?"}/${f.name}" else f.name }
                Estilo.lista(this, getString(R.string.fm_titulo), listOf(getString(R.string.fm_nenhum)) + nomes,
                    marcadas = listOf(arquivos.indexOfFirst { it == atual } + 1)) { i ->
                    FundoMeuDados.definirArquivo(this, arquivos.getOrNull(i - 1))
                    Tema.definir(this, if (i == 0) Tema.ESCURO else Tema.MEU)
                    recarregarAba()   // mostra (ou esconde) brilho e contraste
                }
            }
        }
    }
    c.addView(linhaMeu, lp())
    fun pct(v: Int) = if (v > 0) "+$v%" else "$v%"
    // Brilho e contraste só aparecem com um arquivo escolhido (sem "Meu fundo" não valem nada: conciso).
    if (FundoMeuDados.arquivo(this) != null) {
    lateinit var linhaBrilho: LinhaCfg
    linhaBrilho = linha(getString(R.string.fm_brilho), getString(R.string.fm_ajuste_det), valor = pct(FundoMeuDados.brilho(this))) {
        FundoMeuDados.definirBrilho(this, FundoMeuRegras.proximoDegrau(FundoMeuDados.brilho(this)))
        linhaBrilho.valor(pct(FundoMeuDados.brilho(this)))
    }
    c.addView(linhaBrilho, lp())
    lateinit var linhaContraste: LinhaCfg
    linhaContraste = linha(getString(R.string.fm_contraste), getString(R.string.fm_ajuste_det), valor = pct(FundoMeuDados.contraste(this))) {
        FundoMeuDados.definirContraste(this, FundoMeuRegras.proximoDegrau(FundoMeuDados.contraste(this)))
        linhaContraste.valor(pct(FundoMeuDados.contraste(this)))
    }
    c.addView(linhaContraste, lp())
    }
    secao(c, getString(R.string.cfg_sec_leitura))
    // Tamanho do texto (ideia 47, TamanhoTexto): vale em todas as telas do launcher; esta tela se refaz para mostrar.
    fun rotuloTamanho(v: Int) = if (v < 100) "$v%" else getString(when (v) { 110 -> R.string.tt_grande; 120 -> R.string.tt_maior; else -> R.string.tt_normal })
    c.addView(linha(getString(R.string.tt_titulo), getString(R.string.tt_det), valor = rotuloTamanho(TamanhoTexto.atual(this))) {
        TamanhoTexto.definir(this, TamanhoTexto.proximo(TamanhoTexto.atual(this)))
        recreateOnce()
    }, lp())
    // Alto contraste (elevação 16.3): texto e bordas a 7:1 ou mais; esta tela se refaz para mostrar.
    c.addView(linha(getString(R.string.elv_ac_titulo), getString(R.string.elv_ac_det), chave = AltoContraste.ligado(this)) {
        AltoContraste.definir(this, !AltoContraste.ligado(this))
        reconstruirAoVoltar = true
        recreateOnce()
    }, lp())
    // "Tocando agora" sob a pílula da hora nas telas de lista (02/12/2026): desligado por padrão; vale na próxima tela aberta.
    lateinit var linhaTocandoTelas: LinhaCfg
    linhaTocandoTelas = linha(getString(R.string.isl_tocando_telas), getString(R.string.isl_tocando_telas_det),
        chave = br.paulo.tvlauncher.home.Moldura.tocandoLigado(this)) {
        br.paulo.tvlauncher.home.Moldura.definirTocando(this, !br.paulo.tvlauncher.home.Moldura.tocandoLigado(this))
        linhaTocandoTelas.ligado(br.paulo.tvlauncher.home.Moldura.tocandoLigado(this))
        // Como a opção do descanso: sem o ouvinte de notificações o Android não mostra o Spotify e o YouTube Music, então
        // ligar a legenda liga o ouvinte (caça r29). Desligar não o tira (TocandoAgoraTv.ajustar confere quem ainda usa).
        if (br.paulo.tvlauncher.home.Moldura.tocandoLigado(this) && !br.paulo.tvlauncher.TvNotifications.connected) {
            if (br.paulo.tvlauncher.NotificationConsent.given(this)) { val app = applicationContext; br.paulo.tvlauncher.Fundo.rodar { br.paulo.tvlauncher.listen.TocandoAgoraTv.ajustar(app, true) } }
            else br.paulo.tvlauncher.NotificationConsent.ask(this)
        }
    }
    c.addView(linhaTocandoTelas, lp())
    secao(c, getString(R.string.cfg_sec_inicio))
    // Tela inicial em cruz (17/11/2026), a única: ícones, apps, barra, arte, sons e a onda 3. A HOME se refaz ao voltar.
    fun rotuloIcones() = getString(LayoutHome.nomeIcones(LayoutHome.iconesCruz(this)))
    lateinit var linhaIcones: LinhaCfg
    linhaIcones = linha(getString(R.string.cruz_icones), getString(R.string.cruz_icones_det), valor = rotuloIcones()) {
        LayoutHome.proximoIconesCruz(this)
        linhaIcones.valor(rotuloIcones())
    }
    // Só onde o desenho escolhido aparece: na pele do vidro escuro (o padrão) os cards nossos vão em traço, escolha do Paulo
    // (28-29/11/2026), e no Azulejo (Serra) são a peça das Configurações; a linha mudava o valor e a barra ficava igual
    // (varredura de 03/12/2026). Fica com todos os desenhos, inclusive o Símbolo: o conjunto vale também no painel.
    if (StripHome.iconStyleApplies(this)) c.addView(linhaIcones, lp())
    // Cores dos ícones (10/12/2026): "Cores do Sofaly" (cada mundo com a sua) ou um tom só. Vale em qualquer pele.
    fun rotuloCor() = getString(LayoutHome.corIcones(this).nome)
    lateinit var linhaCor: LinhaCfg
    linhaCor = linha(getString(R.string.cruz_cores), getString(R.string.cruz_cores_det), valor = rotuloCor()) {
        LayoutHome.proximaCorIcones(this)
        linhaCor.valor(rotuloCor())
    }
    c.addView(linhaCor, lp())
    // Como os apps aparecem na cruz (18/11/2026): banner de TV, redondo ou solto.
    fun rotuloApps() = getString(when (LayoutHome.iconeAppCruz(this)) {
        LayoutHome.IconeAppCruz.BANNER -> R.string.cruz_app_banner
        LayoutHome.IconeAppCruz.REDONDO -> R.string.cruz_app_redondo
        LayoutHome.IconeAppCruz.SOLTO -> R.string.cruz_app_solto
    })
    lateinit var linhaApps: LinhaCfg
    linhaApps = linha(getString(R.string.cruz_apps_icone), getString(R.string.cruz_apps_icone_det), valor = rotuloApps()) {
        LayoutHome.proximoIconeAppCruz(this)
        linhaApps.valor(rotuloApps())
    }
    c.addView(linhaApps, lp())
    // A arte do item em foco atrás da cruz (a barra de cima é só a Ilha desde 01/12/2026).
    fun rotuloArte() = getString(if (LayoutHome.arteCruz(this)) R.string.cruz_ligada else R.string.cruz_desligada)
    lateinit var linhaArte: LinhaCfg
    linhaArte = linha(getString(R.string.cruz_arte), getString(R.string.cruz_arte_det), valor = rotuloArte()) {
        LayoutHome.definirArteCruz(this, !LayoutHome.arteCruz(this))
        linhaArte.valor(rotuloArte())
    }
    c.addView(linhaArte, lp())
    // A Ilha nos vídeos (03/12/2026): a pílula com a hora e os avisos da casa junto com a barra do player.
    fun rotuloIlhaPlayer() = getString(if (br.paulo.tvlauncher.player.PlayerIsland.ligado(this)) R.string.cruz_ligada else R.string.cruz_desligada)
    lateinit var linhaIlhaPlayer: LinhaCfg
    linhaIlhaPlayer = linha(getString(R.string.pi_ilha), getString(R.string.pi_ilha_det), valor = rotuloIlhaPlayer()) {
        br.paulo.tvlauncher.player.PlayerIsland.alternar(this)
        linhaIlhaPlayer.valor(rotuloIlhaPlayer())
    }
    c.addView(linhaIlhaPlayer, lp())
    // Sons ao andar na cruz (SonsCruz, 18/11/2026): ligados de fábrica, baixos, mudos com outro áudio tocando.
    fun rotuloSons() = getString(if (SonsCruz.ligado(this)) R.string.al_ligado else R.string.al_desligado)   // "Sons": masculino
    lateinit var linhaSons: LinhaCfg
    linhaSons = linha(getString(R.string.cruz_sons), getString(R.string.cruz_sons_det), valor = rotuloSons()) {
        SonsCruz.definir(this, !SonsCruz.ligado(this))
        if (SonsCruz.ligado(this)) SonsCruz.tocar(this, SonsCruz.Som.GRUPO)   // amostra do som ao ligar
        linhaSons.valor(rotuloSons())
    }
    c.addView(linhaSons, lp())
    // Onda 3 do estudo da HOME (18/11/2026): cada parte com a sua chave, todas ligadas de fábrica (CruzOnda3).
    fun linhaOnda3(titulo: Int, det: Int, chave: String) {
        fun rotulo() = getString(if (CruzOnda3.ligado(this, chave)) R.string.al_ligado else R.string.al_desligado)
        lateinit var l: LinhaCfg
        l = linha(getString(titulo), getString(det), valor = rotulo()) { CruzOnda3.alternar(this, chave); l.valor(rotulo()) }
        c.addView(l, lp())
    }
    // "Modo ambiente", "Opacidade" e "Hora grande" saíram (03/12/2026): a HOME parada segue só o descanso ditado pelo
    // Paulo (HomeDimmer + ilha), e o tempo dele mora em Tela e energia › Descanso de tela.
    // Os ajustes do modo ambiente e o "Voltar duas vezes" (moravam no Ajuste fino das Fileiras, que saiu em 01/12/2026):
    // cada OK passa ao próximo valor e volta ao primeiro. Os padrões são os de CruzOnda3.
    fun linhaCiclo(titulo: Int, opcoes: List<String>, chave: String, padrao: Int) {
        fun atual() = Extras.numero(this, chave, padrao).coerceIn(0, opcoes.size - 1)
        lateinit var l: LinhaCfg
        l = linha(getString(titulo), "", valor = opcoes[atual()]) {
            Extras.definirNumero(this, chave, (atual() + 1) % opcoes.size)
            l.valor(opcoes[atual()])
        }
        c.addView(l, lp())
    }
    val simNao = listOf(getString(R.string.st_sem), getString(R.string.st_com))
    // "Ocioso depois de" foi para Tela e energia › Descanso de tela, junto do "Desligar a TV sem uso" (03/12/2026).
    linhaCiclo(R.string.rw_voltar2, simNao, CruzOnda3.CHAVE_VOLTAR2, 0)
    // "Movimento da arte" mexe a arte do card em foco; sem ela (a foto da barra única, de fábrica) não há o que mover.
    // A linha fica, sem ligar nem desligar, dizendo de que fundo precisa: OK explica onde escolher (04/12/2026).
    // Continua focável: na TV uma linha desabilitada não recebe o foco e a pessoa não conseguiria ler o porquê.
    if (LayoutHome.temArte(this) && !Estilo.altoContraste) linhaOnda3(R.string.cruz_paralaxe, R.string.cruz_paralaxe_det, CruzOnda3.CHAVE_PARALAXE)
    else c.addView(linha(getString(R.string.cruz_paralaxe), getString(R.string.cruz_paralaxe_det),
        valor = getString(R.string.cruz_paralaxe_so_tema, getString(R.string.st_fundo_tema))) {
        aviso(getString(R.string.cruz_paralaxe_so_tema_det, getString(R.string.ft_titulo), getString(R.string.st_fundo),
            getString(R.string.st_fundo_tema)))
    }, lp())
    linhaOnda3(R.string.cruz_quem, R.string.cruz_quem_det, CruzOnda3.CHAVE_QUEM)
    linhaOnda3(R.string.cruz_paraver_cfg, R.string.cruz_paraver_cfg_det, CruzOnda3.CHAVE_PARAVER)
    linhaOnda3(R.string.cruz_outros_cfg, R.string.cruz_outros_cfg_det, CruzOnda3.CHAVE_OUTROS)
    // "Dormir em 30 min à noite" saiu daqui (teste 100%, 24/11/2026): o Dormir fica o dia todo em Ferramentas.
    // Pacote de ícones (degrau 1, 15/11/2026): desligado de fábrica; cada OK passa ao próximo instalado e volta a "Nenhum".
    // A lista dos pacotes instalados são 6 consultas ao PackageManager (binder): vem pela fila `trabalho`, não segura a
    // abertura da aba (caça de esperas, 09/12/2026). Um OK antes de ela chegar busca na hora, como antes.
    var pacotes: List<Pair<String, String>>? = null
    fun rotuloPacote() = PacoteIcones.escolhido(this).let { if (it.isEmpty()) getString(R.string.pi_nenhum) else PacoteIcones.nome(this, it) }
    fun detalhePacote(l: List<Pair<String, String>>?) = getString(if (l != null && l.isEmpty()) R.string.pi_det_vazio else R.string.pi_det)
    lateinit var linhaPacote: LinhaCfg
    linhaPacote = linha(getString(R.string.pi_titulo), detalhePacote(null), valor = rotuloPacote()) {
        val l = pacotes ?: PacoteIcones.instalados(this).also { pacotes = it }
        PacoteIcones.escolher(this, PacoteIconesRegras.proximo(PacoteIcones.escolhido(this), l.map { it.first }))
        linhaPacote.valor(rotuloPacote())   // a HOME redesenha sozinha ao voltar: o pacote entra na chave do cache
    }
    c.addView(linhaPacote, lp())
    trabalho.execute {
        val l = PacoteIcones.instalados(this)
        ui.post { if (!isDestroyed) { pacotes = l; linhaPacote.detalhe(detalhePacote(l)) } }
    }
    // Tema por QR (degrau 1, 15/11/2026): mostra o código do visual desta TV num QR; o celular abre a página pública.
    c.addView(linha(getString(R.string.vq_titulo), getString(R.string.vq_det), seta = true) { mostrarQrVisual() }, lp())
    // Apps ocultos (14/11/2026): o card "Ocultos (N)" saiu da HOME; mostrar de volta é aqui.
    val nOcultos = Organizacao.ocultos(this).size
    // 14/12/2026 (Paulo): o celular é só facilitador; a linha abre a tela da TV, o painel faz o mesmo (linhaCelular).
    c.addView(linhaCelular(getString(R.string.oc_titulo), if (nOcultos == 0) getString(R.string.oc_nenhum) else
        getString(R.string.oc_quantos, nOcultos), DestinoPainel.APPS_ESCOLHA) {
        reconstruirAoVoltar = true
        startActivity(Intent(this, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_OCULTOS))
    }, lp())
    // Ideia 42: quais blocos o painel rápido (HOME segurado) mostra, e em que ordem.
    c.addView(linha(getString(R.string.pb_titulo), getString(R.string.pb_cfg_det), seta = true) {
        startActivity(Intent(this, PainelBlocosActivity::class.java))
    }, lp())

    secao(c, getString(R.string.cl_clima))
    lateinit var linhaEndereco: LinhaCfg
    fun detalheEndereco() = LocalClima.ler(this)?.let { LocalClima.descrever(it) }
        ?: getString(R.string.cl_end_nenhum)
    linhaEndereco = linha(getString(R.string.cl_end_clima), detalheEndereco(), seta = true) {
        pedirEndereco { cep, numero ->
            linhaEndereco.detalhe(getString(R.string.cl_procurando_end))
            // Fora da `trabalho`: ela morre com a tela, e sair durante a busca perdia o endereço digitado.
            br.paulo.tvlauncher.Fundo.rodar("Endereco") {
                val r = LocalClima.definirPorCep(applicationContext, cep, numero)
                ui.post { if (!isDestroyed) linhaEndereco.detalhe(r.fold({ detalheEndereco() }, { getString(R.string.cl_nao_deu, br.paulo.tvlauncher.ErroClaro.mensagem(this, it)) })) }
            }
        }
    }
    c.addView(linhaEndereco, lp())
    // Aviso de chuva por cima de qualquer app (AvisoChuva.kt). O recado vem pelo painel e não tem chave aqui.
    lateinit var linhaChuva: LinhaCfg
    linhaChuva = linha(getString(R.string.cl_aviso_chuva),
        getString(R.string.cl_aviso_chuva_det, AvisoChuva.LIMIAR, AvisoChuva.HORAS_A_FRENTE),
        chave = AvisoChuva.ligado(this)) {
        AvisoChuva.definirLigado(this, !AvisoChuva.ligado(this))
        linhaChuva.ligado(AvisoChuva.ligado(this))
    }
    c.addView(linhaChuva, lp())
    // Ideia 94: calor ou frio forte ("Beba água"), no mesmo cartão do aviso de chuva.
    lateinit var linhaTemp: LinhaCfg
    linhaTemp = linha(getString(R.string.tp_cfg), getString(R.string.tp_cfg_det, AvisoTemperatura.CALOR.toInt(), AvisoTemperatura.FRIO.toInt()),
        chave = AvisoTemperatura.ligado(this)) {
        AvisoTemperatura.definirLigado(this, !AvisoTemperatura.ligado(this))
        linhaTemp.ligado(AvisoTemperatura.ligado(this))
    }
    c.addView(linhaTemp, lp())
    // Aviso OFICIAL de tempo severo (AvisoOficial.kt, INMET): tempestade, chuva forte e vento da defesa civil.
    lateinit var linhaOficial: LinhaCfg
    linhaOficial = linha(getString(R.string.ao_cfg), getString(R.string.ao_cfg_det), chave = AvisoOficial.ligado(this)) {
        AvisoOficial.definirLigado(this, !AvisoOficial.ligado(this))
        linhaOficial.ligado(AvisoOficial.ligado(this))
    }
    c.addView(linhaOficial, lp())
    // Como a chance de chuva aparece: número, palavra ou os dois (RainChance, 24/11/2026). OK anda em roda.
    lateinit var linhaChance: LinhaCfg
    linhaChance = linha(getString(R.string.rc_titulo), RainChance.nomeModo(this, RainChance.modo(this)), seta = true) {
        RainChance.definir(this, RainChance.proximo(RainChance.modo(this)))
        linhaChance.detalhe(RainChance.nomeModo(this, RainChance.modo(this)))
    }
    c.addView(linhaChance, lp())
    extrasDaAba(c, ExtrasAbas.Aba.APARENCIA)
}
