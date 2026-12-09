package br.paulo.tvlauncher.telas

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.AtalhoVozActivity
import br.paulo.tvlauncher.PainelRapidoActivity
import br.paulo.tvlauncher.PedidoDhizukuActivity
import br.paulo.tvlauncher.PedidoShizukuActivity
import br.paulo.tvlauncher.family.LocalProfileMenu
import br.paulo.tvlauncher.family.LocalProfileStore
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.privilege.DonoEmprestado
import br.paulo.tvlauncher.resources.R
import com.rosan.dhizuku.aidl.IDhizukuRequestPermissionListener
import com.rosan.dhizuku.shared.DhizukuVariables
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * As 3 telas que o TodaTelaEstadoTest/TodaTelaSoltaTest deixam de fora (fecham sem dados) e a troca de perfil, com os
 * dados que elas pedem (caça de ANR e vazamento, 09/12/2026):
 *  - AtalhoVoz: cada comando de voz (alias do manifesto) faz o seu e fecha, sem disco na thread da tela e sem ficar preso;
 *  - PedidoShizuku: fechada (voltar) ou recriada enquanto espera o binder do servidor, sai da memória antes do prazo de 8 s
 *    (o ouvinte do binder é estático no Shizuku e segurava a tela até o prazo);
 *  - PedidoDhizuku: recriada com o cartão aberto não responde por cima e sai da memória; voltar nega uma vez só;
 *  - perfil: trocar pelo painel rápido e apagar um perfil local não mexem no disco nem no Keystore na thread da tela.
 * Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class RequestScreensLeakTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @After fun limpa() { VigiaDisco.desligar(); app.getSharedPreferences(br.paulo.tvlauncher.Prefs.EXTRAS, 0).edit().clear().commit() }

    /** Espera o Fundo terminar (sem passar do [tetoMs] no relógio da fila) e coleta. */
    private fun coletar(tetoMs: Long = 2_000) {
        var gasto = 0L
        while (gasto < tetoMs) { esperar(250); gasto += 250; Thread.sleep(150) }
        QuemSegura.limparGuardasDoRobolectric()
        repeat(4) { System.gc(); System.runFinalization(); esperar(50); Thread.sleep(100) }
    }

    private fun presas(refs: List<Pair<String, WeakReference<Activity>>>, classe: String): String {
        val p = refs.filter { it.second.get() != null }.map { it.first }
        return if (p.isEmpty()) "" else "$p\n" + QuemSegura.relatorio(classe)
    }

    private fun discoNaTela(v: VigiaDisco.Vigia): String {
        val m = VigiaDisco.naoPermitidos(v.colher())
        val c = HashMap(v.commits).also { v.commits.clear() }
        return (if (m.isEmpty()) "" else VigiaDisco.relato(m)) + (if (c.isEmpty()) "" else "\ncommit(): $c")
    }

    // ------------------------------------------------------------------ AtalhoVoz

    @Test fun atalhoDeVozFazOComandoFechaESolta() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        @Suppress("DEPRECATION")
        val aliases = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .filter { it.targetActivity?.endsWith(".AtalhoVozActivity") == true }.map { it.name }
        assertTrue("aliases de voz no manifesto: $aliases", aliases.size >= 10)
        val refs = ArrayList<Pair<String, WeakReference<Activity>>>()
        val problemas = ArrayList<String>()
        val v = VigiaDisco.ligar()
        for (alias in aliases) {
            val i = Intent().setComponent(ComponentName(app.packageName, alias))
            val c = Robolectric.buildActivity(AtalhoVozActivity::class.java, i)
            val t0 = System.nanoTime()
            try { c.setup() } catch (t: Throwable) { problemas += "$alias: queda $t"; continue }
            val ms = (System.nanoTime() - t0) / 1_000_000
            val a = c.get()
            assertEquals("o alias chega à tela", alias, a.intent.component?.className)
            if (!a.isFinishing) problemas += "$alias: não fechou"
            discoNaTela(v).takeIf { it.isNotEmpty() }?.let { problemas += "$alias: disco na thread da tela:\n$it" }
            if (ms > 700) problemas += "$alias: $ms ms na thread da tela"
            refs += alias to WeakReference(a)
            c.pause().stop().destroy()
            shadowOf(a).nextStartedActivity   // a tela que o comando abriu não fica guardada no shadow
            esperar(100)
        }
        VigiaDisco.desligar()
        br.paulo.tvlauncher.alarm.Desligamento.cancelar(app)
        coletar()
        assertTrue("Problemas:\n" + problemas.joinToString("\n"), problemas.isEmpty())
        assertEquals("AtalhoVoz presas", "", presas(refs, AtalhoVozActivity::class.java.name))
    }

    // ------------------------------------------------------------------ PedidoShizuku

    private fun intentShizuku() = Intent()
        .putExtra("uid", 10123).putExtra("pid", 4321).putExtra("requestCode", 7)
        .putExtra("applicationInfo", ApplicationInfo().apply { packageName = "com.exemplo.cliente"; uid = 10123 })

    @Test fun pedidoShizukuFechadoNaEsperaSaiAntesDoPrazo() {
        // Sem servidor no Robolectric: a tela fica na espera do binder (até 8 s) e a pessoa aperta voltar.
        val ref = abrirEVoltarNaEspera()
        coletar(1_500)   // bem antes dos 8 s do prazo
        assertEquals("PedidoShizuku fechada ainda presa", "", presas(listOf("fechada" to ref), PedidoShizukuActivity::class.java.name))
    }

    /** Abre, aperta voltar e fecha; só a referência fraca sai daqui (variável local do teste seguraria a tela). */
    private fun abrirEVoltarNaEspera(): WeakReference<Activity> {
        val c = Robolectric.buildActivity(PedidoShizukuActivity::class.java, intentShizuku()).setup()
        esperar(300)
        val a = c.get()
        assertFalse("esperando o binder, a tela não fecha sozinha", a.isFinishing)
        @Suppress("DEPRECATION") a.onBackPressed()
        assertTrue("voltar = negar e fechar", a.isFinishing)
        c.pause().stop().destroy()
        return WeakReference(a)
    }

    @Test fun pedidoShizukuRecriadoNaEsperaSolta() {
        val c = Robolectric.buildActivity(PedidoShizukuActivity::class.java, intentShizuku()).setup()
        esperar(300)
        val velha = WeakReference<Activity>(c.get())
        c.recreate()
        esperar(300)
        assertFalse("a nova continua esperando", c.get().isFinishing)
        coletar(1_500)
        assertEquals("PedidoShizuku recriada ainda presa", "", presas(listOf("velha" to velha), PedidoShizukuActivity::class.java.name))
        c.pause().stop().destroy()
    }

    // ------------------------------------------------------------------ PedidoDhizuku

    private class Ouvinte : IDhizukuRequestPermissionListener.Stub() {
        val respostas = ArrayList<Int>()
        override fun onRequestPermission(grantResult: Int) { respostas += grantResult }
    }

    @Test fun pedidoDhizukuRecriadoNaoRespondeESolta() {
        val f = DonoEmprestado::class.java.getDeclaredField("cache").apply { isAccessible = true }
        f.set(if (java.lang.reflect.Modifier.isStatic(f.modifiers)) null else DonoEmprestado, null)
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.exemplo.cliente"
            applicationInfo = ApplicationInfo().apply { packageName = "com.exemplo.cliente"; uid = 10123 }
        })
        shadowOf(app.getSystemService(DevicePolicyManager::class.java)).setDeviceOwner(AppIdentity.admin(app))
        DonoEmprestado.definirLigado(app, true)
        val o = Ouvinte()
        val extras = Bundle().apply {
            putInt(DhizukuVariables.PARAM_CLIENT_UID, 10123)
            putBinder(DhizukuVariables.PARAM_CLIENT_REQUEST_PERMISSION_BINDER, o)
        }
        val c = Robolectric.buildActivity(PedidoDhizukuActivity::class.java, Intent().putExtras(extras)).setup()
        esperar(300)
        assertFalse("cartão aberto", c.get().isFinishing)
        val velha = WeakReference<Activity>(c.get())
        c.recreate()   // tema, idioma ou letra trocados com o pedido aberto
        esperar(300)
        assertEquals("recriar não responde nada", emptyList<Int>(), o.respostas)
        @Suppress("DEPRECATION") c.get().onBackPressed()
        assertEquals("voltar nega uma vez", listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        c.pause().stop().destroy()
        coletar(1_500)
        assertEquals("PedidoDhizuku recriada ainda presa", "", presas(listOf("velha" to velha), PedidoDhizukuActivity::class.java.name))
        DonoEmprestado.definirLigado(app, false)
    }

    // ------------------------------------------------------------------ troca de perfil

    @Test fun trocarPerfilPeloPainelRapidoNaoTravaATela() {
        val id = LocalProfileStore.add(app, "Ana")!!
        val r = trocarPeloPainel(id)
        coletar(500)
        assertEquals("trocou", true, r.trocou)
        assertEquals("perfil ativo", id, Perfil.ativa(app))
        assertEquals("disco/Keystore na thread da tela ao trocar o perfil", "", r.naTela)
        assertTrue("o painel fecha depois da troca", r.fechou)
        assertEquals("painel rápido preso depois da troca", "", presas(listOf("painel" to r.ref), PainelRapidoActivity::class.java.name))
    }

    private class Troca(val trocou: Boolean?, val naTela: String, val fechou: Boolean, val ref: WeakReference<Activity>)

    /** Abre o painel rápido, troca o perfil como o botão dele faz e fecha; a tela não sai daqui (só a referência fraca). */
    private fun trocarPeloPainel(id: String): Troca {
        val c = Robolectric.buildActivity(PainelRapidoActivity::class.java).setup()
        esperar(500)
        val a = c.get()
        var fim: Boolean? = null
        val v = VigiaDisco.ligar()
        PerfilCriancaTv.trocar(a, Perfil.ativa(app), id) { trocou -> fim = trocou; if (trocou) a.finish() }
        val naTela = discoNaTela(v)
        VigiaDisco.desligar()
        coletar(1_000)
        val fechou = a.isFinishing
        c.pause().stop().destroy()
        return Troca(fim, naTela, fechou, WeakReference(a))
    }

    @Test fun apagarPerfilLocalNaoTravaATela() {
        val id = LocalProfileStore.add(app, "Bia")!!
        Perfil.definirAtiva(app, id)
        val outro = LocalProfileStore.add(app, "Caio")!!
        coletar(300)
        val c = Robolectric.buildActivity(PainelRapidoActivity::class.java).setup()
        esperar(500)
        val a = c.get()
        var fim = false
        val janela = LocalProfileMenu.confirmar(a, id) { fim = true }
        esperar(100)
        val apagar = janela.getButton(android.content.DialogInterface.BUTTON_POSITIVE)!!
        assertEquals(app.getString(R.string.pp_apagar), apagar.text.toString())
        val v = VigiaDisco.ligar()
        apagar.performClick()
        val naTela = discoNaTela(v)
        VigiaDisco.desligar()
        coletar(1_500)
        assertTrue("aoFim chamado", fim)
        assertFalse("o perfil sumiu", id in LocalProfileStore.list(app))
        assertEquals("o ativo passou para o que sobrou", outro, Perfil.ativa(app))
        assertEquals("disco/Keystore na thread da tela ao apagar o perfil", "", naTela)
        c.pause().stop().destroy()
    }

    // ------------------------------------------------------------------ troca de tema / letra / perfil (recreate)

    @Test fun telasQueSeRefazemNaTrocaDeTemaSoltamAsVelhas() {
        // As telas que chamam recreateOnce() quando o tema, a letra, o contraste ou o perfil mudam.
        val telas = listOf(br.paulo.tvlauncher.ConfigLauncherActivity::class.java, br.paulo.tvlauncher.FineTuneActivity::class.java,
            br.paulo.tvlauncher.BuscaActivity::class.java, br.paulo.tvlauncher.CenasActivity::class.java,
            br.paulo.tvlauncher.PrevisaoActivity::class.java, br.paulo.tvlauncher.FilmesActivity::class.java,
            br.paulo.tvlauncher.SeriesActivity::class.java, br.paulo.tvlauncher.FamiliaConectadaActivity::class.java,
            br.paulo.tvlauncher.CuidarTelaActivity::class.java, br.paulo.tvlauncher.ConhecerProActivity::class.java)
        val refs = ArrayList<Pair<String, WeakReference<Activity>>>()
        val quedas = ArrayList<String>()
        for (t in telas) try { refs += recriarDuasVezes(t) } catch (e: Throwable) { quedas += "${t.simpleName}: $e" }
        coletar(2_000)
        assertTrue("Quedas:\n" + quedas.joinToString("\n"), quedas.isEmpty())
        val presa = refs.firstOrNull { it.second.get() != null }
        assertEquals("telas presas depois de recriar 2x e fechar", "",
            if (presa == null) "" else presas(refs, presa.second.get()!!.javaClass.name))
    }

    /** Abre, recria 2x (como a troca de tema) e fecha; devolve as 3 instâncias só como referência fraca. */
    private fun recriarDuasVezes(t: Class<out Activity>): List<Pair<String, WeakReference<Activity>>> {
        val c = Robolectric.buildActivity(t).setup()
        esperar(300)
        val r = ArrayList<Pair<String, WeakReference<Activity>>>()
        r += "${t.simpleName}#1" to WeakReference(c.get())
        c.recreate(); esperar(300)
        r += "${t.simpleName}#2" to WeakReference(c.get())
        c.recreate(); esperar(300)
        r += "${t.simpleName}#3" to WeakReference(c.get())
        c.pause().stop().destroy()
        // O apagar da barra de rolagem (View.ScrollabilityCache) fica na fila da tela e a segura até rodar. Ele é marcado
        // com postAtTime no relógio das animações (AnimationUtils), que no CI, depois de outras telas na mesma JVM, pode
        // estar à frente do relógio da fila: 10 s de espera não bastaram (09/12/2026). Roda a fila até a última tarefa
        // marcada; o que segura a tela de verdade (ouvinte, campo estático) continua aparecendo.
        esperar(300)
        shadowOf(android.os.Looper.getMainLooper()).runToEndOfTasks()
        return r
    }
}
