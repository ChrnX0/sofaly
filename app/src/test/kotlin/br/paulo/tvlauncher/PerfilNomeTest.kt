package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.Perfil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nome do perfil (Sala 17/11: aparecia "solbadiali"): limpeza do que vem do painel ou do login Google. */
class PerfilNomeTest {
    @Test fun limpa() {
        assertEquals("Solange", Perfil.limparNome("  Solange "))
        assertEquals("Ana Maria", Perfil.limparNome("Ana \n  Maria"))
        assertEquals("Ana", Perfil.limparNome("A\u0000na"))
        assertNull(Perfil.limparNome("   "))
        assertNull(Perfil.limparNome(null))
        assertEquals(Perfil.MAX_NOME, Perfil.limparNome("x".repeat(80))!!.length)
    }

    @Test fun usuarioContinuaSendoOFallback() = assertEquals("solbadiali", Perfil.usuario("solbadiali@gmail.com"))

    /** Perfis locais (01/12/2026): o nome do registro; sem nome, "Pessoa" (traduzido), nunca o id. */
    @Test fun nomeDoPerfilLocal() {
        val reserva = { "Pessoa" }
        assertEquals("Mãe", Perfil.nomeParaMostrar("Mãe", "p-mae-x7k2", reserva))
        assertEquals("Pessoa", Perfil.nomeParaMostrar(null, "p-mae-x7k2", reserva))
        assertEquals("Pessoa", Perfil.nomeParaMostrar("  ", "p-mae-x7k2", reserva))
        assertEquals("solbadiali", Perfil.nomeParaMostrar(null, "solbadiali@gmail.com", reserva))   // conta Google: como antes
        assertEquals("Sol", Perfil.nomeParaMostrar("Sol", "solbadiali@gmail.com", reserva))
        assertTrue(Perfil.ehLocal("p-mae-x7k2"))
        assertFalse(Perfil.ehLocal("ana@gmail.com"))
    }
}
