package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.Context
import br.paulo.tvlauncher.family.ModoHospede
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Itens 170 (saída do hóspede), 173 (limpeza total) e 175 (encerrar estadia agora), provados sem TV (04/12/2026): quais
 * apps a limpeza escolhe, que os protegidos nunca entram, o resumo e o que a saída deixa pronto para o próximo hóspede.
 * Sem dono e com um shell de mentira (a TV de teste aceita ou recusa o `pm clear`). NÃO verifica a limpeza real na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class HospedeEstadiaFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val comandos = ArrayList<String>()
    private var shellAceita = true

    private val shell = object : TvShell.Runner {
        override fun run(ctx: Context, cmd: String, timeoutMs: Long): String? { comandos += cmd; return if (shellAceita) "Success" else null }
        override fun ensure(ctx: Context, reason: String, evenIfFine: Boolean) {}
        override fun checkAndHeal(ctx: Context, timeoutMs: Long): List<String>? = null
    }

    private fun instalar(pacote: String) {
        val ai = ApplicationInfo().apply { packageName = pacote; nonLocalizedLabel = pacote; flags = ApplicationInfo.FLAG_INSTALLED }
        val c = ComponentName(pacote, "$pacote.Main")
        val atv = ActivityInfo().apply { packageName = pacote; name = c.className; applicationInfo = ai; exported = true }
        val pm = shadowOf(ctx.packageManager)
        pm.installPackage(PackageInfo().apply { packageName = pacote; applicationInfo = ai })
        pm.addOrUpdateActivity(atv)
        pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
    }

    @Before fun prepara() {
        AppContext.app = ctx
        TvShell.runner = shell
        instalar("com.exemplo.alfa"); instalar("com.exemplo.beta"); instalar(br.paulo.tvlauncher.Config.PACOTE_CONFIG)
    }

    @After fun limpa() {
        TvShell.runner = null
        ctx.getSharedPreferences("modo_visita", 0).edit().clear().commit()
    }

    @Test fun limpezaTotalPegaTodosMenosOsProtegidos() {
        ModoHospede.definirTotal(ctx, true)
        val lista = ModoHospede.paraLimpar(ctx)
        assertTrue(lista.toString(), lista.containsAll(listOf("com.exemplo.alfa", "com.exemplo.beta")))
        assertFalse("Configurações da TV nunca", br.paulo.tvlauncher.Config.PACOTE_CONFIG in lista)
        assertFalse("o próprio launcher nunca", ctx.packageName in lista)
    }

    @Test fun semLimpezaTotalNaoPegaApps_Desconhecidos() {
        ModoHospede.definirTotal(ctx, false)
        assertFalse("com.exemplo.alfa" in ModoHospede.paraLimpar(ctx))
    }

    @Test fun listaEscolhidaManda_eDesmarcarTiraDaLimpeza() {
        ModoHospede.definirTotal(ctx, true)
        // marcar/desmarcar parte da lista atual e passa a valer só a escolha do dono
        assertFalse(ModoHospede.alternarApp(ctx, "com.exemplo.beta"))
        assertEquals(listOf("com.exemplo.alfa"), ModoHospede.paraLimpar(ctx).filter { it.startsWith("com.exemplo") })
        assertFalse(ModoHospede.marcado(ctx, "com.exemplo.beta"))
    }

    @Test fun encerrarEstadiaLimpaOsAppsDeixaBoasVindasEDesmarcaASaida() {
        ModoHospede.definirTotal(ctx, true)
        val resumo = ModoHospede.encerrarEstadia(ctx)
        assertTrue(comandos.toString(), "pm clear com.exemplo.alfa" in comandos && "pm clear com.exemplo.beta" in comandos)
        assertTrue("nada de pm clear nos protegidos: $comandos", comandos.none { it.contains(br.paulo.tvlauncher.Config.PACOTE_CONFIG) || it.contains(ctx.packageName) })
        assertTrue(resumo, resumo.contains("2"))
        assertEquals("a saída marcada some", 0L, ModoHospede.saida(ctx))
        assertNotNull(ModoHospede.ultimaLimpeza(ctx))
        assertTrue(ModoHospede.ultimaLimpeza(ctx)!!.contains(resumo))
    }

    @Test fun encerrarEstadiaConta_asFalhasQuandoOShellRecusa() {
        ModoHospede.definirTotal(ctx, true)
        shellAceita = false
        val resumo = ModoHospede.encerrarEstadia(ctx)
        assertTrue(resumo, resumo.contains("com.exemplo.alfa") && resumo.contains("com.exemplo.beta"))
        assertEquals("mesmo com falha, a saída é desmarcada para não repetir", 0L, ModoHospede.saida(ctx))
    }
}
