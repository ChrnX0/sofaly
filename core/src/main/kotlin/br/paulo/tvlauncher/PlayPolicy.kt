package br.paulo.tvlauncher

/**
 * O que a versão da Play (`-Pplay`, [BuildConfig.PLAY]) não pode fazer, num ponto só (18/11/2026, Paulo escolheu a
 * "Play enxuta": o que pode derrubar o app na loja fica no Extras, fora da Play; plano em docs/play/politicas.md).
 * Lógica pura, sem Android (PlayPolicyTest). Na Sala e no APK do site nada muda: todas as funções recebem `play` e
 * devolvem o comportamento de sempre quando `play == false`.
 *
 * PR 1 — IA sem acessibilidade. A política da Play proíbe usar a API de acessibilidade para um app "iniciar, planejar
 * e executar ações ou decisões" sozinho (support.google.com/googleplay/android-developer/answer/16585319). O Claude
 * pelo MCP é exatamente isso. Na versão da Play:
 *  - somem as ferramentas que leem ou clicam a tela de outros apps pela acessibilidade ([AI_ACCESSIBILITY_TOOLS]);
 *  - as teclas pedidas pela IA vão pelo shell próprio (`input keyevent`), e INÍCIO abre a nossa tela inicial por
 *    Intent, sem `performGlobalAction`;
 *  - o texto pedido pela IA vai pelo `input text` (sem acento), sem ACTION_SET_TEXT no campo de outro app.
 * O que a PESSOA faz (controle, painel web, rotinas que ela marcou) continua usando a acessibilidade, declarada ao
 * revisor (docs/play/notas-ao-revisor.md).
 */
object PlayPolicy {
    /**
     * Ferramentas do MCP que leem ou tocam a tela de outros apps pela acessibilidade (PR 1).
     * `ver_tela` entrou em 03/12/2026: ela tira foto da tela (takeScreenshot) e lê os textos (TextoTela) de OUTROS apps
     * para entregá-los a uma IA de fora. Ainda que só sob pedido e com a chave ligada, a política de acessibilidade da
     * Play não prevê isso para um app que não é ferramenta de acessibilidade (launcher é citado como exemplo de quem não
     * é), e as notas ao revisor diziam que essas ferramentas não existem na Play. Fora da Play nada muda.
     */
    val AI_ACCESSIBILITY_TOOLS = setOf("elementos_na_tela", "tocar_elemento", "ver_tela")

    /** Tudo o que o MCP não oferece na versão da Play: as de acessibilidade e as que mexem em outros apps (PR 2). */
    // executar_shell (20/11/2026, debug): comando livre como `adb shell` deixa a IA fazer `pm install`/`pm disable-user`,
    // justamente o que INSTALL_APK e FREEZE_APPS tiram da Play. As ferramentas prontas continuam.
    val PLAY_REMOVED_MCP_TOOLS = AI_ACCESSIBILITY_TOOLS + setOf("instalar_apk", "executar_shell", "test_mute", "measuring")

    /** A ferramenta do MCP existe nesta versão? */
    fun mcpToolAllowed(name: String, play: Boolean): Boolean = !play || name !in PLAY_REMOVED_MCP_TOOLS

    /**
     * PR 2 — poderes sobre outros apps e sobre o aparelho que a política "Abuso de dispositivo e rede" pode ler como
     * interferência, ou que contornam uma permissão que a loja nega a launchers:
     *  - INSTALL_APK: instalar APK pelo shell (`pm install`) contorna REQUEST_INSTALL_PACKAGES, que a Play só dá a
     *    loja de apps; na versão da Play a pessoa instala pela Play Store.
     *  - FREEZE_APPS: congelar (`pm disable-user`) apps de outros; descongelar continua valendo.
     *  - LEND_POWERS: emprestar o shell (servidor Shizuku) e o Device Owner (servidor Dhizuku) a outros apps.
     *  - READ_PAIRING_CODE: ler na tela das Configurações o código de pareamento pela acessibilidade; na Play a pessoa
     *    digita o código no teclado da janela (sempre existiu).
     */
    enum class Power {
        INSTALL_APK, FREEZE_APPS, LEND_POWERS, READ_PAIRING_CODE,
        /**
         * PR 3 — vídeo de fonte que a pessoa cola. Players de IPTV são removidos da Play por denúncia de detentores de
         * direitos mesmo vazios (36 em 2026, Smarters entre eles); o próprio Stremio ficou 19 dias fora. Na Play:
         *  - LIVE_TV_LISTS: contas de TV ao vivo (Xtream e listas M3U). Sem conta, somem junto a TV ao vivo, a TV de
         *    volta, a gravação e os Filmes/Séries que vinham dessas contas (PlayerArmazem é o ponto único);
         *  - ADDON_STREAMS: o recurso `stream` dos add-ons (de onde tocar). Catálogo, ficha e legenda continuam.
         * Mídia da casa (pasta compartilhada, Jellyfin, Plex, DLNA, pendrive), rádio e podcasts ficam.
         */
        LIVE_TV_LISTS, ADDON_STREAMS,
        /**
         * Rede do Sofaly (01/12/2026, Paulo: "tudo bem se der apenas para ficar nos extras"): fixar a VPN da casa
         * pelo Device Owner (HomeVpn) e, adiante, o motor de rede próprio. Na versão da Play, nada de VPN.
         */
        HOME_VPN,
        /**
         * TV ao vivo oficial (01/12/2026, Paulo: "o caminho mais seguro"): catálogo curado de canais abertos que a própria
         * emissora publica ([br.paulo.tvlauncher.player.CanalOficiais]). Na versão da Play fica DESLIGADO por enquanto:
         * a Play já remove players de TV ao vivo por denúncia de terceiros, e só vale arriscar o catálogo lá depois de
         * a lista ter termos conferidos canal a canal e de o Paulo decidir. Fora da Play (APK do site) liga normal.
         */
        OFFICIAL_CATALOG,
        /**
         * Virar Device Owner pela própria TV (VirarDono): desativa o Google Play Services por alguns segundos para a
         * checagem de contas do Android deixar passar o `dpm set-device-owner`. Na política "Abuso de dispositivo e rede"
         * isso lê como interferir num serviço do Google e contornar uma proteção do sistema. Na Play não existe: quem
         * quer o Device Owner usa o PC (`dpm set-device-owner`, docs/device-owner.md). Fora da Play nada muda.
         */
        DEVICE_OWNER_TRICK,
        /** Ligar o app Shizuku OFICIAL pelo nosso shell (OfficialShizuku): sem servidor nosso, só a partida, depois do PIN. */
        OFFICIAL_SHIZUKU_START,
        /** Delegar escopos do Device Owner a um app pelo `setDelegatedScopes` do Android (DelegacaoDono), depois do PIN. */
        DELEGATE_OWNER_SCOPES,
        /** Congelar/ocultar apps de outros pela API oficial do Device Owner (`setApplicationHidden`), nunca pelo shell. */
        FREEZE_AS_OWNER,
    }

    /**
     * Poderes que a versão da Play COMPLETA mantém (07/12/2026, Paulo: "a versão da play é a completa, nada é excluído";
     * estudo com política e fonte por item em play-loja/riscos-play-completo.md). Entram um a um, em PRs separados, cada
     * um com o aviso e a declaração que a política pede:
     *  - READ_PAIRING_CODE: ler o código das Configurações pela acessibilidade, só durante o pareamento, sob o aviso
     *    "Concordo" da acessibilidade (AcessibilidadeAvisoActivity); o teclado da janela continua como saída;
     *  - DEVICE_OWNER_TRICK: virar dono pela TV mantém o truque do Google Play Services, mas só depois da janela de
     *    confirmação (VirarDono.perguntar) que lista o que será feito: a regra "Abuso de dispositivo" proíbe interferir
     *    de forma NÃO autorizada (answer/9888379) e aqui a pessoa autoriza antes. Risco que resta: lerem a checagem de
     *    contas como contornar proteção do sistema (sem caso achado);
     *  - OFFICIAL_SHIZUKU_START: o Sofaly liga o app Shizuku oficial (da Play) pelo adb próprio, depois do PIN; quem
     *    autoriza cada app é o Shizuku, e o servidor embutido (LEND_POWERS) continua fora da Play.
     *  - LIVE_TV_LISTS: player VAZIO de listas Xtream/M3U da própria pessoa (nenhuma lista nossa), atrás dos termos com
     *    "Concordo" ([br.paulo.tvlauncher.player.ListTerms], barreira em PlayerArmazem.adicionar), com a ficha dizendo que o
     *    app não fornece conteúdo e uma versão reserva sem listas pronta se a Play reclamar (riscos-play-completo.md, item 16).
     *  - ADDON_STREAMS (08/12/2026): o recurso `stream` dos add-ons que a PESSOA instala, atrás do aceite próprio dos add-ons
     *    ("quem instala responde pelo conteúdo", AddonsTv.aceitou): mesmo modelo do player vazio de listas. O Sofaly não
     *    sugere nenhum add-on de `stream` na Play (RecommendedAddons.toShow) nem traz um instalado. Na versão reserva sai junto
     *    com as listas. Risco: o mesmo das listas (denúncia de detentor de direitos); sem regra da Play que o proíba achada.
     *  - OFFICIAL_CATALOG: TV ao vivo OFICIAL por país: a live que a própria emissora publica, tocada no player embutido
     *    do YouTube (IFrame API, nada por cima do vídeo), sem redistribuir sinal; nenhum conteúdo nosso nem de lista de
     *    terceiro. Paulo, 07/12/2026: Play completa. Sem regra da Play que o proíba achada; não verifiquei com a revisão.
     *  - FREEZE_AS_OWNER (08/12/2026, riscos-play-completo.md item 9): congelar apps de outros volta à Play, mas só quando
     *    SOMOS o Device Owner, pela `setApplicationHidden` (API oficial de gestão, a mesma do controle parental); o
     *    `pm disable-user` pelo shell continua fora da Play (FREEZE_APPS). Sem dono, nada congela. Não verifiquei se a Play
     *    aceita; sem regra achada que proíba.
     *  - DELEGATE_OWNER_SCOPES: no lugar do servidor Dhizuku (LEND_POWERS, fora da Play), o Device Owner delega a um app
     *    escolhido, pelo mecanismo oficial do Android, só escopos de gestão de apps (DelegacaoDono); a pessoa escolhe e revoga.
     */
    val KEPT_ON_PLAY = setOf(Power.READ_PAIRING_CODE, Power.DEVICE_OWNER_TRICK, Power.LIVE_TV_LISTS, Power.ADDON_STREAMS,
        Power.OFFICIAL_SHIZUKU_START, Power.OFFICIAL_CATALOG, Power.DELEGATE_OWNER_SCOPES,
        Power.FREEZE_AS_OWNER)

    /**
     * Versão RESERVA da Play (07/12/2026, riscos-play-completo.md item 16): o build `-Pplay -PplayReserva` tira as listas
     * de TV do usuário, para publicar se a Play reclamar do player de listas. Ligada só no `LauncherApp.onCreate` pela
     * constante do build; nada a liga em tempo de execução nem à distância.
     */
    @Volatile var reserve: Boolean = false

    /** O que a versão reserva tira do que a Play completa mantém: tudo que toca vídeo de fonte que a pessoa traz. */
    val OFF_IN_RESERVE = setOf(Power.LIVE_TV_LISTS, Power.ADDON_STREAMS)

    /** O poder existe nesta versão? Fora da Play, todos; na Play, só os de [KEPT_ON_PLAY] (e, na reserva, sem [OFF_IN_RESERVE]). */
    fun allowed(power: Power, play: Boolean): Boolean = !play || (power in KEPT_ON_PLAY && !(reserve && power in OFF_IN_RESERVE))

    /**
     * Pode congelar apps de outros? Fora da Play, sempre (shell ou dono). Na Play, só como Device Owner ([owner]): o ponto
     * único dos menus e das rotinas; o shell em si segue barrado por [Power.FREEZE_APPS] em `Congelar.definir`.
     */
    fun mayFreeze(play: Boolean, owner: Boolean): Boolean =
        allowed(Power.FREEZE_APPS, play) || (owner && allowed(PlayPolicy.Power.FREEZE_AS_OWNER, play))

    /** A IA pode agir pela acessibilidade (tecla global, texto no campo de outro app)? Na Play, nunca. */
    fun aiMayUseAccessibility(play: Boolean): Boolean = !play
}
