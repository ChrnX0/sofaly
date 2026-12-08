package br.paulo.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.alarm.NoiteCasa
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Não perturbe (checklist 261): o fluxo inteiro, do aviso segurado durante o filme ao resumo único quando o filme acaba.
 * A "madrugada" é desligada com início = fim (NoiteCasa), para o teste não depender da hora em que roda. A tela do aviso
 * é de mentira (TvNotice.Display); o desenho do resumo na TV real não foi verificado aqui.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class NaoPerturbeFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private class Aviso(val titulo: String, val texto: String, val historico: Boolean, val tipo: NaoPerturbe.Tipo)
    private val avisos = ArrayList<Aviso>()
    private var antes: TvNotice.Display? = null

    @Before fun prepara() {
        antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += Aviso(title, text, history, priority); return TvNotice.Result.SHOWN
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, true)
        Extras.definirNumero(ctx, NoiteCasa.CHAVE_INICIO, 0)
        Extras.definirNumero(ctx, NoiteCasa.CHAVE_FIM, 0)   // início = fim: sem madrugada, só o filme segura
        ctx.getSharedPreferences("nao_perturbe", Context.MODE_PRIVATE).edit().clear().commit()
        JanelaNaFrente.apareceu("com.exemplo.outro")
    }

    @After fun limpa() {
        TvNotice.display = antes
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, false)
        ctx.getSharedPreferences("nao_perturbe", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun segurar(titulo: String, tipo: NaoPerturbe.Tipo = NaoPerturbe.Tipo.COMUM, guardar: Boolean = true) =
        NaoPerturbeTv.segurar(ctx, titulo, "texto de $titulo", tipo, guardar)

    private fun filme() = JanelaNaFrente.apareceu("com.netflix.ninja")

    @Test fun semFilmeNadaESegurado() {
        assertFalse(segurar("A"))
    }

    @Test fun desligadoNuncaSegura() {
        filme()
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, false)
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE_FILME, false)
        assertFalse(segurar("A"))
    }

    @Test fun comFilmeOComumEsperaEOAlarmeEACampainhaPassam() {
        filme()
        assertTrue(segurar("Comum"))
        assertFalse(segurar("Despertador", NaoPerturbe.Tipo.ALARME))
        assertFalse(segurar("Campainha", NaoPerturbe.Tipo.CAMPAINHA))
        assertFalse(segurar("Oficial", NaoPerturbe.Tipo.ALERTA_OFICIAL))
        assertFalse(segurar("Regra", NaoPerturbe.Tipo.REGRA))
    }

    @Test fun filmeAindaNaTelaNaoSoltaOResumo() {
        filme()
        segurar("A"); segurar("B")
        NaoPerturbeTv.janela(ctx)
        assertTrue("o filme ainda está na frente", avisos.isEmpty())
    }

    @Test fun acabouOFilmeSaiUmResumoSoMaisNovoPrimeiroForaDoHistorico() {
        filme()
        segurar("A"); segurar("B")
        JanelaNaFrente.apareceu("com.exemplo.outro")
        NaoPerturbeTv.janela(ctx)
        assertEquals(1, avisos.size)
        val r = avisos[0]
        assertEquals("While you were watching: 2 notices", r.titulo)
        assertEquals("B · A", r.texto)
        assertFalse("o resumo não entra de novo no histórico", r.historico)
        assertEquals(NaoPerturbe.Tipo.REGRA, r.tipo)
        NaoPerturbeTv.janela(ctx)
        assertEquals("a fila foi limpa: não repete", 1, avisos.size)
    }

    @Test fun umSoAvisoSaiComTituloETextoDele() {
        filme()
        segurar("Unico")
        JanelaNaFrente.apareceu("com.exemplo.outro")
        NaoPerturbeTv.janela(ctx)
        assertEquals("While you were watching: 1 notice", avisos[0].titulo)
        assertEquals("Unico: texto de Unico", avisos[0].texto)
    }

    @Test fun avisoPassageiroNaoVaiParaAFila() {
        filme()
        assertTrue("segura (não mostra)", segurar("Chuva", guardar = false))
        JanelaNaFrente.apareceu("com.exemplo.outro")
        NaoPerturbeTv.janela(ctx)
        assertTrue("e não volta horas depois", avisos.isEmpty())
    }

    @Test fun maisDeTresMostraMaisN() {
        filme()
        for (i in 1..5) segurar("N$i")
        JanelaNaFrente.apareceu("com.exemplo.outro")
        NaoPerturbeTv.janela(ctx)
        assertEquals("N5 · N4 · N3 · +2 more", avisos[0].texto)
    }

    @Test fun deFabricaOFilmeJaSeguraSoOComum() {
        // sem mexer em nenhuma chave: padrões de fábrica (geral desligada, filme ligado)
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, Extras.Chave.NAO_PERTURBE.padrao)
        assertTrue(Extras.Chave.NAO_PERTURBE_FILME.padrao)
        assertFalse(Extras.Chave.NAO_PERTURBE.padrao)
        filme()
        assertTrue(segurar("Comum"))
        assertFalse(segurar("Despertador", NaoPerturbe.Tipo.ALARME))
        assertFalse(segurar("Campainha", NaoPerturbe.Tipo.CAMPAINHA))
        assertFalse(segurar("Segurança", NaoPerturbe.Tipo.SEGURANCA))
        assertFalse(segurar("Oficial", NaoPerturbe.Tipo.ALERTA_OFICIAL))
    }

    @Test fun deFabricaSemFilmeNadaESegurado() {
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, false)
        assertFalse(segurar("A"))
    }
}
