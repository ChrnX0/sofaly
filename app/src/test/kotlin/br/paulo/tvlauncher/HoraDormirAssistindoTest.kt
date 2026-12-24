package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.family.KidsBreakTv
import br.paulo.tvlauncher.family.ViewingFront
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Hora de dormir para quem JÁ está assistindo (24/12/2026): nenhuma janela nova abre, só o relógio anda. Avisa 5 min
 * antes, fecha e pausa na hora, e o tempo a mais do adulto adia o fechar. O relógio da TV é trocado
 * ([HoraDormirTv.relogio]): cada minuto dele anda junto com o do Android.
 * Não verificado: a pausa num app de verdade (YouTube, Netflix) numa TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt", application = android.app.Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class HoraDormirAssistindoTest {
    class Servico : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val netflix = "com.netflix.ninja"
    private val avisos = mutableListOf<String>()
    private val pausados = mutableListOf<String>()
    private var agora = 0L
    private val formato = TimeText.patternSource
    private lateinit var servico: Servico
    private var idas = 0
    /** Quantas vezes o serviço de agora trouxe a NOSSA HOME; o GLOBAL_ACTION_HOME abriria a do Google (24/12/2026). */
    private val fechou: Int get() {
        assertFalse(AccessibilityService.GLOBAL_ACTION_HOME in shadowOf(servico).globalActionsPerformed)
        while (true) {
            val i = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity ?: return idas
            if (i.component?.className == TvScreens.className(TvScreens.MAIN)) idas++
        }
    }

    @Before fun prepara() {
        AppContext.app = RuntimeEnvironment.getApplication()
        HoraDormirTv.relogio = { agora }
        TimeText.patternSource = { TimeText.H24 }   // outro teste com o app inteiro deixa o formato dele (12 h) na JVM
        processoNovo()
        TvAccessibility.source = { servico }
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += text; return TvNotice.Result.SHOWN
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
        TvActions.actions = object : TvActions.Actions {
            override fun sleepTimer(ctx: Context, minutes: Int): String? = null
            override fun nightFilter(ctx: Context, on: Boolean): String? = null
            override fun homeReady(ctx: Context) = false
            override fun homeAction(ctx: Context, entity: String, action: String) = ""
            override fun pluginButton(ctx: Context, pkg: String) = false
            override fun pauseApp(ctx: Context, pkg: String) { pausados += pkg }
        }
        Extras.prefs(ctx).edit().putBoolean(Extras.Chave.HORA_DORMIR.name, true).commit()   // 21:00 às 06:30, o padrão
        tela(true)
    }

    @After fun limpa() {
        Extras.prefs(ctx).edit().clear().commit()
        ShadowLooper.idleMainLooper(2, TimeUnit.MINUTES)   // o relógio vê a chave desligada e para
        HoraDormirTv.relogio = System::currentTimeMillis
        TimeText.patternSource = formato
        TvAccessibility.source = { null }
        TvNotice.display = null; TvActions.actions = null; TvScreensaver.screensaver = null; TvNotifications.connected = false
        esquecer(HoraDormirTv, "armado", false); esquecer(HoraDormirTv, "avisadoPara", 0L); esquecer(HoraDormirTv, "ultimoAviso", 0L)
        esquecer(ViewingFront, "frente", null); esquecer(JanelaNaFrente, "pacote", null); esquecer(JanelaNaFrente, "classe", null)
    }

    private fun esquecer(dono: Any, campo: String, valor: Any?) =
        dono.javaClass.getDeclaredField(campo).apply { isAccessible = true }.set(dono, valor)

    /** O processo do launcher subiu de novo: o que só vivia na memória some e o serviço é outro. */
    private fun processoNovo() {
        // Os minutos que o processo antigo tinha na fila morrem com ele.
        (HoraDormirTv::class.java.getDeclaredField("principal\$delegate").apply { isAccessible = true }.get(HoraDormirTv) as Lazy<*>)
            .let { it.value as android.os.Handler }.removeCallbacksAndMessages(null)
        esquecer(HoraDormirTv, "armado", false); esquecer(HoraDormirTv, "avisadoPara", 0L); esquecer(HoraDormirTv, "ultimoAviso", 0L)
        esquecer(ViewingFront, "frente", null); esquecer(JanelaNaFrente, "pacote", null); esquecer(JanelaNaFrente, "classe", null)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(11))
        shadowOf(RuntimeEnvironment.getApplication()).clearNextStartedActivities(); idas = 0
        servico = Robolectric.setupService(Servico::class.java)
    }

    private fun as_(h: Int, m: Int, dia: Int = 24) {
        agora = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, dia, h, m, 0) }.timeInMillis
    }

    private fun andar(minutos: Int) = repeat(minutos) {
        agora += 60_000; ShadowLooper.idleMainLooper(1, TimeUnit.MINUTES)
    }

    private fun tela(acesa: Boolean) = shadowOf(ctx.getSystemService(PowerManager::class.java)).setIsInteractive(acesa)

    /** Abre [pacote] e fica nele: é a última janela que o serviço vê. */
    private fun abrir(pacote: String, classe: String? = null) {
        ViewingFront.set(pacote, classe); HoraDormirTv.janela(servico, pacote, classe)
    }

    private fun comeca(hora: String) = ctx.getString(R.string.col_sleep_at, hora)

    @Test fun avisaCincoMinutosAntesUmaVezENaHoraPausaEFecha() {
        as_(20, 50); abrir(netflix)
        andar(4); assertEquals("20:54: nada ainda", emptyList<String>(), avisos)
        andar(1); assertEquals("20:55", listOf(comeca("21:00")), avisos)
        andar(4); assertEquals("20:59: um aviso só", 1, avisos.size)
        assertEquals(0, fechou); assertEquals(emptyList<String>(), pausados)
        andar(1)   // 21:00, sem nenhuma janela nova
        assertEquals(1, fechou)
        assertEquals(listOf(netflix), pausados)
        assertEquals(ctx.getString(R.string.dormir_texto), avisos.last())
    }

    @Test fun oNossoPlayerTambemFechaEOLiberadoFica() {
        Extras.definirTexto(ctx, HoraDormir.CHAVE_PERMITIDOS, "com.spotify.tv.android")
        as_(20, 58); abrir("com.spotify.tv.android")
        andar(5)
        assertEquals(0, fechou); assertEquals(emptyList<String>(), avisos)
        abrir(ctx.packageName, AppIdentity.className("MainActivity"))
        andar(1); assertEquals("a HOME fica", 0, fechou)
        as_(20, 58, dia = 25); ViewingFront.set(AppIdentity.NEW_PACKAGE, AppIdentity.className("PlayerActivity"))
        andar(3); assertTrue(fechou > 0)
    }

    @Test fun chaveDesligadaNaoMexeEmNada() {
        Extras.prefs(ctx).edit().putBoolean(Extras.Chave.HORA_DORMIR.name, false).commit()
        as_(20, 54); abrir(netflix); andar(10)
        assertEquals(0, fechou); assertEquals(emptyList<String>(), avisos); assertEquals(emptyList<String>(), pausados)
    }

    @Test fun aHoraViraComATvApagada() {
        as_(20, 50); abrir(netflix); tela(false)
        andar(30)
        assertEquals("apagada: nem aviso, nem HOME (que acenderia a TV)", 0, fechou + avisos.size + pausados.size)
        tela(true); andar(1)
        assertEquals("acendeu às 21:20 com o filme na tela: fecha", 1, fechou)
        assertEquals(listOf(netflix), pausados)
    }

    @Test fun descansoPorCimaPausaSemAcenderATv() {
        var aberto = true
        TvScreensaver.screensaver = object : TvScreensaver.Screensaver {
            override fun isOpen() = aberto
            override fun closeIfOpen() {}
            override fun packageName(): String? = null
        }
        as_(20, 59); abrir(netflix); andar(1)
        assertEquals(0, fechou); assertEquals(listOf(netflix), pausados)
        aberto = false; andar(1)
        assertEquals("o descanso saiu e o app voltou: fecha", 1, fechou)
    }

    @Test fun oRelogioMudaParaDentroEParaFora() {
        as_(15, 0); abrir(netflix); andar(1)
        as_(21, 40); andar(1)   // a hora automática corrigiu
        assertEquals(1, fechou); assertEquals(listOf(netflix), pausados)
        as_(16, 0); abrir(netflix); andar(3)
        assertEquals("de volta para a tarde: livre", 1, fechou)
    }

    @Test fun atrasarORelogioNaoEsticaOTempoAMais() {
        as_(21, 10); assertTrue(HoraDormirTv.darMais(ctx) != null); abrir(netflix)
        andar(20); assertEquals("21:30, liberado até 21:40", 0, fechou)
        as_(21, 5)   // alguém atrasou o relógio 25 min, ainda dentro do horário
        andar(9); assertEquals("29 min de verdade", 0, fechou)
        andar(2); assertTrue("30 min de verdade passaram, o relógio diz 21:16", fechou > 0)
    }

    @Test fun tempoDadoComODiaErradoNaoLiberaDepois() {
        as_(20, 0, dia = 30); HoraDormirTv.darMais(ctx)   // a TV ligou com a data adiantada
        as_(21, 5, dia = 24); abrir(netflix)
        assertEquals(1, fechou)
    }

    @Test fun reinicioDoAppVoltaACobrarSemJanelaNova() {
        as_(20, 50); abrir(netflix); andar(2)
        processoNovo(); ViewingFront.set(netflix, null); HoraDormirTv.aoConectar(servico)
        andar(3); assertEquals("20:55: o aviso sai no processo novo", listOf(comeca("21:00")), avisos)
        andar(5); assertEquals(1, fechou)
        // Subiu já dentro do horário (o processo estava morto na virada): fecha ao conectar.
        processoNovo(); ViewingFront.set(netflix, null); HoraDormirTv.aoConectar(servico)
        assertEquals(1, fechou); assertEquals(2, pausados.size)
    }

    @Test fun reinicioDoAppGuardaOTempoAMais() {
        as_(21, 10); HoraDormirTv.darMais(ctx)
        processoNovo(); ViewingFront.set(netflix, null); HoraDormirTv.aoConectar(servico)
        andar(29); assertEquals(0, fechou)
        assertEquals("avisa 5 min antes do novo começo", listOf(comeca("21:40")), avisos)
        andar(1); assertEquals(1, fechou)
    }

    /** O nosso player vive em outro processo: morre só o do launcher e o filme segue. A tela dele vem da nossa tarefa. */
    @Test fun reinicioDoAppAchaONossoPlayerNaFrente() {
        @Suppress("DEPRECATION")
        shadowOf(ctx.getSystemService(ActivityManager::class.java)).setTasks(listOf(ActivityManager.RunningTaskInfo().apply {
            topActivity = ComponentName(AppIdentity.NEW_PACKAGE, AppIdentity.className("PlayerActivity"))
        }))
        val raiz = AccessibilityNodeInfo.obtain().apply { packageName = AppIdentity.NEW_PACKAGE }
        val janela = android.view.accessibility.AccessibilityWindowInfo.obtain()
        shadowOf(janela).apply { setRoot(raiz); setType(android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION); setActive(true); setFocused(true) }
        shadowOf(servico).setWindows(listOf(janela))
        as_(20, 59)
        KidsBreakTv.aoConectar(servico); HoraDormirTv.aoConectar(servico)
        assertEquals(AppIdentity.NEW_PACKAGE to AppIdentity.className("PlayerActivity"), ViewingFront.atual())
        andar(1); assertEquals(1, fechou)
    }

    @Test fun pinPoucoAntesDaHoraContaDoComeco() {
        as_(20, 57); abrir(netflix)
        val ate = HoraDormirTv.darMais(ctx)!!
        assertEquals("21:30, não 21:27", "21:30", TimeText.clock(ate))
        assertEquals(ate, HoraDormirTv.liberadoAte(ctx))
        andar(32); assertEquals("21:29", 0, fechou)
        assertEquals(listOf(comeca("21:30")), avisos)
        andar(1); assertEquals("21:30", 1, fechou)
        assertNull(HoraDormirTv.liberadoAte(ctx))
        as_(20, 59, dia = 25); abrir(netflix); andar(1)
        assertEquals("amanhã volta ao normal", 2, fechou)
    }

    @Test fun pinDepoisDaHoraContaDeAgoraERepetirSoma() {
        as_(21, 10); abrir(netflix); assertEquals(1, fechou)
        assertEquals("21:40", TimeText.clock(HoraDormirTv.darMais(ctx)!!))
        assertEquals("22:10", TimeText.clock(HoraDormirTv.darMais(ctx)!!))
        abrir(netflix); assertEquals("abre", 1, fechou)
        assertTrue("o teto do volume segue o horário", HoraDormirTv.valendo(ctx))
        // De madrugada: a hora de dormir de ontem, e a liberação passa da meia-noite.
        as_(23, 50); assertEquals("00:20", TimeText.clock(HoraDormirTv.darMais(ctx)!!))
        abrir(netflix); andar(29); assertEquals(1, fechou)
        andar(1); assertEquals(2, fechou)
    }

    @Test fun diaLivreNaoTemOQueLiberar() {
        HoraDormirTv.definirDias(ctx, List(7) { HoraDormir.Janela(0, 0) })
        as_(20, 0); assertNull(HoraDormirTv.darMais(ctx)); assertNull(HoraDormirTv.liberadoAte(ctx))
    }

    @Test fun trocaDePerfilComOFilmeRodando() {
        // Perfil de adulto: chave desligada, o filme passa das 21:00.
        Extras.prefs(ctx).edit().putBoolean(Extras.Chave.HORA_DORMIR.name, false).commit()
        as_(20, 59); abrir(netflix); andar(5); assertEquals(0, fechou)
        // A agenda troca para o perfil da criança: a chave liga sem abrir janela nenhuma.
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, true); PainelExtras.aoMudar(ctx, Extras.Chave.HORA_DORMIR)
        ShadowLooper.idleMainLooper()
        assertEquals("já na hora: fecha", 1, fechou)
        // De volta ao adulto (com o PIN): para de cobrar.
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, false); PainelExtras.aoMudar(ctx, Extras.Chave.HORA_DORMIR)
        abrir(netflix); andar(5); assertEquals(1, fechou)
        // Criança às 20:58 do dia seguinte: o relógio volta a andar sozinho.
        as_(20, 58, dia = 25)
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, true); PainelExtras.aoMudar(ctx, Extras.Chave.HORA_DORMIR)
        ShadowLooper.idleMainLooper(); andar(2)
        assertEquals(2, fechou)
    }

    @Test fun despertadorTocandoNaoFechaNemPausa() {
        as_(6, 0); abrir(AppIdentity.NEW_PACKAGE, AppIdentity.className("AlarmeTocandoActivity"))
        andar(5)
        assertEquals(0, fechou + pausados.size + avisos.size)
    }

    // ---- O que a pausa alcança (TocandoAgoraTv.pausarApp)

    private fun sessao(pacote: String): MediaController {
        val c = MediaController(ctx, MediaSession(ctx, pacote).sessionToken)
        shadowOf(c).setPackageName(pacote)
        shadowOf(c).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0L, 1f).build())
        shadowOf(ctx.getSystemService(MediaSessionManager::class.java)).addController(c)
        return c
    }

    private fun teclas() = shadowOf(ctx.getSystemService(android.media.AudioManager::class.java)).dispatchedMediaKeyEvents.size

    @Test fun semSaberDeQuemEOSomVaiATeclaDePausa() {
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        TocandoAgoraTv.pausarApp(ctx, netflix)
        assertEquals("nada tocando: nada a pausar", 0, teclas())
        shadowOf(am).setIsMusicActive(true)
        TocandoAgoraTv.pausarApp(ctx, netflix)
        assertEquals("desce e sobe", 2, teclas())
        TocandoAgoraTv.pausarApp(ctx, ctx.packageName)
        assertEquals("o nosso player para ao sair da tela; a tecla cairia em outro app", 2, teclas())
    }

    @Test fun comOOuvinteATeclaNuncaVaiParaOutroApp() {
        TvNotifications.connected = true
        sessao("com.spotify.tv.android")
        shadowOf(ctx.getSystemService(android.media.AudioManager::class.java)).setIsMusicActive(true)
        TocandoAgoraTv.pausarApp(ctx, netflix)
        assertEquals("quem toca é outro app, liberado", 0, teclas())
        assertFalse(TocandoAgoraTv.controlador(ctx, "com.spotify.tv.android") == null)
    }
}
