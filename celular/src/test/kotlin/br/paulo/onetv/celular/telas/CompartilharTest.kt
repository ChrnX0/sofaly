package br.paulo.onetv.celular.telas

import android.content.Intent
import android.net.Uri
import br.paulo.onetv.celular.arquivosCompartilhados
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O que o "Compartilhar" do Android entrega ao app (checklist 412-413): só arquivos content://, um ou vários; link e texto não são arquivos. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompartilharTest {
    private val foto = Uri.parse("content://media/external/images/1")
    private val musica = Uri.parse("content://media/external/audio/2")

    @Test fun umArquivoNoSend() {
        val i = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, foto)
        assertEquals(listOf(foto), arquivosCompartilhados(i))
    }

    @Test fun variosArquivosNoSendMultiple() {
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(foto, musica))
        assertEquals(listOf(foto, musica), arquivosCompartilhados(i))
    }

    @Test fun linkOuTextoPuroNaoTemArquivo() {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://exemplo.com/video")
        assertTrue(arquivosCompartilhados(i).isEmpty())
    }

    @Test fun fileDeOutroAppNaoPassa() {
        val i = Intent(Intent.ACTION_SEND_MULTIPLE)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(Uri.parse("file:///data/data/outro/app.db"), foto))
        assertEquals(listOf(foto), arquivosCompartilhados(i))
    }

    @Test fun envioSemNadaNaoQuebra() {
        assertTrue(arquivosCompartilhados(Intent(Intent.ACTION_SEND_MULTIPLE)).isEmpty())
        assertTrue(arquivosCompartilhados(Intent(Intent.ACTION_SEND)).isEmpty())
    }
}
