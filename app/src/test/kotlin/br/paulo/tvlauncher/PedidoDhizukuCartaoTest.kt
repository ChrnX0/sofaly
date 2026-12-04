package br.paulo.tvlauncher

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.privilege.DonoEmprestado
import br.paulo.tvlauncher.resources.R
import com.rosan.dhizuku.aidl.IDhizukuRequestPermissionListener
import com.rosan.dhizuku.shared.DhizukuVariables
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog

/**
 * Item 111, o cartão do pedido (04/12/2026): com o empréstimo ligado e o launcher Device Owner, o app que pede vê
 * Negar / Permitir / Poder total. Negar e BACK respondem "negado"; Permitir e Poder total pedem o PIN, e um clique
 * que não veio de tecla física do controle NÃO autoriza (lending-F1). Não prova o OK com tecla física (o aparelho
 * decide a origem da tecla) nem o desenho na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class PedidoDhizukuCartaoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pacote = "com.exemplo.cliente"
    private val uid = 10123

    private class Ouvinte : IDhizukuRequestPermissionListener.Stub() {
        val respostas = ArrayList<Int>()
        override fun onRequestPermission(grantResult: Int) { respostas += grantResult }
    }

    /** O mapa de apps autorizados fica em memória (cache estático): sem zerar, a autorização de um teste vaza para o seguinte. */
    private fun zerarCache() {
        val f = DonoEmprestado::class.java.getDeclaredField("cache")
        f.isAccessible = true
        f.set(if (java.lang.reflect.Modifier.isStatic(f.modifiers)) null else DonoEmprestado, null)
    }

    @Before fun preparar() {
        zerarCache()
        val info = PackageInfo().apply {
            packageName = pacote
            applicationInfo = ApplicationInfo().apply { packageName = pacote; uid = this@PedidoDhizukuCartaoTest.uid }
        }
        shadowOf(app.packageManager).installPackage(info)
        val dpm = app.getSystemService(Context_DPM) as DevicePolicyManager
        shadowOf(dpm).setDeviceOwner(ComponentName(app.packageName, "br.paulo.tvlauncher.AdminReceiver"))
        DonoEmprestado.definirLigado(app, true)
        assertEquals("a conta do teste: empréstimo rodando", br.paulo.tvlauncher.privilege.RegrasDono.Parado.NAO, DonoEmprestado.parado(app))
    }

    @After fun limpar() = zerarCache()

    private fun abrir(o: Ouvinte): Activity {
        val extras = Bundle().apply {
            putInt(DhizukuVariables.PARAM_CLIENT_UID, uid)
            putBinder(DhizukuVariables.PARAM_CLIENT_REQUEST_PERMISSION_BINDER, o)
        }
        return Robolectric.buildActivity(PedidoDhizukuActivity::class.java, Intent().putExtras(extras)).setup().get()
    }

    private fun achar(v: View, texto: String): View? {
        if (v is TextView && v.text.toString() == texto) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) achar(v.getChildAt(i), texto)?.let { return it }
        return null
    }

    private fun botao(a: Activity, rotulo: Int) = achar(a.window.decorView, app.getString(rotulo))

    @Test fun cartaoMostraOsTresBotoesENegarTemOFoco() {
        val a = abrir(Ouvinte())
        val negar = botao(a, R.string.emp_negar)
        assertNotNull(negar)
        assertNotNull(botao(a, R.string.emp_permitir))
        assertNotNull(botao(a, R.string.emd_total))
        assertTrue("o foco inicial é o seguro: Negar", negar!!.isFocused)
        assertFalse(a.isFinishing)
    }

    @Test fun negarRespondeNegadoEFecha() {
        val o = Ouvinte()
        val a = abrir(o)
        botao(a, R.string.emp_negar)!!.performClick()
        assertEquals(listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        assertTrue(a.isFinishing)
        assertNull("negar não grava autorização", DonoEmprestado.porUid(app, uid))
    }

    @Test fun backNoCartaoRespondeNegado() {
        val o = Ouvinte()
        val a = abrir(o)
        @Suppress("DEPRECATION") a.onBackPressed()
        assertEquals(listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        assertTrue(a.isFinishing)
    }

    @Test fun permitirSemPinNaoAutorizaNemResponde() {
        val o = Ouvinte()
        val a = abrir(o)
        botao(a, R.string.emp_permitir)!!.performClick()
        assertTrue("sem PIN não há como confirmar: ninguém é autorizado", o.respostas.isEmpty())
        assertNull(DonoEmprestado.porUid(app, uid))
    }

    @Test fun permitirComPinAbreOPinEUmCliqueSinteticoNaoAutoriza() {
        PainelArmazem.definirPin(app, "123456")
        val o = Ouvinte()
        val a = abrir(o)
        botao(a, R.string.emp_permitir)!!.performClick()
        val caixa = ShadowDialog.getLatestDialog()
        assertNotNull("a caixa do PIN abre", caixa)
        val ok = achar(caixa.window!!.decorView, app.getString(android.R.string.ok))
        assertNotNull(ok)
        ok!!.performClick()   // clique sem tecla física: só o OK de um controle de verdade vale
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("sem OK físico nada é respondido", o.respostas.isEmpty())
        assertNull("e nada é autorizado", DonoEmprestado.porUid(app, uid))
    }

    @Test fun poderTotalTambemPedeOPinENaoAutorizaSemControle() {
        PainelArmazem.definirPin(app, "123456")
        val o = Ouvinte()
        val a = abrir(o)
        botao(a, R.string.emd_total)!!.performClick()
        val caixa = ShadowDialog.getLatestDialog()
        assertNotNull(caixa)
        achar(caixa.window!!.decorView, app.getString(android.R.string.ok))!!.performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue(o.respostas.isEmpty())
        assertNull(DonoEmprestado.porUid(app, uid))
    }

    @Test fun appJaAutorizadoRecebeSimSemCartao() {
        DonoEmprestado.autorizar(app, pacote, uid, false)
        val o = Ouvinte()
        val a = abrir(o)
        assertEquals(listOf(PackageManager.PERMISSION_GRANTED), o.respostas)
        assertTrue(a.isFinishing)
    }

    private companion object { const val Context_DPM = android.content.Context.DEVICE_POLICY_SERVICE }
}
