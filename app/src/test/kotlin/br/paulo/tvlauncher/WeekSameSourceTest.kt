package br.paulo.tvlauncher

import android.app.AppOpsManager
import android.content.Context
import br.paulo.tvlauncher.family.Uso
import org.junit.Assert.assertEquals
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
 * "Sua semana": a HOME dizia 30 h e os Extras 34 h (Sala, 22/12/2026), porque os Extras mediam de novo a cada abertura.
 * As duas leem agora a mesma semana guardada; só "medir agora" (ou uma semana vencida) mede outra vez.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class WeekSameSourceTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun usoLiberado() {
        AppContext.app = RuntimeEnvironment.getApplication()
        shadowOf(ctx.getSystemService(AppOpsManager::class.java))
            .setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.packageName, AppOpsManager.MODE_ALLOWED)
        assertTrue(Uso.liberado(ctx))
    }

    private fun guardar(ate: Long) = Retrospectiva.Resumo(ate - 7 * 86_400_000L, ate, 600, listOf(Retrospectiva.App("YouTube", 300)), null, 0, 0).also {
        ctx.getSharedPreferences("retrospectiva", Context.MODE_PRIVATE).edit().putString("ultima", Retrospectiva.paraJson(it).toString()).commit()
    }

    /** O texto da caixa dos Extras (função interna do módulo :ui, por isso a reflexão). */
    private fun textoDosExtras(medir: Boolean): String =
        Class.forName("br.paulo.tvlauncher.settings.DiaryOnTvKt").getDeclaredMethod("textoDaSemana", Context::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(null, ctx, medir) as String

    @Test fun extrasMostraAMesmaSemanaDaHome() {
        val r = guardar(System.currentTimeMillis() - 60_000L)
        val texto = textoDosExtras(medir = false)
        assertTrue(texto, "10 h" in texto)
        assertEquals("abrir não mede nem grava por cima", r.ate, Retrospectiva.ultima(ctx)!!.ate)
    }

    @Test fun semanaVencidaEhMedidaDeNovo() {
        val velha = guardar(System.currentTimeMillis() - 30 * 86_400_000L)
        textoDosExtras(medir = false)
        assertTrue("a de um mês atrás não passa por última", Retrospectiva.ultima(ctx)!!.ate > velha.ate + 86_400_000L)
    }

    @Test fun medirAgoraVale() {
        val r = guardar(System.currentTimeMillis() - 60_000L)
        textoDosExtras(medir = true)
        assertTrue("medir agora grava a nova, que a HOME também lê", Retrospectiva.ultima(ctx)!!.ate > r.ate)
    }
}
