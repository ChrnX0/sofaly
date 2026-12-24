package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.SomAlarme
import br.paulo.tvlauncher.panel.PanelAlarms
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelAlarmsTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun falha(bloco: () -> Unit) {
        try {
            bloco()
            org.junit.Assert.fail("esperava IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun estadoInicialVazioTrazRampasECenas() {
        val st = PanelAlarms.state(ctx)
        assertEquals(0, st.getJSONArray("alarmes").length())
        assertEquals(SomAlarme.RAMPAS.size, st.getJSONArray("rampas").length())
        assertEquals(SomAlarme.RAMPAS[0], st.getJSONArray("rampas").getInt(0))
        assertTrue(st.has("cenas"))
    }

    /** O painel aberto com 06:45, a TV mudou para 08:10: a chave da lista não pode devolver a hora antiga. */
    @Test fun aChaveDaListaSoMudaOLigado() {
        val id = PanelAlarms.save(ctx, JSONObject().put("horario", "06:45").put("nome", "Trabalho")).getInt("id")
        Despertador.salvar(ctx, Despertador.listar(ctx).single { it.id == id }.copy(hora = 8, minuto = 10, nome = "Folga"))
        PanelAlarms.save(ctx, JSONObject().put("id", id).put("ativo", false))
        val a = Despertador.listar(ctx).single { it.id == id }
        assertEquals("8:10 Folga", "${a.hora}:${a.minuto} ${a.nome}")
        assertFalse(a.ativo)
        falha { PanelAlarms.save(ctx, JSONObject().put("ativo", false)) }   // sem id não há o que ligar
    }

    @Test fun criaEditaAlternaEApagaAlarme() {
        val criado = PanelAlarms.save(ctx, JSONObject()
            .put("horario", "06:45")
            .put("dias", 0b0111110)
            .put("nome", "Trabalho")
            .put("som", SomAlarme.RADIO)
            .put("rampa", 120)
            .put("bomDia", true)
            .put("cena", "Bom dia")
            .put("ativo", true))
        assertTrue(criado.getBoolean("ok"))
        val id = criado.getInt("id")
        assertTrue(id > 0)

        val lista1 = Despertador.listar(ctx)
        assertEquals(1, lista1.size)
        val a1 = lista1.single()
        assertEquals(6, a1.hora)
        assertEquals(45, a1.minuto)
        assertEquals("Trabalho", a1.nome)
        assertEquals(SomAlarme.RADIO, a1.som)
        assertEquals(120, a1.rampa)
        assertTrue(a1.bomDia)
        assertEquals("Bom dia", a1.cena)
        assertTrue(a1.ativo)

        val editado = PanelAlarms.save(ctx, JSONObject()
            .put("id", id)
            .put("hora", 7)
            .put("minuto", 30)
            .put("dias", 0)
            .put("nome", "Feriado")
            .put("som", 2)
            .put("rampa", 0)
            .put("bomDia", false)
            .put("cena", "")
            .put("ativo", false))
        val itemEditado = editado.getJSONArray("alarmes").getJSONObject(0)
        assertEquals("07:30", itemEditado.getString("horario"))
        assertFalse(itemEditado.getBoolean("ativo"))
        assertFalse(itemEditado.getBoolean("bomDia"))
        assertEquals(SomAlarme.RAMPA_MIN_SEG, itemEditado.getInt("rampa"))
        assertEquals(org.json.JSONObject.NULL, itemEditado.get("proxima"))

        val apagado = PanelAlarms.delete(ctx, JSONObject().put("id", id))
        assertTrue(apagado.getBoolean("ok"))
        assertEquals(0, Despertador.listar(ctx).size)
    }

    @Test fun rejeitaEntradasInvalidas() {
        falha { PanelAlarms.save(ctx, JSONObject().put("horario", "25:00")) }
        falha { PanelAlarms.save(ctx, JSONObject().put("hora", 8).put("minuto", 60)) }
        falha { PanelAlarms.save(ctx, JSONObject().put("horario", "ab:cd")) }
        falha { PanelAlarms.save(ctx, JSONObject().put("horario", "07:00").put("dias", 200)) }
        falha { PanelAlarms.save(ctx, JSONObject().put("horario", "07:00").put("som", 9)) }
        falha { PanelAlarms.save(ctx, JSONObject().put("id", 999).put("horario", "07:00")) }
        falha { PanelAlarms.save(ctx, JSONObject().put("horario", "07:00").put("cena", "../ruin")) }
        falha { PanelAlarms.delete(ctx, JSONObject().put("id", 999)) }
    }
}
