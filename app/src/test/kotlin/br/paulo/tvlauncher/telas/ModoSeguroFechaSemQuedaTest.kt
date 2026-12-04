package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.pm.PackageManager
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.VigiaAtualizacao
import br.paulo.tvlauncher.VigiaRegras
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Modo seguro sem queda própria (caça de crashes, 04/12/2026). Quando uma versão nova derruba uma tela, o
 * VigiaAtualizacao fecha aquela tela nas próximas aberturas: `finish()` dentro do onCreate e a tela sai cedo
 * (`if (VigiaAtualizacao.fechada(this)) return`), antes de montar as views. O Android então pula onStart/onResume e
 * chama o onDestroy direto. Se o onDestroy (ou o que vem antes do `return`) mexe num `lateinit` que só a montagem
 * preenche, a tela cai de novo justamente no caminho que existe para não cair, e a queda volta a marcar a mesma tela.
 *
 * Aqui cada tela do manifesto (as que o vigia pode fechar) é marcada como suspeita, aberta e destruída como o Android faz.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ModoSeguroFechaSemQuedaTest {
    @Test fun telaFechadaPeloModoSeguroNaoCai() {
        val app = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val telas = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .map { (it.targetActivity ?: it.name).removePrefix("${AppIdentity.NAMESPACE}.") }   // apelido (activity-alias) = a tela dele
            .filter { !it.contains('.') && it !in VigiaRegras.NUNCA_BLOQUEAR }
            .distinct().sorted()
        assertTrue("o manifesto tem telas que o vigia fecha: $telas", telas.size > 20)
        val arq = File(app.filesDir, "vigia-atualizacao.txt")
        val quedas = ArrayList<String>()
        var fechadas = 0
        for ((i, nome) in telas.withIndex()) {
            arq.writeText(VigiaRegras.paraTexto(VigiaRegras.Estado(telaSuspeita = nome, seguroVersao = BuildConfig.VERSION_CODE.toLong())))
            arq.setLastModified(1_000_000L + i * 1000L)   // o vigia relê só quando a data muda
            val cls = Class.forName("${AppIdentity.NAMESPACE}.$nome").asSubclass(Activity::class.java)
            try {
                val c = Robolectric.buildActivity(cls).create()
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                if (!c.get().isFinishing) { quedas += "$nome: o modo seguro não fechou"; continue }
                if (VigiaAtualizacao.fechada(c.get())) fechadas++
                c.destroy()   // finish() no onCreate: o Android pula start/resume e destrói
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                quedas += "$nome: ${t.javaClass.simpleName}: ${t.message?.take(160)}"
            }
        }
        arq.delete()
        assertTrue("o vigia fechou as telas (senão o teste não prova nada): $fechadas de ${telas.size}", fechadas == telas.size || quedas.isNotEmpty())
        assertTrue("Telas que caem quando o modo seguro as fecha:\n" + quedas.joinToString("\n"), quedas.isEmpty())
    }
}
