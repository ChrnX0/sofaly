package br.paulo.tvlauncher.telas

import android.app.Activity
import android.provider.AlarmClock
import android.view.ViewGroup
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.telas.UsoVigiado.D
import br.paulo.tvlauncher.telas.UsoVigiado.L
import br.paulo.tvlauncher.telas.UsoVigiado.OK
import br.paulo.tvlauncher.telas.UsoVigiado.R
import br.paulo.tvlauncher.telas.UsoVigiado.U
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * O vigia de disco e rede na thread da tela ([VigiaDisco]) nas Configurações (cada aba, apertando OK em cada linha), na
 * Casa (Home Assistant), nos alarmes e no timer e nas telas da família e dos perfis (caça de ANR/StrictMode, 09/12/2026).
 * Cada OK que abre uma janela (PIN, confirmação, escolha) é fechado como quem aperta VOLTAR nela. Disco ou rede pedidos
 * pelo nosso código na thread da tela, ou commit() de preferências, fazem o teste falhar, salvo [VigiaDisco.PERMITIDOS].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DiscoNasTelasCasaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); DadosDeTeste.limpar(); Extras.prefs(app).edit().clear().commit() }

    private fun confere(r: String) = assertTrue("Disco/rede na thread da tela:\n$r", r.isEmpty())

    /** Aperta OK em cada item focável dentro de [raiz] (até [max]), fechando o que abrir; para se a tela fechar. */
    private fun apertarTodos(a: Activity, raiz: () -> ViewGroup, max: Int = 60, inicio: Int = 0): Int {
        var n = inicio
        while (n < max && !a.isFinishing && !a.isDestroyed) {
            val v = UsoVigiado.focaveis(raiz()).getOrNull(n) ?: break
            v.requestFocus(); UsoVigiado.tecla(a, OK); UsoVigiado.fecharJanelas()
            n++
        }
        return n - inicio
    }

    private fun aba(i: Int, inicio: Int = 0) {
        var linhas = 0
        confere(UsoVigiado.vigiar(ConfigLauncherActivity::class.java, dados = true, listOf(D, D, U), extras = {
            it.putExtra(ConfigLauncherActivity.EXTRA_ABA, i)
        }) { a ->
            val campo = ConfigLauncherActivity::class.java.getDeclaredField("conteudo").apply { isAccessible = true }
            linhas = apertarTodos(a, { campo.get(a) as ViewGroup }, inicio = inicio)
        })
        println("vigia: aba $i, $linhas linhas apertadas")
        // Uma aba sem nenhuma linha apertada não provaria nada (a tela mudou de jeito e o teste passou a não usar).
        assertTrue("aba $i: nenhuma linha apertada", linhas > 0)
    }

    @Test fun configInicio() = aba(0)
    /** O visual (tema, letra, contraste) refaz a tela ao mudar; o resto da aba Início segue numa tela nova. */
    @Test fun configInicioDepoisDoVisual() = aba(0, inicio = 11)
    @Test fun configTvEFilmes() = aba(1)
    @Test fun configFamilia() = aba(2)
    @Test fun configEnergia() = aba(3)
    @Test fun configCasa() = aba(4)
    @Test fun configRemoto() = aba(5)
    @Test fun configSistema() = aba(6)
    @Test fun configAjuda() = aba(7)
    @Test fun configAvancado() = aba(8)

    /**
     * Telas fora das Configurações: anda pela cruz e aperta OK em CADA item que recebe foco, um por abertura da tela
     * (muitas fecham no OK: o timer começa, o alarme para, o painel rápido abre outra tela).
     */
    private fun usar(cls: Class<out Activity>, dados: Boolean, extras: (android.content.Intent) -> Unit = {}) {
        var total = 1
        var k = 0
        while (k < minOf(total, 15)) {
            confere(UsoVigiado.vigiar(cls, dados, listOf(D, R, D, L, U), extras) { a ->
                val raiz = a.window.decorView as ViewGroup
                val itens = UsoVigiado.focaveis(raiz)
                if (k == 0) total = itens.size
                itens.getOrNull(k)?.takeIf { !a.isFinishing }?.let { it.requestFocus(); UsoVigiado.tecla(a, OK); UsoVigiado.fecharJanelas() }
            })
            k++
        }
        println("vigia: ${cls.simpleName}, ${minOf(total, 15)} de $total itens apertados")
        assertTrue("${cls.simpleName}: nada para apertar", total > 0)
    }

    @Test fun casa() = usar(br.paulo.tvlauncher.CasaActivity::class.java, dados = true)
    @Test fun casas() = usar(br.paulo.tvlauncher.CasasActivity::class.java, dados = false)
    @Test fun alarmes() = usar(br.paulo.tvlauncher.AlarmesActivity::class.java, dados = false)
    /** O pedido do Assistente ("criar alarme às 7h"), que chega pela mesma tela. */
    @Test fun alarmePedido() = usar(br.paulo.tvlauncher.AlarmesActivity::class.java, dados = false) {
        it.setAction(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 15)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Teste")
    }
    @Test fun timer() = usar(br.paulo.tvlauncher.TimerActivity::class.java, dados = false)
    @Test fun alarmeTocando() = usar(br.paulo.tvlauncher.AlarmeTocandoActivity::class.java, dados = false) {
        it.putExtra(br.paulo.tvlauncher.AlarmeTocandoActivity.EXTRA_TIMER, true)
    }
    @Test fun familiaConectada() = usar(br.paulo.tvlauncher.FamiliaConectadaActivity::class.java, dados = false)
    @Test fun agendaFamilia() = usar(br.paulo.tvlauncher.AgendaFamiliaActivity::class.java, dados = false)
    @Test fun fotoPerfil() = usar(br.paulo.tvlauncher.FotoPerfilActivity::class.java, dados = false)
    @Test fun perfis() = usar(br.paulo.tvlauncher.PainelRapidoActivity::class.java, dados = true)
}
