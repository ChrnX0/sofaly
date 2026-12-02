package br.paulo.tvlauncher

import br.paulo.tvlauncher.screensaver.VideosProtetor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideosProtetorTest {
    private fun mp4(atomo: String = "ftyp") = byteArrayOf(0, 0, 0, 0x18) + atomo.toByteArray(Charsets.ISO_8859_1) + ByteArray(4)
    private val ebml = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)

    @Test fun nomes() {
        assertTrue(VideosProtetor.nomeValido("praia 2025.mp4"))
        assertTrue(VideosProtetor.nomeValido("Férias_SP-1.WEBM"))
        assertFalse(VideosProtetor.nomeValido("../x.mp4"))
        assertFalse(VideosProtetor.nomeValido("a/b.mp4"))
        assertFalse(VideosProtetor.nomeValido(".oculto.mp4"))
        assertFalse(VideosProtetor.nomeValido("foto.jpg"))
        assertFalse(VideosProtetor.nomeValido(".envio123.tmp"))
    }

    @Test fun comecoDoArquivoConfereComAExtensao() {
        assertTrue(VideosProtetor.pareceVideo("a.mp4", mp4()))
        assertTrue(VideosProtetor.pareceVideo("a.mov", mp4("moov")))
        assertTrue(VideosProtetor.pareceVideo("a.webm", ebml))
        assertTrue(VideosProtetor.pareceVideo("a.mkv", ebml))
        assertFalse("webm que é mp4", VideosProtetor.pareceVideo("a.webm", mp4()))
        assertFalse("mp4 que é webm", VideosProtetor.pareceVideo("a.mp4", ebml))
        assertFalse("texto", VideosProtetor.pareceVideo("a.mp4", "isto nao e video".toByteArray()))
        assertFalse("curto demais", VideosProtetor.pareceVideo("a.mp4", ByteArray(5)))
    }

    @Test fun espacoLivreComFolga() {
        val mb = 1024L * 1024
        assertTrue(VideosProtetor.cabe(1000 * mb, 600 * mb))
        assertFalse("sobra menos que a folga de 300 MB", VideosProtetor.cabe(800 * mb, 600 * mb))
        assertFalse(VideosProtetor.cabe(0, 1))
    }

    @Test fun limitesCombinamComOTextoDoPainel() {
        assertTrue(VideosProtetor.LIMITE_BYTES == 600L * 1024 * 1024)   // o painel diz "até 600 MB cada"
        assertTrue(VideosProtetor.MAXIMO_VIDEOS == 30)                    // e a TV diz "já tem 30 vídeos"
    }
}
