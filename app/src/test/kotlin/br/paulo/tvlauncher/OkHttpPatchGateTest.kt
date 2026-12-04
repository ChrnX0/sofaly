package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * O ML Kit translate puxa okhttp 3.0.0 e okio 1.6.0 (avisos GHSA-3cqm, GHSA-4hc2, GHSA-w33c; confirmados no dex do APK em
 * 04/12/2026). As duas bibliotecas ficam forçadas para a linha corrigida no app e na parte de tradução; este teste impede
 * que alguém tire a força sem ver o porquê. O efeito real se confere no APK (string "okhttp/4.12.0" no dex).
 */
class OkHttpPatchGateTest {
    private val repo = CodeSource.repo

    private fun versao(arquivo: String, coordenada: String): List<Int> {
        val texto = File(repo, arquivo).readText()
        val m = Regex("""constraints\s*\{.*?"${Regex.escape(coordenada)}:(\d+)\.(\d+)\.(\d+)"""", RegexOption.DOT_MATCHES_ALL).find(texto)
            ?: error("$arquivo sem constraint de $coordenada")
        return m.groupValues.drop(1).map { it.toInt() }
    }

    private fun maiorOuIgual(v: List<Int>, minimo: List<Int>) =
        v.zip(minimo).firstOrNull { it.first != it.second }?.let { it.first > it.second } ?: true

    @Test fun okhttpForcadoParaLinhaCorrigida() {
        for (a in listOf("app/build.gradle.kts", "features/translate/build.gradle.kts"))
            assertTrue("$a: okhttp >= 4.9.2", maiorOuIgual(versao(a, "com.squareup.okhttp3:okhttp"), listOf(4, 9, 2)))
    }

    @Test fun okioForcadoParaLinhaCorrigida() {
        for (a in listOf("app/build.gradle.kts", "features/translate/build.gradle.kts"))
            assertTrue("$a: okio >= 3.4.0", maiorOuIgual(versao(a, "com.squareup.okio:okio"), listOf(3, 4, 0)))
    }
}
