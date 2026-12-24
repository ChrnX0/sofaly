package br.paulo.tvlauncher

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.view.KeyEvent
import br.paulo.tvlauncher.alarm.AlarmeGarantia
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.input.RemapTeclas
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.network.DiarioDns
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.observer.SofyAi
import br.paulo.tvlauncher.settings.Extras
import java.util.Collections
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowAlarmManager

/**
 * Pedidos ao mesmo tempo (24/12/2026): o MCP atende com 4 threads, o painel com outras, e a TV mexe nas mesmas listas.
 * Sem trava, dois "cria um alarme" liam a mesma lista e o segundo gravava por cima do primeiro.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class ConcurrentSaveTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    /** Roda [f] em [n] threads que largam juntas e devolve a primeira falha, se houver. Preso por 20 s = impasse. */
    private fun juntas(n: Int = 8, f: (Int) -> Unit) {
        val largada = CyclicBarrier(n)
        val erros = Collections.synchronizedList(ArrayList<Throwable>())
        val ts = (0 until n).map { i ->
            thread(isDaemon = true) { try { largada.await(10, TimeUnit.SECONDS); f(i) } catch (e: Throwable) { erros += e } }
        }
        ts.forEach { it.join(20_000) }
        assertTrue("threads presas uma na outra", ts.none { it.isAlive })
        erros.firstOrNull()?.let { throw AssertionError("falhou numa thread", it) }
    }

    @Test fun alarmesCriadosJuntosFicamTodosEOProximoFicaArmado() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        repeat(10) { volta ->
            Despertador.listar(ctx).forEach { Despertador.apagar(ctx, it.id) }
            juntas { i -> Despertador.salvar(ctx, Despertador.Alarme(0, 6 + i, volta, 127, "a$i", true)) }
            val l = Despertador.listar(ctx)
            assertEquals("volta $volta", 8, l.size)
            assertEquals("ids repetidos na volta $volta", 8, l.map { it.id }.toSet().size)
            val armado = ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
            assertEquals("armado o toque errado na volta $volta", Despertador.proximo(ctx)?.second, armado)
        }
    }

    /** A conferência entra pelo AlarmeGarantia e o salvar pelo Despertador: com uma trava em cada um, parariam os dois. */
    @Test fun salvarEConferirJuntosNaoTravamNemPerdemAlarme() {
        val estado = ctx.getSharedPreferences("despertador_estado", Context.MODE_PRIVATE)
        repeat(10) { volta ->
            Despertador.listar(ctx).forEach { Despertador.apagar(ctx, it.id) }
            val uma = Despertador.salvar(ctx, Despertador.Alarme(0, 7, 0, 0, "uma vez", true))
            val passou = System.currentTimeMillis() - 2 * 3600_000L   // o toque devido passou há 2 h: a conferência mexe na lista
            estado.edit().putLong("devido_em", passou).putInt("devido_id", uma.id).putLong("resolvido_ate", 0).commit()
            juntas { i -> if (i % 2 == 0) AlarmeGarantia.conferir(ctx) else Despertador.salvar(ctx, Despertador.Alarme(0, 8 + i, 0, 127, "a$i", true)) }
            assertEquals("volta $volta", 5, Despertador.listar(ctx).size)
        }
    }

    @Test fun rotinasCriadasJuntasFicamTodas() {
        repeat(10) { volta ->
            Rotinas.listar(ctx).forEach { Rotinas.apagar(ctx, it.id) }
            juntas { i -> Rotinas.salvar(ctx, Rotinas.Rotina(0, 6 + i, 0, 127, Rotinas.Acao.DESLIGAR)) }
            assertEquals("volta $volta", 8, Rotinas.listar(ctx).map { it.id }.toSet().size)
        }
    }

    @Test fun timersCriadosJuntosFicamTodos() {
        repeat(20) { volta ->
            Timer.cancelar(ctx)
            juntas(3) { i -> Timer.iniciar(ctx, 600 + i, "t$i") }
            assertEquals("volta $volta", 3, Timer.ativos(ctx).size)
        }
    }

    @Test fun cenasCriadasJuntasFicamTodas() {
        val acoes = """{"acoes":[{"tipo":"abrir_tela","tela":"previsao"}]}"""
        repeat(10) { volta ->
            Cenas.lista(ctx).forEach { Cenas.apagar(ctx, it.nome) }
            juntas { i -> Cenas.criar(ctx, "cena $i", acoes, emptyMap()).let { if (it.startsWith("erro")) throw AssertionError(it) } }
            assertEquals("volta $volta", 8, Cenas.lista(ctx).size)
        }
    }

    @Test fun servidoresDeDnsSalvosJuntosFicamTodos() {
        repeat(10) { volta ->
            (0 until 8).forEach { Dns.remover(ctx, "d$it.exemplo.com") }
            juntas { i -> Dns.salvar(ctx, Dns.Servidor("d$i", "d$i.exemplo.com")) }
            assertEquals("volta $volta", 8, Dns.salvos(ctx).count { it.host.endsWith(".exemplo.com") })
        }
    }

    /** O Android entrega cada lote de consultas num broadcast, e cada um roda numa thread do Fundo. */
    @Test fun lotesDeConsultasDeDnsSomamTodos() {
        Extras.definir(ctx, Extras.Chave.DIARIO_DNS, true)
        val agora = System.currentTimeMillis()
        repeat(5) { volta ->
            val antes = DiarioDns.carregar(ctx, DiarioDns.diaDe(agora)).json().toString().let { Regex("site\\d+-\\d+").findAll(it).map { m -> m.value }.toSet().size }
            juntas { i -> DiarioDns.registrar(ctx, listOf(DiarioDns.Consulta("app$volta$i", "site$volta-$i.com", agora)), agora) }
            val depois = DiarioDns.carregar(ctx, DiarioDns.diaDe(agora)).json().toString().let { Regex("site\\d+-\\d+").findAll(it).map { m -> m.value }.toSet().size }
            assertEquals("volta $volta", antes + 8, depois)
        }
    }

    /** O banco de prova, a revisão da noite e o "Testar" do painel somam no mesmo gasto: soma perdida = teto furado. */
    @Test fun gastoDaIaSomaTodasAsRespostas() {
        val somar = SofyAi::class.java.getDeclaredMethod("spend", Context::class.java, JSONObject::class.java, String::class.java).apply { isAccessible = true }
        repeat(20) { volta ->
            val antes = SofyAi.monthTokens(ctx)
            juntas { somar.invoke(SofyAi, ctx, JSONObject("""{"usage":{"input_tokens":100,"output_tokens":10}}"""), "modelo") }
            assertEquals("volta $volta", antes + 8 * 110, SofyAi.monthTokens(ctx))
        }
    }

    // ---- As listas de apps do painel: cada toque é um pedido, e dois toques rápidos chegam em threads diferentes.

    @Test fun appsOcultadosJuntosFicamTodos() {
        repeat(20) { volta ->
            juntas { i -> Organizacao.ocultar(ctx, "app.v$volta.n$i") }
            assertEquals("volta $volta", 8, Organizacao.ocultos(ctx).count { it.startsWith("app.v$volta.") })
        }
    }

    @Test fun appsDaVisitaMarcadosJuntosFicamTodos() {
        repeat(20) { volta ->
            juntas { i -> ModoVisita.alternar(ctx, "app.v$volta.n$i") }
            assertEquals("volta $volta", 8, ModoVisita.apps(ctx).count { it.startsWith("app.v$volta.") })
        }
    }

    /** A lista do hóspede é a dos apps que terão os dados apagados: quem a pessoa tirou não pode voltar sozinho. */
    @Test fun appsTiradosJuntosDaLimpezaDoHospedeSaemTodos() {
        repeat(20) { volta ->
            (0 until 8).forEach { ModoHospede.alternarApp(ctx, "app.v$volta.n$it") }
            juntas { i -> ModoHospede.alternarApp(ctx, "app.v$volta.n$i") }
            assertEquals("volta $volta", emptyList<String>(), ModoHospede.escolhidos(ctx).orEmpty().filter { it.startsWith("app.v$volta.") })
        }
    }

    @Test fun jogosEscolhidosJuntosFicamTodos() {
        repeat(20) { volta ->
            juntas { i -> JogosTv.escolher(ctx, "app.v$volta.n$i", Jogos.FORA) }
            assertEquals("volta $volta", 8, JogosTv.escolhas(ctx).keys.count { it.startsWith("app.v$volta.") })
        }
    }

    @Test fun teclasDoControleSalvasJuntasFicamTodas() {
        repeat(20) { volta ->
            juntas { i -> RemapTeclas.salvar(ctx, KeyEvent.KEYCODE_1 + i, mapOf(RemapTeclas.Gesto.values().first() to "app:v$volta.n$i")) }
            assertEquals("volta $volta", 8, RemapTeclas.todas(ctx).values.count { g -> g.values.any { it.startsWith("app:v$volta.") } })
        }
    }
}
