package br.paulo.tvlauncher.backup

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.backup.BackupNoturno
import br.paulo.tvlauncher.RecuperacaoTv
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.Timer
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilDados
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Unifi
import br.paulo.tvlauncher.network.UnifiArmazem
import br.paulo.tvlauncher.panel.ChecagensPainel
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.ServicosContas
import br.paulo.tvlauncher.player.ServicosFilmes
import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Backup COMPLETO e cifrado (10/11/2026, pedido do dono: "não tem como TUDO isso ser salvo junto do backup?").
 *
 * O backup comum (BackupConfig) leva só grade, despertador, DNS e rotinas, em JSON aberto. Este leva também o que é
 * segredo, por isso sai trancado com uma senha do dono (CofreBackup) e nunca em claro:
 *  - preferências: as do backup comum + "player" + "painel_seguro" (o PIN, só o resumo PBKDF2) + "mcp_seguro" (clientes
 *    e logins do MCP: o conector do claude.ai continua valendo) + "unifi_seguro" + "tunel_seguro";
 *  - segredos que o Keystore cifra (a chave do Keystore morre no reset, então vão em claro DENTRO do cofre e são
 *    cifrados de novo pelo Keystore da instalação nova): contas de TV ao vivo, chave do UniFi, chave do Tailscale;
 *  - arquivos: os pequenos do player (favoritos, controle parental, posições..., e desde a ideia 11 as cópias de cada
 *    perfil, ex.: favoritos@ana.json) e o "crachá" do Tailscale
 *    (tunel/tailscaled.state): a TV volta com o MESMO endereço .ts.net, sem QR de login. Isso vale para a MESMA TV
 *    (depois de um reset); "TV nova em 2 minutos" (MudarDeTv) exporta com outraTv = true e deixa de fora o crachá e os
 *    ids do aparelho no AdGuard ([IDENTIDADE_DA_TV]): a TV antiga continua ligada e as duas não podem ser o mesmo nó.
 * O que o Android não deixa nenhum app copiar (contas Google, Wi-Fi, logins de outros apps) fica de fora.
 * Auditoria de 10/11/2026: entraram também "extras", "cenas", "casa_ha" (+ o token do Home Assistant em "segredos"),
 * "modo_visita", "aviso_chuva" e "clima" ("timer" é passageiro). Ficam de fora DE PROPÓSITO: ver [FORA_DE_PROPOSITO].
 */
object BackupCompleto {
    private const val TAG = "TvLauncher.BackupCompleto"
    const val LIMITE_BYTES = CofreBackup.LIMITE_BYTES        // o texto aberto; um backup real tem dezenas de KB

    /** Preferências que vão inteiras, além das do backup comum (BackupConfig.ARQUIVOS). */
    val PREFS_EXTRAS = listOf("player", "painel_seguro", "mcp_seguro", "unifi_seguro", "tunel_seguro",
        "adguard_seguro",   // conta AdGuard DNS (27/11/2026): ids do servidor/aparelho da TV e a Família no DNS
        "browser_kids",   // lista antiga dos sites liberados no navegador infantil (02/12/2026): vale só até existir o player/browser_kids.json
        "browser_favs",   // favoritos do navegador (01/12/2026): os sites de cada perfil viajam junto
        "browser_zoom",   // tamanho da letra do navegador por site e perfil (02/12/2026): escolha da pessoa, viaja no backup
        "extras", "cenas", "casa_ha", "modo_visita", "aviso_chuva", "aviso_temperatura", "aviso_oficial", "clima",
        "home_vpn",   // VPN da casa (HomeVpn, 01/12/2026): o app de VPN que a família escolheu ("home_vpn_local" fica)
        "launch_on_boot",   // "Abrir ao ligar" velho do card: só para cópias antigas, migrado no início (CardMenu, 03/12/2026)
        "card_lock",   // controle parental do menu do card (CardMenu, 26/11/2026): apps que pedem o PIN
        "jogos",   // card Jogos (14/11/2026): grupos escolhidos, IP e app do PC
        "busca_recentes",   // 20/11/2026: as últimas buscas da pessoa (6 no máximo) viajam junto
        "painel_atalhos",   // "Seus atalhos" do painel (PanelShortcuts, 20/11/2026): só ids de chaves e blocos, viajam junto
        "sofy",   // Sofy (20/11/2026): a chave "Sofy fala" e os tipos de fala que a pessoa calou viajam junto
        "companion",   // celular como parceiro (24/11/2026): calibração de cada TV e atraso do som de cada saída
        "sofy_learning",   // 24/11/2026: o que a Sofy aprendeu da casa (hábito de uso por hora, pico); o do aparelho fica em "observer"
        "agenda_perfis",   // agenda da família (degrau 2, 16/11/2026): perfil troca sozinho no horário
        "gravacao",   // gravação (14/11/2026): a pasta da rede de reserva
        "nuvem",   // Na rede › OneDrive/Dropbox (14/11/2026): o id do app Microsoft e a chave do Dropbox que o dono digitou
        "sincronizar_filmes",   // Trakt/Simkl (14/11/2026): o que sincronizar, de qual perfil, e as listas escolhidas
        "ouvir",   // Ouvir (17/11/2026): rádio continua ao sair da tela (e, depois, os ajustes dos podcasts)
        "pacote_icones", "fundo_meu",   // degrau 1 (15/11/2026): pacote de ícones e "Meu fundo" (caminho, brilho, contraste)
        "custom_icons",   // plugins visuais (18/11/2026): ícone trocado à mão, app por app (o OK dos plugins NÃO vai: é por certificado desta TV)
        "cruz_apps",   // cruz (18/11/2026): em que categoria cada app mora ("Mover para…"), fixados no topo e aberturas
        "world_options", "app_folders", "app_names",   // 22/11/2026: ordem/nome/escondido de cada mundo, pastas e nomes trocados dos apps
        "addons",   // addons no protocolo do Stremio (16/11/2026): a lista instalada e o aceite dos termos
        "backup_recuperacao",   // elevação 19.6: só a parte PÚBLICA da chave de recuperação (a TV restaurada segue trancando com ela)
        "catalogo_pasta",   // elevação 8.2: o "pôster e sinopse" das pastas ligado e os nomes corrigidos à mão
        "perfil_nomes",   // 01/12/2026: o nome de cada perfil ("Ana" em vez do usuário do e-mail) e a marca "manual|<conta>" do painel
        "local_profiles")   // 01/12/2026: os perfis locais, pessoas sem conta Google (LocalProfileStore: id e data de criação)
    /**
     * Preferências que NÃO vão, de propósito (o AuditoriaTempoTest confere que nenhuma outra ficou esquecida):
     * "confirmacoes" (restaurar um backup não pode liberar nada sem o PIN, ver ConfirmacoesTv), "painel_log" (registro),
     * "atualizador", "aviso_tv" e "loja_curada" (estado passageiro ou cache baixado de novo).
     */
    val FORA_DE_PROPOSITO = setOf("confirmacoes",
        "campainha_em",   // hora da última campainha (03/12/2026): arquivo em noBackupFilesDir para o ":player" ler, passageiro (3 min)
        "cast_pins",   // certificados fixados dos Chromecasts (03/12/2026): confiança de ESTA TV, outra TV refaz o pino no 1º envio
        "browser_hist",   // histórico do navegador por perfil (02/12/2026): o que cada pessoa visitou é privado e não viaja no backup
        "home_vpn_local",   // "nós fixamos esta VPN" só vale no aparelho que fixou (HomeVpn.aplicada)
        "familia_link", "familia_vistos", "plugins",   // vistos: passageiros, números dos celulares
          // plugins: o OK vale para o certificado desta TV
        "wallpaper_plugins",   // plugins de fundo (18/11/2026): o OK também é por certificado desta TV
        "plugin_tiles",   // botões de outros apps (24/11/2026): OK por certificado desta TV, como "plugins"
        "sofy_recipes",   // receitas da rede de Sofys (27/11/2026): lista baixada e placar da sombra desta TV (refaz sozinho)
        "sofy_lessons",   // lições da caça (02/12/2026): a história desta TV (instalações, saídas, PIN), não da casa
        "sofy_fleet",   // rede de Sofys (27/11/2026): quando mandou e o estado de cada caso, desta TV só (o segredo fica em noBackupFilesDir)
        "extension_health", "plugin_catalog", "plugin_widgets",   // 24/11/2026: placar de saúde dos plugins e vitrine baixada (refaz sozinho)
        "icon_pack_frozen",   // pacotes que NÓS congelamos nesta TV (na outra o pacote nem está congelado)
        "home_handover",   // HOME devolvida ao Google (HomeHandoverRules, 02/12/2026): vale só nesta TV; restaurar não pode reabrir nem desfazer a devolução
        "boot_cortina",   // último boot em que a cortina do boot entrou (BootCurtain, 08/12/2026): número do boot desta TV
        "wifi_owners",   // donos de rede Wi-Fi salva DESTA TV (WifiOwners, 01/12/2026): na outra são outros (relê sozinho)
          // degrau 3: o link da família não viaja no backup (restaurar = link novo)
        "emprestimo_shell", "emprestimo_dono",   // empréstimos: restaurar não pode ligar poder emprestado sem o PIN (e o uid de cada app muda entre aparelhos)
        "fichas",   // 19/11/2026: só a marca "buscas antigas já liberadas" do cache de fichas desta TV
        "convite_simkl",   // 20/11/2026: só a conta de convites do dia (zera sozinha)
        "abertura_pronta",   // rodada 15: só cache das marcações do IntroDB (refaz sozinho)
        "painel_aparelhos",   // item 9 (Brainstorm 26/11): celulares pareados são desta TV; restaurar não reabre acesso
        "painel_papeis",   // elevação 18.1: convites (família/convidado) não viajam: restaurar não pode reabrir acesso revogado
        "mudar_tv",   // elevação 19.7: a fila dos apps que faltam é desta TV, depois de receber de outra
        "seletor_docs",   // seletor de pastas (#380): a última pasta de cada app é um caminho DESTA TV (pen drive, armazenamento)
        "factory_baseline",   // 22/11/2026: a foto de como ESTA TV estava antes da Sofaly (FactoryBaseline)
        "desfazer",   // elevação 2.11: os passos de desfazer são desta TV e destes dias
        "nao_perturbe", "config_busca",   // elevação 11.4/12.2: fila de avisos guardados e "mexidos há pouco" são passageiros
        "mtp_permitidos", "painel_log", "atualizador", "aviso_tv", "loja_curada",
        "parts",   // refatoração G: última tentativa e resultado de cada parte sob demanda, desta TV (refaz sozinho)
        "cartoes_cache",   // cartões da tela inicial (HomeCards): cotação guardada e falhas dos serviços medidas daqui
        "weather_scene",   // cena do fundo "Com o tempo" (StripBackground.PREFS_SCENE): relógio monotônico desta TV e deste boot
        "ceu",   // cache do TLE da Estação Espacial (protetor com tempo): renovado a cada 12 h, de outro aparelho não vale
        "compatibilidade",   // medidas do "acordar" deste aparelho (CompatibilidadeTv): de outro aparelho não valem
        "player_exits",   // PlayerExits: a hora da última saída do :player lida NESTE aparelho (ApplicationExitInfo)
        "qualidade_tv",   // TV ao vivo: banda, travadas e resolução real medidas NESTA rede e neste aparelho (QualidadeTv)
        "observer",   // Observador (20/11/2026): leituras, registro e recados DESTA TV; de outro aparelho não dizem nada (o que a Sofy aprende da casa mora em "sofy_learning", que vai)
        "app_storage",   // pen drive (20/11/2026): volume adotado, apps movidos e velocidade medida são DESTE pen drive nesta TV
        "google_home_trim",   // launcher do Google parado (GoogleHomeTrimTv): contagem e horários desta TV
        "on_demand",   // congelar sob demanda (OnDemandTv): o congelamento é desta TV; na outra o app nem está congelado
        "aot",   // versão já compilada (CompilarAot): é do APK instalado, não da configuração
        "cobranca",   // plano comprado (CobrancaPlay): vem sempre da Play, nunca de um backup (restaurar não pode virar Ultra)
        "roteiro",   // respostas do "Conferir na TV" (ConferirTvActivity): valem só para a versão em que foram dadas
        "podcast_starter",   // "já seguiu os sugeridos" (PodcastStarter): marca desta TV; os podcasts seguidos vão no backup do player
        // Cuidar de longe (CuidarDeLongeTv): o consentimento é de quem mora com ESTA TV; restaurar em outra não pode levá-lo.
        "cuidar_de_longe",
        "relay",   // decisão A (26/11/2026): a identidade do relay é DESTA TV (Keystore); restaurar em outra clonaria o id
        // Degrau 4 (17/11/2026). "receitas": a receita ativa e a foto do "Desfazer" são do momento desta TV (os ajustes já vão
        // pelo backup). "familia_video": a lista aponta para vídeos que não vão no backup. "entre_tvs": restaurar não pode
        // abrir a conversa com as outras TVs da casa sem a pessoa ligar de novo (como o "familia_link").
        "receitas", "familia_video", "entre_tvs",
        // Aceite de mandar dados ao Trakt/Simkl (SincronizarActivity, 16/11/2026): é de quem está nesta TV; restaurar pergunta de novo.
        "sync_consentimento",
        "package_migration",   // troca de pacote (PackageMigration.kt): a etapa é de cada app e desta TV
        "timer",   // timer é passageiro: restaurar um backup feito com o timer correndo o armaria de novo sem ninguém pedir
        "player_pin", "config_pin",   // erros do PIN no player e nas Configurações (TentativasPin): passageiro, e restaurar não pode zerar nem prender ninguém
        "despertador_estado",   // próximo toque anotado (AlarmeGarantia): um antigo restaurado daria aviso falso de alarme perdido
        "backup_noturno",   // a senha do próprio cofre (cifrada pelo Keystore: não abre em outra instalação); redefinir na TV
        "saude_acesso", "manutencao",   // estado passageiro da saúde (SaudeAcesso) e o relatório da última noite
        "sofy_ai",   // 25/11/2026: a chave da IA do dono (cifrada pelo Keystore DESTE aparelho; em outro não abre)
        "sofy_repair", "auto_pairing",   // casos de conserto e tentativas de pareamento DESTA TV
        "trava_relogio",   // como a hora automática estava ANTES da trava: vale só para este aparelho (ver TravaRelogio.kt)
        "diario",   // ideias 58/59: linha do tempo de 7 dias (passageira) e o link do dono, que se cadastra de novo pelo painel
        "uso_local",   // ideia 67: contagem de uso das telas, só para o dono ver nesta TV; nunca sai dela
        "comunidade_apps",   // ideia 70: só a data da última busca das fichas da comunidade (cache baixado de novo)
        // Auditoria de 01/12/2026 (o regex passou a pegar PREFS_*/ARQUIVO_* e dígitos): estas quatro são passageiras ou desta TV.
        "cruz",   // cruz: o último item escolhido em cada categoria e o último aberto (vale 6 h); foco da HOME, refaz sozinho
        "filtro_forcado",   // filtro noturno ligado/desligado na hora: vale até a próxima virada do horário (12 h no máximo)
        "player_vod_m3u",   // só a contagem de filmes/episódios de cada lista M3U (cache): relida na próxima carga da lista
        "reparo_wifi",   // hora do último reinício do reparo do Wi-Fi DESTA TV (trava de 6 h): de outro aparelho não vale
        "foto_perfil",   // só marca "esta foto foi enviada à mão" (FotoPerfil); a foto em si não vai no backup e a chave leva o e-mail
        // Ideias de 12/11/2026. "avisos_celular": as inscrições valem só com a chave VAPID do Keystore desta instalação
        // (inscrever de novo pelo painel). "desempenho" é medida por versão; "retrospectiva" se refaz no domingo; "presenca"
        // e "ideias_12_11" são estado passageiro. A escolha dos celulares, o Meu time e o mural moram em "extras", que vai.
        "avisos_celular", "desempenho", "retrospectiva", "presenca", "ideias_12_11",
        // "movimento" (18/11/2026): o nível que ESTE aparelho aguenta (MovimentoAdaptativo); em outro aparelho não vale.
        "movimento",
        // "painel_tls" (#34): só o nome do certificado https desta TV (ex.: tv-sala). O certificado não vai no backup, e
        // restaurar em outra TV daria a ela o nome da primeira; cada TV escolhe o seu no painel.
        "painel_tls",
        // "painel_tls_publico" (item 26, 27/11/2026): tentativas e espera do certificado *.<id>.lan.sofaly.tv DESTA TV
        // (o nome leva o id do relay dela; o certificado e as chaves ficam em noBackupFilesDir).
        "painel_tls_publico",
        // "volume_lg" (ideia 49): IP e código de pareamento da LG desta casa. Em outra TV/casa apontaria para a LG errada;
        // parear de novo leva um minuto (ComandosExtras lg_*).
        "volume_lg",
        // Ideias 35 e 41 (14/11/2026): a central de avisos da TV (passageira) e as medidas de espaço livre por dia (valem
        // só para o armazenamento deste aparelho).
        "aviso_tv_historico", "saude_tendencia",
        // "info_externa" (serviços de filmes, 14/11/2026): só contadores de cota e a data da última nota do IMDb (que saiu em 16/11/2026).
        "info_externa")
    /** Chaves que o Keystore cifrou: não servem em outra instalação. O valor em claro vai em "segredos". */
    private val CHAVES_DO_KEYSTORE = setOf("chave_cifrada", "chave_iv") + CasaHA.CHAVES_DO_KEYSTORE
    /** Arquivos pequenos do player (files/player). O contas.json fica de fora: vai decifrado em "segredos". */
    val ARQUIVOS_PLAYER = listOf("favoritos.json", "recentes.json", "ocultas.json", "liberadas.json", "posicoes.json",
        "interesses_series.json", "interesses_filmes.json", "series_ultimos.json", "series_progresso.json", "historico_estavel.json", "series_tirados.json",
        "parental.json", "ultimo.json", "radios.json", "ano_canais.json",
        "podcasts.json", "podcast_posicoes.json",   // rodada 2: rádios favoritas, minutos por canal
        "browser_kids.json")   // sites liberados no navegador do modo infantil (caça 03/12/2026: saíram das prefs "browser_kids")
    private const val ESTADO_TUNEL = "tailscaled.state"

    /**
     * Identidade DESTA TV dentro das preferências que vão no backup: ids do aparelho na conta AdGuard (o DNS privado
     * dele) e a assinatura das regras já gravadas. Ficam de fora quando o backup vai para OUTRA TV (MudarDeTv), como o
     * crachá do Tailscale: a TV antiga segue ligada, e as duas com o mesmo id brigariam. A TV nova liga de novo e ganha o seu.
     */
    val IDENTIDADE_DA_TV = mapOf("adguard_seguro" to setOf("aparelho", "host", "assinatura"),
        // O nome no Tailscale e o endereço são desta TV (03/12/2026): a TV nova escolhe o dela (sofaly-<nome>).
        "tunel_seguro" to setOf("nome", "prefixo", "hostname"))

    /** Tira de [prefs] (as preferências do backup, por arquivo) a identidade desta TV. Pura. */
    fun tirarIdentidadeDaTv(prefs: JSONObject) {
        for ((nome, chaves) in IDENTIDADE_DA_TV) prefs.optJSONObject(nome)?.let { p -> chaves.forEach { p.remove(it) } }
    }

    /**
     * Segredo que existia e não abriu na hora do backup (Keystore fora): o backup leva o nome em "unreadable" em vez de
     * fingir que não havia nada. Restaurar mantém as chaves cifradas que a TV tem hoje nessas preferências (na mesma TV
     * podem ter voltado a abrir); antes a cópia apagava as contas de TV ao vivo e as chaves.
     */
    val GUARDA_DO_ILEGIVEL = mapOf(
        "unifi" to ("unifi_seguro" to setOf("chave_cifrada", "chave_iv")),
        "adguard" to ("adguard_seguro" to setOf("chave_cifrada", "chave_iv")),
        "tailscale" to ("tunel_seguro" to setOf("chave_cifrada", "chave_iv")),
        "casa_ha" to ("casa_ha" to CasaHA.CHAVES_DO_KEYSTORE))

    /** Põe em [extras] as chaves cifradas de hoje ([atuais] = preferências desta TV) de cada segredo [ilegiveis]. Pura. */
    fun manterChavesIlegiveis(extras: JSONObject, ilegiveis: Set<String>, atuais: (String) -> JSONObject) {
        for (nome in ilegiveis) {
            val (arquivo, chaves) = GUARDA_DO_ILEGIVEL[nome] ?: continue
            val alvo = extras.optJSONObject(arquivo) ?: continue   // o backup não mexe neste arquivo: a TV fica como está
            val hoje = atuais(arquivo)
            for (k in chaves) if (hoje.has(k)) alvo.put(k, hoje.get(k)) else alvo.remove(k)
        }
    }
    /** No máximo tantas cópias por perfil vão no backup (8 contas x 5 arquivos já sobra). */
    const val MAX_COPIAS_PERFIL = 84

    /**
     * Arquivo de files/player que vai no backup: os fixos e, desde a ideia 11 (perfis de verdade), as cópias de cada
     * perfil (favoritos@ana.json, posicoes@ana.json...; ver PerfilDados.ehCopiaDePerfil).
     */
    fun arquivoPlayerPermitido(nome: String): Boolean = nome in ARQUIVOS_PLAYER || PerfilDados.ehCopiaDePerfil(nome)

    /**
     * Backup de antes de 03/12/2026 (revisão da caça): a lista dos sites liberados no navegador infantil só vinha nas prefs
     * "browser_kids". Na TV de hoje vale o arquivo player/browser_kids.json, que o restaurar não tocava (o backup não o
     * traz): a lista do backup era ignorada calada. Sem o arquivo no backup e com as prefs nele, a lista das prefs vira o
     * arquivo (vazia = "[]", o lado seguro). Null = nada a converter.
     */
    fun kidsSitesFromLegacyPrefs(arquivosDoBackup: Set<String>, extras: JSONObject): ByteArray? {
        if ("player/${br.paulo.tvlauncher.web.BrowserKids.SITES_FILE}" in arquivosDoBackup) return null
        val prefs = extras.optJSONObject("browser_kids") ?: return null
        val sites = prefs.optJSONObject("sites")?.takeIf { it.optString("t") == "s" }?.optString("v")
        return br.paulo.tvlauncher.web.BrowserKids.toJson(br.paulo.tvlauncher.web.BrowserKids.parse(sites)).toByteArray()
    }

    /**
     * As cópias de perfil na ordem em que entram no backup (cabem só [MAX_COPIAS_PERFIL]): primeiro as dos perfis que
     * existem na TV agora ([vivos] = chaves curtas), depois as órfãs (de uma conta que saiu); cada grupo em ordem
     * alfabética. Por quê: cortar só por ordem alfabética podia deixar de fora a cópia de um perfil vivo. Pura.
     */
    fun ordenarCopias(copias: List<String>, vivos: Set<String>): List<String> =
        copias.sortedWith(compareBy<String>({ chaveDaCopia(it) !in vivos }, { it }))

    /** "favoritos@ana.json" -> "ana". */
    private fun chaveDaCopia(nome: String): String = nome.substringAfter('@').substringBeforeLast('.')

    /** O caminho que o importar aceita (o ensaio da ideia 64 confere com a mesma regra). */
    fun caminhoPermitido(caminho: String): Boolean =
        caminho == "tunel/$ESTADO_TUNEL" || (caminho.startsWith("player/") && arquivoPlayerPermitido(caminho.removePrefix("player/")))
    private const val LIMITE_ARQUIVO = 512 * 1024

    /**
     * Monta o backup e tranca com [senha]. Lento (PBKDF2): fora da thread da tela. [outraTv] = vai para outro aparelho
     * (MudarDeTv): sem o crachá do Tailscale nem a [IDENTIDADE_DA_TV].
     */
    fun exportar(ctx: Context, senha: String, outraTv: Boolean = false): String {
        val app = ctx.applicationContext
        val prefs = JSONObject()
        for (nome in BackupConfig.ARQUIVOS + PREFS_EXTRAS) {
            val p = BackupConfig.exportarArquivo(app.getSharedPreferences(nome, Context.MODE_PRIVATE))
            if (nome in PREFS_EXTRAS) for (k in CHAVES_DO_KEYSTORE) p.remove(k)
            prefs.put(nome, p)
        }
        if (outraTv) tirarIdentidadeDaTv(prefs)
        // O "Sim" de "Ajudar outras casas" é de quem está na frente desta TV: nunca vai no arquivo (04/12/2026).
        prefs.optJSONObject("extras")?.let { e -> CONSENTIMENTOS_DA_TV.forEach { e.remove(it) } }
        val segredos = JSONObject()
        val ilegiveis = mutableListOf<String>()
        // Existe e não abriu (Keystore fora) é diferente de não existir: antes os dois viravam "nada", e restaurar a cópia
        // apagava as contas de TV ao vivo da TV. Agora o nome vai em "unreadable" e o importar não mexe no que a TV tem.
        fun segredo(nome: String, existe: Boolean, valor: String?) { if (valor != null) segredos.put(nome, valor) else if (existe) ilegiveis += nome }
        val iptv = PlayerArmazem.fontesParaBackup(app)
        if (iptv != null) segredos.put("iptv", JSONArray(PlayerDados.fontesParaJson(iptv))) else ilegiveis += "iptv"
        segredo("unifi", UnifiArmazem.temChave(app), UnifiArmazem.chave(app))
        segredo("adguard", br.paulo.tvlauncher.network.AdGuardStore.temChave(app), br.paulo.tvlauncher.network.AdGuardStore.chave(app))
        segredo("tailscale", TunelTailscale.temChave(app), TunelTailscale.chave(app))
        segredo("casa_ha", CasaHA.temToken(app), CasaHA.tokenParaBackup(app))
        segredo("servicos", ServicosContas.ilegivel(app), ServicosContas.paraBackup(app))   // contas dos serviços de filmes e séries
        if (ilegiveis.isNotEmpty()) {
            segredos.put("unreadable", JSONArray(ilegiveis))
            Log.w(TAG, "segredos que não abriram ficaram fora do backup: $ilegiveis")
            runCatching { br.paulo.tvlauncher.observer.RegistroErros.gravar(app, "backup", IllegalStateException("segredos ilegíveis no backup: $ilegiveis")) }
        }
        val arquivos = JSONObject()
        val pastaPlayer = PlayerArmazem.pasta(app)
        for (n in ARQUIVOS_PLAYER) lerPequeno(File(pastaPlayer, n))?.let { arquivos.put("player/$n", it) }
        // Perfis de verdade (ideia 11): as cópias de cada perfil vão junto, com os mesmos nomes.
        val vivos = runCatching { Perfil.perfis(app).map { PerfilDados.sanitizar(it) }.toSet() }.getOrDefault(emptySet())
        val copias = ordenarCopias(pastaPlayer.list()?.filter { PerfilDados.ehCopiaDePerfil(it) }.orEmpty(), vivos)
        if (copias.size > MAX_COPIAS_PERFIL) Log.w(TAG, "${copias.size - MAX_COPIAS_PERFIL} cópias de perfil ficaram fora do backup")
        for (n in copias.take(MAX_COPIAS_PERFIL)) lerPequeno(File(pastaPlayer, n))?.let { arquivos.put("player/$n", it) }
        if (!outraTv) lerPequeno(File(TunelTailscale.pastaEstado(app), ESTADO_TUNEL))?.let { arquivos.put("tunel/$ESTADO_TUNEL", it) }
        val claro = JSONObject().put("versao", 3).put("pacote", app.packageName).put("criadoEm", System.currentTimeMillis())
            .put("preferencias", prefs).put("segredos", segredos).put("arquivos", arquivos).toString()
        conferirTamanho(claro)
        // Elevação 19.6: com a chave de recuperação criada, o backup abre também com o código do QR.
        return CofreBackup.trancar(claro, senha, RecuperacaoTv.publica(app))
    }

    /**
     * Falha ALTO se o backup passar do que a restauração aceita ([LIMITE_BYTES]). Antes ele saía normalmente e só era
     * recusado na hora de restaurar, quando já é tarde (depois de um reset, por exemplo).
     */
    fun conferirTamanho(claro: String) {
        if (claro.length > LIMITE_BYTES) throw IllegalStateException("backup grande demais (${claro.length / 1024} KB; o limite é ${LIMITE_BYTES / 1024} KB)")
    }

    /** Conteúdo em Base64 (o crachá do Tailscale é binário), ou null se não existe / grande demais. */
    private fun lerPequeno(f: File): String? {
        if (f.isFile && f.length() > LIMITE_ARQUIVO) Log.w(TAG, "${f.name} ficou fora do backup: ${f.length() / 1024} KB")   // não some calado
        return if (f.isFile && f.length() in 1..LIMITE_ARQUIVO.toLong()) Base64.getEncoder().encodeToString(f.readBytes()) else null
    }

    /**
     * Abre o cofre, confere TUDO e só então restaura. Lança CofreBackup.SenhaErrada ou IllegalArgumentException (nada
     * mudou). Devolve quantas preferências restaurou. Quem chama reinicia o launcher depois.
     */
    fun importar(ctx: Context, envelope: String, senha: String): Int {
        val app = ctx.applicationContext
        if (envelope.length > LIMITE_BYTES * 2) throw IllegalArgumentException("arquivo grande demais")
        val claro = CofreBackup.abrir(envelope, senha)
        if (claro.length > LIMITE_BYTES || !ChecagensPainel.jsonRaso(claro)) throw IllegalArgumentException("conteúdo grande ou aninhado demais")
        val o = runCatching { JSONObject(BackupConfig.doPacoteDeHoje(app, claro)) }.getOrNull() ?: throw IllegalArgumentException("conteúdo ilegível")
        if (o.optInt("versao") != 3) throw IllegalArgumentException("versão de backup desconhecida")
        if (o.optString("pacote") != app.packageName) throw IllegalArgumentException("backup de outro app")
        val prefs = o.optJSONObject("preferencias") ?: throw IllegalArgumentException("sem preferências")

        // 1. Confere. As do backup comum passam pela validação dele (tipos conhecidos, alarmes); as extras, pela de tipo.
        val comuns = JSONObject(); val extras = JSONObject()
        for (nome in prefs.keys()) when (nome) {
            in BackupConfig.ARQUIVOS -> comuns.put(nome, prefs.getJSONObject(nome))
            in PREFS_EXTRAS -> extras.put(nome, conferirTipos(nome, prefs.optJSONObject(nome), app.getSharedPreferences(nome, Context.MODE_PRIVATE).all))
            // Preferência que esta versão não conhece mais (saiu da lista, ou virou "fora de propósito"): fica de fora.
            // Antes ela recusava o backup INTEIRO, e um backup feito numa versão antiga deixava de restaurar só porque
            // uma versão nova aposentou uma preferência. Ignorar é seguro: nada desconhecido é gravado.
            else -> Log.w(TAG, "preferência que esta versão não usa ficou de fora: $nome")
        }
        BackupConfig.validar(app, JSONObject().put("versao", 2).put("pacote", app.packageName).put("arquivos", comuns))
        val segredos = o.optJSONObject("segredos") ?: JSONObject()
        val ilegiveis = segredos.optJSONArray("unreadable")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
        // Sem "iptv" (as contas não abriram na hora do backup): as contas de TV ao vivo desta TV ficam como estão.
        val iptv = if (segredos.has("iptv")) PlayerDados.fontesDeJson(segredos.optJSONArray("iptv")?.toString()) else null
        val unifi = segredos.optString("unifi").ifEmpty { null }?.let {
            Unifi.chaveValida(it) ?: throw IllegalArgumentException("chave do UniFi inválida no backup")
        }
        val adguard = segredos.optString("adguard").ifEmpty { null }?.let {
            br.paulo.tvlauncher.network.AdGuardDns.chaveValida(it) ?: throw IllegalArgumentException("chave do AdGuard inválida no backup")
        }
        val tailscale = segredos.optString("tailscale").ifEmpty { null }
        if (tailscale != null && !TunelTailscale.chaveValida(tailscale)) throw IllegalArgumentException("chave do Tailscale inválida no backup")
        val tokenCasa = segredos.optString("casa_ha").ifEmpty { null }
        if (tokenCasa != null && !CasaHA.tokenValido(tokenCasa)) throw IllegalArgumentException("token do Home Assistant inválido no backup")
        val servicos = segredos.optString("servicos").ifEmpty { null }
        if (servicos != null && ServicosFilmes.contasDeJson(servicos).isEmpty()) throw IllegalArgumentException("contas dos serviços de filmes inválidas no backup")
        val arquivos = o.optJSONObject("arquivos") ?: JSONObject()
        val bytes = mutableMapOf<String, ByteArray>()
        for (caminho in arquivos.keys()) {
            if (!caminhoPermitido(caminho)) throw IllegalArgumentException("arquivo desconhecido no backup: $caminho")
            val b = runCatching { Base64.getDecoder().decode(arquivos.getString(caminho)) }.getOrNull()
            if (b == null || b.size > LIMITE_ARQUIVO) throw IllegalArgumentException("arquivo estragado no backup: $caminho")
            bytes[caminho] = b
        }
        kidsSitesFromLegacyPrefs(bytes.keys, extras)?.let { bytes["player/${br.paulo.tvlauncher.web.BrowserKids.SITES_FILE}"] = it }

        // 2. Restaura. Auditoria de 10/11/2026: antes o túnel era APAGADO logo no começo e, se algo falhasse depois, o
        // painel dizia "as configurações de antes foram mantidas" sem ser verdade. Agora: só mexe no túnel se o backup
        // trouxer o túnel (crachá ou chave), guarda um retrato de tudo o que vai mudar e, se falhar, volta ao retrato.
        BackupConfig.arquivoAnterior(app).writeText(BackupConfig.exportar(app))   // o comum de agora, para desfazer
        val trocaTunel = bytes.containsKey("tunel/$ESTADO_TUNEL") || tailscale != null
        if (trocaTunel) extras.put("tunel_seguro", extras.optJSONObject("tunel_seguro") ?: JSONObject())   // vazio = limpa, como o esquecer
        else extras.remove("tunel_seguro")   // o backup não traz o túnel: o de agora continua como está
        // Chave de recuperação: a desta TV vale mais que a do backup. Senão restaurar um backup velho trazia de volta uma
        // chave trocada por ter vazado (ou apagava a atual, se o backup era de antes dela). Só adota a do backup sem chave aqui.
        if (RecuperacaoTv.publica(app) != null) extras.remove(RecuperacaoTv.PREFS)
        manterAcessoDaTv(app, extras)
        extras.optJSONObject("extras")?.let { manterConsentimentosDaTv(it, BackupConfig.exportarArquivo(app.getSharedPreferences("extras", Context.MODE_PRIVATE))) }
        manterChavesIlegiveis(extras, ilegiveis) { BackupConfig.exportarArquivo(app.getSharedPreferences(it, Context.MODE_PRIVATE)) }

        // Retrato: as preferências (com as chaves do Keystore, que nesta mesma instalação continuam valendo) e os arquivos.
        val prefsAntes = JSONObject()
        for (nome in BackupConfig.ARQUIVOS + PREFS_EXTRAS) prefsAntes.put(nome, BackupConfig.exportarArquivo(app.getSharedPreferences(nome, Context.MODE_PRIVATE)))
        val destinos = bytes.keys.associateWith { caminho ->
            if (caminho.startsWith("tunel/")) File(TunelTailscale.pastaEstado(app), ESTADO_TUNEL)
            else File(PlayerArmazem.pasta(app), caminho.removePrefix("player/"))
        }
        // Todo arquivo que um passo do try pode gravar: os do backup, as contas de TV e (se o backup traz) as dos serviços
        // de filmes. Sem o servicos.json no retrato, uma falha depois dele deixava as contas do backup no lugar e o painel
        // dizia "as configurações de antes foram mantidas".
        val arquivosAntes = (destinos.filterKeys { it.startsWith("player/") }.values + PlayerArmazem.arquivoContas(app) +
            listOfNotNull(servicos?.let { ServicosContas.arquivo(app) }))
            .associateWith { if (it.isFile) it.readBytes() else null }   // null = não existia (desfazer = apagar)
        val pastaTunel = TunelTailscale.pastaEstado(app)
        val tunelAntigo = File(pastaTunel.parentFile, "tunel.antigo")

        var n = 0
        try {
            if (trocaTunel) {
                // Para o túnel (senão o processo dele regrava o crachá velho por cima) e guarda a pasta em vez de apagar.
                TunelTailscale.pararSemApagar()
                tunelAntigo.deleteRecursively()
                if (pastaTunel.exists() && !pastaTunel.renameTo(tunelAntigo)) throw IllegalStateException("não consegui guardar o túnel de antes")
            }
            n = BackupConfig.aplicar(app, comuns) + BackupConfig.aplicar(app, extras)
            if (iptv != null && !PlayerArmazem.substituirContas(app, iptv)) throw IllegalStateException("não consegui gravar as contas de TV ao vivo")
            if (unifi != null && !UnifiArmazem.definirChave(app, unifi)) throw IllegalStateException("não consegui gravar a chave do UniFi")
            if (adguard != null && !br.paulo.tvlauncher.network.AdGuardStore.definirChave(app, adguard)) throw IllegalStateException("não consegui gravar a chave do AdGuard")
            if (tailscale != null && !TunelTailscale.definirChave(app, tailscale)) throw IllegalStateException("não consegui gravar a chave do Tailscale")
            if (servicos != null && !ServicosContas.restaurarDoBackup(app, servicos)) throw IllegalStateException("não consegui gravar as contas dos serviços de filmes")
            if (tokenCasa != null && !CasaHA.definirToken(app, tokenCasa)) throw IllegalStateException("não consegui gravar o token do Home Assistant")
            for ((caminho, b) in bytes) {
                val destino = destinos.getValue(caminho)
                destino.parentFile?.mkdirs()
                val tmp = File(destino.parentFile, destino.name + ".tmp")
                try {
                    tmp.writeBytes(b)
                    if (!tmp.renameTo(destino)) throw IllegalStateException("não consegui gravar $caminho")
                } catch (e: Exception) { tmp.delete(); throw e }   // disco cheio no meio: não deixa o .tmp pela metade
            }
        } catch (e: Exception) {
            Log.w(TAG, "restaurar falhou no meio, voltando ao retrato de antes: $e")
            if (!desfazer(app, prefsAntes, arquivosAntes, if (trocaTunel) tunelAntigo else null)) throw BackupConfig.DesfazerIncompleto(e)
            throw e
        }
        // Daqui em diante a restauração já valeu: o túnel de antes só é apagado agora, e os agendamentos ficam FORA do
        // try (cada um no seu), para um erro neles não desfazer as preferências com o túnel antigo já apagado.
        tunelAntigo.deleteRecursively()
        runCatching { Despertador.agendar(app) }.onFailure { Log.w(TAG, "reagendar despertador: $it") }
        runCatching { Rotinas.agendar(app, recuperar = false) }.onFailure { Log.w(TAG, "reagendar rotinas: $it") }   // antes só o despertador; a "armada" do arquivo não roda aqui
        runCatching { Timer.reagendar(app) }.onFailure { Log.w(TAG, "reagendar timer: $it") }
        Log.i(TAG, "backup completo restaurado: $n preferências, ${iptv?.size ?: "(mantidas)"} contas de TV, ${bytes.size} arquivos")
        return n
    }

    /**
     * Troca de pacote (19/11/2026, PackageMigration.kt): os mesmos segredos do [exportar], em claro, para o app novo
     * trancá-los com o Keystore DELE. Só sai pelo MigrationProvider, que só responde ao app da nossa chave.
     */
    fun migrationSecrets(ctx: Context): JSONObject {
        val app = ctx.applicationContext
        val s = JSONObject().put("iptv", JSONArray(PlayerDados.fontesParaJson(PlayerArmazem.fontes(app))))
        UnifiArmazem.chave(app)?.let { s.put("unifi", it) }
        br.paulo.tvlauncher.network.AdGuardStore.chave(app)?.let { s.put("adguard", it) }
        TunelTailscale.chave(app)?.let { s.put("tailscale", it) }
        CasaHA.tokenParaBackup(app)?.let { s.put("casa_ha", it) }
        ServicosContas.paraBackup(app)?.let { s.put("servicos", it) }
        // Revisor 26/11: sem estes, o backup noturno do app novo não abria a senha, se desligava sozinho e esquecia o Drive.
        BackupNoturno.senhaParaMigracao(app)?.let { s.put("noturno_senha", it) }
        // Só se já existe: não cria identidade no antigo só para migrar.
        if (app.getSharedPreferences("relay", Context.MODE_PRIVATE).contains("chaves"))
            br.paulo.tvlauncher.relay.RelayTv.paraMigracao(app)?.let { s.put("relay", it) }
        DriveBackup.contaParaMigracao(app)?.let { (email, refresh) -> s.put("drive_email", email).put("drive_refresh", refresh) }
        // Também copiados como arquivo/preferência e cifrados pelo Keystore do antigo (r27, 03/12/2026): sem estes o app
        // novo não abria o midia.json (SMB, Plex, Jellyfin, nuvens; nem dava para cadastrar outra), a conta antiga do
        // OpenSubtitles e a chave da IA da Sofy.
        br.paulo.tvlauncher.player.MidiaArmazem.paraMigracao(app)?.let { s.put("media_accounts", it) }
        br.paulo.tvlauncher.player.LegendaBaixar.conta(app)?.let {
            s.put("subtitles_account", JSONObject().put("key", it.chaveApi).put("user", it.usuario).put("password", it.senha))
        }
        val sofy = JSONObject()
        for (slot in listOf("", br.paulo.tvlauncher.observer.SofyAi.BACKUP))
            br.paulo.tvlauncher.observer.SofyAi.keyForMigration(app, slot)?.let { sofy.put(slot.ifEmpty { "main" }, it) }
        if (sofy.length() > 0) s.put("sofy_ai_keys", sofy)
        return s
    }

    /**
     * No app novo, depois da cópia dos arquivos: tranca cada segredo de novo. As versões cifradas que vieram copiadas são
     * do Keystore do antigo e não abrem aqui; cada "definir" grava por cima. Um que falhe não para os outros.
     */
    fun applyMigrationSecrets(ctx: Context, s: JSONObject) {
        val app = ctx.applicationContext
        fun passo(nome: String, ok: () -> Boolean) {
            val r = runCatching(ok).getOrElse { Log.w(TAG, "migração, $nome: $it"); false }
            if (!r) Log.w(TAG, "migração: $nome não passou")
        }
        passo("iptv") { PlayerArmazem.substituirContas(app, PlayerDados.fontesDeJson(s.optJSONArray("iptv")?.toString())) }
        s.optString("unifi").ifEmpty { null }?.let { passo("unifi") { UnifiArmazem.definirChave(app, it) } }
        s.optString("adguard").ifEmpty { null }?.let { passo("adguard") { br.paulo.tvlauncher.network.AdGuardStore.definirChave(app, it) } }
        s.optString("tailscale").ifEmpty { null }?.let { passo("tailscale") { TunelTailscale.definirChave(app, it) } }
        s.optString("casa_ha").ifEmpty { null }?.let { passo("casa_ha") { CasaHA.definirToken(app, it) } }
        s.optString("servicos").ifEmpty { null }?.let { passo("servicos") { ServicosContas.restaurarDoBackup(app, it) } }
        s.optString("noturno_senha").ifEmpty { null }?.let { passo("backup noturno") { BackupNoturno.definirSenha(app, it) } }
        s.optString("relay").ifEmpty { null }?.let { passo("relay") { br.paulo.tvlauncher.relay.RelayTv.deMigracao(app, it) } }
        val email = s.optString("drive_email"); val refresh = s.optString("drive_refresh")
        if (email.isNotEmpty() && refresh.isNotEmpty()) passo("drive") { DriveBackup.guardarConta(app, email, refresh) }
        s.optString("media_accounts").ifEmpty { null }?.let { passo("media") { br.paulo.tvlauncher.player.MidiaArmazem.deMigracao(app, it) } }
        s.optJSONObject("subtitles_account")?.let { o ->
            passo("subtitles") {
                br.paulo.tvlauncher.player.LegendaBaixar.definirConta(app,
                    br.paulo.tvlauncher.player.LegendaBaixar.Conta(o.optString("key"), o.optString("user"), o.optString("password"))).isSuccess
            }
        }
        s.optJSONObject("sofy_ai_keys")?.let { o ->
            for (slot in listOf("", br.paulo.tvlauncher.observer.SofyAi.BACKUP)) o.optString(slot.ifEmpty { "main" }).ifEmpty { null }?.let { k ->
                passo("sofy_ai $slot") { br.paulo.tvlauncher.observer.SofyAi.restoreKeyFromMigration(app, slot, k) }
            }
        }
    }

    /** Volta preferências, arquivos e (se foi mexido) a pasta do túnel ao retrato tirado antes de restaurar. */
    /**
     * O motivo de uma falha de backup/restauração em palavras da TV, na língua dela (revisor 26/11: a mensagem da
     * exceção, em português fixo, ia direto para a tela).
     */
    fun motivoNaTela(ctx: Context, e: Throwable): String = when (e) {
        is CofreBackup.SenhaErrada -> ctx.getString(br.paulo.tvlauncher.resources.R.string.bk_motivo_senha)
        is IllegalArgumentException -> ctx.getString(br.paulo.tvlauncher.resources.R.string.bk_motivo_invalido)
        is java.io.IOException -> ctx.getString(br.paulo.tvlauncher.resources.R.string.bk_motivo_ler)
        else -> e.javaClass.simpleName
    }

    /** true = voltou tudo como estava. false = algum arquivo não voltou (quem chama não pode dizer "nada mudou"). */
    private fun desfazer(app: Context, prefsAntes: JSONObject, arquivosAntes: Map<File, ByteArray?>, tunelAntigo: File?): Boolean {
        var inteiro = true
        // Um arquivo por vez (revisor 26/11): o primeiro commit que falhava (disco cheio) parava o desfazer dos outros.
        for (nome in prefsAntes.keys()) try { BackupConfig.aplicar(app, JSONObject().put(nome, prefsAntes.getJSONObject(nome))) }
            catch (e: Exception) { inteiro = false; Log.w(TAG, "desfazer preferências $nome: $e") }
        for ((f, b) in arquivosAntes) try { if (b == null) f.delete() else f.writeBytes(b) } catch (e: Exception) { inteiro = false; Log.w(TAG, "desfazer ${f.name}: $e") }
        if (tunelAntigo != null) {
            val pasta = TunelTailscale.pastaEstado(app)
            if (tunelAntigo.exists()) { pasta.deleteRecursively(); if (!tunelAntigo.renameTo(pasta)) Log.w(TAG, "desfazer: o túnel de antes não voltou") }
            TunelTailscale.ajustar(app)   // religa o túnel (se o MCP estiver ligado), como estava
        }
        return inteiro
    }

    /**
     * O acesso que vale é o de hoje (revisor 26/11), pela mesma regra da chave de recuperação e de "painel_aparelhos":
     * restaurar a cópia de antes de trocar o PIN (vazado), revogar a chave de um celular ou derrubar um conector MCP
     * trazia tudo de volta; e uma cópia sem PIN apagava o PIN de hoje (e com ele o controle parental). Se a TV já tem
     * algum desses, ficam exatamente os dela; o do backup só entra numa TV que não tem nenhum (nova ou zerada).
     */
    val ACESSO_DA_TV = mapOf(
        "painel_seguro" to setOf("pin_resumo", "pin_sal", "pin_iteracoes", "fam_resumo", "fam_sal", "fam_iteracoes", "chaves_acesso"),
        "mcp_seguro" to setOf("estado"))

    /**
     * O "Sim" de "Ajudar outras casas" (fichas e rede de Sofys; ficam nas prefs "extras") é de quem mora com ESTA TV, como
     * Trakt/Simkl e Cuidar de longe: o backup não leva (a Play e a política dizem "só depois do Sim na TV"). Restaurar numa TV
     * zerada, ou trazer de outra TV, deixa desligado e a TV pergunta; na mesma TV, o que ela tem hoje fica.
     */
    val CONSENTIMENTOS_DA_TV = setOf(br.paulo.tvlauncher.observer.SofyCommunityTv.KEY_SHARE, br.paulo.tvlauncher.observer.SofyCommunityTv.KEY_FLEET)

    /** Puro (BackupAcessoTest): [doBackup] (prefs "extras" do arquivo) perde os consentimentos e ganha os de [hoje], se houver. */
    fun manterConsentimentosDaTv(doBackup: JSONObject, hoje: JSONObject) {
        for (k in CONSENTIMENTOS_DA_TV) { doBackup.remove(k); hoje.optJSONObject(k)?.let { doBackup.put(k, it) } }
    }

    internal fun manterAcessoDaTv(app: Context, extras: JSONObject) {
        for ((nome, chaves) in ACESSO_DA_TV) {
            val doBackup = extras.optJSONObject(nome) ?: continue
            val hoje = BackupConfig.exportarArquivo(app.getSharedPreferences(nome, Context.MODE_PRIVATE))
            mesclarAcesso(doBackup, hoje, chaves)
        }
    }

    /** Puro (BackupAcessoTest): [doBackup] fica com as [chaves] de [hoje] quando [hoje] tem alguma delas. */
    fun mesclarAcesso(doBackup: JSONObject, hoje: JSONObject, chaves: Set<String>) {
        if (chaves.none { hoje.has(it) }) return
        for (k in chaves) { doBackup.remove(k); hoje.optJSONObject(k)?.let { doBackup.put(k, it) } }
    }

    /** Só confere que cada item tem um tipo conhecido e um valor daquele tipo (mesmo formato do BackupConfig). */
    fun conferirTipos(nome: String, p: JSONObject?, atuais: Map<String, *> = emptyMap<String, Any>(),
                               avisar: (String) -> Unit = { Log.w(TAG, it) }): JSONObject {
        p ?: throw IllegalArgumentException("\"$nome\" não é um objeto")
        for (chave in p.keys().asSequence().toList()) {
            if (chave in CHAVES_DO_KEYSTORE) throw IllegalArgumentException("$nome/$chave não pode vir no backup")
            val item = p.optJSONObject(chave) ?: throw IllegalArgumentException("$nome/$chave não é um objeto")
            try {
                when (item.optString("t")) {
                    "b" -> item.getBoolean("v"); "i" -> item.getInt("v"); "l" -> item.getLong("v")
                    "f" -> item.getDouble("v"); "s" -> item.getString("v")
                    "ss" -> { val a = item.getJSONArray("v"); for (i in 0 until a.length()) a.getString(i) }
                    else -> throw IllegalArgumentException("$nome/$chave: tipo desconhecido")
                }
            } catch (e: org.json.JSONException) { throw IllegalArgumentException("$nome/$chave: valor do tipo errado") }
            // Voltas do PBKDF2 do PIN (auditoria 10/11): um número absurdo deixaria cada login preso por horas, e 0 ou negativo
            // quebraria a conferência; nos dois casos o PIN do painel deixaria de funcionar até ser refeito na TV.
            if (nome == "painel_seguro" && (chave == "pin_iteracoes" || chave == "fam_iteracoes") && item.optInt("v") !in PinSeguro.ITERACOES_ACEITAS)
                throw IllegalArgumentException("$nome/$chave fora da faixa")
            // A chave existe nesta TV com OUTRO tipo (uma versão nova mudou Int para Long, por exemplo): gravar o tipo do
            // backup derrubaria quem lê a chave (ClassCastException) a cada abertura. Fica de fora; vale o valor padrão.
            val atual = BackupConfig.tipoDe(atuais[chave])
            if (atual != null && atual != item.optString("t")) { avisar("$nome/$chave mudou de tipo: ficou de fora"); p.remove(chave) }
        }
        return p
    }
}
