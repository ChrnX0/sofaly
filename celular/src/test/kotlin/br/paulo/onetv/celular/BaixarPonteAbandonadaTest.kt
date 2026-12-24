package br.paulo.onetv.celular

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Caça 09/12/2026: sair do painel com um download `blob:` pela metade deixava o arquivo "pendente" em Downloads e o fluxo
 * aberto. [Baixar.Ponte.abandonar] (chamado no onDestroy do PainelActivity) fecha e apaga. O MediaStore é de mentira:
 * um provedor que só anota o que o app pediu.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BaixarPonteAbandonadaTest {
    class MediaFalso : ContentProvider() {
        companion object {
            val apagados = CopyOnWriteArrayList<Uri>()
            val liberados = CopyOnWriteArrayList<Uri>()
            @Volatile var proximo = 1
            @Volatile var recusaLiberar = false
        }
        override fun onCreate() = true
        override fun insert(uri: Uri, v: ContentValues?): Uri = Uri.parse("content://media/external/downloads/${proximo++}")
        override fun openFile(uri: Uri, modo: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(File.createTempFile("dlx", ".bin"), ParcelFileDescriptor.MODE_READ_WRITE)
        override fun delete(uri: Uri, s: String?, a: Array<String>?): Int { apagados += uri; return 1 }
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int {
            if (recusaLiberar) throw IllegalStateException("disco cheio")
            liberados += uri; return 1
        }
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
    }

    @Before fun preparar() {
        MediaFalso.apagados.clear(); MediaFalso.liberados.clear(); MediaFalso.recusaLiberar = false
        Robolectric.setupContentProvider(MediaFalso::class.java, "media")
    }

    private fun diagnostico(): String = try {
        val cr = RuntimeEnvironment.getApplication().contentResolver
        val u = cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues())
        val o = u?.let { cr.openOutputStream(it) }
        "insert=$u stream=$o"
    } catch (e: Throwable) { e.toString() + " @ " + e.stackTrace.take(4).joinToString(" | ") }

    @Test fun sairNoMeioApagaOArquivoPendente() {
        val ponte = Baixar.Ponte(RuntimeEnvironment.getApplication()) { true }
        val id = ponte.inicio("backup.zip", "application/zip")
        assertTrue("a ponte não abriu o arquivo: " + diagnostico(), id > 0)
        ponte.parte(id, Base64.encodeToString(ByteArray(10), Base64.NO_WRAP))
        ponte.abandonar()
        assertEquals("o arquivo pendente tem de ser apagado", 1, MediaFalso.apagados.size)
        assertTrue("nada pode ser liberado como pronto", MediaFalso.liberados.isEmpty())
        // Um fim() atrasado da página (já destruída) não pode liberar o que foi apagado.
        ponte.fim(id, true)
        assertTrue(MediaFalso.liberados.isEmpty())
    }

    @Test fun terminadoNaoApagaNada() {
        val ponte = Baixar.Ponte(RuntimeEnvironment.getApplication()) { true }
        val id = ponte.inicio("backup.zip", "application/zip")
        ponte.parte(id, Base64.encodeToString(ByteArray(10), Base64.NO_WRAP))
        ponte.fim(id, true)
        ponte.abandonar()
        assertEquals(1, MediaFalso.liberados.size)
        assertTrue(MediaFalso.apagados.isEmpty())
    }

    /** O Android recusa liberar o arquivo no fim: o aviso é de falha (não "baixado") e o pendente é apagado. */
    @Test fun falhaAoLiberarAvisaEApaga() {
        MediaFalso.recusaLiberar = true
        val ponte = Baixar.Ponte(RuntimeEnvironment.getApplication()) { true }
        val id = ponte.inicio("backup.zip", "application/zip")
        ponte.parte(id, Base64.encodeToString(ByteArray(10), Base64.NO_WRAP))
        ponte.fim(id, true)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.cel_baixar_falhou), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(1, MediaFalso.apagados.size)
    }
}
