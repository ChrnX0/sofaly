package br.paulo.tvlauncher

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonTextTest {
    private val o = JSONObject("""{"a":"x","n":null,"i":7}""")

    @Test fun nullDoJsonValeComoAusente() {
        assertEquals("o org.json do Android é a causa", "null", o.optString("n"))
        assertEquals("", o.optText("n"))
        assertEquals("", o.optText("falta"))
        assertEquals("padrao", o.optText("n", "padrao"))
        assertNull(o.optTextOrNull("n"))
        assertNull(o.optTextOrNull("falta"))
    }

    @Test fun oRestoFicaIgualAoOptString() {
        assertEquals("x", o.optText("a"))
        assertEquals("7", o.optText("i"))
    }

    @Test fun listaTambem() {
        val a = JSONArray("""["x",null]""")
        assertEquals("x", a.optText(0))
        assertEquals("", a.optText(1))
        assertEquals("", a.optText(5))
        assertEquals(listOf("x"), (0 until a.length()).mapNotNull { a.optTextOrNull(it) })
    }
}
