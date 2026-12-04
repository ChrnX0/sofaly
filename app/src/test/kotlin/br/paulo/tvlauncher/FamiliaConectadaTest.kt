package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.FamiliaConectada.Regras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import br.paulo.tvlauncher.family.FamiliaConectada

/** Família conectada (degrau 3): o link, a rota e o limite do dia. */
class FamiliaConectadaTest {
    private val tok = "0123456789abcdef0123456789abcdef"

    @Test fun rotas() {
        assertEquals(tok to "", Regras.rota("/familia/$tok"))
        assertEquals(tok to "", Regras.rota("/familia/$tok/"))
        assertEquals(tok to "recado", Regras.rota("/familia/$tok/recado"))
        assertEquals(tok to "foto", Regras.rota("/familia/$tok/foto"))
        assertNull(Regras.rota("/familia/$tok/apagar"))
        assertNull(Regras.rota("/mcp"))
        assertNull(Regras.rota("/familia"))
    }

    @Test fun tokenConfere() {
        assertTrue(Regras.confere(tok, tok))
        assertFalse(Regras.confere(tok, null))                      // link desligado
        assertFalse(Regras.confere(tok.replace('0', '1'), tok))
        assertFalse(Regras.confere("../../etc", tok))
        assertFalse(Regras.confere(tok.uppercase(), tok.uppercase()))   // só o formato que a TV gera
    }

    @Test fun nomeLimpo() {
        assertEquals("Ana Maria script", Regras.nome("  Ana   Maria <script>"))   // sem < >: vira texto comum na TV
        assertEquals("", Regras.nome(null))
        assertEquals(FamiliaConectada.MAX_NOME, Regras.nome("a".repeat(100)).length)
    }

    @Test fun limiteDoDia() {
        assertEquals(true to 1, Regras.contar("2026-11-16", null, 0))
        assertEquals(false to FamiliaConectada.MAX_POR_DIA, Regras.contar("2026-11-16", "2026-11-16", FamiliaConectada.MAX_POR_DIA))
        assertEquals(true to 1, Regras.contar("2026-11-17", "2026-11-16", FamiliaConectada.MAX_POR_DIA))   // dia novo zera
    }

    @Test fun horarioDeSilencioVai23hAs7h() {
        assertTrue(Regras.silencioso(23)); assertTrue(Regras.silencioso(0)); assertTrue(Regras.silencioso(3)); assertTrue(Regras.silencioso(6))
        assertFalse(Regras.silencioso(7)); assertFalse(Regras.silencioso(12)); assertFalse(Regras.silencioso(22))
    }

    @Test fun validadeDoLink() {
        val dia = 86_400_000L
        assertFalse("sem validade nunca vence", Regras.venceu(1_000, 0, 1_000 + 400 * dia))
        assertFalse("link antigo, sem data de criação, nunca vence", Regras.venceu(0, 7, 1_000 + 400 * dia))
        assertFalse(Regras.venceu(1_000, 7, 1_000 + 7 * dia - 1))
        assertTrue(Regras.venceu(1_000, 7, 1_000 + 7 * dia))
        assertTrue(Regras.venceu(1_000, 30, 1_000 + 31 * dia))
        assertFalse(Regras.venceu(1_000, 30, 1_000 + 29 * dia))
    }

    @Test fun validadeGiraEntreSemLimite7e30() {
        assertEquals(7, Regras.proximaValidade(0))
        assertEquals(30, Regras.proximaValidade(7))
        assertEquals(0, Regras.proximaValidade(30))
        assertEquals(7, Regras.proximaValidade(99))   // valor desconhecido volta ao início da lista
    }
}
