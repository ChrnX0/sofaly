package br.paulo.tvlauncher

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Bundle
import com.rosan.dhizuku.aidl.IDhizukuRequestPermissionListener
import com.rosan.dhizuku.shared.DhizukuVariables
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Item 111 (pedido de um app para usar o Device Owner emprestado), parte sem TV (04/12/2026): os caminhos que NEGAM sem
 * mostrar tela. Quem responde é o binder que o app manda (Dhizuku.requestPermission). Não prova o cartão com PIN
 * (Permitir / Poder total): isso fica para o olhar na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class PedidoDhizukuFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private class Ouvinte : IDhizukuRequestPermissionListener.Stub() {
        val respostas = ArrayList<Int>()
        override fun onRequestPermission(grantResult: Int) { respostas += grantResult }
    }

    private fun abrir(uid: Int?, ouvinte: Ouvinte?): android.app.Activity {
        val extras = Bundle()
        if (uid != null) extras.putInt(DhizukuVariables.PARAM_CLIENT_UID, uid)
        if (ouvinte != null) extras.putBinder(DhizukuVariables.PARAM_CLIENT_REQUEST_PERMISSION_BINDER, ouvinte)
        return Robolectric.buildActivity(PedidoDhizukuActivity::class.java, Intent().putExtras(extras)).create().get()
    }

    @Test fun uidDeSistemaENegadoEFecha() {
        val o = Ouvinte()
        val a = abrir(2000, o)   // shell do adb: nunca recebe o dono
        assertEquals(listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        assertTrue(a.isFinishing)
    }

    @Test fun semUidNegaEFecha() {
        val o = Ouvinte()
        val a = abrir(null, o)
        assertEquals(listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        assertTrue(a.isFinishing)
    }

    @Test fun uidSemPacoteNegaEFecha() {
        val o = Ouvinte()
        val a = abrir(10999, o)
        assertEquals(listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        assertTrue(a.isFinishing)
    }

    @Test fun semBinderNaoQuebraEFecha() {
        val a = abrir(2000, null)
        assertTrue(a.isFinishing)
    }

    @Test fun emprestimoDesligadoNegaSemMostrarCartao() {
        val info = PackageInfo().apply {
            packageName = "com.exemplo.cliente"
            applicationInfo = ApplicationInfo().apply { packageName = "com.exemplo.cliente"; uid = 10123 }
        }
        shadowOf(app.packageManager).installPackage(info)
        val o = Ouvinte()
        val a = abrir(10123, o)
        // De fábrica o empréstimo do Device Owner está desligado: a resposta é negar, sem cartão e sem PIN.
        assertEquals(listOf(PackageManager.PERMISSION_DENIED), o.respostas)
        assertTrue(a.isFinishing)
        assertNull(shadowOf(a).nextStartedActivity)
    }
}
