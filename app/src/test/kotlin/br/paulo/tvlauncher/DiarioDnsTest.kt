package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.DiarioDns
import br.paulo.tvlauncher.network.DiarioDns.Consulta
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import org.json.JSONObject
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
 * Diário de DNS por app (checklist 246 e 580), sem TV: o que o Device Owner entrega em lote vira consultas, e daí
 * arquivo por dia só com nome + contagem + último horário, retenção de 7 dias, nada sai da TV, leitura pelo painel.
 * (O lote em si, DevicePolicyManager.retrieveNetworkLogs, só existe na TV: não verifiquei.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class DiarioDnsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val dia = 86_400_000L
    private val agora = 1_795_000_000_000L
    private val pasta get() = File(ctx.filesDir, "diario_dns")

    @Before fun prepara() { AppContext.app = ctx; Extras.definir(ctx, Extras.Chave.DIARIO_DNS, true) }
    @After fun limpa() { DiarioDns.apagarTudo(ctx); Extras.prefs(ctx).edit().clear().commit() }

    @Test fun contaPorAppENormalizaONome() {
        DiarioDns.registrar(ctx, listOf(
            Consulta("com.netflix.ninja", "Api.Netflix.com.", agora),
            Consulta("com.netflix.ninja", "api.netflix.com", agora + 5),
            Consulta("com.google.android.youtube.tv", "api.netflix.com", agora + 9),
        ), agora)
        val ag = DiarioDns.carregar(ctx, DiarioDns.diaDe(agora))
        assertEquals(mapOf("com.netflix.ninja" to (1 to 2), "com.google.android.youtube.tv" to (1 to 1)), ag.porApp())
        assertEquals(agora + 5, ag.maisConsultados(1).single().ultimo)
    }

    @Test fun somaEntreLotesDoMesmoDia() {
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora)), agora)
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora + 1)), agora)
        assertEquals(2, DiarioDns.carregar(ctx, DiarioDns.diaDe(agora)).maisConsultados(1).single().contagem)
    }

    @Test fun umArquivoPorDiaSoComNomeContagemEHora() {
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora), Consulta("a", "y.com", agora - dia)), agora)
        assertEquals(listOf(DiarioDns.diaDe(agora - dia) + ".json", DiarioDns.diaDe(agora) + ".json").sorted(), pasta.list()!!.sorted())
        val linha = JSONObject(File(pasta, DiarioDns.diaDe(agora) + ".json").readText()).getJSONArray("linhas").getJSONArray(0)
        assertEquals(4, linha.length())   // pacote, nome, vezes, último horário: nada mais (nunca o conteúdo acessado)
    }

    @Test fun guardaSoSeteDias() {
        // Um arquivo por dia, de 10 dias atrás até hoje; ao chegar um lote, ficam só os últimos 7.
        val velhos = (0..9).map { DiarioDns.diaDe(agora - it * dia) }
        pasta.mkdirs(); velhos.forEach { File(pasta, "$it.json").writeText("""{"linhas":[]}""") }
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora)), agora)
        assertEquals(velhos.take(DiarioDns.DIAS).sorted(), DiarioDns.diasGuardados(ctx).sorted())
        assertEquals(7, DiarioDns.DIAS)
    }

    @Test fun aCopiaDeUmDiaEstragadoFicaPeloMesmoPrazoDoDia() {
        val hoje = DiarioDns.diaDe(agora)
        val velho = DiarioDns.diaDe(agora - 8 * dia)
        pasta.mkdirs()
        File(pasta, "$hoje.json").writeText("estragado")
        File(pasta, "$velho.json.unreadable").writeText("estragado")
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora)), agora)
        assertEquals("estragado", File(pasta, "$hoje.json.unreadable").readText())
        assertFalse(File(pasta, "$velho.json.unreadable").exists())
    }

    @Test fun desligadoNaoGravaNada() {
        Extras.definir(ctx, Extras.Chave.DIARIO_DNS, false)
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora)), agora)
        assertTrue(DiarioDns.diasGuardados(ctx).isEmpty())
    }

    @Test fun apagarTudoLimpaOsArquivos() {
        DiarioDns.registrar(ctx, listOf(Consulta("a", "x.com", agora)), agora)
        DiarioDns.apagarTudo(ctx)
        assertFalse(pasta.exists())
    }

    @Test fun oPainelLeODiaComLinhasPorApp() {
        DiarioDns.registrar(ctx, listOf(Consulta("com.netflix.ninja", "api.netflix.com", agora), Consulta("com.netflix.ninja", "api.netflix.com", agora)), agora)
        val dia = DiarioDns.diaDe(agora)
        val (cod, corpo) = PainelExtras.rotear(ctx, "GET", "diario", null, mapOf("dia" to dia), true, "192.168.0.9")!!
        assertEquals(200, cod)
        val l = corpo.getJSONArray("linhas").getJSONObject(0)
        assertEquals("com.netflix.ninja", l.getString("app")); assertEquals("api.netflix.com", l.getString("nome")); assertEquals(2, l.getInt("vezes"))
        assertTrue(corpo.getJSONArray("dias").toString().contains(dia))
    }

    @Test fun oPainelPedeOPinSemAElevacao() {
        val (cod, _) = PainelExtras.rotear(ctx, "GET", "diario", null, emptyMap(), false, "192.168.0.9")!!
        assertTrue("sem PIN não pode ler o diário (era $cod)", cod in 401..403)
    }

    @Test fun nadaDoDiarioSaiDaTv() {
        // O diário só lê o lote do sistema e grava em files/: sem rede, sem envio, sem entrar no backup.
        val fonte = CodeSource.file("DiarioDns.kt").readText()
        listOf("Http.", "openConnection", "Socket", "URL(", "RelaySign", "okhttp").forEach { assertFalse("DiarioDns usa $it", fonte.contains(it)) }
        val noBackup = CodeSource.all().filter { it.name.startsWith("Backup") || it.name.startsWith("CofreBackup") }.any { it.readText().contains("diario_dns") }
        assertFalse("o diário não entra no backup", noBackup)
    }

    @Test fun outroUsuarioNaTvPausaODiario() {
        // AOSP android14 (DevicePolicyManagerService.maybePauseDeviceWideLoggingLocked): com usuário não afiliado o
        // registro de rede do Device Owner fica pausado, sem lote e sem erro ao ligar. A Sala tem o usuário 11.
        assertTrue(DiarioDns.pausadoPorUsuarios(ligado = true, outrosUsuarios = 1))
        assertFalse(DiarioDns.pausadoPorUsuarios(ligado = true, outrosUsuarios = 0))
        assertFalse("desligado não é pausa", DiarioDns.pausadoPorUsuarios(ligado = false, outrosUsuarios = 2))
        val fonte = CodeSource.file("DiarioDns.kt").readText()
        assertTrue("ajustar precisa olhar os outros usuários", fonte.contains("getSecondaryUsers"))
        assertTrue("o motivo vai para o erro que a tela, o painel e o adb mostram", fonte.contains("R.string.extras_diario_pausado"))
    }

    @Test fun oResumoDizPorQueEstaVazio() {
        val motivo = "SecurityException: sem dono"
        Extras.definirTexto(ctx, "diario_dns_erro", motivo)
        val r = DiarioDns.resumo(ctx, "2026-12-07")
        assertTrue(r, r.startsWith("sem registros em 2026-12-07") && r.contains(motivo))
    }

    @Test fun aPausaEConferidaNaHoraNaoSoAoLigar() {
        // Sala, 08/12/2026: removido o usuário 11, o Google TV criou outro perfil (usuário 10) minutos depois e o
        // registro pausou de novo; o motivo guardado no ajustar dizia "nenhum".
        val pausa = "O Android pausa este diário"
        assertEquals("pausa nova aparece mesmo sem nada guardado", "$pausa (1)", DiarioDns.erroAtual("", pausa, ligado = true, outrosUsuarios = 1))
        assertEquals("pausa que acabou some", "", DiarioDns.erroAtual("$pausa (1)", pausa, ligado = true, outrosUsuarios = 0))
        assertEquals("desligado não mostra pausa", "", DiarioDns.erroAtual("$pausa (2)", pausa, ligado = false, outrosUsuarios = 2))
        assertEquals("outro erro guardado continua", "SecurityException: x", DiarioDns.erroAtual("SecurityException: x", pausa, ligado = true, outrosUsuarios = 0))
    }
}
