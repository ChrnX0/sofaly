package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Ligar o serviço de teclas" abria a lista de acessibilidade do topo (caça 03/12/2026, revisão da Play). Agora abre a
 * página do serviço quando ela existe e abre para nós; senão a lista com o pedido de destaque da nossa linha.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AccessibilityPageIntentTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val chave get() = ComponentName(ctx.packageName, AppIdentity.className(TvScreens.ACCESSIBILITY_SERVICE)).flattenToString()

    private fun registrarDetalhes(permissao: String?) {
        val c = ComponentName("com.android.settings", "com.android.settings.accessibility.AccessibilityDetailsSettingsActivity")
        val pm = shadowOf(ctx.packageManager)
        // O mesmo jeito das GoogleTvTelas, mais a permissão da Activity (o que o Android de base declara nela).
        val info = pm.addActivityIfNotPresent(c)
        pm.addOrUpdateActivity(ActivityInfo(info).apply { exported = true; permission = permissao })
        pm.addIntentFilterForActivity(c, IntentFilter(AccessibilityPage.ACTION_DETAILS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    private fun assertListaComDestaque(i: Intent) {
        assertEquals(AccessibilityPage.ACTION_LIST, i.action)
        assertEquals(chave, i.getStringExtra(AccessibilityPage.EXTRA_FRAGMENT_ARG_KEY))
        assertEquals(chave, i.getBundleExtra(AccessibilityPage.EXTRA_SHOW_FRAGMENT_ARGS)?.getString(AccessibilityPage.EXTRA_FRAGMENT_ARG_KEY))
    }

    @Test fun semAPaginaDoServicoAbreAListaDestacandoONosso() {
        assertListaComDestaque(AccessibilityPage.intent(ctx))
    }

    @Test fun comAPaginaDoServicoAbreElaComONossoComponente() {
        registrarDetalhes(permissao = null)
        val i = AccessibilityPage.intent(ctx)
        assertEquals(AccessibilityPage.ACTION_DETAILS, i.action)
        assertEquals(chave, i.getStringExtra(Intent.EXTRA_COMPONENT_NAME))
    }

    @Test fun paginaComPermissaoDoSistemaNaoEUsada() {
        // No Android de base ela pede OPEN_ACCESSIBILITY_DETAILS_SETTINGS: abrir daria SecurityException.
        registrarDetalhes(permissao = "android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS")
        assertListaComDestaque(AccessibilityPage.intent(ctx))
    }

    @Test fun abaixoDa31SempreALista() {
        registrarDetalhes(permissao = null)
        assertListaComDestaque(AccessibilityPage.intent(ctx, sdk = 30))
    }

    @Test fun ninguemAbreAListaCruaDaAcessibilidade() {
        val cru = Regex("""ACTION_ACCESSIBILITY_SETTINGS|"android\.settings\.ACCESSIBILITY_SETTINGS"""")
        val achados = CodeSource.all().filter { it.name != "AccessibilityPage.kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { n, l -> if (cru.containsMatchIn(l)) "${f.name}:${n + 1}: ${l.trim()}" else null }
        }.toList()
        assertTrue("Abra a acessibilidade por AccessibilityPage.intent (já na linha do nosso serviço):\n" + achados.joinToString("\n"),
            achados.isEmpty())
    }
}
