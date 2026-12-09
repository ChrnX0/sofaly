package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HOME devolvida ao Google (HomeHandoverRules): os pontos que seguram ou fixam a HOME têm de passar por
 * Home.segurarHome / HomeHandoverRules, senão o botão "Devolver" some no próximo evento do sistema e a TV briga com a pessoa.
 */
class HomeDevolvidaGuardTest {
    private fun src(nome: String) = CodeSource.file(nome).readText()

    @Test fun botaoHomeEVigiaDeJanelaRespeitamADevolucao() {
        assertTrue(src("BotoesControle.kt").contains("Home.segurarHome"))
        assertFalse("BotoesControle ainda decide só por launcherxAtivo", src("BotoesControle.kt").contains("Home.launcherxAtivo("))
        assertTrue(src("AtualizadoReceiver.kt").contains("Home.segurarHome"))
        assertTrue(src("Home.kt").contains("if (devolvida(ctx)) return"))
    }

    @Test fun donoSoFixaAHomeSeNaoDevolvida() {
        val d = src("PrivilegioDO.kt")
        assertTrue(d.contains("HomeHandoverRules.fixaHomeDoDono(") && d.contains("Home.devolvida(ctx)"))
        assertTrue(d.contains("fun soltarHome") && d.contains("fun reterHome"))
    }

    @Test fun abrirPeloIconeRetoma() {
        val m = src("MainActivity.kt")
        assertTrue(m.contains("fun retomarSeAbertoPeloIcone"))
        assertTrue("onCreate e onNewIntent chamam", Regex("retomarSeAbertoPeloIcone\\(intent\\)").findAll(m).count() >= 2)
    }

    /** O marcador é desta TV: nem o backup nem o "Mudar de TV" o levam, e o Home só o lê da prefs própria. */
    @Test fun marcadorForaDoBackup() {
        val prefs = br.paulo.tvlauncher.home.HomeHandoverRules.PREFS
        assertFalse(prefs in br.paulo.tvlauncher.backup.BackupConfig.ARQUIVOS)
        assertFalse(prefs in br.paulo.tvlauncher.backup.BackupCompleto.PREFS_EXTRAS)
        val h = src("Home.kt")
        assertTrue(h.contains("getSharedPreferences(HomeHandoverRules.PREFS,"))
        assertTrue("a cópia antiga só é lida antes de marcar MIGRADO", h.contains("if (h.getBoolean(HomeHandoverRules.MIGRADO, false)) return h"))
        assertFalse(h.contains("Prefs.LAUNCHER, Context.MODE_PRIVATE).getBoolean(HomeHandoverRules.CHAVE"))
    }

    @Test fun explicacaoAntesDeVirarDono() {
        assertTrue(src("VirarDono.kt").contains("R.string.dono_desfazer"))
    }

    /** O aviso (dono_desfazer) manda a pessoa a Configurações > Sistema: a linha tem de estar na aba Sistema, não na Avançado. */
    @Test fun botaoNaAbaQueOAvisoEnsina() {
        val f = src("ConfigSystemTab.kt")
        val sistema = f.substring(f.indexOf("fun ConfigLauncherActivity.abaSistema("), f.indexOf("fun ConfigLauncherActivity.abaAjuda("))
        val a = src("ConfigAdvancedTab.kt")
        val avancado = a.substring(a.indexOf("fun ConfigLauncherActivity.abaAvancado("), a.indexOf("fun ConfigLauncherActivity.ligarRecurso("))
        assertTrue(sistema.contains("R.string.home_devolver"))
        assertFalse(avancado.contains("R.string.home_devolver"))
        // A aba Avançado some nos usos Simples e Para quem cuida (por isso a linha não podia morar lá).
        assertFalse(br.paulo.tvlauncher.family.UsoTv.mostraAba(br.paulo.tvlauncher.family.UsoTv.SIMPLES, TvScreens.CONFIG_TAB_ADVANCED))
    }
}
