package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.network.WifiVisitaQr
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Wi-Fi das visitas e o QR (checklist 166, 167): gravar, apagar, recusar valores ruins e o QR desenhado com os mesmos
 * parâmetros da tela (QrCodigo) sendo LIDO de volta com o leitor do zxing, que é o que a câmera do celular faz.
 * Não verifiquei com a câmera de um celular real nem com a tela na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class WifiVisitaFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    /** Desenha como o QrCodigo.bitmap e lê como a câmera: pixels pretos/brancos -> texto. */
    private fun lerQr(texto: String): String {
        val lado = 400
        val m = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, lado, lado,
            mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(m.width, m.height, px)))).text
    }

    @Test fun grava_mostraOTextoEApagaComRedeVazia() {
        WifiVisita.definir(ctx, "", "")
        assertFalse(WifiVisita.configurado(ctx)); assertNull(WifiVisita.textoQr(ctx))
        assertTrue(WifiVisita.definir(ctx, "Visitas", "senha123"))
        assertTrue(WifiVisita.configurado(ctx))
        assertEquals("Visitas", WifiVisita.rede(ctx))
        assertEquals("senha123", WifiVisita.senhaVisivel(ctx))
        assertEquals("WIFI:T:WPA;S:Visitas;P:senha123;;", WifiVisita.textoQr(ctx))
        assertTrue(WifiVisita.definir(ctx, "", ""))
        assertFalse(WifiVisita.configurado(ctx)); assertNull(WifiVisita.textoQr(ctx))
        assertEquals("", WifiVisita.senhaVisivel(ctx))
    }

    @Test fun valorRuimNaoGravaENaoApagaOQueJaEstava() {
        assertTrue(WifiVisita.definir(ctx, "Visitas", "senha123"))
        assertFalse("senha curta", WifiVisita.definir(ctx, "Outra", "123"))
        assertFalse("quebra de linha no nome", WifiVisita.definir(ctx, "Vi\nsitas", "senha123"))
        assertEquals("Visitas", WifiVisita.rede(ctx))
        assertEquals("senha123", WifiVisita.senhaVisivel(ctx))
        WifiVisita.definir(ctx, "", "")
    }

    @Test fun qrLidoDeVoltaDaOMesmoTextoInclusiveComCaracteresEspeciais() {
        for ((rede, senha) in listOf("Visitas" to "senha123", "Casa aberta" to "", "a;b" to "x:y\\z\"w,1", "Café 5G" to "açúcar-12345")) {
            val esperado = WifiVisitaQr.texto(rede, senha)
            assertEquals("QR de $rede", esperado, lerQr(esperado))
        }
    }
}
