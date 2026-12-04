package br.paulo.tvlauncher

import android.app.ActivityManager
import android.content.Context
import br.paulo.tvlauncher.network.CastOutroProcesso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Painel (processo principal) e "que toca agora" (`:player`) têm cada um o seu CastToTv (04/12/2026). Quem começa uma
 * transmissão avisa o outro processo para parar a dele. Aqui: do principal, o aviso só sai se o `:player` está vivo (não sobe o
 * processo à toa) e vai ao receptor certo; o receptor do principal existe no manifesto. Não prova a entrega entre processos
 * reais (precisa de TV) nem o caminho começando no `:player` (o nome do processo não se finge aqui).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class CastOutroProcessoTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun processos(vararg nomes: String) {
        val am = app.getSystemService(ActivityManager::class.java)
        shadowOf(am).setProcesses(nomes.mapIndexed { i, n -> ActivityManager.RunningAppProcessInfo(n, 100 + i, arrayOf(app.packageName)) })
    }

    @Test fun semPlayerVivoNaoAvisaNinguemENaoSobeOProcesso() {
        processos(app.packageName)
        assertFalse(CastOutroProcesso.playerVivo(app)); assertNull(CastOutroProcesso.pedidoParaOutro(app))
        CastOutroProcesso.pararOutro(app)
        assertTrue(shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.none { it.action == CastComandoReceiver.ACAO_PARAR })
    }

    @Test fun comPlayerVivoOPedidoVaiAoReceptorDoPlayer() {
        processos(app.packageName, app.packageName + ":player")
        assertTrue(CastOutroProcesso.playerVivo(app))
        val i = CastOutroProcesso.pedidoParaOutro(app)
        assertNotNull(i); assertEquals(CastComandoReceiver.ACAO_PARAR, i!!.action)
        assertEquals(CastComandoReceiver::class.java.name, i.component!!.className)   // explícito: nunca vai a outro app
        assertEquals(app.packageName, i.component!!.packageName)
        CastOutroProcesso.pararOutro(app)
        assertTrue(shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.any { it.action == CastComandoReceiver.ACAO_PARAR })
    }

    @Test fun receptorDoPrincipalEstaNoManifestoSemExportar() {
        val m = CodeSource.repo.resolve("app/src/main/AndroidManifest.xml").readText()
        val linha = m.lines().first { ".CastPrincipalReceiver" in it }
        assertTrue(linha, "android:exported=\"false\"" in linha); assertFalse(linha, "android:process" in linha)   // sem process = principal
        val src = CodeSource.file("CastToTv.kt").readText()
        assertTrue("enviar deve avisar o outro processo", "CastOutroProcesso.pararOutro(ctx)" in src)
    }
}
