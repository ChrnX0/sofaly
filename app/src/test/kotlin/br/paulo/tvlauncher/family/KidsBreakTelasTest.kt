package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.CodeSource
import br.paulo.tvlauncher.alarm.HoraDormir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Caça 02/12/2026: a TV ao vivo oficial e o navegador (telas novas de 02/12) não contavam na pausa infantil, e o tempo de
 * tela e a hora de dormir isentavam o nosso pacote inteiro (player, Filmes, Séries). Este teste lê o manifesto e exige
 * que cada Activity nossa esteja numa lista: conta ([KidsBreak.NOSSAS_QUE_CONTAM]), fica por cima
 * ([KidsBreak.NOSSOS_SOBREPOSTOS]) ou é isenta de propósito ([ISENTAS], aqui). Tela nova de assistir cai no erro.
 */
class KidsBreakTelasTest {
    private val main = File(CodeSource.root, "../../../..").normalize()

    /** HOME, ajustes, ajuda, pedidos e assistentes: não são diversão (o vídeo da família toca no nosso player, que conta). */
    private val ISENTAS = setOf(
        "AboutActivity", "AgendaFamiliaActivity", "AjudaActivity", "AlarmeTocandoActivity", "AlarmesActivity",
        "AppsEscolhaActivity", "AutomacoesActivity", "BackupNoturnoActivity", "BloqueioCanaisActivity",
        "BluetoothAudioActivity", "BoasVindasActivity", "BuscaActivity", "CalendarioActivity", "CalibracaoActivity",
        "CasaActivity", "CasasActivity", "CenasActivity", "ConectarClaudeActivity", "ConferirTvActivity",
        "ConhecerProActivity", "CuidarDeLongeActivity", "DiagnosticoActivity", "DnsActivity", "DocumentPickerActivity",
        "EntrarPeloQrActivity", "EscolherAppActivity", "ExtrasActivity", "FamiliaConectadaActivity", "FilaAppsActivity",
        "FotoPerfilActivity", "HelpOtherHomesActivity", "HomeSeguraActivity", "HospedeBoasVindasActivity",
        "IconPickerActivity", "LembretesPushActivity", "LicencasActivity", "MainActivity", "ModoSimplesActivity", "PainelBlocosActivity",
        "PedidoDhizukuActivity", "PedidoShizukuActivity", "PhoneCameraActivity", "PluginsActivity", "PrevisaoActivity",
        "RecadoVideoActivity", "ReceberTvActivity", "ReceitasActivity", "RelatarProblemaActivity", "RotinasActivity",
        "SincronizarActivity", "SofyMemoryActivity", "StorageActivity", "TeclasActivity", "TesteTeclasActivity", "VaultActivity",
        "VindoDoProjectivyActivity",
    )

    @Test fun todaActivityTemLugar() {
        val manifesto = File(main, "AndroidManifest.xml").readText()
        val vistas = Regex("""<activity\b(.*?)(?:/>|</activity>)""", RegexOption.DOT_MATCHES_ALL).findAll(manifesto)
            .mapNotNull { Regex("""android:name="([^"]+)"""").find(it.groupValues[1])?.groupValues?.get(1)?.substringAfterLast('.') }
            .filter { it.endsWith("Activity") }.toSet()
        assertTrue("não li o manifesto", vistas.size >= 40)
        val semLugar = vistas - KidsBreak.NOSSAS_QUE_CONTAM - KidsBreak.NOSSOS_SOBREPOSTOS - ISENTAS
        assertTrue("Activities sem lugar na pausa infantil (conta, sobreposta ou isenta?): $semLugar", semLugar.isEmpty())
        val duplas = (KidsBreak.NOSSAS_QUE_CONTAM intersect (KidsBreak.NOSSOS_SOBREPOSTOS + ISENTAS))
        assertTrue("em duas listas: $duplas", duplas.isEmpty())
        assertTrue("da lista que conta, mas fora do manifesto: ${KidsBreak.NOSSAS_QUE_CONTAM - vistas}",
            (KidsBreak.NOSSAS_QUE_CONTAM - vistas).isEmpty())
    }

    @Test fun tvAoVivoENavegadorContam() {
        for (c in listOf("LiveTvActivity", "LiveTvListActivity", "BrowserActivity"))
            assertTrue(c, KidsBreak.conta("tv.sofaly.launcher", "br.paulo.tvlauncher.$c", setOf("tv.sofaly.launcher"), emptySet(), emptySet()))
    }

    @Test fun tempoDeTelaEHoraDeDormirContamONossoPlayer() {
        val nosso = "tv.sofaly.launcher"
        assertTrue(TempoTela.conta(nosso, emptySet(), "br.paulo.tvlauncher.PlayerActivity"))
        assertTrue(TempoTela.conta(nosso, emptySet(), "FilmesActivity"))
        assertTrue(TempoTela.conta("br.paulo.tvlauncher", emptySet(), "br.paulo.tvlauncher.LiveTvActivity"))   // a ponte
        assertFalse(TempoTela.conta(nosso, emptySet(), "br.paulo.tvlauncher.MainActivity"))   // a HOME não gasta
        assertFalse(TempoTela.conta(nosso, emptySet(), "br.paulo.tvlauncher.ConfigLauncherActivity"))
        assertFalse(TempoTela.conta(nosso, emptySet(), "android.app.Dialog"))
        assertFalse(TempoTela.conta(nosso, emptySet(), null))   // sem a classe, o nosso pacote não conta
        assertFalse(TempoTela.conta(nosso, setOf(nosso), "PlayerActivity"))   // os pais liberaram o launcher
        assertTrue(HoraDormir.barra(nosso, "br.paulo.tvlauncher.SeriesActivity", emptySet()))
        assertFalse(HoraDormir.barra(nosso, "br.paulo.tvlauncher.MainActivity", emptySet()))
        assertFalse(HoraDormir.barra(nosso, null, emptySet()))
        assertTrue(HoraDormir.bloqueia(true, 22 * 60, 21 * 60, 6 * 60, nosso, emptySet(), "br.paulo.tvlauncher.PlayerActivity"))
        assertFalse(HoraDormir.bloqueia(true, 10 * 60, 21 * 60, 6 * 60, nosso, emptySet(), "br.paulo.tvlauncher.PlayerActivity"))
        // Os outros apps seguem a regra de antes.
        assertTrue(TempoTela.conta("com.netflix.ninja", emptySet(), null))
        assertFalse(TempoTela.conta("com.android.tv.settings", emptySet(), null))
    }

    /** Relógio mudou na hora de dormir (TravaRelogio.aoMudarHora): a classe da frente só vale se for do pacote da janela. */
    @Test fun classeDaFrenteSoDoMesmoPacote() {
        val nosso = "tv.sofaly.launcher"
        val player = "br.paulo.tvlauncher.PlayerActivity"
        assertTrue(ViewingFront.classeDe(nosso, nosso to player) == player)
        assertTrue(HoraDormir.barra(nosso, ViewingFront.classeDe(nosso, nosso to player), emptySet()))
        assertTrue(ViewingFront.classeDe(nosso, "com.netflix.ninja" to "Main") == null)   // frente velha de outro app
        assertTrue(ViewingFront.classeDe(null, nosso to player) == null)
    }

    @Test fun horaManualNaoViraODia() {
        val dia = 86_400_000L
        // Hora automática: vale a do sistema.
        assertTrue(TempoTela.horaDaConta(true, 5 * dia, 1_000L, 1L, 0L) == 5 * dia)
        // Hora manual: a data adiantada não vale; o tempo que passou de verdade (elapsedRealtime) vale.
        assertTrue(TempoTela.horaDaConta(false, 9 * dia, 61_000L, 5 * dia, 1_000L) == 5 * dia + 60_000L)
        // Sem referência ainda (processo novo): a do sistema.
        assertTrue(TempoTela.horaDaConta(false, 9 * dia, 1_000L, 0L, 0L) == 9 * dia)
    }

    /** Revisão de 02/12/2026: a referência da hora manual fica guardada; reiniciar o launcher ou a TV não vira o dia. */
    @Test fun horaManualGuardadaSobreviveAoReinicio() {
        val dia = 86_400_000L
        val noite = 5 * dia + 22 * 3_600_000L   // 22 h do dia 5 (UTC, só a conta)
        val guardada = TempoTela.Ref(noite, 3_600_000L, 7)
        assertEquals(guardada, TempoTela.lerRef(TempoTela.escreverRef(guardada)))
        assertNull(TempoTela.lerRef("estragado"))
        assertNull(TempoTela.lerRef(""))
        assertEquals(0, TempoTela.lerRef("$noite;10")!!.boot)   // texto sem a conta de boots
        // Hora automática: a do sistema de agora, guardada ou não.
        assertEquals(TempoTela.Ref(9 * dia, 5_000L, 8), TempoTela.refAoSubir(guardada, true, 9 * dia, 5_000L, 8))
        // Nada guardado: a do sistema (como antes).
        assertEquals(TempoTela.Ref(9 * dia, 5_000L, 7), TempoTela.refAoSubir(null, false, 9 * dia, 5_000L, 7))
        // Mesmo boot (launcher reiniciado), data adiantada à mão: continua da guardada pelo elapsedRealtime.
        val mesmoBoot = TempoTela.refAoSubir(guardada, false, 9 * dia, 3_600_000L + 60_000L, 7)
        assertEquals(guardada, mesmoBoot)
        assertEquals(noite + 60_000L, TempoTela.horaDaConta(false, 9 * dia, 3_600_000L + 60_000L, mesmoBoot.parede, mesmoBoot.elapsed))
        // A TV reiniciou (conta de boots mudou, ou o elapsedRealtime voltou): a guardada mais o tempo desde o boot.
        for (r in listOf(TempoTela.refAoSubir(guardada, false, 9 * dia, 120_000L, 8),
                         TempoTela.refAoSubir(guardada, false, 9 * dia, 120_000L, 0))) {
            val t = TempoTela.horaDaConta(false, 9 * dia, 120_000L, r.parede, r.elapsed)
            assertEquals(noite + 120_000L, t)
            assertEquals(5L, t / dia)   // ainda o dia 5: a data mudada à mão não vale
        }
        // Só a meia-noite pelo tempo que passou de verdade vira o dia.
        val r = TempoTela.refAoSubir(guardada, false, 9 * dia, 3 * 3_600_000L, 8)
        assertEquals(6L, TempoTela.horaDaConta(false, 9 * dia, 3 * 3_600_000L, r.parede, r.elapsed) / dia)
    }

    /**
     * Revisão de 02/12/2026: com a hora manual, a TV desligada da tomada à noite. A hora do sistema até 16 h depois da
     * do último tique mede o tempo desligada; antes cada reinício o perdia e a hora da conta atrasava horas por noite.
     */
    @Test fun horaManualDuasNoitesSeguidasNaoAtrasam() {
        val h = 3_600_000L
        val dia = 24 * h
        val noite1 = 5 * dia + 23 * h                       // 23 h do dia 5: último tique, e a TV sai da tomada
        var guardada = TempoTela.Ref(noite1, 10 * h, 7, noite1)
        assertEquals(guardada, TempoTela.lerRef(TempoTela.escreverRef(guardada)))
        // Liga às 7 h do dia 6 (8 h depois), 2 min depois do boot: a conta é 7 h do dia 6, não 23 h do dia 5.
        val manha1 = 6 * dia + 7 * h
        var r = TempoTela.refAoSubir(guardada, false, manha1, 120_000L, 8)
        assertEquals(manha1, TempoTela.horaDaConta(false, manha1, 120_000L, r.parede, r.elapsed))
        // Fica ligada até 23 h do dia 6 (tique guardado), sai da tomada de novo e volta às 7 h do dia 7.
        val noite2 = 6 * dia + 23 * h
        val el2 = 120_000L + 16 * h
        assertEquals(noite2, TempoTela.horaDaConta(false, noite2, el2, r.parede, r.elapsed))
        guardada = TempoTela.Ref(noite2, el2, 8, noite2)
        val manha2 = 7 * dia + 7 * h
        r = TempoTela.refAoSubir(guardada, false, manha2, 90_000L, 9)
        val t = TempoTela.horaDaConta(false, manha2, 90_000L, r.parede, r.elapsed)
        assertEquals(manha2, t)
        assertEquals(7L, t / dia)                           // o dia 7 conta, nenhum dia pulado
    }

    /** A data adiantada à mão continua não valendo depois de reiniciar, seja antes ou depois do boot. */
    @Test fun horaManualDataAdiantadaEReiniciar() {
        val h = 3_600_000L
        val dia = 24 * h
        val noite = 5 * dia + 20 * h
        // Adiantou a data 3 dias com a TV ligada: a hora da conta ficou em 20 h do dia 5, a do sistema 3 dias à frente.
        val guardada = TempoTela.Ref(noite, 10 * h, 7, noite + 3 * dia)
        // Reiniciou logo: a hora do sistema perto da guardada vale só pelo que andou (1 min), não pelos 3 dias.
        var r = TempoTela.refAoSubir(guardada, false, noite + 3 * dia + 60_000L, 30_000L, 8)
        assertEquals(noite + 60_000L, TempoTela.horaDaConta(false, noite + 3 * dia + 60_000L, 30_000L, r.parede, r.elapsed))
        // Adiantou de novo durante o boot (mais 2 dias, longe demais): conservador, a guardada mais o tempo desde o boot.
        r = TempoTela.refAoSubir(guardada, false, noite + 5 * dia, 30_000L, 8)
        val t = TempoTela.horaDaConta(false, noite + 5 * dia, 30_000L, r.parede, r.elapsed)
        assertEquals(noite + 30_000L, t)
        assertEquals(5L, t / dia)
        // Hora para trás depois do boot: também não se confia nela.
        r = TempoTela.refAoSubir(TempoTela.Ref(noite, 10 * h, 7), false, noite - h, 30_000L, 8)
        assertEquals(noite + 30_000L, TempoTela.horaDaConta(false, noite - h, 30_000L, r.parede, r.elapsed))
        // Texto antigo (sem a hora do sistema): vale a da conta.
        assertEquals(noite, TempoTela.lerRef("$noite;${10 * h};7")!!.sistema)
    }
}
