package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.AlertDialog
import android.provider.Settings
import br.paulo.onetv.celular.R
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.WebView
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.Tvs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * A câmera e o microfone do painel DENTRO do app (22/12/2026): sem `onPermissionRequest` o WebView nega o
 * `getUserMedia` calado, e "Câmera na TV", "Falar na TV", "Medir o som" e "Calibrar a imagem" falhavam só no app.
 * Só o https da TV pareada (certificado fixado) recebe.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PanelCameraMicTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val tv = Pareamento.Tv("TV", "127.0.0.1", "AA:BB", "", "c0c0c0ca", "")

    private class Pedido(private val origem: String, private val recursos: Array<String>) : PermissionRequest() {
        var dado: Array<String>? = null
        var negado = false
        override fun getOrigin(): Uri = Uri.parse(origem)
        override fun getResources() = recursos
        override fun grant(resources: Array<String>) { dado = resources }
        override fun deny() { negado = true }
    }

    private fun achar(v: View): WebView? = when (v) {
        is WebView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { achar(v.getChildAt(it)) }
        else -> null
    }

    private fun abrir(salva: Pareamento.Tv = tv): PainelActivity {
        Tvs.guardar(app, salva)
        return Robolectric.buildActivity(PainelActivity::class.java, Intent(app, PainelActivity::class.java)
            .putExtra(PainelActivity.EXTRA_IP, salva.ip).putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(salva))).setup().get()
    }

    private fun pedir(a: PainelActivity, p: Pedido) =
        shadowOf(achar(a.window.decorView)!!).webChromeClient!!.onPermissionRequest(p)

    private val camera = PermissionRequest.RESOURCE_VIDEO_CAPTURE
    private val mic = PermissionRequest.RESOURCE_AUDIO_CAPTURE
    private val https = "https://127.0.0.1:8444/"

    @Test fun grantedPermissionsReachThePanel() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        val a = abrir()
        val p = Pedido(https, arrayOf(camera, mic))
        pedir(a, p)
        assertArrayEquals(arrayOf(camera, mic), p.dado)
    }

    @Test fun asksAndroidFirstAndGrantsWhatThePersonAllowed() {
        val a = abrir()
        val p = Pedido(https, arrayOf(mic))
        pedir(a, p)
        assertTrue("ainda sem resposta", p.dado == null && !p.negado)
        val pedido = shadowOf(a).lastRequestedPermission
        assertArrayEquals(arrayOf(Manifest.permission.RECORD_AUDIO), pedido.requestedPermissions)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)   // o Android concede antes de avisar
        a.onRequestPermissionsResult(pedido.requestCode, pedido.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))
        assertArrayEquals(arrayOf(mic), p.dado)
    }

    @Test fun denialByThePersonDeniesThePage() {
        val a = abrir()
        val p = Pedido(https, arrayOf(camera))
        pedir(a, p)
        val pedido = shadowOf(a).lastRequestedPermission
        a.onRequestPermissionsResult(pedido.requestCode, pedido.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        assertTrue(p.negado)
    }

    /**
     * Uma pergunta respondida com "não". [apareceu] = o Android mostrou a pergunta (a nossa janela perde o foco antes da
     * resposta); [explicaDepois] = o que shouldShowRequestPermissionRationale passa a dizer.
     */
    private fun negar(permissao: String, recurso: String, apareceu: Boolean, explicaDepois: Boolean = false): Pair<PainelActivity, Pedido> {
        // Uma tela por pergunta: chamando o retorno à mão, o Robolectric acha que a anterior ainda está aberta.
        val a = abrir()
        a.onWindowFocusChanged(true)
        val p = Pedido(https, arrayOf(recurso))
        pedir(a, p)
        val pedido = shadowOf(a).lastRequestedPermission
        if (apareceu) a.onWindowFocusChanged(false)
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(permissao, explicaDepois)
        a.onRequestPermissionsResult(pedido.requestCode, pedido.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        ShadowLooper.idleMainLooper()
        return a to p
    }

    private fun aviso() = ShadowAlertDialog.getLatestAlertDialog()?.takeIf { it.isShowing }

    @Test fun blockedForGoodOffersTheSystemSettings() {
        for ((permissao, recurso, texto) in listOf(
            Triple(Manifest.permission.CAMERA, camera, R.string.cel_camera_bloqueada),
            Triple(Manifest.permission.RECORD_AUDIO, mic, R.string.cel_microfone_bloqueado))) {
            val (a, p) = negar(permissao, recurso, apareceu = false)
            assertTrue(p.negado)
            val d = aviso()!!
            assertEquals(app.getString(texto), shadowOf(d).message.toString())
            d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            ShadowLooper.idleMainLooper()
            val i = shadowOf(a).nextStartedActivity
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, i.action)
            assertEquals("package:${app.packageName}", i.dataString)
            d.dismiss()
        }
    }

    /** Histórico de uma negativa e, depois, o sistema já sem explicação: o Android ainda pergunta, então nada de "bloqueada". */
    private fun aindaPergunta(entre: () -> Unit = {}) {
        negar(Manifest.permission.RECORD_AUDIO, mic, apareceu = true, explicaDepois = true)
        entre()
        negar(Manifest.permission.RECORD_AUDIO, mic, apareceu = true)
        assertNull(aviso())
    }

    @Test fun expiredOnlyThisTimeIsNotABlock() = aindaPergunta {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
    }

    /** Retirada por falta de uso e o reset por adb deixam o mesmo estado: sem permissão e sem explicação. */
    @Test fun revokedForDisuseIsNotABlock() = aindaPergunta {
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO, false)
    }

    @Test fun closingTheQuestionIsNotABlock() {
        negar(Manifest.permission.RECORD_AUDIO, mic, apareceu = true)
        assertNull(aviso())
    }

    /** Com um diálogo nosso por cima, a pergunta espera a janela voltar: senão não daria para ver se ela apareceu. */
    @Test fun waitsForTheWindowBeforeAsking() {
        val a = abrir()
        a.onWindowFocusChanged(true)
        a.onWindowFocusChanged(false)
        pedir(a, Pedido(https, arrayOf(mic)))
        assertNull(shadowOf(a).lastRequestedPermission)
        a.onWindowFocusChanged(true)
        assertNotNull(shadowOf(a).lastRequestedPermission)
    }

    @Test fun onlyThePinnedHttpsOfTheTvGets() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        val a = abrir()
        for (origem in listOf("http://127.0.0.1:8080/", "https://example.com/", "https://127.0.0.1:9999/")) {
            val p = Pedido(origem, arrayOf(camera))
            pedir(a, p)
            assertTrue(origem, p.negado && p.dado == null)
        }
    }

    @Test fun otherWebResourcesAreDenied() {
        val p = Pedido(https, arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID))
        pedir(abrir(), p)
        assertTrue(p.negado)
    }

    @Test fun manifestDeclaresWhatTheWebViewNeeds() {
        val declaradas = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        for (nome in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.MODIFY_AUDIO_SETTINGS))
            assertTrue(nome, nome in declaradas)
    }
}
