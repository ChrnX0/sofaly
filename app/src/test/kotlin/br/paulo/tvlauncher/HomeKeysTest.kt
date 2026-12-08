package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** As teclas da HOME moram em HomeKeys (refatoração G, 08/12/2026); o dispatchKeyEvent só chama e, se ninguém pegou, o super. */
class HomeKeysTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val teclas get() = CodeSource.file("HomeKeys.kt").readText()
    private val corpo get() = teclas.substringAfter("internal fun MainActivity.teclaDaHome(event: KeyEvent): Boolean {")
    private val ordem = listOf("dimmer.key(event)", "SplashOverlay.dismiss(this)", "focoInicialNaTv = false", "teclaEngolida(event)",
        "voltarDuplo(event)", "todosAbertos && event.keyCode == KeyEvent.KEYCODE_BACK", "telaTodos?.key(event) == true",
        "centralAoSegurarCima(event)", "KeyEvent.KEYCODE_MENU && ScreenStyle.guided(this)")

    @Test fun oDispatchSoChama() {
        val m = home
        assertTrue(m.contains("override fun dispatchKeyEvent(event: KeyEvent): Boolean = teclaDaHome(event) || super.dispatchKeyEvent(event)"))
        assertEquals(1, Regex("""fun dispatchKeyEvent\(""").findAll(m).count())
        for (x in ordem) assertFalse("$x voltou à MainActivity (vai em HomeKeys)", m.contains(x))
    }

    @Test fun mesmaOrdemDeAntes() {
        val c = corpo
        var at = -1
        for (x in ordem) {
            val i = c.indexOf(x)
            assertTrue("$x fora de ordem ou ausente", i > at)
            at = i
        }
        // Ninguém pegou: false, e a MainActivity passa ao super (o caminho normal das views).
        assertTrue(c.trimEnd().endsWith("return false\n}"))
    }
}
