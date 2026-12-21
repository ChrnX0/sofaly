package br.paulo.onetv.celular

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A folha "Hoje na TV" do celular lê o JSON de GET /api/today (TodayOnTv.kt, na TV) sem perder nem inventar nada. */
class TodayOnPhoneTest {
    private fun item(id: String, title: String, sub: String = "", p: Double? = null) =
        JSONObject().put("id", id).put("title", title).put("subtitle", sub).apply { if (p != null) put("progress", p) }

    @Test fun nomeFaladoLevaOPercentualNaLinguaDoCelular() {
        val p = java.text.NumberFormat.getPercentInstance(java.util.Locale.US)
        assertEquals("Matrix · Netflix, 40%", TodayOnPhone.spoken("Matrix · Netflix", 0.4f, p))
    }

    @Test fun leAsQuatroSecoes() {
        val j = JSONObject()
            .put("continue", JSONArray().put(item("series:1", "Série", "T1 E2", 0.4)).put(item("tv:9", "Globo")))
            .put("apps", JSONArray().put(item("app:com.x", "X")))
            .put("agenda", JSONArray().put(JSONObject().put("title", "Dentista").put("start", 1000L).put("end", 2000L).put("allDay", false)))
            .put("island", JSONObject().put("itens", JSONArray().put(JSONObject().put("tipo", "chuva").put("texto", "Chuva às 15h"))))
        val h = TodayOnPhone.from(j)!!
        assertEquals(listOf("Chuva às 15h"), h.notes)
        assertEquals(2, h.resume.size)
        assertEquals(0.4f, h.resume[0].progress!!, 0.001f)
        assertNull(h.resume[1].progress)
        assertEquals("app:com.x", h.apps[0].id)
        assertEquals(TodayOnPhone.Event("Dentista", 1000L, 2000L, false), h.agenda[0])
        assertFalse(h.empty)
    }

    @Test fun semIdOuTituloNaoEntra() {
        val j = JSONObject().put("continue", JSONArray().put(item("", "Sem id")).put(item("tv:1", "  ")).put("lixo"))
        assertTrue(TodayOnPhone.from(j)!!.empty)
    }

    @Test fun progressoForaDaFaixa() {
        val j = JSONObject().put("continue", JSONArray().put(item("a", "A", p = 0.0)).put(item("b", "B", p = 1.7)))
        val h = TodayOnPhone.from(j)!!
        assertNull(h.resume[0].progress)
        assertEquals(1f, h.resume[1].progress!!, 0f)
    }

    @Test fun tetoPorSecao() {
        val a = JSONArray(); repeat(10) { a.put(item("app:$it", "App $it")) }
        assertEquals(TodayOnPhone.MAX, TodayOnPhone.from(JSONObject().put("apps", a))!!.apps.size)
    }

    @Test fun ilhaSemRepetirEAteTres() {
        val it = JSONArray(); listOf("a", "a", "b", "c", "d", "").forEach { t -> it.put(JSONObject().put("texto", t)) }
        assertEquals(listOf("a", "b", "c"), TodayOnPhone.from(JSONObject().put("island", JSONObject().put("itens", it)))!!.notes)
    }

    @Test fun vazioENulo() {
        assertNull(TodayOnPhone.from(null))
        assertTrue(TodayOnPhone.from(JSONObject())!!.empty)
    }

    @Test fun campoNullNaoViraTextoLiteral() {
        val j = JSONObject()
            .put("continue", JSONArray()
                .put(JSONObject().put("id", JSONObject.NULL).put("title", "Sem id"))
                .put(JSONObject().put("id", "tv").put("title", JSONObject.NULL))
                .put(JSONObject().put("id", "tv").put("title", "Globo").put("subtitle", JSONObject.NULL)))
            .put("agenda", JSONArray().put(JSONObject().put("title", JSONObject.NULL).put("start", 1L).put("end", 2L)))
            .put("island", JSONObject().put("itens", JSONArray().put(JSONObject().put("texto", JSONObject.NULL))))
        val h = TodayOnPhone.from(j)!!
        assertEquals(1, h.resume.size)
        assertEquals("", h.resume[0].subtitle)
        assertTrue(h.agenda.isEmpty())
        assertTrue(h.notes.isEmpty())
    }
}
