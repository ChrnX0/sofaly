package br.paulo.tvlauncher.telas

import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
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
import java.security.Permission
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Disco e rede na thread da tela no caminho da HOME (caça de ANR/StrictMode, 04/12/2026). O StrictMode só vê isso num
 * build debug, numa TV, com alguém lendo o logcat. Aqui um SecurityManager (o Java o chama a cada arquivo aberto, lido,
 * gravado ou apagado e a cada conexão) anota o que a thread da tela faz enquanto a HOME abre, fica parada até o
 * descanso entrar e volta de uma pausa. Conta só o que o NOSSO código pede direto ao Java (java.io, java.nio, kotlin.io,
 * java.net); fontes, ICU, classes e o próprio Robolectric são do ambiente e ficam de fora ([RUIDO]).
 *
 * Achou na 1ª vez (corrigidos no mesmo PR): a trava + leitura do vigia-atualizacao.txt no 1º onCreate da HOME (que nunca
 * é bloqueada), o contas.json a cada onResume (pílula de vencimento) e a data do ultimo.json ao desenhar o Continuar.
 * O descanso não tocou o disco na thread da tela. Ficam só os de [PERMITIDOS], cada um com o motivo.
 * Precisa de -Djava.security.manager=allow (app/build.gradle.kts, só com -Ptelas).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DiscoNaTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    companion object {
        /** IO do ambiente de teste ou de inicialização única do sistema (fontes, ICU, classes), não da tela. */
        val RUIDO = listOf("org.robolectric", "android.icu", "libcore.icu", "android.graphics", "sun.", "jdk.internal.loader",
            "java.lang.Class", "com.android.internal.policy.PhoneWindow", "android.widget.TextClock", "android.app.SharedPreferencesImpl\$EditorImpl")

        /** Quem pode, e por quê. Chave = classe.método do nosso código que pediu o IO. */
        val PERMITIDOS = mapOf(
            "ModoSeguro.estado" to "decide ANTES de a HOME desenhar se entra no modo seguro (um exists)",
            "PerfilDados.chaveAtiva" to "chave do perfil, arquivo de poucos bytes que o :player também lê; já com cópia em memória na troca",
        )

        private val IO_DIRETO = listOf("java.io.", "java.nio.", "kotlin.io.", "java.net.", "java.util.zip.")
    }

    class Vigia(private val tela: Thread) : SecurityManager() {
        val achados = ConcurrentHashMap<String, String>()
        @Volatile var ligado = false
        private val dentro = ThreadLocal<Boolean>()
        override fun checkPermission(perm: Permission) {}
        override fun checkPermission(perm: Permission, context: Any?) {}
        override fun checkRead(file: String) = anota("ler", file)
        override fun checkWrite(file: String) = anota("gravar", file)
        override fun checkDelete(file: String) = anota("apagar", file)
        override fun checkConnect(host: String, port: Int) = anota("rede", "$host:$port")
        override fun checkConnect(host: String, port: Int, context: Any?) = anota("rede", "$host:$port")

        private fun anota(tipo: String, alvo: String) {
            if (!ligado || Thread.currentThread() !== tela || dentro.get() == true) return
            dentro.set(true)
            try {
                val pilha = Throwable().stackTrace
                val i = pilha.indexOfFirst { it.className.startsWith("br.paulo.tvlauncher") && !it.className.contains(".telas.") }
                if (i < 1) return
                val meio = pilha.take(i)
                if (meio.any { f -> RUIDO.any { f.className.startsWith(it) } || f.className.contains("ClassLoader") }) return
                if (IO_DIRETO.none { pilha[i - 1].className.startsWith(it) }) return   // o Android pediu, não nós
                val quem = pilha[i].let { "${it.className.substringAfterLast('.').substringBefore('$')}.${it.methodName}" }
                val nossos = pilha.drop(i).filter { it.className.startsWith("br.paulo.tvlauncher") && !it.className.contains(".telas.") }.take(5)
                    .joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                achados.putIfAbsent(quem, "$tipo ${alvo.substringAfterLast('/')}: $nossos")
            } finally { dentro.set(false) }
        }

        fun colher(): Map<String, String> = HashMap(achados).also { achados.clear() }
    }

    @After fun limpa() { System.setSecurityManager(null); Extras.prefs(app).edit().clear().commit() }

    private fun naoPermitidos(m: Map<String, String>) = m.filterKeys { it !in PERMITIDOS }
    private fun relato(m: Map<String, String>) = m.entries.joinToString("\n") { "  ${it.key}: ${it.value}" }

    @Test fun homeDescansoEVoltaSemDiscoNaThreadDaTela() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        val v = Vigia(Thread.currentThread())
        System.setSecurityManager(v)
        v.ligado = true

        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        val abrir = v.colher()

        c.get().cruz?.requestFocus()
        ShadowLooper.idleMainLooper(140, TimeUnit.SECONDS)   // padrão: o descanso entra com 2 min parada
        val descansando = c.get().dimmer.ativo
        val descanso = v.colher()

        c.pause(); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); c.resume()
        repeat(4) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        val voltar = v.colher()
        v.ligado = false

        assertTrue("o descanso não entrou: a 2ª fase não provaria nada", descansando)
        val falhas = listOf("abrir a HOME" to abrir, "descanso" to descanso, "voltar à HOME" to voltar)
            .map { (fase, m) -> fase to naoPermitidos(m) }.filter { it.second.isNotEmpty() }
        assertTrue("Disco/rede na thread da tela (leve para Fundo.rodar ou, se não der, ponha em PERMITIDOS com o motivo):\n" +
            falhas.joinToString("\n") { (fase, m) -> "$fase:\n" + relato(m) }, falhas.isEmpty())
        c.pause().stop().destroy()
    }
}
