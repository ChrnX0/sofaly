package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Na Play o APK de fora não se instala: o launcher abre a ficha do app na Play Store (07/12/2026). */
class PlayListingTest {
    @Test fun montaOsEnderecosDaFicha() {
        assertEquals("market://details?id=org.videolan.vlc", PlayListing.market("org.videolan.vlc"))
        assertEquals("https://play.google.com/store/apps/details?id=com.netflix.ninja", PlayListing.web("com.netflix.ninja"))
    }

    @Test fun recusaQuemNaoEhNomeDePacote() {
        for (ruim in listOf(null, "", "semponto", "a.b&x=1", "com.x y", "com.x/../y", "1com.x", "com..x", "a.b?id=c", "com.x#y")) {
            assertFalse("$ruim", PlayListing.valido(ruim))
            assertNull(PlayListing.market(ruim))
            assertNull(PlayListing.web(ruim))
        }
        assertFalse(PlayListing.valido("a." + "b".repeat(250)))
    }

    @Test fun installApkContinuaForaDaPlayEFichaEhOCaminho() {
        assertFalse(PlayPolicy.allowed(PlayPolicy.Power.INSTALL_APK, play = true))
        assertTrue(PlayPolicy.allowed(PlayPolicy.Power.INSTALL_APK, play = false))
        val f = CodeSource.file("PainelApps.kt").readText()
        val barreira = f.indexOf("if (!PlayPolicy.allowed(PlayPolicy.Power.INSTALL_APK, BuildConfig.PLAY)) return abrirFichaNaPlay")
        assertTrue("a Play abre a ficha antes de qualquer instalação", barreira in 0 until f.indexOf("PackageInstaller.SessionParams"))
        // a ficha nunca instala: o corpo dela não toca no instalador
        val corpo = f.substring(f.indexOf("private fun abrirFichaNaPlay"), f.indexOf("Instala o APK que chega"))
        assertFalse(corpo.contains("PackageInstaller"))
        assertFalse(corpo.contains("pm install"))
    }

    @Test fun manifestoDaPlaySegueSemPermissaoDeInstalar() {
        val m = listOf(java.io.File("src/play/AndroidManifest.xml"), java.io.File("app/src/play/AndroidManifest.xml")).first { it.isFile }.readText()
        assertTrue(m.contains("REQUEST_INSTALL_PACKAGES") && m.contains("tools:node=\"remove\""))
    }
}
