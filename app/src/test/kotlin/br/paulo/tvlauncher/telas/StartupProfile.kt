package br.paulo.tvlauncher.telas

import java.io.File

/** Apoio do [StartupProfileTest]: lista e filtra as classes carregadas e escreve os dois perfis. */
object StartupProfile {
    /**
     * Nomes originais das classes que o APK de release leva (o mapping.txt do R8, linhas sem recuo "nome -> curto:").
     * É o filtro exato: o que o teste carregou e não está no APK (Robolectric, Gradle, apoio de teste) fica de fora.
     */
    fun classesDoApk(mapping: File): Set<String> =
        mapping.readLines().asSequence().filter { it.isNotEmpty() && it[0] != ' ' && it[0] != '#' && it.endsWith(":") }
            .map { it.substringBefore(" -> ") }.toHashSet()

    /**
     * Classes carregadas, na ordem, até a marca [ate] (o nome de uma classe que o teste carrega de propósito naquele
     * ponto), lidas do log de carga da JVM (-Xlog:class+load, ligado pelo -PstartupProfile). Só as que estão no APK.
     * Lista do próprio carregador não dá: o Java esconde os campos do ClassLoader da reflexão.
     */
    fun classesAte(log: File, ate: String, apk: Set<String>): List<String> {
        val nomes = ArrayList<String>()
        for (linha in log.readLines()) {
            val nome = linha.substringAfter("[class,load] ", "").substringBefore(' ').takeIf { it.isNotEmpty() } ?: continue
            if (nome == ate) return nomes.filter { it in apk }.distinct()
            nomes += nome
        }
        error("marca $ate não apareceu no log de carga")
    }

    fun descritor(nome: String) = "L" + nome.replace('.', '/') + ";"

    /** Puro: o conteúdo dos dois arquivos. Abertura = só classes (layout do dex); bibliotecas = métodos quentes por classe. */
    fun textos(abertura: List<String>, todas: List<String>): Pair<String, String> {
        // Sem linha de comentário: nem todo leitor de perfil (o do R8 inclusive) aceita "#". Quem gera: StartupProfileTest.
        val inicio = abertura.joinToString("\n") { descritor(it) } + "\n"
        val libs = todas.filterNot { it.startsWith("br.paulo.tvlauncher.") || it.startsWith("kotlin.") }
        val quente = libs.joinToString("\n") { "HSPL" + descritor(it) + "->**(**)**" } + "\n"
        return inicio to quente
    }

    fun gravar(pasta: File, abertura: List<String>, todas: List<String>) {
        pasta.mkdirs()
        val (inicio, quente) = textos(abertura, todas)
        File(pasta, "startup-prof.txt").writeText(inicio)
        File(pasta, "libraries-prof.txt").writeText(quente)
    }
}
