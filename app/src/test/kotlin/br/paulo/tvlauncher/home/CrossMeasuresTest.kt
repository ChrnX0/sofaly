package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.Estilo
import java.lang.reflect.Modifier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A HomeCruz (no :app) e o CrossMeasures (no :ui, para Ouvir, Alarmes, Todos os apps, o player de podcast e a coluna de
 * ajustes) guardam as mesmas medidas da cruz (refatoração G, 02/12/2026; pedido da Design 2: a HomeCruz fica intocada e
 * mudar uma medida de um lado só tem de reprovar). Lê os dois lados por reflexão: as const (campos estáticos) e os val
 * com get (métodos sem parâmetro), só os nomes em maiúsculas. Mesmos nomes, e mesmos valores em todo ritmo, com e sem alto
 * contraste.
 */
class CrossMeasuresTest {
    private val ritmoAntes = CrossRhythm.atual
    private val contrasteAntes = Estilo.altoContraste
    @After fun volta() { CrossRhythm.atual = ritmoAntes; Estilo.altoContraste = contrasteAntes }

    private val nome = Regex("[A-Z][A-Z0-9_]*")

    private fun medidas(constantes: Class<*>, getters: Class<*>, dono: Any): Map<String, Any?> {
        val m = sortedMapOf<String, Any?>()
        for (f in constantes.declaredFields) {
            if (!Modifier.isStatic(f.modifiers) || !nome.matches(f.name) || f.name == "INSTANCE") continue
            f.isAccessible = true
            m[f.name] = f.get(null)
        }
        for (g in getters.declaredMethods) {
            if (Modifier.isStatic(g.modifiers) || g.parameterCount != 0 || !g.name.startsWith("get")) continue
            val n = g.name.removePrefix("get")
            if (!nome.matches(n)) continue
            g.isAccessible = true
            m[n] = g.invoke(dono)
        }
        return m
    }

    private fun daHome() = medidas(HomeCruz::class.java, HomeCruz.Companion::class.java, HomeCruz.Companion)
    private fun doUi() = medidas(CrossMeasures::class.java, CrossMeasures::class.java, CrossMeasures)

    @Test fun mesmosNomes() {
        val home = daHome().keys
        assertTrue("a reflexão achou as medidas da HomeCruz (${home.size})", home.size >= 40 && "LINHA" in home && "SUB_LINHAS" in home)
        assertEquals(home, doUi().keys)
    }

    @Test fun mesmosValoresEmTodoRitmo() {
        for (r in CrossRhythm.entries) for (alto in listOf(false, true)) {
            CrossRhythm.atual = r
            Estilo.altoContraste = alto
            assertEquals("ritmo $r, alto contraste $alto", daHome(), doUi())
        }
    }
}
