package br.paulo.tvlauncher

import java.io.File

/**
 * Os .kt do app para os testes que leem o código (desde 21/11/2026 em subpacotes por área: home/, player/, panel/...).
 * Desde a refatoração G (27/11/2026) o código fica em mais de um módulo (:app e :core): [roots] junta todos.
 */
object CodeSource {
    val root: File = listOf(File("src/main/kotlin/br/paulo/tvlauncher"), File("app/src/main/kotlin/br/paulo/tvlauncher")).first { it.isDirectory }
    /** A raiz do repositório, a partir da pasta do :app ([root]). */
    val repo: File = File(root, "../../../../../../..").normalize()
    /**
     * Módulos além do :app com código do launcher (declarado antes de [roots]: ordem de inicialização). Achados sozinhos
     * (02/12/2026, plano do privilégio): o :core e toda pasta de modules/ e features/; um módulo novo entra sem editar aqui.
     */
    private val MODULES: List<String> = listOf("core") + listOf("modules", "features").flatMap { pai ->
        File(repo, pai).listFiles().orEmpty().filter { it.isDirectory }.map { "$pai/${it.name}" }.sorted()
    }
    /** A pasta do código de cada módulo. */
    val roots: List<File> = listOf(root) + MODULES.map { File(repo, "$it/src/main/kotlin/br/paulo/tvlauncher").normalize() }.filter { it.isDirectory }
    fun all(): Sequence<File> = roots.asSequence().flatMap { r -> r.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") } }
    fun file(name: String): File = all().firstOrNull { it.name == name } ?: error("$name não achado em ${roots.joinToString { it.path }}")
}
