package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.LocalProfiles
import br.paulo.tvlauncher.family.LocalProfiles.Entry
import br.paulo.tvlauncher.family.PerfilDados
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Perfis sem conta Google (plano de 01/12/2026, PR 2): a regra pura de id, lista unida e registro. */
class LocalProfilesTest {
    /** Sorteio previsível: devolve [sufixos] em ordem (e repete o último). */
    private fun sorteio(vararg sufixos: String): () -> String {
        var i = 0
        return { sufixos[minOf(i++, sufixos.size - 1)] }
    }

    /** O id tem de servir igual como chave curta e como id inteiro: passa inalterado pelas duas limpezas. */
    private fun assertIdValido(id: String?) {
        assertNotNull(id); id!!
        assertTrue(id, LocalProfiles.isLocal(id))
        assertEquals(id, PerfilDados.sanitizar(id))
        assertEquals(id, PerfilDados.lerChave(id))
        assertTrue(id, id.length <= LocalProfiles.MAX_ID)
    }

    @Test fun tiraAcentosDoNome() {
        assertEquals("p-mae-x7k2", LocalProfiles.newId("Mãe", emptySet(), sorteio("x7k2")))
        assertEquals("p-joao-0000", LocalProfiles.newId("João", emptySet(), sorteio("0000")))
        assertEquals("p-anamaria-ab12", LocalProfiles.newId("Ana Maria!", emptySet(), sorteio("ab12")))
        assertIdValido(LocalProfiles.newId("Mãe", emptySet(), sorteio("x7k2")))
    }

    @Test fun nomeSoComEmojiOuVazioGanhaSoOSufixo() {
        assertEquals("p-zz99", LocalProfiles.newId("😀🎉", emptySet(), sorteio("zz99")))
        assertEquals("p-a1b2", LocalProfiles.newId("", emptySet(), sorteio("a1b2")))
        assertEquals("p-a1b2", LocalProfiles.newId(null, emptySet(), sorteio("a1b2")))
        assertEquals("p-a1b2", LocalProfiles.newId("   ", emptySet(), sorteio("a1b2")))
        assertIdValido(LocalProfiles.newId("😀", emptySet(), sorteio("zz99")))
    }

    @Test fun nomeComprido() {
        val nome = "Maria".repeat(8)   // 40 caracteres
        val id = LocalProfiles.newId(nome, emptySet(), sorteio("q1w2"))
        assertIdValido(id)
        assertEquals("p-" + "maria".repeat(4) + "-q1w2", id)
        assertTrue(id!!.length <= PerfilDados.MAX_CHAVE)
        assertIdValido(LocalProfiles.newId("é".repeat(200) + "x".repeat(200), emptySet()))   // sorteio de verdade
    }

    @Test fun naoColideComContaGoogleNemComOutroLocal() {
        val ocupadas = setOf(PerfilDados.sanitizar("p-ana-aaaa@gmail.com"), PerfilDados.sanitizar("ana@gmail.com"), "p-ana-bbbb")
        // "ana" (da conta ana@gmail.com) nunca colide: o id local sempre começa com "p-"
        assertEquals("p-ana-cccc", LocalProfiles.newId("Ana", ocupadas, sorteio("aaaa", "bbbb", "cccc")))
    }

    @Test fun desisteDepoisDeCincoColisoes() {
        val ocupadas = setOf("p-bia-aaaa")
        assertNull(LocalProfiles.newId("Bia", ocupadas, sorteio("aaaa")))
        var vezes = 0
        LocalProfiles.newId("Bia", ocupadas) { vezes++; "aaaa" }
        assertEquals(LocalProfiles.TENTATIVAS, vezes)
    }

    @Test fun sorteioInvalidoNaoViraId() {
        assertNull(LocalProfiles.newId("Bia", emptySet(), sorteio("../x")))
        assertNull(LocalProfiles.newId("Bia", emptySet(), sorteio("AB12")))
        assertNull(LocalProfiles.newId("Bia", emptySet(), sorteio("abc")))
        assertEquals("p-bia-ok12", LocalProfiles.newId("Bia", emptySet(), sorteio("a/b1", "ok12")))
    }

    @Test fun sorteioPadraoEhBase36() {
        repeat(50) { assertTrue(Regex("[a-z0-9]{4}").matches(LocalProfiles.randomSuffix())) }
    }

    @Test fun reconheceLocal() {
        assertTrue(LocalProfiles.isLocal("p-ana-x7k2"))
        assertTrue(LocalProfiles.isLocal("p-x7k2"))
        assertFalse(LocalProfiles.isLocal("ana@gmail.com"))
        assertFalse(LocalProfiles.isLocal("p-ana@gmail.com"))
        assertFalse(LocalProfiles.isLocal("ana"))
        assertFalse(LocalProfiles.isLocal("p-"))
        assertFalse(LocalProfiles.isLocal("p-a/b"))
        assertFalse(LocalProfiles.isLocal("p-../x"))
        assertFalse(LocalProfiles.isLocal("p-Ana"))
        assertFalse(LocalProfiles.isLocal("p-" + "a".repeat(40)))
        assertFalse(LocalProfiles.isLocal(""))
        assertFalse(LocalProfiles.isLocal(null))
        // passam pelo lerChave, mas newId nunca gera
        for (id in listOf("p-.", "p-..", "p-_", "p--", "p-ana-x7k", "p-ana-x7k2-", "p-ana.x7k2")) assertFalse(id, LocalProfiles.isLocal(id))
    }

    @Test fun limites() {
        assertTrue(LocalProfiles.canCreate(google = 0, locais = 0))
        assertTrue(LocalProfiles.canCreate(google = 0, locais = LocalProfiles.MAX - 1))
        assertFalse(LocalProfiles.canCreate(google = 0, locais = LocalProfiles.MAX))
        assertTrue(LocalProfiles.canCreate(google = 4, locais = 7))
        assertFalse(LocalProfiles.canCreate(google = 4, locais = 8))
        assertFalse(LocalProfiles.canCreate(google = 5, locais = 7))
        assertFalse(LocalProfiles.canCreate(google = LocalProfiles.MAX_TOTAL, locais = 0))
        // o teto do backup (MAX_TOTAL x arquivos por perfil <= BackupCompleto.MAX_COPIAS_PERFIL) fica em BackupCompletoTiposTest
    }

    @Test fun googlePrimeiroDepoisLocais() {
        val r = LocalProfiles.merge(listOf("ana@gmail.com", "bia@gmail.com"), listOf("p-mae-x7k2", "p-vo-0001"))
        assertEquals(listOf("ana@gmail.com", "bia@gmail.com", "p-mae-x7k2", "p-vo-0001"), r)
        assertEquals("ana@gmail.com", r.first())   // o firstOrNull() das TVs instaladas não muda
        assertEquals(listOf("p-mae-x7k2"), LocalProfiles.merge(emptyList(), listOf("p-mae-x7k2")))
        assertEquals(listOf("ana@gmail.com"), LocalProfiles.merge(listOf("ana@gmail.com"), emptyList()))
    }

    @Test fun localQueColideComContaNovaSaiDaLista() {
        val avisos = ArrayList<String>()
        // a conta p-mae-x7k2@gmail.com entrou depois: a chave curta dela é "p-mae-x7k2", a mesma do local
        val r = LocalProfiles.merge(listOf("P-Mae-X7k2@gmail.com"), listOf("p-mae-x7k2", "p-vo-0001")) { avisos.add(it) }
        assertEquals(listOf("P-Mae-X7k2@gmail.com", "p-vo-0001"), r)
        assertEquals(1, avisos.size)
        assertTrue(avisos[0], "p-mae-x7k2" in avisos[0])
    }

    @Test fun localInvalidoOuRepetidoSaiDaLista() {
        val avisos = ArrayList<String>()
        val r = LocalProfiles.merge(emptyList(), listOf("p-a/b", "ana@x.com", "p-vo-0001", "p-vo-0001")) { avisos.add(it) }
        assertEquals(listOf("p-vo-0001"), r)
        assertEquals(3, avisos.size)
    }

    @Test fun registroIdaEVolta() {
        val perfis = listOf(Entry("p-mae-x7k2", 1764547200000L), Entry("p-zz99", 0L))
        val texto = LocalProfiles.encode(perfis)
        assertEquals("p-mae-x7k2\t1764547200000\np-zz99\t0", texto)
        assertEquals(perfis, LocalProfiles.decode(texto))
        assertEquals(perfis, LocalProfiles.decode("\n$texto\n\n"))   // linhas em branco não estragam
        assertEquals("", LocalProfiles.encode(emptyList()))
        assertEquals(emptyList<Entry>(), LocalProfiles.decode(""))
        assertEquals(emptyList<Entry>(), LocalProfiles.decode(null))
        // encode nunca grava o que o decode recusaria
        assertEquals("p-ok-0001\t5", LocalProfiles.encode(listOf(Entry("../x", 1), Entry("p-ok-0001", 5), Entry("p-neg-0001", -1))))
    }

    @Test fun registroEstragadoViraListaVazia() {
        for (ruim in listOf("p-mae-x7k2", "p-mae-x7k2\tontem", "p-mae-x7k2\t1\textra", "../etc\t1", "ana@gmail.com\t1",
                "p-mae-x7k2\t-5", "p-ok-0001\t1\nlixo", "{\"id\":\"p-mae-x7k2\"}"))
            assertEquals(ruim, emptyList<Entry>(), LocalProfiles.decode(ruim))
    }

    @Test fun registroSemRepetidoENoMaximoMax() {
        assertEquals(listOf(Entry("p-a-0001", 1)), LocalProfiles.decode("p-a-0001\t1\np-a-0001\t2"))
        val muitos = (1..20).joinToString("\n") { "p-a-%04d\t%d".format(it, it) }
        assertEquals(LocalProfiles.MAX, LocalProfiles.decode(muitos).size)
    }
}
