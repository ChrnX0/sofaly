package br.paulo.tvlauncher

import android.app.Application
import br.paulo.tvlauncher.family.UsoLocal
import br.paulo.tvlauncher.home.IdeiasInicio
import br.paulo.tvlauncher.home.Moldura
import br.paulo.tvlauncher.home.SugestoesTv
import br.paulo.tvlauncher.input.VozFoco
import br.paulo.tvlauncher.mcp.PedidoIa
import br.paulo.tvlauncher.observer.LeakWatch
import br.paulo.tvlauncher.observer.ObserverCore
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.observer.RegistroErros
import br.paulo.tvlauncher.observer.VitaisTv
import br.paulo.tvlauncher.privilege.CompilarAot
import br.paulo.tvlauncher.settings.AltoContraste
import br.paulo.tvlauncher.settings.CobrancaPlay
import br.paulo.tvlauncher.settings.TamanhoTexto
import br.paulo.tvlauncher.family.AgendaPerfisTv
import br.paulo.tvlauncher.backup.BackupNoturno
import br.paulo.tvlauncher.observer.CompatibilidadeTv
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.home.preencherContinuar

/**
 * Classe do app (05/11/2026). Roda uma vez em cada processo do launcher, antes de qualquer tela ou receiver.
 * Hoje só liga o registro local de erros (RegistroErros.kt), para que um crash em QUALQUER ponto (HOME, boot,
 * acessibilidade, painel) fique gravado. Mantenha leve: tudo aqui atrasa a abertura da HOME.
 */
class LauncherApp : Application() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt); no principal, o de sempre. */
    override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences =
        CrossProcessPrefs.prefs(this, name ?: "null", { super.getSharedPreferences(name, mode) })
    /** Telas nossas entre onStart e onStop (só a thread da tela mexe; onTrimMemory também roda nela). */
    private var telasAbertas = 0

    companion object {
        /** O app, para as frases traduzidas de quem não tem Context (Textos.kt). Vale desde o onCreate do processo. */
        lateinit var instancia: LauncherApp
            private set

        /** Teto da espera pelo 1º quadro da HOME para ligar o que não desenha a tela (ligarDepoisDaHome). */
        const val ADIAR_MS = 3_000L
    }

    /**
     * O Android avisa quando falta memória (12/11/2026, Sala: ZRAM 100% cheia e travadinhas até nas Configurações do
     * Android). Antes o launcher não devolvia nada. Agora solta os caches de imagem que se refazem do disco.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ObserverTv.publish(ObserverCore.Signal.MEMORY_PRESSURE, level.toLong())   // o Observador anota o aperto (só no processo principal)
        if (Memoria.soltarCaches(level)) {
            br.paulo.tvlauncher.image.ImageCache.trim()   // memória única de imagens: logos, pôsteres e capas dos canais (o disco fica)
            br.paulo.tvlauncher.home.IconSetArt.soltar()   // arte dos conjuntos de ícones: volta do disco no próximo desenho
            // Refatoração G, etapa 5 (02/12/2026): os caches sem teto que ninguém soltava. Só esquecem a referência (sem
            // recycle: o que está na tela continua desenhando) e se refazem sozinhos no próximo uso.
            if (Memoria.soltarFundos(level, telasAbertas)) {   // com tela nossa aberta, soltar refaria tudo em dobro
                br.paulo.tvlauncher.home.GlassBackground.soltar()      // foto borrada e foto nítida das telas (~0,1 + ~0,7 MB por foto)
                br.paulo.tvlauncher.home.FundoEscuroPronto.soltar()    // grafite pronto (~2 MB por tamanho de tela)
            }
            br.paulo.tvlauncher.family.PerfilAvatar.soltar()       // avatares das contas
            android.util.Log.i("TvLauncher.Memoria", "onTrimMemory($level): caches soltos")
        }
    }

    /**
     * StrictMode no APK de depuração (DebugStrictMode.kt): o mais cedo possível em cada processo, antes até dos
     * ContentProviders (que sobem entre este ponto e o onCreate). No release não faz nada.
     */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        DebugStrictMode.install()
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_attach")
        // Cortina do boot (BootCurtain): o mais cedo possível, antes dos ContentProviders e do onCreate (v491728: postada
        // no pedido cedo, chegou 0,7 s depois de o Google desenhar). Só no processo principal aberto no boot; o resto
        // (permissão, 1ª vez no boot, janela) roda na thread dela.
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28 && getProcessName() == base.packageName && bootNovo(base))
                br.paulo.tvlauncher.home.BootCurtain.show(base)
        } catch (e: Exception) { android.util.Log.w("TvLauncher.Cortina", "cortina do boot: ${e.safeSummary()}") }
    }

    /** Processo aberto no boot? Relógio dentro da janela do boot e BOOT_COUNT lido (uma leitura do Settings, ~1 ms). */
    private fun bootNovo(c: android.content.Context = this): Boolean =
        android.os.SystemClock.elapsedRealtime() < br.paulo.tvlauncher.home.HomeDesvio.JANELA_BOOT_MS &&
            try { android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) >= 0 }
            catch (_: Exception) { false }

    override fun onCreate() {
        android.util.Log.i("TvLauncher.Player", "abertura: app_onCreate +${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms do processo")
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_onCreate")   // abertura a frio em etapas (EXTRAS abertura)
        super.onCreate()
        // Abertura a frio (ColdOpenDefer): o trabalho de fundo que não desenha espera o 1º quadro da HOME. Lido antes de tudo.
        br.paulo.tvlauncher.observer.ColdOpenDefer.ler(this)
        instancia = this
        AppContext.app = this   // txt/txtN e os módulos de área (refatoração G)
        PlayPolicy.reserve = BuildConfig.PLAY_RESERVA   // versão reserva da Play: sem as listas do usuário (só com -PplayReserva)
        // Módulos de área: a assinatura do relay (cota do dia por TV) usa a chave da TV, que mora no app.
        RelaySign.headers = { m, p, b -> br.paulo.tvlauncher.relay.RelayTv.assinatura(m, p, b) }
        // Módulos de área: o aviso na tela (TvNotice, no :core) é desenhado pelo AvisoTv, que mora no app.
        TvNotice.display = AvisoTv.comoTvNotice
        // Todas as horas em texto (TimeText, no :core) seguem o 12/24 h do relógio (ClockStyle, no :ui). Caça 02/12/2026.
        TimeText.patternSource = { br.paulo.tvlauncher.settings.ClockStyle.shortPattern(this) }
        // Módulos de área: shell, acessibilidade e Device Owner (ganchos do :core) moram no app.
        CoreHooks.connect()
        // Delegação de escopos do Device Owner (DelegacaoDono): desinstalou o app delegado, a delegação sai; varre ao abrir.
        br.paulo.tvlauncher.privilege.DelegacaoDono.vigiarRemocoes(this)
        depoisDaHome { Fundo.rodar("delegacao-varrer") { br.paulo.tvlauncher.privilege.DelegacaoDono.varrer(this) } }
        // Módulo :weather: a fonte pelo plano mora no app.
        br.paulo.tvlauncher.weather.WeatherHost.kind = { c -> br.paulo.tvlauncher.weather.DataSources.weather(c) }
        // Módulo :media: fichas pelo TMDB conforme contrato, plano e chave (DataSources, no app).
        br.paulo.tvlauncher.player.MediaHost.tmdb = { c -> br.paulo.tvlauncher.weather.DataSources.tmdb(c) }
        br.paulo.tvlauncher.player.MediaHost.simklSemLogin = { c -> br.paulo.tvlauncher.weather.DataSources.simklSemLogin(c) }
        br.paulo.tvlauncher.player.MediaHost.guideWords = { c -> LembretesTv.palavrasParaGuia(c) }
        br.paulo.tvlauncher.player.MediaHost.onGuideUpdated = { c -> LembretesTv.varrerDepois(c) }
        br.paulo.tvlauncher.player.MediaHost.onAccountRemoved = { c, conta, canais ->
            LembretesTv.contaApagada(c, conta, canais)
            br.paulo.tvlauncher.player.Gravacoes.contaApagada(c, conta, canais)
        }
        br.paulo.tvlauncher.player.MediaHost.simklLibraryIds = { c -> br.paulo.tvlauncher.player.ServicosSync.idsSimklDaBiblioteca(c) }
        // O processo ":dhizuku_usuario" roda código de OUTRO app (UserService do Dhizuku): uma exceção dele não pode
        // contar como queda do launcher (RegistroErros/VigiaAtualizacao marcariam a versão como ruim), e nada da tela
        // do launcher precisa existir lá.
        if (android.os.Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":dhizuku_usuario")) return
        // Troca de pacote (PackageMigration.kt): o processo ":migration" só copia dados. Nada pode subir nele, e nada pode
        // ler preferências antes da cópia (elas ficariam velhas na memória).
        if (android.os.Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":migration")) return
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_ganchos")
        // Abertura a frio: o que a fila principal faz até o 1º quadro da HOME (só o processo principal desenha a HOME).
        if (android.os.Build.VERSION.SDK_INT < 28 || getProcessName() == packageName) {
            // Abertura a frio (RenderWarmUp): a RenderThread prepara a GPU já, em vez de só quando a HOME ganha a janela.
            br.paulo.tvlauncher.observer.RenderWarmUp.start()
            br.paulo.tvlauncher.observer.StartupTrace.vigiarFila()
            // Só para medir (EXTRAS abertura_amostrar): fotos da pilha da thread principal até o 1º quadro da HOME.
            br.paulo.tvlauncher.observer.StartupTrace.amostrar(this)
            // Boot: a nossa HOME já, sem esperar o serviço de teclas ligar (~2 s depois daqui). Fora da fila principal: o
            // pedido leva 0,4-0,9 s no boot. Os ganchos (TvOwner) já estão ligados aqui. A tarefa só nasce num processo
            // aberto no boot (relógio dentro da janela e BOOT_COUNT legível): no caso comum (reinício do launcher) e nos
            // testes Robolectric (sem BOOT_COUNT) ela nem existe. Criada em todo onCreate, a suíte JVM ficou vermelha
            // (5 testes que esperam trabalho de fundo venceram o prazo, 08/12).
            if (bootNovo()) br.paulo.tvlauncher.Fundo.rodar("home-cedo") {
                br.paulo.tvlauncher.home.Home.pedirCedoNoBoot(this) { br.paulo.tvlauncher.home.BootCurtain.cancel() }
            }
            // Boot: o serviço de teclas lê o marcador da devolução antes de pedir a HOME (Home.conferirFrente). Abrir a prefs
            // aqui começa a leitura do disco numa thread do sistema enquanto o resto do onCreate roda (não espera nada).
            getSharedPreferences(br.paulo.tvlauncher.home.HomeHandoverRules.PREFS, MODE_PRIVATE)
        }
        RegistroErros.instalar(this)
        br.paulo.tvlauncher.home.BottomBar.migrarParaBarraUnica(this)   // HOME só barra única (01/12/2026)
        br.paulo.tvlauncher.home.CardMenu.migrateLegacyBootApp(this)   // "Abrir ao ligar" do card vira "Ao ligar a TV" (03/12/2026)
        br.paulo.tvlauncher.observer.ScreenTrail.instalar(this)   // as últimas telas vão junto no arquivo de cada queda
        if (android.os.Build.VERSION.SDK_INT < 28 || getProcessName() == packageName) PackageMigration.retomarSeParou(this)
        // Atualização vigiada: anota a versão que abriu (versão nova = começa a vigiar) e liga o modo seguro, que não
        // deixa abrir a tela que derrubou uma versão ruim. Logo depois do RegistroErros: uma queda já conta (o aoIniciar
        // grava em Fundo; o aoCair aplica as mesmas regras de abertura se ele ainda não gravou).
        VigiaAtualizacao.aoIniciar(this)
        VigiaAtualizacao.vigiarTelas(this)
        // Saídas anormais do ":player" que o Android guardou (queda nativa, lmkd, travada) vão para o registro de erros
        // (caça 02/12/2026: "Gravar 1 hora" fechava o player sem erro registrado). Principal e :player, fora da tela.
        br.paulo.tvlauncher.observer.PlayerExits.aoIniciar(this)
        br.paulo.tvlauncher.home.GpuTrim.vigiar(this)   // etapa 4b da G: tela apagada há 30 s = GPU da HOME solta
        br.paulo.tvlauncher.parts.PartsInstall.install(this)   // refatoração G: parte que falta é pedida quando a função precisa
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_vigias")
        Moldura.instalar(this)   // a hora da HOME no mesmo lugar nas telas de lista (Moldura.kt)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: android.app.Activity) {
                telasAbertas++   // onTrimMemory: os fundos só soltam sem tela nossa visível
                Estilo.tirarCorDaJanelaSeCoberta(a)   // Estilo.kt
                // A foto do fundo da próxima tela, lida no fundo (o Estilo.fundoTela dela não decodifica na thread da tela).
                br.paulo.tvlauncher.home.GlassBackground.aquecer(a)
            }
            // Ideia 47 (TamanhoTexto.kt): o tamanho do texto escolhido, antes do onCreate de cada tela (Android 10+).
            override fun onActivityPreCreated(a: android.app.Activity, salvo: android.os.Bundle?) {
                if (a is MainActivity) br.paulo.tvlauncher.observer.StartupTrace.marcar("home_ganchos")   // abertura a frio
                CrossProcessPrefs.refresh()   // no :player, antes de ler qualquer ajuste: busca de novo no dono (CrossProcessPrefs.kt)
                TamanhoTexto.aplicar(a)
                AltoContraste.aplicar(a)   // elevação 16.3
                br.paulo.tvlauncher.home.LayoutHome.aplicarCorIcones(a)   // "Cor única" dos ícones (Aparência > Início)
                br.paulo.tvlauncher.settings.CardStyle.aplicar(a)   // cor de destaque e cantos (Ajuste fino)
                br.paulo.tvlauncher.settings.FocusStyle.ler(a)   // forma do foco: as cores "no foco" do Estilo dependem dela
            }
            override fun onActivityCreated(a: android.app.Activity, salvo: android.os.Bundle?) {
                if (salvo == null) UsoLocal.contarTela(a)   // ideia 67
                br.paulo.tvlauncher.settings.FontChoice.aplicarNaTela(a)   // fonte escolhida também nos textos que só herdam a do tema
                ScreenLanguage.aoCriar(a)   // idioma em que a tela foi montada (ScreenLanguage.kt)
                if (a !is MainActivity) br.paulo.tvlauncher.input.FocusMemory.restore(a, salvo)   // volta ao mesmo ponto (FocusMemory.kt)
            }
            override fun onActivityResumed(a: android.app.Activity) {
                ScreenLanguage.aoVoltar(a)   // a TV mudou de idioma com esta tela aberta: refaz (ScreenLanguage.kt)
                if (a is MainActivity) br.paulo.tvlauncher.home.Home.nossaHomeRetomada = true   // Home.anotarAntesDeInstalar
                VozFoco.aoRetomar(a)   // ideia 48 (VozFoco.kt)
                // ideia 44 (SugestoesTv.kt): no máximo 1 vez por dia; aceita a troca de perfil, a HOME se refaz.
                if (a is MainActivity) SugestoesTv.aoRetomarHome(a) { a.atualizarFotoPerfil(); a.reorganizar(); a.preencherContinuar() }
            }
            override fun onActivityPaused(a: android.app.Activity) {
                if (a is MainActivity) br.paulo.tvlauncher.home.Home.nossaHomeRetomada = false
            }
            override fun onActivityStopped(a: android.app.Activity) { if (telasAbertas > 0) telasAbertas-- }
            override fun onActivitySaveInstanceState(a: android.app.Activity, s: android.os.Bundle) {
                if (a !is MainActivity) br.paulo.tvlauncher.input.FocusMemory.save(a, s)   // foco e texto digitado
            }
            override fun onActivityDestroyed(a: android.app.Activity) {
                LeakWatch.aoDestruir(a)   // adb: EXTRAS --es o vazamentos
            }
        })
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_telas")   // boot da Sala: app_vigias -> app_pronto levou 1,2 s; estas marcas dizem onde (08/12/2026)
        // A IA na nuvem saiu em 05/11/2026: apaga a chave cifrada que ela tenha deixado (fora da thread da tela).
        depoisDaHome { Fundo.rodar("limpa-ia") { PedidoIa.apagarRestosDaNuvem(this) } }
        // Boot da Sala (08/12/2026): enquanto este onCreate roda, o serviço de teclas não conecta e a HOME do Google fica
        // na tela. O que não é da primeira tela sobe depois do 1º quadro da HOME (teto ADIAR_MS, AfterFirstFrame).
        if (android.os.Build.VERSION.SDK_INT < 28 || getProcessName() == packageName)
            br.paulo.tvlauncher.observer.AfterFirstFrame.run(ADIAR_MS) { ligarDepoisDaHome() }
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_som_controle")
        // Backup noturno: reagenda a cada processo novo (uma atualização do app apaga os alarmes dele). Só no processo
        // principal (o player roda em ":player") e fora da thread da tela (lê preferências do disco).
        if (android.os.Build.VERSION.SDK_INT < 28 || getProcessName() == packageName) {
            depoisDaHome { Fundo.rodar("backup-noturno") { runCatching { BackupNoturno.agendar(this) } } }
            // Observador (ObserverCore.kt): só neste processo os sensores publicam. Fica antes da HOME: o FrameSpinWatch
            // dele precisa ver a 1ª tela retomada.
            ObserverTv.start(this)
            br.paulo.tvlauncher.observer.StartupTrace.marcar("app_observador")
            // Ideias de 12/11/2026: lembretes reagendados (atualizar o app apaga os alarmes), aviso no celular de versão
            // nova e de erro novo, e a guarda de desempenho (anota a versão para comparar os quadros com a anterior).
            depoisDaHome { Fundo.rodar("ideias-12-11") { runCatching { IdeiasInicio.aoIniciar(this) } } }
            // Modo hóspede (degrau 2): atualizar o app apaga os alarmes; reagenda a hora da saída.
            depoisDaHome {
                Fundo.rodar("vitais") { runCatching { VitaisTv.aoIniciar(this) } }   // degrau 2: quedas e travadas por dia
                Fundo.rodar("hospede") { runCatching { ModoHospede.agendar(this) }; runCatching { AgendaPerfisTv.agendar(this) } }
            }
            // Pausa de 5 min do AdGuard DNS: boot, atualização ou parada forçada apagam o alarme que devolve o bloqueio.
            // Vencida volta a bloquear já (ou assim que houver rede); senão reagenda (AdGuardTv.conferirPausa).
            depoisDaHome { Fundo.rodar("adguard-pausa") { runCatching { br.paulo.tvlauncher.network.AdGuardTv.conferirPausa(this) } } }
            // Pen drive (ExternalStore, Paulo 29/11/2026): 2 min depois de abrir, pede as pastas uma vez. Com pen drive,
            // isso apaga o catálogo velho do interno e MOVE as fotos do descanso, sem esperar alguém abrir o player,
            // o protetor ou o painel. Sem isso, a Sala ficou com 7,4 MB de fotos e 6,9 MB de catálogo no interno depois
            // de instalar a v480256 (30/11/2026), porque o protetor do Android não rodou.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                Fundo.rodar("pen-drive") {
                    runCatching { br.paulo.tvlauncher.player.PlayerArmazem.pastaCatalogo(this) }
                    runCatching { br.paulo.tvlauncher.screensaver.FotosProtetor.pasta(this) }
                    runCatching { br.paulo.tvlauncher.panel.FotosRede.pasta(this) }
                }
            }, 120_000L)
        }
        android.util.Log.i("TvLauncher.Player", "abertura: app_pronto +${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms do processo")
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_pronto")
    }

    /**
     * Abertura a frio (ColdOpenDefer, 11/12/2026): só no processo principal (o único que desenha a HOME) o [bloco] espera o
     * 1º quadro dela; nos outros (:player etc.) roda na hora, como antes. O bloco só põe tarefas na fila do Fundo: as
     * threads delas disputavam a CPU com a abertura neste aparelho.
     */
    private fun depoisDaHome(bloco: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 28 || getProcessName() == packageName)
            br.paulo.tvlauncher.observer.ColdOpenDefer.later(ADIAR_MS, bloco)
        else bloco()
    }

    /** O que o processo principal liga depois do 1º quadro da HOME (ou do teto [ADIAR_MS]): nada disso desenha a tela. */
    private fun ligarDepoisDaHome() {
        // Celular como parceiro (24/11/2026): a Sofy percebe a troca de saída de som e passa a usar o atraso medido nela.
        runCatching { br.paulo.tvlauncher.companion.AudioSyncTv.watch(this) }
        // Fone caiu = o que tocava pausa (HeadphonesRules, ideia do cleanyourtv, 01/12/2026).
        runCatching { br.paulo.tvlauncher.network.HeadphonesGuard.start(this) }
        // Vigia do controle Bluetooth travado, em modo sombra: só registra (RemoteWatchRules).
        runCatching { br.paulo.tvlauncher.observer.RemoteWatch.start(this) { br.paulo.tvlauncher.privilege.SaudeAcesso.shellEsperado(it) } }
        // Versão nova ainda sem AOT: compila quando a tela apagar (CompilarAot.kt). Só registra um receiver.
        runCatching { CompilarAot.iniciar(this) }
        runCatching { CobrancaPlay.atualizar(this) }   // build da Play: confere com a loja o plano comprado (no-op no APK do site)
        runCatching { CompatibilidadeTv.vigiar(this) }   // mede o "acordar" do relatório de compatibilidade (CompatibilidadeTv.kt)
        // As outras telas não esperam a 1ª leitura das preferências do disco (PrefsWarmup.kt).
        PrefsWarmup.aquecerNoFundo(this)
        // Nem a pergunta "tem entrada HDMI?" das Configurações (binder ao system_server, EntradasTv.kt).
        Fundo.rodar("entradas-aquecer") { EntradasTv.aquecer(this) }
        br.paulo.tvlauncher.observer.StartupTrace.marcar("app_depois_da_home")
    }
}
