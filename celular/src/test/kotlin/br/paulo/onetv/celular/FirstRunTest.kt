package br.paulo.onetv.celular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Proposta C dos vieses (15/12/2026): o celular sem TV abre a câmera do QR sozinho, e o "Compartilhar" vai direto para
 * a última TV usada, com "Mandar para outra TV" na tela de envio. Regras puras em [FirstRun]; aqui também se confere
 * que as telas usam essas regras (e não voltaram ao "com várias TVs, pergunta sempre").
 */
class FirstRunTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/res/values").isDirectory }
    private fun arq(c: String) = File(raiz, "celular/src/main/$c").readText()

    private val sala = Pareamento.Tv("Sala", "192.168.1.50", id = "a")
    private val quarto = Pareamento.Tv("Quarto", "192.168.1.51", id = "b")

    @Test fun cameraAbreSoNaPrimeiraAberturaSemTv() {
        assertTrue(FirstRun.openCamera(semTvs = true, recriada = false, peloIcone = true, negouCamera = false))
        assertFalse("já tem TV", FirstRun.openCamera(false, false, true, false))
        assertFalse("girou a tela", FirstRun.openCamera(true, true, true, false))
        assertFalse("link do QR ou Compartilhar", FirstRun.openCamera(true, false, false, false))
        assertFalse("negou a câmera antes", FirstRun.openCamera(true, false, true, true))
    }

    @Test fun compartilharVaiParaAUnicaOuAUltima() {
        assertEquals(sala, FirstRun.shareTarget(listOf(sala), null, escolher = false))
        assertEquals(quarto, FirstRun.shareTarget(listOf(sala, quarto), Pareamento.chave(quarto), false))
        assertNull("sem última, pergunta", FirstRun.shareTarget(listOf(sala, quarto), null, false))
        assertNull("última esquecida, pergunta", FirstRun.shareTarget(listOf(sala, quarto), "id:sumiu", false))
        assertNull("pediu outra TV", FirstRun.shareTarget(listOf(sala, quarto), Pareamento.chave(quarto), true))
        assertNull("pediu outra TV com uma só", FirstRun.shareTarget(listOf(sala), null, true))
        assertNull(FirstRun.shareTarget(emptyList(), null, false))
    }

    @Test fun telasUsamAsRegras() {
        val tvs = arq("kotlin/br/paulo/onetv/celular/TvsActivity.kt")
        assertTrue(tvs.contains("FirstRun.openCamera("))
        assertTrue(tvs.contains("FirstRun.shareTarget("))
        assertFalse("compartilhar não volta a depender de ter uma TV só", tvs.contains("compartilhado != null && salvas.size == 1"))
        val i = tvs.indexOf("override fun onRequestPermissionsResult(")
        assertTrue("negar a câmera fica guardado", tvs.substring(i, tvs.indexOf("\n    }\n", i)).contains("NEGOU_CAMERA"))
        val env = arq("kotlin/br/paulo/onetv/celular/EnviarActivity.kt")
        assertTrue(env.contains("R.string.cel_enviar_outra_tv"))
        assertTrue(env.contains("TvsActivity.EXTRA_ESCOLHER"))
        assertTrue("envio certo vira a última TV", env.contains("ApiTv.lembrar(this, tv)"))
    }

    @Test fun textoEmTodasAsLinguas() {
        val pastas = File(raiz, "celular/src/main/res").listFiles { f -> f.name.startsWith("values") && File(f, "strings.xml").exists() }!!
        assertTrue(pastas.size >= 28)
        pastas.forEach { assertTrue(it.name, File(it, "strings.xml").readText().contains("name=\"cel_enviar_outra_tv\"")) }
    }
}
