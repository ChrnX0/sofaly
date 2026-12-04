package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Intent
import br.paulo.tvlauncher.alarm.Desligamento
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Item 119 (desligar em 30/60 min e cancelar por voz), provado sem TV (04/12/2026): o alias que o Assistente abre cai na
 * AtalhoVozActivity, que marca (ou cancela) o timer de sono e fecha na hora. NÃO verifica o Assistente do Google na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AtalhoVozDesligarTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { Desligamento.cancelar(app) }

    private fun abrirAlias(alias: String) =
        Robolectric.buildActivity(AtalhoVozActivity::class.java,
            Intent().setComponent(ComponentName(app.packageName, "br.paulo.tvlauncher.$alias"))).create().get()

    @Test fun desligarEm30MarcaTrintaMinutosEFecha() {
        val antes = System.currentTimeMillis()
        val a = abrirAlias("VozDesligar30")
        assertTrue("a tela não desenha nada: fecha na hora", a.isFinishing)
        assertEquals(30, Desligamento.escolhido(app))
        val em = Desligamento.marcado(app)
        assertNotNull(em)
        assertTrue("em ≈ agora + 30 min", em!! - antes in 29 * 60_000L..31 * 60_000L)
    }

    @Test fun desligarEm60SubstituiOAnteriorSemSomar() {
        abrirAlias("VozDesligar30")
        abrirAlias("VozDesligar60")
        assertEquals(60, Desligamento.escolhido(app))
        val em = Desligamento.marcado(app)!!
        assertTrue("não somou 30+60", em - System.currentTimeMillis() < 61 * 60_000L)
    }

    @Test fun naoDesligarCancelaOTimer() {
        abrirAlias("VozDesligar30")
        assertNotNull(Desligamento.marcado(app))
        val a = abrirAlias("VozNaoDesligar")
        assertTrue(a.isFinishing)
        assertNull(Desligamento.marcado(app))
        assertNull(Desligamento.escolhido(app))
    }

    @Test fun naoDesligarSemTimerNaoFazMal() {
        assertNull(Desligamento.marcado(app))
        assertTrue(abrirAlias("VozNaoDesligar").isFinishing)
        assertNull(Desligamento.marcado(app))
    }

    @Test fun aliasDesconhecidoNaoFazNada() {
        assertTrue(abrirAlias("VozQualquerCoisa").isFinishing)
        assertNull(Desligamento.marcado(app))
    }
}
