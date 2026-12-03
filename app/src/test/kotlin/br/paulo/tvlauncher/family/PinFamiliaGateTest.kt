package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revisão de 02/12/2026: o PIN das crianças nunca pode zerar o contador de erros que também protege o PIN dos pais.
 * Uma caixa que zerava (o "mostrar categorias ocultas" do player chamava TentativasPin.acertou() com qualquer PIN
 * certo) deixava a criança que sabe o PIN da família zerar a espera e ir chutando o dos pais sem fim.
 * Lê o código: toda caixa que aceita o PIN da família confere os dois em separado e conta com TentativasPin.conferido.
 */
class PinFamiliaGateTest {
    private val definicoes = setOf("PainelArmazem.kt", "PinFamilia.kt", "TentativasPin.kt", "PinCounter.kt")
    private fun codigo() = CodeSource.all().filter { it.name !in definicoes }.map { it to it.readText() }.toList()

    @Test fun caixaQueAceitaOPinDaFamiliaNaoZeraOContadorSozinha() {
        val familia = codigo().filter { (_, t) -> t.contains("conferirPinFamilia(") }
        assertTrue("nenhuma caixa aceita o PIN da família? o teste não achou nada", familia.any { (f, _) -> f.name == "PlayerJanelas.kt" })
        for ((f, t) in familia) {
            assertTrue("${f.name} aceita o PIN da família e zera o contador com TentativasPin.acertou()", !t.contains("TentativasPin.acertou("))
            assertTrue("${f.name} aceita o PIN da família e grava o contador à mão", !t.contains("putInt(\"erros\""))
            // Quem conta erros conta pelo conferido (direto ou pelo PinCounter.checked).
            if (t.contains("TentativasPin") || t.contains("PinCounter"))
                assertTrue("${f.name}: conte com TentativasPin.conferido / PinCounter.checked", t.contains("PinCounter.checked(") || t.contains("TentativasPin.conferido("))
        }
    }

    /** "Qualquer um dos dois" não diz qual acertou: nenhuma caixa pode usar (PinFamilia.confereNaTv fica só para os testes). */
    @Test fun ninguemConfereOsDoisDeUmaVez() {
        for ((f, t) in codigo()) {
            assertTrue("${f.name} usa conferirPinNaTv", !t.contains("conferirPinNaTv("))
            assertTrue("${f.name} usa PinFamilia.confereNaTv", !t.contains("confereNaTv("))
        }
    }

    /**
     * Um contador só para o PIN dos pais (03/12/2026): o player tinha o seu ("player_pin") e a criança ganhava o dobro de
     * palpites. Toda chamada do PinCounter usa Prefs.CONFIG_PIN (direto ou por uma constante igual a ele).
     */
    @Test fun umContadorSoParaOPinDosPais() {
        val area = Regex("PinCounter\\.(?:waitMs|checked|current|read|write)\\(\\s*\\w+\\s*,\\s*([\\w.]+)")
        var achou = 0
        for ((f, t) in codigo()) {
            val apelidos = Regex("const val (\\w+) = [\\w.]*Prefs\\.CONFIG_PIN").findAll(t).map { it.groupValues[1] }.toSet()
            for (m in area.findAll(t)) {
                achou++
                val nome = m.groupValues[1]
                assertTrue("${f.name} conta o PIN em outra área ($nome): use Prefs.CONFIG_PIN", nome.endsWith("Prefs.CONFIG_PIN") || nome in apelidos)
            }
        }
        assertTrue("nenhuma chamada do PinCounter achada? o teste não achou nada", achou >= 5)
    }

    /** O contador anda pelo elapsedRealtime e pela conta de boots: ninguém lê ou grava as preferências dele à mão. */
    @Test fun contadorSoPeloPinCounter() {
        for ((f, t) in codigo()) {
            assertTrue("${f.name} monta TentativasPin.Estado à mão (use PinCounter.read)", !t.contains("TentativasPin.Estado("))
            assertTrue("${f.name} usa a hora da TV no contador (use PinCounter.now)", !Regex("TentativasPin\\.\\w+\\([^)]*System\\.currentTimeMillis").containsMatchIn(t))
        }
    }
}
