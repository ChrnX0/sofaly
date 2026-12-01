package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Revisão do #806: uma Activity nossa translúcida (painel ou aviso por cima de outro app) que não está em
 * [KidsBreak.NOSSOS_SOBREPOSTOS] vira "a frente" da pausa; ao fechar, o app de baixo não manda evento e a pausa para de
 * contar. Este teste lê o manifesto e os estilos e exige que TODA Activity com tema translúcido esteja na lista.
 */
class KidsBreakSobrepostosTest {
    private val main = File(CodeSource.root, "../../../..").normalize()

    /** Os estilos translúcidos: pai translúcido do Android, windowIsTranslucent=true, ou pai que já é translúcido. */
    private fun estilosTranslucidos(): Set<String> {
        val pastas = File(main, "res").listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
        val estilos = HashMap<String, Pair<String?, Boolean>>()   // nome -> (pai, translúcido próprio)
        val re = Regex("""<style\s+name="([^"]+)"(?:\s+parent="([^"]*)")?\s*>(.*?)</style>""", RegexOption.DOT_MATCHES_ALL)
        for (d in pastas) for (f in d.listFiles { f -> f.name.endsWith(".xml") }.orEmpty())
            for (m in re.findAll(f.readText())) {
                val (nome, pai, corpo) = m.destructured
                val proprio = Regex("""name="android:windowIsTranslucent">\s*true""").containsMatchIn(corpo) ||
                    pai.contains("Translucent") || pai.contains("Dialog")
                val antes = estilos[nome]
                estilos[nome] = (pai.ifEmpty { null }) to (proprio || antes?.second == true)
            }
        fun transl(nome: String, visto: Set<String> = emptySet()): Boolean {
            if (nome.contains("Translucent") || nome.contains("Dialog")) return true
            val (pai, proprio) = estilos[nome] ?: return false
            if (proprio) return true
            val p = pai?.removePrefix("@style/")?.takeIf { it !in visto } ?: return false
            return transl(p, visto + nome)
        }
        return estilos.keys.filter { transl(it) }.toSet()
    }

    @Test fun todaActivityTranslucidaEhSobreposta() {
        val manifesto = File(main, "AndroidManifest.xml").readText()
        val translucidos = estilosTranslucidos()
        val faltam = mutableListOf<String>()
        val vistas = mutableListOf<String>()
        for (a in Regex("""<activity\b(.*?)(?:/>|</activity>)""", RegexOption.DOT_MATCHES_ALL).findAll(manifesto)) {
            val attrs = a.groupValues[1]
            val nome = Regex("""android:name="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: continue
            val tema = Regex("""android:theme="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: continue
            val estilo = tema.removePrefix("@style/").removePrefix("@android:style/")
            if (!(estilo in translucidos || estilo.contains("Translucent") || estilo.contains("Dialog"))) continue
            val classe = nome.substringAfterLast('.')
            vistas += classe
            if (classe !in KidsBreak.NOSSOS_SOBREPOSTOS) faltam += "$classe ($tema)"
        }
        assertTrue("não achei nenhuma Activity translúcida: o teste não leu o manifesto", vistas.size >= 5)
        assertTrue("Activities translúcidas fora de KidsBreak.NOSSOS_SOBREPOSTOS: $faltam", faltam.isEmpty())
    }
}
