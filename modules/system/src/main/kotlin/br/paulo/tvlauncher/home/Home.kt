package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.ClockAge
import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import br.paulo.tvlauncher.TvAccessibility
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.ScreenOn
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.observer.StartupTrace

/**
 * Manter a NOSSA HOME com o launcher do Google (launcherx) ativo (04/11/2026).
 *
 * Por que o launcherx fica ativo: o Gemini mostra a resposta da voz em launcherx/.gemini.chat.ChatActivity, e a página
 * de um filme da busca também é dele. Com ele desativado ou oculto, a voz dava "o Google Assistente está com problema".
 *
 * Por que precisamos disto: a HomeActivity dele declara priority=2 (app de sistema privilegiado), e no resolvedor do
 * Android a prioridade maior vence antes de qualquer preferência — a persistente do Device Owner e o papel de HOME
 * não seguram. Então:
 *  - o botão HOME é tratado pelo serviço de acessibilidade (BotoesControle.tratarHome);
 *  - quem mais abrir a HOME (boot, um app, o sistema) cai na HomeActivity dele, e o serviço de acessibilidade vê a
 *    janela aparecer e traz a nossa por cima (AutorizaShizukuService.onAccessibilityEvent).
 * Com o launcherx desativado nada disto age: a HOME do sistema já é a nossa.
 */
object Home {
    private const val TAG = "TvLauncher.Home"
    const val LAUNCHERX = br.paulo.tvlauncher.observer.GoogleHomeTrim.PACKAGE   // um nome só (GoogleHomeTrim, :core)
    private const val HOME_DELE = "$LAUNCHERX.home.HomeActivity"
    const val SEGURAR_HOME_MS = 700L

    private var ultimoDesvioPainel = 0L
    /** Até quando o painel do Google pode aparecer sem ser trocado pelo nosso (só quando NÓS o abrimos: Casa > Google Home). */
    @Volatile private var googleLiberadoAte = 0L
    /** Até quando, ao aparecer o painel do Google, tocamos sozinhos no tile "Google Home" dele (abrirGoogleHome). */
    @Volatile private var tocarCasaAte = 0L
    private val principal = Handler(Looper.getMainLooper())

    /**
     * elapsedRealtime até quando o religar do serviço de teclas confere quem está na frente (08/12/2026). Fora disto só
     * os 3 primeiros minutos do boot contam (HomeDesvio.aoConectar). Quem marca: AtualizadoReceiver e o vigia do
     * serviço (Privilegio.vigiarServicoTeclas), que o religa quando o Android o deixou na lista mas desligado.
     */
    @Volatile var conferirAoConectarAte = 0L
    /** elapsedRealtime do último pedido da HOME feito por conferirFrente (0 = nenhum). */
    @Volatile private var homePedidaEm = 0L

    /**
     * O serviço de teclas acabou de ligar (ou o boot chegou): se a HOME do launcherx está na frente, traz a nossa.
     * Por quê (08/12/2026, Sala): no boot e depois de instalar, a HomeActivity dele abre ANTES de o serviço ligar; o vigia
     * de janelas (janelaApareceu) só age quando uma janela NOVA aparece, então a TV ficava na tela do Google até alguém
     * mexer. Confere por até ~8 s (a janela ativa pode demorar a existir) e só no boot ou quando [conferirAoConectarAte]
     * foi marcado: um religar qualquer (falta de memória) não tira ninguém do Gemini ou da busca.
     */
    fun aoConectarServico(ctx: Context): Boolean = conferirFrente(ctx.applicationContext, 0)

    /**
     * Boot (08/12/2026): pede a nossa HOME já no onCreate do processo, sem esperar o serviço de teclas ligar. Reboots reais
     * da Sala: o processo sobe ~0,2 s depois da HOME do launcherx, mas o serviço só liga ~2,3 s depois disso e o pedido saía
     * a ~3,4 s, com o Google na tela esse tempo todo. Só uma vez por boot (Settings.Global.BOOT_COUNT na prefs da
     * devolução), só com a HOME segurada e só como Device Owner (o dono pode abrir tela de fundo; sem ele o Android
     * descartaria o pedido sem avisar e o serviço não conferiria por [HomeDesvio.PEDIDO_VALE_MS]). Roda fora da fila
     * principal (LauncherApp). Rede de segurança: passado o prazo do pedido, confere a frente uma vez (se a HOME do Google
     * abriu por cima da nossa, troca).
     */
    fun pedirCedoNoBoot(ctx: Context, antesDePedir: () -> Unit = {}): Boolean {
        val app = ctx.applicationContext
        val agora = SystemClock.elapsedRealtime()
        if (agora >= HomeDesvio.JANELA_BOOT_MS || HomeDesvio.pediuHaPouco(agora, homePedidaEm)) return false   // o serviço foi mais rápido
        // Reboot da v491606 (08/12/2026): a tarefa nasce em app_ganchos (~1,8 s) e home_cedo_pedida só saiu em 3,07 s.
        // As marcas dizem onde foram os 1,2 s: fila do Fundo, prefs lidas do disco, PackageManager (launcherx) ou DPM (dono).
        StartupTrace.marcar("home_cedo_inicio")
        val boot = try { android.provider.Settings.Global.getInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) }
            catch (_: Exception) { -1 }
        val prefs = marcador(app)
        val ultimo = prefs.getInt(HomeDesvio.BOOT_CEDO, -1)
        StartupTrace.marcar("home_cedo_prefs")
        if (!HomeDesvio.pedirCedo(agora, boot, ultimo,
                segura = { segurarHome(app).also { StartupTrace.marcar("home_cedo_segura") } },
                dono = { br.paulo.tvlauncher.TvOwner.isOwner(app) })) return false
        StartupTrace.marcar("home_cedo_dono")
        // Cortina do boot (LauncherApp): cobre a tela ANTES do pedido, que leva ~0,8 s no boot e a nossa HOME mais ~3,4 s
        // até o 1º quadro (o Android não dá janela inicial à 1ª tela de uma tarefa HOME).
        try { antesDePedir() } catch (e: Exception) { Log.w(TAG, "cortina do boot: $e") }
        prefs.edit().putInt(HomeDesvio.BOOT_CEDO, boot).apply()
        homePedidaEm = agora
        Log.i(TAG, "boot: pedindo a nossa HOME antes do serviço de teclas ligar")
        irParaHome(app)
        StartupTrace.marcar("home_cedo_pedida")
        principal.postDelayed({ conferirFrente(app, 1) }, HomeDesvio.PEDIDO_VALE_MS + 500)
        return true
    }

    /** true = pediu a nossa HOME agora (o serviço adia o resto até ela desenhar). */
    private fun conferirFrente(ctx: Context, tentativa: Int): Boolean {
        val agora = SystemClock.elapsedRealtime()
        // Fora do boot e sem marca a resposta é DEIXAR de qualquer jeito: decide antes de perguntar a outro processo.
        if (!HomeDesvio.confereAoConectar(agora, conferirAoConectarAte)) return false
        // Já pedida há pouco (o serviço pediu e agora chega o BOOT_COMPLETED): a nossa janela ainda não desenhou, o título
        // ativo ainda é o do Google e a conferência pediria de novo, tomando a fila principal antes do 1º quadro (v491381: 0,9 s).
        // true: a HOME está a caminho, então o serviço adia o resto até ela desenhar (pedida cedo no boot ou por ele mesmo).
        if (HomeDesvio.pediuHaPouco(agora, homePedidaEm)) {
            if (tentativa == 0) StartupTrace.marcar("home_ja_pedida")
            return true
        }
        // Reboot da v491473: daqui até home_segura passavam 690 ms; as duas marcas dizem se é o PackageManager ou a prefs.
        val launcherxLigado = launcherxAtivo(ctx)
        if (tentativa == 0) StartupTrace.marcar("home_launcherx_lido")
        if (!HomeHandoverRules.seguraHome(launcherxLigado, devolvida(ctx))) return false
        if (tentativa == 0) StartupTrace.marcar("home_segura")
        val servico = TvAccessibility.service
        // Boot da Sala (08/12/2026): entre o serviço ligar e a HOME ser pedida passavam 2,0 s. rootInActiveWindow pergunta
        // à janela do launcherx, que responde na thread de tela dele, ocupada logo depois de abrir. Os eventos de uso vêm
        // do system_server: se dizem launcherx, troca sem perguntar à janela; qualquer outra resposta (outro app, nada,
        // sem permissão de uso) confere pela janela como antes, então só o caso de trocar fica mais rápido.
        // Reboot real da v491338: no boot os eventos de uso chegam ao system_server 9-13 s depois do resume, então o
        // caminho do uso quase nunca acerta ali. O título da janela ativa (getWindows) também vem do system_server, já
        // existe quando o serviço liga e não pergunta nada ao launcherx: se for o rótulo da HomeActivity dele, troca.
        // Reboot da v491473: o título acertou e os eventos de uso não; o título vem primeiro e o uso (queryEvents lê
        // arquivos do system_server) só roda quando o título não decide.
        val peloTitulo = if (servico != null) frentePeloTitulo(ctx, servico) else null
        if (tentativa == 0 && peloTitulo == null) StartupTrace.marcar("home_titulo_lido")
        val peloUso = if (servico != null && peloTitulo == null) frentePeloUso(ctx) else null
        val rapido = peloTitulo ?: peloUso?.takeIf { it == LAUNCHERX }
        val naFrente = rapido
            ?: servico?.let { s -> try { s.rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null } }
        if (tentativa == 0) StartupTrace.marcar(when {
            peloTitulo == LAUNCHERX -> if (tituloDoTopo) "home_frente_titulo_topo" else "home_frente_titulo"
            peloUso == LAUNCHERX -> "home_frente_uso"
            else -> "home_frente_janela"
        })
        when (HomeDesvio.aoConectar(agora, conferirAoConectarAte, servico != null, naFrente, tentativa)) {
            HomeDesvio.AposAtualizar.TROCAR -> {
                Log.i(TAG, "serviço de teclas religou com a HOME do launcherx na frente: trazendo a nossa")
                homePedidaEm = agora
                irParaHome(ctx)
                return true
            }
            HomeDesvio.AposAtualizar.ESPERAR -> principal.postDelayed({ conferirFrente(ctx, tentativa + 1) }, HomeDesvio.ESPERA_CONFERIR_MS)
            HomeDesvio.AposAtualizar.DEIXAR -> Unit
        }
        return false
    }

    /** Quem está na frente pelos eventos de uso dos últimos minutos (HomeDesvio.frenteDosEventos). null = sem permissão de uso ou sem evento. */
    private fun frentePeloUso(ctx: Context): String? = try {
        val (de, ate) = HomeDesvio.janelaDeUso(System.currentTimeMillis())
        val ev = ctx.getSystemService(UsageStatsManager::class.java)?.queryEvents(de, ate)
        if (ev == null) null else {
            val e = UsageEvents.Event()
            val lista = ArrayList<Pair<String, Int>>()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType in HomeDesvio.TIPOS_DE_TELA) lista += e.packageName to e.eventType
            }
            HomeDesvio.frenteDosEventos(lista)
        }
    } catch (_: Exception) { null }

    /** Rótulo da HomeActivity do launcherx na língua da TV (é o título da janela dela). Lido uma vez por processo. */
    @Volatile private var rotuloHomeDele: String? = null

    /**
     * LAUNCHERX quando a janela de app ativa tem o título da HomeActivity dele; null em qualquer outro caso (aí confere
     * pela janela, como antes). Só lê o que o system_server já tem: nada passa pela thread de tela do launcherx.
     */
    private fun frentePeloTitulo(ctx: Context, servico: AccessibilityService): String? = try {
        val pm = ctx.packageManager
        val rotulo = rotuloHomeDele ?: pm.getActivityInfo(android.content.ComponentName(LAUNCHERX, HOME_DELE), 0)
            .loadLabel(pm).toString().also { rotuloHomeDele = it }
        val janelas = servico.windows.map { w ->
            HomeDesvio.Janela(w.isActive, w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION, w.title?.toString())
        }
        val (titulo, doTopo) = HomeDesvio.tituloDaFrente(janelas)
        val nosso = ctx.applicationInfo.loadLabel(pm).toString()
        HomeDesvio.frentePeloTitulo(titulo, rotulo, nosso).also { r ->
            tituloDoTopo = r != null && doTopo
            // Reboot da v491429 (TV dormindo antes): o título não acertou e não se sabe por quê; registra o que havia.
            if (r == null) Log.i(TAG, "frente pelo título: nada; janelas=" + janelas.joinToString { "${if (it.ativa) "A" else "-"}${if (it.app) "app" else "outra"}:${it.titulo}" })
        }
    } catch (_: Exception) { null }

    /** A última resposta do título veio da janela de app do topo (nenhuma ativa ainda): só para a marca da abertura. */
    @Volatile private var tituloDoTopo = false

    fun launcherxAtivo(ctx: Context): Boolean = try {
        val ai = ctx.packageManager.getApplicationInfo(LAUNCHERX, 0)
        ai.enabled && ctx.packageManager.getApplicationEnabledSetting(LAUNCHERX) !in
            setOf(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER)
    } catch (e: Exception) { false }   // não instalado ou oculto

    /**
     * O marcador da devolução, na prefs própria (HomeHandoverRules.PREFS: fora do backup e do Desfazer). Na primeira leitura
     * traz o que o #1014 gravou na "launcher" e o apaga de lá; depois disso uma cópia velha na "launcher" não conta.
     */
    private fun marcador(ctx: Context): android.content.SharedPreferences {
        val h = ctx.getSharedPreferences(HomeHandoverRules.PREFS, Context.MODE_PRIVATE)
        if (h.getBoolean(HomeHandoverRules.MIGRADO, false)) return h
        synchronized(this) {
            if (h.getBoolean(HomeHandoverRules.MIGRADO, false)) return h
            val antiga = ctx.getSharedPreferences(HomeHandoverRules.PREFS_ANTIGA, Context.MODE_PRIVATE)
            val tinha = antiga.contains(HomeHandoverRules.CHAVE)
            h.edit().putBoolean(HomeHandoverRules.CHAVE,
                HomeHandoverRules.migrado(if (tinha) antiga.getBoolean(HomeHandoverRules.CHAVE, false) else null))
                .putBoolean(HomeHandoverRules.MIGRADO, true).apply()
            if (tinha) antiga.edit().remove(HomeHandoverRules.CHAVE).apply()
        }
        return h
    }

    /** A pessoa devolveu a tela inicial ao Google (Configurações ou adb `home_devolver`): não seguramos mais a HOME. */
    fun devolvida(ctx: Context): Boolean = marcador(ctx).getBoolean(HomeHandoverRules.CHAVE, false)

    /** Segurar a HOME (botão HOME pela acessibilidade, vigia de janelas): launcherx ativo e a HOME não devolvida. */
    fun segurarHome(ctx: Context): Boolean = HomeHandoverRules.seguraHome(launcherxAtivo(ctx), devolvida(ctx))

    /** Devolve a HOME ao Google. Marca primeiro (os vigias já param) e solta a HOME fixa do dono, se formos donos. */
    fun devolver(ctx: Context): String {
        marcador(ctx).edit().putBoolean(HomeHandoverRules.CHAVE, true).apply()
        val solta = br.paulo.tvlauncher.TvOwner.releaseHome(ctx)
        Log.i(TAG, "HOME devolvida ao Google (dono soltou a fixa: $solta)")
        // Mostra já a tela do Google: sem isto a pessoa continua vendo a nossa até apertar HOME.
        try { ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Log.w(TAG, "não abriu a HOME do Google: $e") }
        return if (solta) "devolvida (dono solto)" else "devolvida (sem dono: só os vigias pararam)"
    }

    /** Volta a ser a tela inicial: tira a marca e repõe a HOME fixa do dono. */
    fun retomar(ctx: Context): String {
        marcador(ctx).edit().putBoolean(HomeHandoverRules.CHAVE, false).apply()
        val fixa = br.paulo.tvlauncher.TvOwner.holdHome(ctx)
        Log.i(TAG, "HOME retomada (fixa do dono de volta: $fixa)")
        return if (fixa) "retomada (dono refixou)" else "retomada"
    }

    fun estadoDaHome(ctx: Context): String = "devolvida=${devolvida(ctx)} launcherx=${launcherxAtivo(ctx)} dono=${br.paulo.tvlauncher.TvOwner.isOwner(ctx)}"

    /** Abre a nossa HOME como o sistema abriria (onNewIntent com CATEGORY_HOME volta o foco ao primeiro app). */
    fun irParaHome(ctx: Context) {
        if (devolvida(ctx)) {   // a tela inicial é a do Google agora: o "ir para a HOME" de dentro do app a abre, não a nossa
            try { ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { Log.w(TAG, "não abriu a HOME do sistema: $e") }
            return
        }
        try {
            ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClassName(ctx, TvScreens.className(TvScreens.MAIN))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        } catch (e: Exception) { Log.w(TAG, "não abriu a nossa HOME: $e") }
    }

    /**
     * O painel do Google TV, de propósito (hoje só a tela Casa, para os aparelhos do Google Home). O HOME segurado e a
     * bolinha da HOME abrem o NOSSO painel (PainelRapidoActivity, 11/11/2026); por isso aqui o vigia é avisado para não
     * trocar este pelo nosso.
     * Abrir a DashboardActivity direto exige android.permission.STATUS_BAR_SERVICE (de sistema; medido: "Permission
     * Denial ... requires android.permission.STATUS_BAR_SERVICE"). O caminho certo é pedir ao sistema que abra as
     * notificações (ação global da acessibilidade): no Google TV o SystemUI repassa isso ao painel do launcherx.
     * O intent direto fica de reserva (funciona se um dia tivermos a permissão; hoje só registra a falha).
     */
    fun abrirPainelGoogle(ctx: Context) {
        googleLiberadoAte = SystemClock.elapsedRealtime() + 5_000
        val servico = TvAccessibility.service
        if (servico != null && servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) return
        try {
            ctx.startActivity(Intent("android.app.action.TOGGLE_NOTIFICATION_HANDLER_PANEL").setPackage(LAUNCHERX)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { Log.w(TAG, "não abriu o painel do Google: $e") }
    }

    /**
     * Abre direto a tela da casa do Google Home (luzes, favoritos), que só existe DENTRO do painel do launcherx: não há app
     * Google Home na TV nem intent exportado para ela (medido numa TV em 13/11/2026: só OPEN/TOGGLE_NOTIFICATION_HANDLER_PANEL,
     * que exigem STATUS_BAR_SERVICE). Então abre o painel e, quando ele aparece, a acessibilidade toca no tile "Google Home".
     * Se o tile não existir (conta sem casa no Google Home), fica o painel do Google aberto, como antes.
     */
    fun abrirGoogleHome(ctx: Context) {
        tocarCasaAte = SystemClock.elapsedRealtime() + 5_000
        abrirPainelGoogle(ctx)
    }

    /** Procura o tile "Google Home" no painel do Google e toca nele; tenta de novo enquanto o painel monta (até ~2,7 s). */
    private fun tocarTileCasa(tentativa: Int) {
        if (SystemClock.elapsedRealtime() > tocarCasaAte) return
        val servico = TvAccessibility.service ?: return
        val raiz = try { servico.rootInActiveWindow } catch (_: Exception) { null }
        var no: AccessibilityNodeInfo? = raiz?.findAccessibilityNodeInfosByText("Google Home")?.firstOrNull()
        while (no != null && !no.isClickable) no = no.parent   // o texto fica dentro do tile; quem recebe o clique é ele
        if (no != null && no.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            tocarCasaAte = 0L
            marcarGoogleHome(servico, true)
            Log.i(TAG, "tile Google Home tocado no painel do Google")
            return
        }
        if (tentativa < 8) principal.postDelayed({ tocarTileCasa(tentativa + 1) }, 300)
        else {
            // Conta sem casa no Google Home (Sala, 17/11/2026): o painel do Google abria sem luz nem câmera e ninguém
            // dizia por quê. Agora avisa, e o cartão da tela Casa passa a dizer isso (tocar nele tenta de novo).
            Log.i(TAG, "painel do Google sem o tile Google Home (conta sem casa?)")
            tocarCasaAte = 0L
            marcarGoogleHome(servico, false)
            TvNotice.quick(servico, servico.getString(R.string.casa_google_home), servico.getString(R.string.casa_google_home_vazio), 6)
        }
    }

    private fun marcarGoogleHome(ctx: Context, tem: Boolean) =
        ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().putBoolean("google_home_sem_casa", !tem).apply()

    /** O painel do Google já foi aberto e não tinha o Google Home (conta sem casa)? */
    fun googleHomeSemCasa(ctx: Context): Boolean =
        ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).getBoolean("google_home_sem_casa", false)

    /**
     * Chamado quando uma janela aparece: se for a HOME do launcherx, traz a nossa por cima; se for o painel dele
     * (.dashboard.DashboardHandler, aberto pelo sistema, pelo Gemini ou por um app), fecha e abre o nosso no lugar
     * (dono, 11/11/2026: "ocultar o painel do Google afim de mantermos apenas o nosso"). O launcherx continua ativo.
     */
    fun janelaApareceu(ctx: Context, pacote: CharSequence?, classe: CharSequence?) {
        if (pacote?.toString() != LAUNCHERX) return
        if (devolvida(ctx)) return   // a HOME é do Google por escolha da pessoa: não trazemos a nossa nem trocamos o painel dele
        if (HomeAoAcordar.desviar(classe?.toString(), SystemClock.elapsedRealtime(), ScreenOn.since,
                br.paulo.tvlauncher.Rotinas.teclaEm())) {
            Log.i(TAG, "seletor de conta do Google logo ao acordar, sem tecla: trazendo a nossa HOME (#5)")
            irParaHome(ctx.applicationContext); return
        }
        if (classe?.toString()?.startsWith("$LAUNCHERX.dashboard.") == true) { trocarPainel(ctx); return }
        if (classe?.toString() != HOME_DELE) return
        desviar(ctx.applicationContext)
    }

    /** Hora dos desvios recentes (trava contra laço). Só a thread principal mexe aqui. */
    private val desvios = ArrayDeque<Long>()
    private var conferenciaMarcada = false

    /**
     * Traz a nossa HOME por cima da do launcherx, respeitando a trava contra laço ([HomeDesvio.decidir]).
     *
     * Bug de 14/11/2026 (Sala, v457287 e v457301): a instalação de uma versão nova mata a nossa MainActivity; ao acordar,
     * a TV mostra a HOME do launcherx, nós trazemos a nossa e, ~1 s depois, o sistema abre a dele de novo (logcat:
     * START launcherx HomeActivity "from uid 0" 0,8 s e 1,1 s depois da nossa). Antes, a 2ª aparição caía na trava de
     * 1,5 s e era só ignorada: a do Google ficava na frente e, como ela já estava no topo, os HOMEs seguintes não abriam
     * janela nova (nenhum evento de acessibilidade) e nada mais a trocava. Agora a 2ª aparição marca uma conferência
     * para quando a trava vencer: se a do Google ainda estiver na frente, troca.
     */
    private fun desviar(ctx: Context) {
        val agora = SystemClock.elapsedRealtime()
        while (desvios.isNotEmpty() && ClockAge.of(desvios.first(), agora) > HomeDesvio.JANELA_LACO_MS) desvios.removeFirst()
        when (val d = HomeDesvio.decidir(agora, desvios.lastOrNull(), desvios.size)) {
            HomeDesvio.Desvio.Agora -> {
                desvios.addLast(agora)
                Log.i(TAG, "a HOME do launcherx apareceu: trazendo a nossa")
                irParaHome(ctx)
            }
            is HomeDesvio.Desvio.Depois -> if (!conferenciaMarcada) {
                conferenciaMarcada = true
                principal.postDelayed({
                    conferenciaMarcada = false
                    // Só se a do Google ainda é a última tela que apareceu (a pessoa pode ter aberto um app no meio).
                    if (JanelaNaFrente.pacote == LAUNCHERX && JanelaNaFrente.classe == HOME_DELE) desviar(ctx)
                }, d.ms)
            }
            HomeDesvio.Desvio.Desiste -> Log.w(TAG, "a HOME do launcherx insiste em voltar: desisto por ${HomeDesvio.JANELA_LACO_MS / 1000} s (trava contra laço)")
        }
    }

    private fun trocarPainel(ctx: Context) {
        val agora = SystemClock.elapsedRealtime()
        if (agora < googleLiberadoAte) {
            // Enquanto a pessoa navega no painel que NÓS abrimos (ex.: a tela da casa), cada janela nova renova a liberação.
            googleLiberadoAte = agora + 120_000
            if (agora < tocarCasaAte) principal.postDelayed({ tocarTileCasa(0) }, 300)
            return
        }
        if (ClockAge.of(ultimoDesvioPainel, agora) < 1500) return   // trava contra laço
        ultimoDesvioPainel = agora
        Log.i(TAG, "o painel do Google apareceu: trocando pelo nosso")
        TvAccessibility.service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        TvScreens.openQuickPanel(ctx)
    }
}

/** Regra pura da trava contra laço de [Home.desviar], fora do Home (que cria um Handler e não carrega na JVM dos testes). */
object HomeDesvio {
    const val INTERVALO_MIN_MS = 1500L
    const val JANELA_LACO_MS = 30_000L
    const val MAX_DESVIOS_NA_JANELA = 6

    sealed class Desvio {
        object Agora : Desvio()
        data class Depois(val ms: Long) : Desvio()
        object Desiste : Desvio()
    }

    /**
     * Regra pura (HomeDesvioTest). [ultimo] = hora do último desvio (null = nenhum na janela); [naJanela] = quantos nos
     * últimos [JANELA_LACO_MS]. Mais de [MAX_DESVIOS_NA_JANELA] = algo reabre a dele sem parar: desiste (sem laço).
     * Desvio recente demais: não troca já (a nossa pode ainda estar subindo), confere quando passar o intervalo.
     */
    fun decidir(agora: Long, ultimo: Long?, naJanela: Int): Desvio = when {
        naJanela >= MAX_DESVIOS_NA_JANELA -> Desvio.Desiste
        ultimo != null && ClockAge.of(ultimo, agora) < INTERVALO_MIN_MS -> Desvio.Depois(INTERVALO_MIN_MS - (agora - ultimo))
        else -> Desvio.Agora
    }

    enum class AposAtualizar { TROCAR, ESPERAR, DEIXAR }
    /** Quantas vezes o AtualizadoReceiver confere (a cada 0,7 s): ~8 s, abaixo dos 10 s do goAsync. */
    const val TENTATIVAS_APOS_ATUALIZAR = 11

    /**
     * Regra pura (HomeDesvioTest): logo depois de instalar uma versão nova com a tela acesa, o que fazer com quem está na
     * frente. [servicoLigado] = a acessibilidade já religou; [naFrente] = pacote da janela ativa (null = ainda sem janela).
     * launcherx na frente = a HOME dele subiu porque a nossa morreu na instalação: troca. Outro app = alguém usando: deixa.
     * Sem serviço ou sem janela ainda: espera, até [TENTATIVAS_APOS_ATUALIZAR].
     */
    /** Intervalo entre as conferências do AtualizadoReceiver e do religar do serviço (Home.aoConectarServico). */
    const val ESPERA_CONFERIR_MS = 700L
    /** Quanto do começo do boot conta para o religar do serviço conferir a frente sem ninguém ter marcado. */
    const val JANELA_BOOT_MS = 180_000L

    /**
     * Regra pura (HomeDesvioTest): o serviço de teclas religou (ou o boot chegou) em [agoraMs] (elapsedRealtime). Só
     * confere a frente nos primeiros [JANELA_BOOT_MS] do boot ou antes de [conferirAte]; aí vale a mesma regra de
     * [depoisDeAtualizar]. Fora disso DEIXAR: o processo renascer por falta de memória não tira ninguém de onde está.
     */
    fun aoConectar(agoraMs: Long, conferirAte: Long, servicoLigado: Boolean, naFrente: String?, tentativa: Int): AposAtualizar =
        if (!confereAoConectar(agoraMs, conferirAte)) AposAtualizar.DEIXAR
        else depoisDeAtualizar(servicoLigado, naFrente, tentativa)

    /** Quanto tempo um pedido da HOME vale antes de conferir de novo (o 1º quadro no boot leva até ~6 s depois do pedido). */
    const val PEDIDO_VALE_MS = 15_000L

    /** Regra pura (VigiaTeclasTest): a HOME foi pedida há menos de [PEDIDO_VALE_MS]. */
    fun pediuHaPouco(agoraMs: Long, pedidaEm: Long): Boolean = pedidaEm > 0 && agoraMs - pedidaEm in 0 until PEDIDO_VALE_MS

    /** Chave da prefs da devolução (HomeHandoverRules.PREFS): o BOOT_COUNT do último boot em que a HOME foi pedida cedo. */
    const val BOOT_CEDO = "boot_cedo"

    /**
     * Regra pura (VigiaTeclasTest): pedir a HOME no onCreate do processo (Home.pedirCedoNoBoot). Só no começo do boot, com
     * o BOOT_COUNT conhecido e diferente do último atendido (um processo que renasce no mesmo boot não tira ninguém de
     * onde está), com a HOME segurada e sendo dono. [segura] e [dono] perguntam a outros processos: só rodam se o resto passou.
     */
    fun pedirCedo(agoraMs: Long, bootCount: Int, ultimoBoot: Int, segura: () -> Boolean, dono: () -> Boolean): Boolean =
        agoraMs in 0 until JANELA_BOOT_MS && bootCount >= 0 && bootCount != ultimoBoot && segura() && dono()

    /** Dentro do começo do boot ou antes da marca: só aí o religar do serviço olha quem está na frente. */
    fun confereAoConectar(agoraMs: Long, conferirAte: Long): Boolean = agoraMs < JANELA_BOOT_MS || agoraMs < conferirAte

    /** Quanto para trás (e para a frente) os eventos de uso contam (Home.frentePeloUso). */
    const val USO_JANELA_MS = 10 * 60_000L

    /**
     * Intervalo da consulta de eventos de uso em volta de [agoraMs] (relógio de parede), para trás e para a frente.
     * No boot da Sala (08/12/2026) o resume do launcherx aparece nos eventos com hora 4-13 s depois do wm_set_resumed_activity:
     * o evento é registrado atrasado, não com relógio adiantado (v491338: usagestats 02:10:26, wm 02:10:13.169). A janela
     * para a frente não resolve isso (o evento ainda não existe na consulta) e não atrapalha: só vale a ordem (frenteDosEventos).
     * O sinal rápido do boot é o título da janela (Home.frentePeloTitulo).
     */
    fun janelaDeUso(agoraMs: Long): Pair<Long, Long> = (agoraMs - USO_JANELA_MS) to (agoraMs + USO_JANELA_MS)
    /** Eventos de tela que dizem quem está na frente (os outros tipos ficam fora da lista). */
    val TIPOS_DE_TELA = setOf(UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED)

    /**
     * Regra pura (VigiaTeclasTest): em ordem de tempo, a última tela retomada que não foi pausada nem parada depois.
     * null = nenhuma (ou a última retomada já saiu). Só serve para o "launcherx na frente"; o resto confere pela janela.
     */
    fun frenteDosEventos(eventos: List<Pair<String, Int>>): String? {
        var frente: String? = null
        for ((pacote, tipo) in eventos) when (tipo) {
            UsageEvents.Event.ACTIVITY_RESUMED -> frente = pacote
            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> if (pacote == frente) frente = null
        }
        return frente
    }

    /**
     * Regra pura (VigiaTeclasTest): o título da janela de app ativa diz launcherx só quando é o rótulo da HomeActivity
     * dele, não vazio e diferente do nosso (se um dia coincidirem, não dá para saber de quem é: confere pela janela).
     */
    /** Uma janela de getWindows(), só com o que a regra usa. */
    data class Janela(val ativa: Boolean, val app: Boolean, val titulo: String?)

    /**
     * Regra pura (VigiaTeclasTest): o título da janela de app ATIVA; sem nenhuma ativa, o da janela de app do topo
     * (getWindows vem em ordem de camada, a do topo primeiro). Reboot real da v491429 com a TV dormindo antes: o título
     * não acertou e a conferência caiu no caminho lento (0,56 s). Hipótese não verificada: logo depois de acordar a
     * janela do launcherx ainda não tem o foco, então nenhuma é "ativa". O segundo do par diz se veio do topo.
     */
    fun tituloDaFrente(janelas: List<Janela>): Pair<String?, Boolean> {
        janelas.firstOrNull { it.ativa && it.app }?.let { return it.titulo to false }
        if (janelas.any { it.ativa }) return null to false   // outra coisa ativa (teclado, diálogo do sistema): não chuta
        return janelas.firstOrNull { it.app }?.titulo to true
    }

    fun frentePeloTitulo(tituloAtivo: String?, rotuloHomeDele: String?, rotuloNosso: String?): String? {
        val t = tituloAtivo?.trim().orEmpty()
        val dele = rotuloHomeDele?.trim().orEmpty()
        if (t.isEmpty() || dele.isEmpty() || dele == rotuloNosso?.trim()) return null
        return if (t == dele) Home.LAUNCHERX else null
    }

    fun depoisDeAtualizar(servicoLigado: Boolean, naFrente: String?, tentativa: Int): AposAtualizar = when {
        servicoLigado && naFrente == Home.LAUNCHERX -> AposAtualizar.TROCAR
        servicoLigado && naFrente != null -> AposAtualizar.DEIXAR
        tentativa + 1 >= TENTATIVAS_APOS_ATUALIZAR -> AposAtualizar.DEIXAR
        else -> AposAtualizar.ESPERAR
    }
}
