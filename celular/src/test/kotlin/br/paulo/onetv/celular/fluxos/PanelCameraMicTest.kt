package br.paulo.onetv.celular.fluxos

import android.Manifest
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
