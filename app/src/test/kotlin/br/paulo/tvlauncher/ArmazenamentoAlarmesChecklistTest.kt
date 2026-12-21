package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.alarm.NoiteCasa
import br.paulo.tvlauncher.backup.StorageUsage
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * Checklist (03/12/2026), pendrive/armazenamento e despertadores/avisos, a parte que roda sem a TV:
 * - a medida de espaço do Sofaly (StorageUsage): só pastas de 64 KB ou mais, sem seguir link simbólico, sem pen drive = null;
 * - o Não perturbe de verdade (NaoPerturbeTv): aviso comum fica na fila, alarme passa, o resumo só sai quando o motivo acaba;
 * - a hora de dormir (HoraDormirTv): horário por dia, dia livre, teto de volume só valendo dentro do horário.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class ArmazenamentoAlarmesChecklistTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun limpar() { JanelaNaFrente.apareceu("teste.nenhum") }
    @After fun soltar() { JanelaNaFrente.apareceu("teste.nenhum") }

    // ---- StorageUsage

    @Test fun medidaDeEspacoSoListaPastasGrandesESemSeguirLink() {
        val dados = ctx.filesDir.parentFile!!
        val grande = File(dados, "uso_grande").apply { mkdirs() }
        File(grande, "a.bin").writeBytes(ByteArray(200 * 1024))
        val pequena = File(dados, "uso_pequena").apply { mkdirs() }
        File(pequena, "a.bin").writeBytes(ByteArray(10 * 1024))
        val alvo = File(dados, "uso_alvo_do_link").apply { mkdirs() }
        File(alvo, "b.bin").writeBytes(ByteArray(300 * 1024))
        val link = File(dados, "uso_link")
        runCatching { java.nio.file.Files.createSymbolicLink(link.toPath(), alvo.toPath()) }

        val interno = StorageUsage.json(ctx).getJSONObject("interno")
        assertEquals(200, interno.getInt("uso_grande"))
        assertFalse("pasta de 10 KB não entra (cabe na saída do adb)", interno.has("uso_pequena"))
        assertFalse("link simbólico não é seguido (contaria duas vezes)", interno.has("uso_link"))
        assertEquals(300, interno.getInt("uso_alvo_do_link"))
    }

    @Test fun semPenDriveOJsonDizNuloEFicaSemUso() {
        val o = StorageUsage.json(ctx)
        assertTrue(o.isNull("pen"))
        assertFalse(o.has("pen_livre_mb"))
        assertFalse(o.has("pen_uso"))
        assertTrue(o.has("interno_livre_mb"))
    }

    // ---- Não perturbe

    private fun ligarNaoPerturbeSemMadrugada() {
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, true)
        // início == fim = sem madrugada: o teste não depende da hora em que roda
        Extras.definirNumero(ctx, NoiteCasa.CHAVE_INICIO, 0)
        Extras.definirNumero(ctx, NoiteCasa.CHAVE_FIM, 0)
    }

    private fun fila() = ctx.getSharedPreferences("nao_perturbe", Context.MODE_PRIVATE).getString("fila", null)

    @Test fun desligadoNaoSeguraNada() {
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE, false)
        Extras.definir(ctx, Extras.Chave.NAO_PERTURBE_FILME, false)
        JanelaNaFrente.apareceu(NaoPerturbe.APPS_FILME.first())
        assertNull(NaoPerturbeTv.motivoAgora(ctx))
        assertFalse(NaoPerturbeTv.segurar(ctx, "Aviso", "texto", NaoPerturbe.Tipo.COMUM))
        assertNull(fila())
    }

    @Test fun filmeSeguraAvisoComumEGuardaNaFilaMasAlarmePassa() {
        ligarNaoPerturbeSemMadrugada()
        JanelaNaFrente.apareceu(NaoPerturbe.APPS_FILME.first())
        assertEquals(NaoPerturbe.Motivo.FILME, NaoPerturbeTv.motivoAgora(ctx))

        assertTrue(NaoPerturbeTv.segurar(ctx, "Encomenda", "Chegou", NaoPerturbe.Tipo.COMUM))
        assertNotNull(fila())
        assertEquals(1, NaoPerturbe.ler(fila()).size)

        for (t in listOf(NaoPerturbe.Tipo.ALARME, NaoPerturbe.Tipo.CAMPAINHA, NaoPerturbe.Tipo.ALERTA_OFICIAL, NaoPerturbe.Tipo.REGRA))
            assertFalse("$t nunca é segurado", NaoPerturbeTv.segurar(ctx, "x", "y", t))
        assertEquals("alarme não entra na fila", 1, NaoPerturbe.ler(fila()).size)
    }

    @Test fun avisoQuePerdeAValidadeNaoVaiParaAFila() {
        ligarNaoPerturbeSemMadrugada()
        JanelaNaFrente.apareceu(NaoPerturbe.APPS_FILME.first())
        assertTrue(NaoPerturbeTv.segurar(ctx, "Chuva", "agora", NaoPerturbe.Tipo.COMUM, guardar = false))
        assertNull("aviso passageiro fica só na central, não volta horas depois no resumo", fila())
    }

    @Test fun janelaNaoSoltaEnquantoOMotivoDura() {
        ligarNaoPerturbeSemMadrugada()
        JanelaNaFrente.apareceu(NaoPerturbe.APPS_FILME.first())
        NaoPerturbeTv.segurar(ctx, "Encomenda", "Chegou", NaoPerturbe.Tipo.COMUM)
        NaoPerturbeTv.janela(ctx)
        assertNotNull("ainda no filme: a fila continua", fila())
    }

    @Test fun acabouOFilmeOResumoSaiEAFilaLimpa() {
        ligarNaoPerturbeSemMadrugada()
        JanelaNaFrente.apareceu(NaoPerturbe.APPS_FILME.first())
        NaoPerturbeTv.segurar(ctx, "Encomenda", "Chegou", NaoPerturbe.Tipo.COMUM)
        JanelaNaFrente.apareceu("teste.nenhum")   // voltou para a HOME
        NaoPerturbeTv.janela(ctx)
        assertNull("o resumo já foi mostrado: a fila não pode sobrar para sair duas vezes", fila())
    }

    // ---- Hora de dormir

    /** Uma janela de 1 h em volta de agora, igual nos 7 dias (vale também se virar a meia-noite): o teste não depende da hora. */
    private fun diaTodo(): HoraDormir.Janela {
        val c = java.util.Calendar.getInstance()
        val agora = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        return HoraDormir.Janela(Math.floorMod(agora - 30, 24 * 60), Math.floorMod(agora + 30, 24 * 60))
    }

    @Test fun diaLivreNuncaValeEDiaCheioSempreVale() {
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, true)
        HoraDormirTv.definirDias(ctx, List(7) { HoraDormir.Janela(8 * 60, 8 * 60) })   // início == fim = dia livre
        assertFalse(HoraDormirTv.noHorario(ctx))
        assertFalse(HoraDormirTv.valendo(ctx))
        HoraDormirTv.definirDias(ctx, List(7) { diaTodo() })
        assertTrue(HoraDormirTv.noHorario(ctx))
        assertTrue(HoraDormirTv.valendo(ctx))
    }

    @Test fun chaveDesligadaNaoValeMesmoDentroDoHorario() {
        HoraDormirTv.definirDias(ctx, List(7) { diaTodo() })
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, false)
        assertTrue(HoraDormirTv.noHorario(ctx))
        assertFalse(HoraDormirTv.valendo(ctx))
    }

    @Test fun tetoDeVolumeSoApareceQuandoValendoEUsaOValorEscolhido() {
        HoraDormirTv.definirDias(ctx, List(7) { diaTodo() })
        Extras.definirNumero(ctx, HoraDormir.CHAVE_TETO, 25)
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, true)
        assertEquals(25, HoraDormirTv.tetoAgora(ctx))
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, false)
        assertNull("sem a chave e sem teto da noite da Sofy não há teto", HoraDormirTv.tetoAgora(ctx))
    }

    @Test fun padraoDeFabricaE21hAs6e30ComTeto30() {
        assertEquals(21 * 60, HoraDormirTv.inicio(ctx))
        assertEquals(6 * 60 + 30, HoraDormirTv.fim(ctx))
        assertEquals(30, HoraDormirTv.teto(ctx))
    }

    @Test fun dias_guardados_voltam_iguais() {
        val dias = List(7) { if (it == 3) null else HoraDormir.Janela(20 * 60 + it, 5 * 60) }
        HoraDormirTv.definirDias(ctx, dias)
        assertEquals(dias, HoraDormirTv.dias(ctx))
    }
}
