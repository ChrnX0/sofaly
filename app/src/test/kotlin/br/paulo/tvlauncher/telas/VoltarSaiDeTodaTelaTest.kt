package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.KeyEvent
import br.paulo.tvlauncher.AppIdentity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Toda tela tem saída pelo VOLTAR (caça de acessibilidade e D-pad, 04/12/2026). Quem usa só o controle (ou o TalkBack)
 * não tem outro jeito de sair de uma tela: se o VOLTAR não fecha, a pessoa fica presa até apertar HOME. Cada tela do
 * manifesto abre sem dados e recebe até [MAX_VOLTAR] VOLTAR (o primeiro pode fechar uma janela, um teclado ou uma
 * camada por cima); depois disso tem de estar fechando. A HOME e as telas que existem justamente para não sair sem
 * resposta ficam em [FICAM], cada uma com o motivo. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class VoltarSaiDeTodaTelaTest {
    companion object {
        const val MAX_VOLTAR = 2   // 04/12/2026: as 68 telas que abrem sem dados fecham com 1
        /** Telas que não saem pelo VOLTAR de propósito. */
        val FICAM = mapOf(
            "MainActivity" to "é a HOME: VOLTAR nela nunca sai do launcher",
        )
    }

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun voltar(a: Activity) {
        val t = SystemClock.uptimeMillis()
        a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))
        a.dispatchKeyEvent(KeyEvent(t, t + 80, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0))
        esperar(400)
    }

    @Test fun voltarFechaTodaTela() {
        val app = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val telas = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .map { (it.targetActivity ?: it.name).removePrefix("${AppIdentity.NAMESPACE}.") }
            .filter { !it.contains('.') && it !in FICAM }
            .distinct().sorted()
        assertTrue("telas no manifesto: ${telas.size}", telas.size > 20)
        val presas = ArrayList<String>()
        val quedas = ArrayList<String>()
        var testadas = 0
        for (nome in telas) {
            val cls = Class.forName("${AppIdentity.NAMESPACE}.$nome").asSubclass(Activity::class.java)
            val c = try {
                Robolectric.buildActivity(cls).create().also { esperar(300) }
            } catch (t: Throwable) { quedas += "$nome (abrir): ${t.javaClass.simpleName}: ${t.message?.take(120)}"; continue }
            val a = c.get()
            try {
                if (a.isFinishing) { c.destroy(); continue }   // sem dados, fecha sozinha no onCreate: não prende ninguém
                c.start().resume().visible(); esperar(800)
                if (a.isFinishing) { c.pause().stop().destroy(); continue }
                testadas++
                var n = 0
                while (!a.isFinishing && n < MAX_VOLTAR) { voltar(a); n++ }
                if (n > 1) println("VoltarSaiDeTodaTela: $nome precisou de $n VOLTAR (foco em ${a.currentFocus?.javaClass?.simpleName})")
                if (!a.isFinishing) presas += "$nome: $MAX_VOLTAR VOLTAR e a tela continua aberta (foco em ${a.currentFocus?.javaClass?.simpleName})"
                c.pause().stop().destroy(); esperar(50)
            } catch (t: Throwable) {
                quedas += "$nome (voltar): ${t.javaClass.simpleName}: ${t.message?.take(120)}"
            }
        }
        println("VoltarSaiDeTodaTela: $testadas telas abertas e testadas de ${telas.size}")
        assertTrue("telas testadas: $testadas", testadas > 20)
        assertTrue("Telas sem saída pelo VOLTAR:\n" + presas.joinToString("\n") + "\nQuedas:\n" + quedas.joinToString("\n"),
            presas.isEmpty() && quedas.isEmpty())
    }
}
