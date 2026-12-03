package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Checklist (itens 241-278, Extras, 03/12/2026), a parte que roda sem a TV: toda chave tem texto na TV (em inglês e em
 * português; sem o texto o app mostraria o NOME da chave, como "HORA_DORMIR"), liga e desliga de verdade na pref, o valor
 * de fábrica é o declarado, e a regra do PIN protege as chaves certas (família: só ao desligar).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class ExtrasChavesTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test fun todaChaveTemTextoEUmTituloQueNaoEOSeuNome() {
        for (k in Extras.Chave.values()) {
            val l = Extras.label(ctx, k)
            assertNotEquals("${k.name} sem string extras_${k.name}", k.name, l)
            assertTrue("${k.name}: texto vazio", Extras.titleAndDetail(l).first.isNotBlank())
        }
    }

    @Test fun valorDeFabricaELigarDesligar() {
        for (k in Extras.Chave.values()) {
            assertEquals("${k.name}: valor de fábrica", k.padrao, Extras.ligado(ctx, k))
            Extras.definir(ctx, k, !k.padrao)
            assertEquals("${k.name}: depois de mudar", !k.padrao, Extras.ligado(ctx, k))
            Extras.definir(ctx, k, k.padrao)
            assertEquals("${k.name}: depois de voltar", k.padrao, Extras.ligado(ctx, k))
        }
    }

    @Test fun pinProtegeAsChavesCertas() {
        for (k in Extras.CHAVES_COM_PIN) {
            assertFalse("${k.name}: sem PIN cadastrado nunca pergunta", Extras.precisaPinNaTv(k, true, temPin = false))
            assertTrue("${k.name}: desligar pede o PIN", Extras.precisaPinNaTv(k, true, temPin = true))
            val ligarPede = Extras.precisaPinNaTv(k, false, temPin = true)
            assertEquals("${k.name}: ligar só pede nas que não são de família", k !in Extras.CHAVES_FAMILIA, ligarPede)
        }
        assertTrue("toda chave de família está sob PIN", Extras.CHAVES_COM_PIN.containsAll(Extras.CHAVES_FAMILIA))
        for (k in Extras.Chave.values().filter { it !in Extras.CHAVES_COM_PIN })
            assertFalse("${k.name}: fora do PIN não pergunta", Extras.precisaPinNaTv(k, true, temPin = true))
    }
}
