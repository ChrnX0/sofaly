package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/** A escolha da página de acessibilidade (caça 03/12/2026): a do serviço só quando existe e abre; senão a lista. */
class AccessibilityPageTest {
    @Test fun paginaDoServicoSoNa31ComATelaAbrindo() {
        assertEquals(AccessibilityPage.Page.DETAILS, AccessibilityPage.choose(31, detailsOpens = true))
        assertEquals(AccessibilityPage.Page.DETAILS, AccessibilityPage.choose(34, detailsOpens = true))
        assertEquals(AccessibilityPage.Page.LIST, AccessibilityPage.choose(34, detailsOpens = false))
        // Abaixo da 31 a ação não existe no Android: nem que alguma tela responda a ela.
        assertEquals(AccessibilityPage.Page.LIST, AccessibilityPage.choose(30, detailsOpens = true))
        assertEquals(AccessibilityPage.Page.LIST, AccessibilityPage.choose(29, detailsOpens = false))
    }

    @Test fun chaveEPacoteInstaladoMaisClasseDoCodigo() {
        // Igual a ComponentName(pacote, classe).flattenToString(): é a chave da linha na lista do Android.
        assertEquals("tv.sofaly.launcher/br.paulo.tvlauncher.AutorizaShizukuService", AccessibilityPage.serviceKey("tv.sofaly.launcher"))
        assertEquals("br.paulo.tvlauncher/br.paulo.tvlauncher.AutorizaShizukuService", AccessibilityPage.serviceKey(AppIdentity.LEGACY_PACKAGE))
    }

    @Test fun acoesEExtrasComOsNomesDoAndroid() {
        assertEquals("android.settings.ACCESSIBILITY_DETAILS_SETTINGS", AccessibilityPage.ACTION_DETAILS)
        assertEquals("android.settings.ACCESSIBILITY_SETTINGS", AccessibilityPage.ACTION_LIST)
        assertEquals(":settings:fragment_args_key", AccessibilityPage.EXTRA_FRAGMENT_ARG_KEY)
        assertEquals(":settings:show_fragment_args", AccessibilityPage.EXTRA_SHOW_FRAGMENT_ARGS)
    }
}
