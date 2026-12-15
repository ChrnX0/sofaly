package br.paulo.onetv.celular

import android.app.Activity
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Leitor de tela no celular (Sofy, 15/12/2026): a linha de situação troca de texto sozinha (TV sem resposta, enviado,
 * falhou) e o TalkBack não fala troca de texto. [Anuncio.dizer] fala cada mudança uma vez, só com o leitor ligado, e
 * as telas passam por ele (a linha do envio, que muda a cada porcentagem, fica de fora de propósito).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnuncioTest {
    private fun ditos(am: AccessibilityManager) = shadowOf(am).sentAccessibilityEvents
        .filter { it.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT }.flatMap { e -> e.text.map { it.toString() } }

    @Test fun falaCadaMudancaUmaVezESoComLeitorLigado() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val linha = TextView(a)
        a.setContentView(FrameLayout(a).also { it.addView(linha) })   // anexada à janela: view solta não manda o evento
        val am = RuntimeEnvironment.getApplication().getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

        shadowOf(am).setEnabled(false)
        linha.dizer("A TV não respondeu")
        assertEquals("sem leitor: só o texto", "A TV não respondeu", linha.text.toString())
        assertTrue(ditos(am).isEmpty())

        shadowOf(am).setEnabled(true)
        linha.dizer("A TV não respondeu")   // o texto é o mesmo, mas ninguém o ouviu ainda (leitor estava desligado)
        linha.dizer("A TV não respondeu")   // igual ao último: não repete
        linha.dizer("")                      // limpa e esquece
        linha.dizer("A TV não respondeu")   // voltou o mesmo erro depois de sumir: fala de novo
        linha.dizer("Enviado")
        assertEquals(listOf("A TV não respondeu", "A TV não respondeu", "Enviado"), ditos(am))
    }

    /** As linhas de situação das telas passam por `dizer`; só a do progresso do envio segue como texto simples. */
    @Test fun asTelasUsamOAnuncio() {
        fun fonte(n: String) = listOf("src/main/kotlin/br/paulo/onetv/celular/$n", "celular/src/main/kotlin/br/paulo/onetv/celular/$n")
            .map(::File).first { it.isFile }.readText()
        for (n in listOf("ControleActivity.kt", "TransmitirActivity.kt", "AppsActivity.kt")) {
            val t = fonte(n)
            assertTrue("$n sem situacao.dizer", t.contains("situacao.dizer("))
        }
        val env = fonte("EnviarActivity.kt")
        assertTrue(env.contains("situacao.dizer(getString(textoFinal(cod)))"))
        assertTrue("o progresso do envio não vira anúncio", env.contains("situacao.text = getString(R.string.cel_enviar_mandando, geral / 10)"))
        assertTrue("o aviso 'A TV voltou' sai pela região viva do painel", File(listOf("app/src/main/assets/painel", "../app/src/main/assets/painel").first { File(it).isDirectory }, "app.js")
            .readText().contains("falarNaRegiao('A TV voltou')"))
    }
}
