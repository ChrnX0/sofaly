package br.paulo.tvlauncher.telas

import java.security.Permission
import java.util.concurrent.ConcurrentHashMap

/**
 * Vigia de disco e rede na thread da tela (caça de ANR/StrictMode, 04/12/2026; DiscoNaTelaTest e DiscoNasTelasTest).
 * Um SecurityManager: o Java o chama a cada arquivo aberto, lido, gravado ou apagado e a cada conexão. Anota só o que a
 * thread da tela pede e só o que o NOSSO código pede direto ao Java (java.io, nio, kotlin.io, net, zip). Precisa de
 * -Djava.security.manager=allow (app/build.gradle.kts, só com -Ptelas). Também anota [Vigia.commits]: commit() de
 * preferências pedido pela thread da tela (grava o arquivo ali mesmo). Não vê a espera da 1ª carga de uma prefs.
 */
object VigiaDisco {
    /** IO do ambiente de teste ou de inicialização única do sistema (fontes, ICU, classes), não da tela. */
    val RUIDO = listOf("org.robolectric", "android.icu", "libcore.icu", "android.graphics", "sun.", "jdk.internal.loader",
        "java.lang.Class", "com.android.internal.policy.PhoneWindow", "android.widget.TextClock", "android.app.SharedPreferencesImpl\$EditorImpl")

    /** Quem pode, e por quê. Vale se a chave (classe.método) aparece na cadeia do nosso código que pediu o IO. */
    val PERMITIDOS = mapOf(
        "VigiaAtualizacao.lerRapido" to "decide antes de a tela abrir se o modo seguro a fecha; com a cópia aquecida no fundo, é só a data do arquivo",
        "BrowserActivity.lerModoInfantilDoDisco" to "a 1ª página não pode abrir sem saber do modo infantil (as seguintes releem no fundo)",
        "ModoSeguro.estado" to "decide ANTES de a HOME desenhar se entra no modo seguro (um exists)",
        "PerfilDados.chaveAtiva" to "chave do perfil, arquivo de poucos bytes que o :player também lê; já com cópia em memória na troca",
    )

    private val IO_DIRETO = listOf("java.io.", "java.nio.", "kotlin.io.", "java.net.", "java.util.zip.")

    class Vigia(private val tela: Thread) : SecurityManager() {
        val achados = ConcurrentHashMap<String, String>()
        @Volatile var ligado = false
        private val dentro = ThreadLocal<Boolean>()
        override fun checkPermission(perm: Permission) {}
        override fun checkPermission(perm: Permission, context: Any?) {}
        override fun checkRead(file: String) = anota("ler", file)
        override fun checkWrite(file: String) = anota("gravar", file)
        override fun checkDelete(file: String) = anota("apagar", file)
        override fun checkConnect(host: String, port: Int) = conexao(host, port)
        override fun checkConnect(host: String, port: Int, context: Any?) = conexao(host, port)

        /**
         * Listar as interfaces de rede (NetworkInterface/InterfaceAddress) pede checkConnect(ip, -1) só para ver se pode
         * mostrar o endereço: não sai nada pela rede (TodaTelaSoltaTest 09/12/2026, HomeLan.networks). Resolver nome
         * (InetAddress, porta -1) continua anotado.
         */
        private fun conexao(host: String, port: Int) {
            if (port == -1 && Throwable().stackTrace.any { it.className == "java.net.NetworkInterface" || it.className == "java.net.InterfaceAddress" }) return
            anota("rede", "$host:$port")
        }

        /** commit() pedidos pela thread da tela: classe.método de quem pediu -> arquivo. */
        val commits = ConcurrentHashMap<String, String>()

        private fun anota(tipo: String, alvo: String) {
            if (!ligado || Thread.currentThread() !== tela || dentro.get() == true) return
            dentro.set(true)
            try {
                val pilha = Throwable().stackTrace
                if (pilha.any { it.className == "android.app.SharedPreferencesImpl\$EditorImpl" && it.methodName == "commit" }) {
                    pilha.firstOrNull { it.className.startsWith("br.paulo.tvlauncher") && !it.className.contains(".telas.") }?.let { f ->
                        commits.putIfAbsent("${f.className.substringAfterLast('.').substringBefore('$')}.${f.methodName}",
                            alvo.substringAfterLast('/') + " <- " + pilha.filter { it.className.startsWith("br.paulo.tvlauncher") && !it.className.contains(".telas.") }
                                .take(4).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" })
                    }
                    return
                }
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

    fun ligar(): Vigia = Vigia(Thread.currentThread()).also { System.setSecurityManager(it); it.ligado = true }
    fun desligar() { (System.getSecurityManager() as? Vigia)?.ligado = false; System.setSecurityManager(null) }
    fun naoPermitidos(m: Map<String, String>) = m.filter { (quem, cadeia) -> PERMITIDOS.keys.none { it == quem || "$it:" in cadeia } }
    fun relato(m: Map<String, String>) = m.entries.joinToString("\n") { "  ${it.key}: ${it.value}" }
}
