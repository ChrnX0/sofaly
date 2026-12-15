package br.paulo.onetv.celular

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Primeiro uso do celular com a Sala (caça 15/12/2026): o Paulo não achou "Ler o QR" no app (com uma TV salva o app abre
 * direto no controle e a lista, onde o botão fica, ficava atrás do Voltar) e leu o QR pela câmera comum, que abria o
 * navegador em vez do app. Agora o controle tem "Outra TV ou QR" e o link do QR abre o app, que pergunta antes de parear.
 */
class PrimeiroUsoQrTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/res/values").isDirectory }
    private fun arq(c: String) = File(raiz, "celular/src/main/$c").readText()

    @Test fun linkDoQrAbreOApp() {
        val m = arq("AndroidManifest.xml")
        val tvs = m.substring(m.indexOf("android:name=\".TvsActivity\""), m.indexOf("<activity", m.indexOf("android:name=\".TvsActivity\"") + 5))
        assertTrue(tvs.contains("android.intent.action.VIEW"))
        assertTrue(tvs.contains("android.intent.category.BROWSABLE"))
        assertTrue("só o link do painel da TV (http, porta 8080)", tvs.contains("android:scheme=\"http\"") && tvs.contains("android:port=\"8080\""))
    }

    @Test fun linkPerguntaAntesDePararear() {
        val f = arq("kotlin/br/paulo/onetv/celular/TvsActivity.kt")
        val i = f.indexOf("private fun linkDoQr(")
        val corpo = f.substring(i, f.indexOf("\n    }\n", i))
        assertTrue(corpo.contains("Pareamento.ler("))
        assertTrue("pergunta antes", corpo.indexOf("AlertDialog.Builder") < corpo.indexOf("tratarQr(texto)"))
        assertTrue(f.contains("Intent.ACTION_VIEW"))
    }

    @Test fun linkQueNaoEDeTvNaoPareia() {
        assertNull(Pareamento.ler("http://exemplo.com:8080/#qr=" + "a".repeat(48)))
        assertNull(Pareamento.ler("https://192.168.1.10:8080/#qr=" + "a".repeat(48)))
        assertNotNull(Pareamento.ler("http://192.168.1.10:8080/#qr=" + "a".repeat(48)))
    }

    @Test fun controleTemOBotaoDeOutraTvOuQr() {
        val c = arq("kotlin/br/paulo/onetv/celular/ControleActivity.kt")
        assertTrue(c.contains("R.string.cel_outra_tv"))
        assertTrue(c.contains("TvsActivity::class.java"))
    }

    @Test fun textosNovosEmTodasAsLinguas() {
        val dirs = File(raiz, "celular/src/main/res").listFiles { f -> f.name.startsWith("values") && File(f, "strings.xml").exists() }!!
        assertTrue(dirs.size >= 28)
        for (d in dirs) for (k in listOf("cel_outra_tv", "cel_qr_link_pergunta"))
            assertTrue("${d.name} sem $k", File(d, "strings.xml").readText().contains("name=\"$k\""))
    }
}
