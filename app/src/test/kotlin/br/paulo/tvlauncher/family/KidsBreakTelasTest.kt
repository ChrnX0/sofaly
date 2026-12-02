package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.CodeSource
import br.paulo.tvlauncher.alarm.HoraDormir
import org.junit.Assert.assertFalse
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
        "IconPickerActivity", "LicencasActivity", "MainActivity", "ModoSimplesActivity", "PainelBlocosActivity",
        "PedidoDhizukuActivity", "PedidoShizukuActivity", "PhoneCameraActivity", "PluginsActivity", "PrevisaoActivity",
        "RecadoVideoActivity", "ReceberTvActivity", "ReceitasActivity", "RelatarProblemaActivity", "RotinasActivity",
        "SincronizarActivity", "SofyMemoryActivity", "StorageActivity", "TeclasActivity", "TesteTeclasActivity",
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

    @Test fun horaManualNaoViraODia() {
        val dia = 86_400_000L
        // Hora automática: vale a do sistema.
        assertTrue(TempoTela.horaDaConta(true, 5 * dia, 1_000L, 1L, 0L) == 5 * dia)
        // Hora manual: a data adiantada não vale; o tempo que passou de verdade (elapsedRealtime) vale.
        assertTrue(TempoTela.horaDaConta(false, 9 * dia, 61_000L, 5 * dia, 1_000L) == 5 * dia + 60_000L)
        // Sem referência ainda (processo novo): a do sistema.
        assertTrue(TempoTela.horaDaConta(false, 9 * dia, 1_000L, 0L, 0L) == 9 * dia)
    }
}
