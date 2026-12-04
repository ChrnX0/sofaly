package br.paulo.tvlauncher

import br.paulo.tvlauncher.relay.RelayCompromisso
import br.paulo.tvlauncher.relay.RelayCompromisso.LadoA
import br.paulo.tvlauncher.relay.RelayCompromisso.LadoB
import br.paulo.tvlauncher.relay.RelayCrypto
import br.paulo.tvlauncher.relay.RelayHouses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O fluxo do pareamento com compromisso antes de revelar (RelayCasas usa estas duas pontas): B se compromete, A revela,
 * B revela, A confere. Cada teste faz o papel do servidor, que pode trocar, repetir ou inventar bytes no caminho.
 */
class RelayCompromissoTest {
    private class Tv(n: Int) {
        val ed = ByteArray(32) { (n * 7 + it).toByte() }
        val x = ByteArray(32) { (n * 11 + it).toByte() }
        val edPub = RelayCrypto.edPublica(ed)
        val xPub = RelayCrypto.xPublica(x)
        val id = RelayCrypto.idDe(edPub)
        fun apresentacao(nome: String) = RelayHouses.apresentacao(id, edPub, xPub, nome)
    }
    private val a = Tv(1); private val b = Tv(2); private val mallory = Tv(3)

    @Test fun sucessoAsDuasTvsMostramOsMesmosSeisNumeros() {
        val ladoB = LadoB(b.apresentacao("Quarto")).also { it.esperarDe(a.id) }
        val ladoA = LadoA(a.apresentacao("Sala"))
        val deA = ladoA.aoReceberCompromisso(ladoB.compromisso, b.id)
        assertNotNull(deA)
        val rev = ladoB.aoReceberApresentacao(deA!!, a.id)
        assertNotNull(rev)
        val noA = ladoA.aoReceberRevelacao(rev!!.revelar, b.id)
        assertNotNull(noA)
        assertEquals(rev.resultado.numeros, noA!!.numeros)
        assertTrue(Regex("^[0-9]{6}$").matches(noA.numeros))
        assertEquals(b.id, noA.outra.id); assertEquals("Quarto", noA.outra.nome)
        assertEquals(a.id, rev.resultado.outra.id); assertEquals("Sala", rev.resultado.outra.nome)
    }

    @Test fun servidorTrocaAChaveDeAcontecemNumerosDiferentes() {
        // O servidor entrega a B uma apresentação de A feita por ele: B revela normalmente, mas os números não batem.
        val ladoB = LadoB(b.apresentacao("B")).also { it.esperarDe(a.id) }
        val ladoA = LadoA(a.apresentacao("A"))
        ladoA.aoReceberCompromisso(ladoB.compromisso, b.id)
        val falsaDeA = RelayHouses.apresentacao(a.id, a.edPub, mallory.xPub, "A")   // só a chave X trocada
        val rev = ladoB.aoReceberApresentacao(falsaDeA, a.id)!!
        val noA = ladoA.aoReceberRevelacao(rev.revelar, b.id)!!
        assertNotEquals(rev.resultado.numeros, noA.numeros)   // quem confere pelo telefone percebe e cancela
    }

    @Test fun compromissoAdulteradoOuRevelacaoTrocadaNaoPassa() {
        val bytesDeB = b.apresentacao("B")
        // 1) O servidor muda um bit do compromisso: a revelação verdadeira de B não bate mais.
        run {
            val ladoB = LadoB(bytesDeB).also { it.esperarDe(a.id) }
            val ladoA = LadoA(a.apresentacao("A"))
            val adulterado = ladoB.compromisso.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte() }
            ladoA.aoReceberCompromisso(adulterado, b.id)
            val rev = ladoB.aoReceberApresentacao(a.apresentacao("A"), a.id)!!
            assertNull(ladoA.aoReceberRevelacao(rev.revelar, b.id))
        }
        // 2) O servidor, depois de ver a apresentação de A, troca a de B por uma com chave dele (era o ataque de moer
        //    chaves até os números baterem): não bate com o compromisso de antes.
        run {
            val ladoB = LadoB(bytesDeB).also { it.esperarDe(a.id) }
            val ladoA = LadoA(a.apresentacao("A"))
            ladoA.aoReceberCompromisso(ladoB.compromisso, b.id)
            val troca = RelayHouses.apresentacao(b.id, b.edPub, mallory.xPub, "B")
            assertNull(ladoA.aoReceberRevelacao(troca, b.id))
            // e a oferta morreu: nem a revelação verdadeira vale depois (recomeça com código novo)
            assertNull(ladoA.aoReceberRevelacao(bytesDeB, b.id))
        }
        // 3) Nome trocado: a apresentação inteira é que está no compromisso.
        run {
            val ladoB = LadoB(bytesDeB).also { it.esperarDe(a.id) }
            val ladoA = LadoA(a.apresentacao("A"))
            ladoA.aoReceberCompromisso(ladoB.compromisso, b.id)
            assertNull(ladoA.aoReceberRevelacao(b.apresentacao("Outro nome"), b.id))
        }
    }

    @Test fun soVaiAdianteDeQuemEstaNaConversa() {
        val ladoB = LadoB(b.apresentacao("B"))
        val apresA = a.apresentacao("A")
        // B ainda não sabe de quem é o código: nada passa.
        assertNull(ladoB.aoReceberApresentacao(apresA, a.id))
        ladoB.esperarDe(a.id)
        // O servidor diz que a apresentação veio de outra TV (ou mal formada): não vale e B ainda pode receber a certa.
        assertNull(ladoB.aoReceberApresentacao(apresA, mallory.id))
        assertNull(ladoB.aoReceberApresentacao(ByteArray(3), a.id))
        assertNotNull(ladoB.aoReceberApresentacao(apresA, a.id))
        // Só a primeira vale: repetir não faz B revelar duas vezes.
        assertNull(ladoB.aoReceberApresentacao(apresA, a.id))

        val ladoA = LadoA(a.apresentacao("A"))
        assertNull(ladoA.aoReceberRevelacao(b.apresentacao("B"), b.id))              // revelação sem compromisso antes
        assertNull(ladoA.aoReceberCompromisso(b.apresentacao("B"), b.id))            // apresentação no lugar do compromisso
        assertNull(ladoA.aoReceberCompromisso(ByteArray(33) { 3 }.also { it[0] = 2 }, b.id))
        val c = RelayHouses.compromisso(b.apresentacao("B"))
        assertNotNull(ladoA.aoReceberCompromisso(c, b.id))
        assertNull(ladoA.aoReceberCompromisso(RelayHouses.compromisso(mallory.apresentacao("M")), mallory.id))   // segundo compromisso não vale
        assertNull(ladoA.aoReceberRevelacao(b.apresentacao("B"), mallory.id))        // de outro remetente
        assertNotNull(ladoA.aoReceberRevelacao(b.apresentacao("B"), b.id))           // o certo ainda passa
        assertNull(ladoA.aoReceberRevelacao(b.apresentacao("B"), b.id))              // uma vez só
    }
}
