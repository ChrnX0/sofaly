package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.content.Intent

/**
 * Abrir uma tela do app de dentro de um módulo (refatoração G, 01/12/2026). As Activities moram no :app e os módulos
 * de área não as enxergam; por isso aqui a tela vai pelo NOME da classe (o mesmo que o manifesto registra), sem gancho
 * para ligar: funciona igual em testes e no processo do app. `TvScreensTest` confere que cada nome existe e é uma
 * Activity declarada no manifesto, então um nome errado quebra o teste, não a TV.
 */
object TvScreens {
    const val MAIN = "MainActivity"
    /** Extra da HOME: abre o descanso da tela já (o "Descansar a tela" do ruído para dormir, no Rádio). */
    const val MAIN_EXTRA_REST = "descansar"
    const val CONFIG = "ConfigLauncherActivity"
    const val PLAYER = "PlayerActivity"
    const val GUEST_WELCOME = "HospedeBoasVindasActivity"
    const val APP_QUEUE = "FilaAppsActivity"
    const val PHONE_CAMERA = "PhoneCameraActivity"
    const val WAKE_ROUTINE = "RotinaAcordarActivity"
    const val CONFIRM_ROUTER = "ConfirmarRoteadorActivity"
    const val WELCOME = "BoasVindasActivity"
    const val MEET_PRO = "ConhecerProActivity"
    const val WIDGET_LAYOUT = "WidgetLayoutActivity"
    const val GAMES = "JogosActivity"
    const val NIGHTLY_BACKUP = "BackupNoturnoActivity"
    const val VAULT = "VaultActivity"
    const val REMINDERS_PUSH = "LembretesPushActivity"
    const val ABOUT = "AboutActivity"
    const val BROWSER = "BrowserActivity"
    /** TV ao vivo oficial: a live da emissora no player embutido do YouTube (02/12/2026). */
    const val LIVE_TV = "LiveTvActivity"
    const val LIVE_TV_LIST = "LiveTvListActivity"
    const val SAFE_HOME = "HomeSeguraActivity"
    const val SIMPLE_MODE = "ModoSimplesActivity"
    const val ALARM_RINGING = "AlarmeTocandoActivity"
    const val ALARMS = "AlarmesActivity"
    /** As casas pareadas (Sessão junto, ajudar de longe): o RelayCasas abre quando chega um pedido de parear. */
    const val HOUSES = "CasasActivity"
    /** A tela do Cuidar de longe (consentimento, ajuda, lembrete, "estou bem"): o CuidarDeLongeTv abre pelo nome. */
    const val CARE_SCREEN = "CuidarTelaActivity"
    /** "Começa em 2 min: … Assistir?" e o "Troque sozinho na hora" dos lembretes da grade (LembretesTv.avisar abre pelo nome). */
    const val REMINDER_SCREEN = "LembreteActivity"
    /** Serviços de filmes e séries (Trakt, Simkl, MDBList...): o convite da ficha abre já entrando num serviço. */
    const val MOVIE_SERVICES = "ServicosFilmesActivity"
    /** Extra do [MOVIE_SERVICES]: o id do serviço em que já entra (Trakt/Simkl: o código grande + QR). */
    const val MOVIE_SERVICES_EXTRA_SIGN_IN = "entrar"
    /** Telas que o catálogo da IA abre (abrir_tela: previsao, agenda; o resto já está acima). */
    const val FORECAST = "PrevisaoActivity"
    const val CALENDAR = "CalendarioActivity"
    /** A confirmação na TV de um pedido da IA (PedidoIa.mostrar e a notificação do PedidoPendente). */
    const val CONFIRM_AI = "ConfirmarIaActivity"
    /** Extra do [CONFIRM_AI]: o id do pedido que espera o OK (ConfirmarIaActivity.EXTRA_ID aponta para cá). */
    const val CONFIRM_AI_EXTRA_ID = "pedido_ia"
    /** O player de Filmes e Séries (o catálogo da IA toca um título pelo nome: VodTv.tocar). Extras em [vodIntent]. */
    const val VOD = "VodActivity"
    const val VOD_EXTRA_TYPE = "tipo"
    const val VOD_EXTRA_SOURCE = "fonte"
    const val VOD_EXTRA_ID = "id"
    const val VOD_EXTRA_EXT = "ext"
    const val VOD_EXTRA_TITLE = "titulo"
    const val VOD_EXTRA_FROM_START = "do_comeco"
    /** O painel rápido (HOME ou VOLTAR segurado, e no lugar do painel do Google): [openQuickPanel]. */
    const val QUICK_PANEL = "PainelRapidoActivity"
    /** O aviso proeminente com "Concordo" que vem ANTES de abrir a Acessibilidade do Android (política da Play). */
    const val ACCESSIBILITY_DISCLOSURE = "AcessibilidadeAvisoActivity"
    /** O aviso com "Concordo" que vem ANTES da tela do Android "acesso a todos os arquivos" (só na versão da Play). */
    const val FILES_ACCESS_DISCLOSURE = "ArquivosAvisoActivity"
    /** O aviso "Acesso remoto parado" (SaudeAvisoActivity): o painel rápido abre quando um tile precisava do shell. */
    const val HEALTH_WARNING = "SaudeAvisoActivity"
    /** Extras do [HEALTH_WARNING] (os EXTRA_* da SaudeAvisoActivity apontam para cá). */
    const val HEALTH_WARNING_EXTRA_SHELL = "shell"
    const val HEALTH_WARNING_EXTRA_TUNNEL = "tunel"
    const val HEALTH_WARNING_EXTRA_MINUTES = "minutos"
    /** Telas que a busca (BuscaActivity) abre com a resposta: rádio, podcasts e mídia da rede de casa. */
    const val RADIO = "RadioActivity"
    const val PODCASTS = "PodcastsActivity"
    const val NETWORK_MEDIA = "MidiaRedeActivity"
    /** Extra do termo buscado: [RADIO], [NETWORK_MEDIA] e [CONFIG] abrem já buscando (os EXTRA_BUSCA deles apontam para cá). */
    const val SEARCH_EXTRA = "busca"
    /** Extra do [PODCASTS]: o feed que abre direto (PodcastsActivity.EXTRA_FEED aponta para cá). */
    const val PODCASTS_EXTRA_FEED = "feed"
    /** Telas que as Configurações, as boas-vindas e os avisos abrem pelo nome (02/12/2026): ainda moram no :app. */
    const val RECEIVE_TV = "ReceberTvActivity"
    const val SOFY_MEMORY = "SofyMemoryActivity"
    const val CONNECT_CLAUDE = "ConectarClaudeActivity"
    const val CARE_FROM_AFAR = "CuidarDeLongeActivity"
    const val CONNECTED_FAMILY = "FamiliaConectadaActivity"
    const val SCOREBOARD = "PlacarActivity"
    /** O QR que entra no painel pelo celular. Extras: a página em que o celular já entra (nome de um DestinoPainel) e o título. */
    const val PANEL_QR = "EntrarPeloQrActivity"
    const val PANEL_QR_EXTRA_TARGET = "destino"
    const val PANEL_QR_EXTRA_TITLE = "titulo"
    /** O Ajuste fino: abre por cima da HOME com [openFineTune]. */
    const val FINE_TUNE = "FineTuneActivity"
    /** O cartão "Continuar daqui?" de um vídeo que outra TV da conta mandou (ContinuarOutraTv o abre). */
    const val CONTINUE_SCREEN = "ContinuarActivity"
    /** Recado em vídeo da família: com [VIDEO_MESSAGE_EXTRA_FILE], o cartão de um vídeo; sem, a lista (RecadoVideo abre). */
    const val VIDEO_MESSAGE = "RecadoVideoActivity"
    const val VIDEO_MESSAGE_EXTRA_FILE = "arquivo"

    /** Todas as telas acima (para o teste). */
    val ALL = listOf(
        NOTIFICATION_DISCLOSURE, LIST_TERMS, CONTINUE_SCREEN, VIDEO_MESSAGE,
        RECEIVE_TV, SOFY_MEMORY, CONNECT_CLAUDE, CARE_FROM_AFAR, CONNECTED_FAMILY, SCOREBOARD, PANEL_QR, FINE_TUNE,
        MAIN, CONFIG, PLAYER, GUEST_WELCOME, APP_QUEUE, PHONE_CAMERA, WAKE_ROUTINE, CONFIRM_ROUTER, WELCOME, MEET_PRO,
        LIVE_TV_LIST, ACCESSIBILITY_DISCLOSURE, FILES_ACCESS_DISCLOSURE,
        WIDGET_LAYOUT, GAMES, NIGHTLY_BACKUP, VAULT, REMINDERS_PUSH, ABOUT, BROWSER, SAFE_HOME, SIMPLE_MODE, ALARM_RINGING, ALARMS, HOUSES,
        CARE_SCREEN, REMINDER_SCREEN, MOVIE_SERVICES, FORECAST, CALENDAR, CONFIRM_AI, VOD, LIVE_TV, RADIO, PODCASTS,
        NETWORK_MEDIA, QUICK_PANEL, HEALTH_WARNING,
    )

    /** Receptores do manifesto, pelo mesmo nome de classe (o teste confere que cada um existe e está declarado). */
    const val SHUTDOWN_RECEIVER = "DesligamentoReceiver"
    /** Comandos do Ouvir para o player (roda no ":player"; OuvirEstado manda por aqui). */
    const val LISTEN_COMMAND_RECEIVER = "OuvirComandoReceiver"
    /** Fim da pausa de 5 minutos do AdGuard DNS (AdGuardTv agenda o alarme por aqui). */
    const val ADGUARD_PAUSE_RECEIVER = "AdGuardPauseReceiver"
    /** A Retrospectiva da semana (o alarme de domingo à noite monta o resumo). */
    const val RETROSPECTIVE_RECEIVER = "RetrospectivaReceiver"
    /** Gatilhos de mídia: o player (processo ":player") avisa que um filme começou ou pausou (Gatilhos.avisarDoPlayer). */
    const val TRIGGER_RECEIVER = "GatilhoReceiver"
    /** Agenda de perfis: o alarme que troca o perfil na hora marcada (AgendaPerfisTv.agendar). */
    const val PROFILE_SCHEDULE_RECEIVER = "AgendaPerfisReceiver"
    /** Rotinas por horário: o alarme da próxima rotina (Rotinas.agendar). */
    const val ROUTINE_RECEIVER = "RotinaReceiver"
    /** Gravação da TV ao vivo: o alarme de uma gravação agendada (Gravacoes.armar). Roda no ":player". */
    const val RECORDING_RECEIVER = "GravacaoReceiver"
    /** Cuidar de longe: o alarme do próximo lembrete, prazo ou "não ligou" (CuidarDeLongeTv.agendar). */
    const val CARE_RECEIVER = "CuidarReceiver"
    /** Lembretes da grade: o alarme 2 min antes do programa e o pedido de varredura vindo do ":player" (LembretesTv). */
    const val REMINDER_RECEIVER = "LembreteReceiver"
    /** Presença (quem está em casa): o alarme periódico da Presenca.agendar. */
    const val PRESENCE_RECEIVER = "PresencaReceiver"
    /** Modo hóspede: o alarme da hora da saída (ModoHospede.agendar), que limpa os apps e encerra a estadia. */
    const val GUEST_RECEIVER = "HospedeReceiver"
    /** Resposta do PackageInstaller a uma parte instalada sob demanda (PartsInstall.commitInherit). */
    const val PART_INSTALL_RECEIVER = "PartInstallResult"
    val RECEIVERS = listOf(SHUTDOWN_RECEIVER, LISTEN_COMMAND_RECEIVER, ADGUARD_PAUSE_RECEIVER, RETROSPECTIVE_RECEIVER, TRIGGER_RECEIVER,
        PROFILE_SCHEDULE_RECEIVER, ROUTINE_RECEIVER, RECORDING_RECEIVER, CARE_RECEIVER, REMINDER_RECEIVER, PRESENCE_RECEIVER,
        GUEST_RECEIVER, PART_INSTALL_RECEIVER)

    /** Aviso com "Concordo" antes de ligar o ouvinte de notificações (NotificationConsent). */
    const val NOTIFICATION_DISCLOSURE = "NotificacaoAvisoActivity"

    /** Termos com "Concordo" antes de cadastrar uma lista de canais (ListTerms). */
    const val LIST_TERMS = "ListasTermosActivity"

    /** Serviços do manifesto, pelo mesmo nome de classe. O ouvinte de notificações (TvNotifications.component). */
    const val NOTIFICATION_LISTENER = "OuvinteNotificacoes"
    /** O serviço de acessibilidade (teclas do controle, HOME, vigia de janelas). */
    const val ACCESSIBILITY_SERVICE = "AutorizaShizukuService"
    /** O serviço que grava a TV ao vivo em primeiro plano (Gravacoes manda gravar agora, a agendada e a cópia para a nuvem). */
    const val RECORDING_SERVICE = "GravacaoServico"
    val SERVICES = listOf(NOTIFICATION_LISTENER, ACCESSIBILITY_SERVICE, RECORDING_SERVICE)

    /** Extra da tela de Configurações: qual aba abre (ConfigLauncherActivity.EXTRA_ABA aponta para cá). */
    const val CONFIG_EXTRA_TAB = "aba"
    const val CONFIG_TAB_ACCOUNT = 1
    /** Com a aba das contas: abre direto a troca de endereço da conta com este id (o aviso "servidor fora do ar"). */
    const val CONFIG_EXTRA_TROCAR_CONTA = "trocar_conta"
    const val CONFIG_TAB_REMOTE = 5
    const val CONFIG_TAB_ADVANCED = 8

    /** Extra do player de TV ao vivo: id do canal (vazio = o último assistido). */
    const val PLAYER_EXTRA_CHANNEL = "canal"

    /** Nome completo da classe da tela (no pacote do código, que nunca muda). */
    fun className(screen: String): String = AppIdentity.className(screen)

    /** Intent explícita para a tela [screen] deste app (igual a `Intent(ctx, Tela::class.java)`). */
    fun intent(ctx: Context, screen: String): Intent = Intent().setClassName(ctx, className(screen))

    /**
     * O pedido do player de Filmes e Séries para um título (era o VodActivity.intent; a VodActivity usa este também,
     * então um extra novo não falta a quem abre pelo nome). Aberto de fora de uma tela (pedido do catálogo de ações,
     * 14/11/2026), o Android exige tarefa nova.
     */
    fun vodIntent(ctx: Context, type: String, sourceId: String, id: String, ext: String, title: String, fromStart: Boolean): Intent =
        intent(ctx, VOD)
            .putExtra(VOD_EXTRA_TYPE, type).putExtra(VOD_EXTRA_SOURCE, sourceId).putExtra(VOD_EXTRA_ID, id)
            .putExtra(VOD_EXTRA_EXT, ext).putExtra(VOD_EXTRA_TITLE, title).putExtra(VOD_EXTRA_FROM_START, fromStart)
            .apply { if (ctx !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /** Abre o painel rápido por cima de tudo (era o PainelRapidoActivity.abrir, que passa a chamar este). */
    fun openQuickPanel(ctx: Context) {
        try { ctx.startActivity(intent(ctx, QUICK_PANEL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) } catch (_: Exception) { /* núcleo sem tela nem Log aqui; quem chama já tem o painel rápido como atalho opcional */ }
    }

    /**
     * Abre o Ajuste fino por cima da HOME (era o FineTuneActivity.abrir, que passa a chamar este): a HOME vai junto,
     * por baixo, e o VOLTAR do ajuste cai nela.
     */
    fun openFineTune(a: Activity) {
        val home = intent(a, MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        a.startActivities(arrayOf(home, intent(a, FINE_TUNE)))
    }

    /** [a] é a tela [screen]? (o `a is Tela` de quem não enxerga a classe) */
    fun isScreen(a: Any, screen: String): Boolean = a.javaClass.name == className(screen)
}
