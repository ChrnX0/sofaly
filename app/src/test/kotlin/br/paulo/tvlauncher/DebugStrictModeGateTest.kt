package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * StrictMode só no APK de depuração (03/12/2026, DebugStrictMode.kt). O release das TVs não pode mudar: quem liga uma
 * política do StrictMode é só um dos arquivos abaixo, e lá a primeira linha da função é `if (!BuildConfig.DEBUG) return`
 * (constante false no release: o R8 corta o resto). Confere também que BuildConfig.DEBUG nasce do tipo de build.
 */
class DebugStrictModeGateTest {
    private val repo = CodeSource.repo
    /** Quem pode ligar o StrictMode (caminho a partir da raiz do repositório). */
    private val permitidos = setOf(
        "app/src/main/kotlin/br/paulo/tvlauncher/DebugStrictMode.kt",
        "celular/src/main/kotlin/br/paulo/onetv/celular/DebugStrictMode.kt",
    )
    private val liga = Regex("""StrictMode\s*\.\s*(setThreadPolicy|setVmPolicy|enableDefaults)\s*\(""")
    private val pastasFora = setOf("build", ".git", ".gradle", "node_modules", ".claude")

    private fun fontes(): List<File> = repo.walkTopDown()
        .onEnter { it.name !in pastasFora }
        .filter { it.isFile && (it.name.endsWith(".kt") || it.name.endsWith(".java")) && "/src/main/" in it.invariantSeparatorsPath }
        .toList()

    private fun semComentarios(texto: String) = texto.lines().filterNot {
        val t = it.trimStart(); t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
    }.joinToString("\n")

    @Test fun strictModeSoNosArquivosPermitidos() {
        val achados = fontes().filter { liga.containsMatchIn(semComentarios(it.readText())) }
            .map { it.relativeTo(repo).invariantSeparatorsPath }.toSet()
        assertEquals("StrictMode só em DebugStrictMode.kt (guardado por BuildConfig.DEBUG)", permitidos, achados)
    }

    @Test fun cadaInstalacaoComecaPelaGuardaDoDebug() {
        for (p in permitidos) {
            val codigo = semComentarios(File(repo, p).readText())
            val corpo = codigo.substringAfter("fun install(", "")
            assertTrue("$p: falta fun install", corpo.isNotEmpty())
            val antes = corpo.substring(0, liga.find(corpo)?.range?.first ?: error("$p: install não liga o StrictMode"))
            val guarda = antes.lines().map { it.trim() }.firstOrNull { it.startsWith("if") || it.startsWith("Strict") }
            assertEquals("$p: a primeira coisa do install é a guarda do debug", "if (!BuildConfig.DEBUG) return", guarda)
            // A BuildConfig é a do próprio pacote (gerada por variante), nunca outra importada.
            assertTrue("$p: BuildConfig importada de fora", Regex("""import\s+\S+\.BuildConfig""").find(codigo) == null)
            assertTrue("$p: sem penaltyDeathOnNetwork", "penaltyDeathOnNetwork()" in codigo)
            // Parte das políticas do Android: um Builder() vazio apagaria a morte por file:// exposto (targetSdk >= 24).
            assertTrue("$p: ThreadPolicy sem partir da atual", "ThreadPolicy.Builder(StrictMode.getThreadPolicy())" in codigo)
            assertTrue("$p: VmPolicy sem partir da atual", "VmPolicy.Builder(StrictMode.getVmPolicy())" in codigo)
            assertTrue("$p: Builder() vazio", "Policy.Builder()" !in codigo)
        }
    }

    @Test fun ligadoNoComecoDeCadaProcesso() {
        val tv = semComentarios(CodeSource.file("LauncherApp.kt").readText())
        assertTrue("LauncherApp: DebugStrictMode.install no attachBaseContext",
            Regex("""fun attachBaseContext\([^)]*\)\s*\{\s*super\.attachBaseContext\([^)]*\)\s*DebugStrictMode\.install\(""").containsMatchIn(tv))
        val cel = semComentarios(File(repo, "celular/src/main/kotlin/br/paulo/onetv/celular/CelularApp.kt").readText())
        assertTrue("CelularApp: DebugStrictMode.install no attachBaseContext",
            Regex("""fun attachBaseContext\([^)]*\)\s*\{\s*super\.attachBaseContext\([^)]*\)\s*DebugStrictMode\.install\(""").containsMatchIn(cel))
    }

    @Test fun debugNasceDoTipoDeBuild() {
        val gradle = File(repo, "resources/build.gradle.kts").readText()
        assertTrue("resources: DEBUG por variante", "val debug = v.buildType == \"debug\"" in gradle)
        assertTrue("resources: campo DEBUG", "public static final boolean DEBUG = \$debug;" in gradle)
        assertTrue("celular: BuildConfig ligado", "buildConfig = true" in File(repo, "celular/build.gradle.kts").readText())
        // Depois de um testReleaseUnitTest a classe do release já foi gerada: lá DEBUG tem de ser false.
        val release = File(repo, "resources/build/generated/sofalyBuildConfig/release/br/paulo/tvlauncher/BuildConfig.java")
        if (release.isFile) assertTrue("BuildConfig do release com DEBUG ligado",
            "public static final boolean DEBUG = false;" in release.readText())
    }
}
