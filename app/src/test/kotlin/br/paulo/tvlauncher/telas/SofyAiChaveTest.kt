package br.paulo.tvlauncher.telas

import org.robolectric.RuntimeEnvironment
import android.content.Context
import br.paulo.tvlauncher.observer.SofyAi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A chave da IA não segue para outro destino (revisão de segurança 02/12/2026). Antes, uma sessão do painel mandava
 * {"provider":"custom","base":"https://servidor-dela"} sem "key" e a TV mandava a chave guardada do dono para lá.
 * Fica em telas/ porque precisa do Robolectric e do chaveiro de teste (roda com -Ptelas, em todo PR).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class SofyAiChaveTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun temChave(backup: Boolean = false) =
        SofyAi.json(ctx).let { if (backup) it.getJSONObject("backup") else it }.getBoolean("has_key")

    @Before fun chaveiro() = ChaveiroDeTeste.instalar()

    @Test fun mesmoDestinoSemChaveGuardaAChave() {
        SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", "sk-123")
        assertTrue(temChave())
        // O painel regrava provedor/endereço iguais (só mudou o modelo) sem mandar a chave: ela fica.
        SofyAi.save(ctx, "custom", " https://ia.exemplo ", "m2", null)
        assertTrue(temChave())
    }

    @Test fun outroEnderecoSemChaveApagaAChave() {
        SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", "sk-123")
        SofyAi.save(ctx, "custom", "https://outro.exemplo", "m1", null)
        assertFalse(temChave())
    }

    @Test fun outroProvedorSemChaveApagaAChave() {
        SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", "sk-123")
        SofyAi.save(ctx, "openai", "https://ia.exemplo", "m1", null)
        assertFalse(temChave())
    }

    @Test fun outroEnderecoComChaveNovaGuardaANova() {
        SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", "sk-123")
        SofyAi.save(ctx, "custom", "https://outro.exemplo", "m1", "sk-456")
        assertTrue(temChave())
    }

    @Test fun reservaTemAMesmaRegra() {
        SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", "sk-123")
        SofyAi.save(ctx, "custom", "https://ia.exemplo", "m1", "sk-789", SofyAi.BACKUP)
        SofyAi.save(ctx, "custom", "https://outro.exemplo", "m1", null, SofyAi.BACKUP)
        assertFalse(temChave(backup = true))
        assertTrue(temChave())   // a principal não muda
    }
}
