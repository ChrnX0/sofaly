package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Montagem mais rápida da lista guardada da TV ao vivo (15/12/2026): começo do endereço Xtream feito uma vez, stream_id
 * numérico sem URLEncoder, chave do nome sem NFD quando é só ASCII e guia repetido sem chave para id usado por até 2
 * canais. Tudo tem de dar EXATAMENTE o resultado das fórmulas antigas, copiadas aqui como referência.
 */
class MontagemCanaisTest {
    private fun cod(v: String) = URLEncoder.encode(v, "UTF-8")
    private fun urlAntiga(c: Xtream.Conta, id: String, formato: String = "ts") =
        "${c.servidor}/live/${cod(c.usuario)}/${cod(c.senha)}/${cod(id)}.${if (formato == "m3u8") "m3u8" else "ts"}"

    private val ids = listOf("77", "0", "123456789", "abc-DEF_1.2*", "12 3", "a/b", "ç", "x&y", "1+1", "~til", "", "日本", "%41")

    @Test fun enderecoDoCanalIgualAoAntigo() {
        for (conta in listOf(Xtream.Conta("http://p.invalid:8080", "bia&co", "s#n ha%=1"), Xtream.Conta("https://s.invalid", "ana", "123")))
            for (id in ids) for (f in listOf("ts", "m3u8", "mkv")) {
                assertEquals("id [$id] $f", urlAntiga(conta, id, f), Xtream.urlCanal(conta, id, f))
                assertEquals("id [$id] $f pelo começo", urlAntiga(conta, id, f), Xtream.urlCanal(Xtream.prefixoCanal(conta), id, f))
            }
    }

    private fun chaveAntiga(nome: String): String {
        // Cópia da regra de VariantesCanal.chave antes do atalho ASCII: compara pelo caminho público (chave) num nome
        // que força o NFD (com um caractere não ASCII no fim, sem efeito na chave) e no mesmo nome só ASCII.
        return VariantesCanal.chave("$nome ").trim()
    }

    @Test fun chaveAsciiIgualAoCaminhoComNfd() {
        val nomes = listOf("Globo SP HD", "ESPN 2 FHD [Alt]", "  HBO  Family (H265) ", "Disney+ 4K", "Canal 12 | BR", "TNT Séries",
            "A&E", "Discovery H&H SD", "Fox_Sports-2", "CNN.Brasil", "BAND NEWS ¹", "Telecine Pipoca 24h")
        for (n in nomes) {
            val nfd = Normalizer.normalize(n, Normalizer.Form.NFD)
            assertEquals(n, chaveAntiga(n), VariantesCanal.chave(n))
            assertEquals("NFD de [$n]", VariantesCanal.chave(n), VariantesCanal.chave(nfd))
        }
    }

    // Regra antiga do SharedGuideId.clean (antes do atalho por contagem), copiada para comparar.
    private fun cleanAntigo(canais: List<Canal>): List<Canal> {
        val familias = HashMap<String, MutableSet<String>>()
        for (c in canais) if (c.guiaId.isNotEmpty()) familias.getOrPut(c.guiaId) { HashSet() } += VariantesCanal.chave(c.nome)
        val suspeitos = familias.filterValues { it.size > SharedGuideId.MAX_FAMILIES }.keys
        if (suspeitos.isEmpty()) return canais
        val gruposDoDono = HashMap<String, MutableSet<String>>()
        for (c in canais) if (c.guiaId in suspeitos && SharedGuideId.nameMatches(c.guiaId, c.nome))
            gruposDoDono.getOrPut(c.guiaId) { HashSet() } += c.grupo.trim().lowercase()
        return canais.map { c ->
            if (c.guiaId !in suspeitos || SharedGuideId.nameMatches(c.guiaId, c.nome) ||
                gruposDoDono[c.guiaId]?.contains(c.grupo.trim().lowercase()) == true) c
            else c.copy(guiaId = "", droppedGuideId = c.guiaId)
        }
    }

    private fun canal(i: Int, nome: String, guia: String, grupo: String = "G") =
        Canal("x$i", nome, i, grupo, "", "http://v.invalid/$i.ts", guia)

    @Test fun guiaRepetidoIgualAoAntigo() {
        val listas = mutableListOf<List<Canal>>()
        // 1 e 2 famílias (fica), 3+ famílias (suspeito), muitos canais da mesma família (fica), acento, vazio
        listas += listOf(canal(1, "Globo SP HD", "Globo.br"), canal(2, "Globo SP SD", "Globo.br"))
        listas += listOf(canal(1, "Globo SP", "Globo.br"), canal(2, "Globo RJ", "Globo.br"), canal(3, "RBS TV", "Globo.br", "Sul"))
        listas += List(10) { canal(it, "ESPN ${if (it % 2 == 0) "HD" else "SD"}", "ESPN.br") }
        listas += listOf(canal(1, "TV Cultura HD", "TVCultura.br"), canal(2, "Dc Comics 24 Horas", "TVCultura.br", "Maratonas"),
            canal(3, "DC 24 Horas Batman", "TVCultura.br", "Maratonas"), canal(4, "DC 24 Horas Superman", "TVCultura.br", "Maratonas"),
            canal(5, "Ação Séries", "TVCultura.br", "Maratonas"), canal(6, "Acao Series", "", "Maratonas"))
        listas += listOf(canal(1, "Canal A", "12345"), canal(2, "Canal B", "12345"), canal(3, "Canal C", "12345"), canal(4, "Canal D", "12345"))
        // sorteio grande e fixo: nomes de poucas famílias e ids repetidos em quantidades variadas
        val r = java.util.Random(15122026)
        val familias = listOf("Globo", "SBT", "Record", "Band", "TNT", "Séries Ação", "Fox", "HBO", "Telecine")
        listas += List(3_000) { i ->
            val f = familias[r.nextInt(familias.size)]
            canal(i, "$f ${listOf("HD", "SD", "FHD", "4K", "")[r.nextInt(5)]} ${r.nextInt(3)}",
                if (r.nextInt(6) == 0) "" else "${familias[r.nextInt(familias.size)]}.br", "Grupo ${r.nextInt(7)}")
        }
        for ((n, l) in listas.withIndex()) assertEquals("lista $n", cleanAntigo(l), SharedGuideId.clean(l))
    }

    @Test fun montagemMedeEDaOMesmoComOuSemComecoAceito() {
        val guardados = List(50) { i ->
            PlayerDados.CanalGuardado("x${100 + i}", "Canal $i", i + 1, "G", "", "", if (i % 3 == 0) "" else "g$i.br", "", 0, 0, "")
        } + PlayerDados.CanalGuardado("y1", "Sem x", 99, "G", "", "", "", "", 0, 0, "")
        val boa = PlayerDados.criar("b2", "", FonteTv.TIPO_XTREAM, "servidor.invalid:8080", "ana", "s&nh@").getOrThrow()
        val tempos = LongArray(2) { -1 }
        val canais = PlayerDados.canaisDeGuardados(guardados, boa, tempos)
        assertTrue("os dois tempos preenchidos", tempos.all { it >= 0 })
        assertEquals("o id sem x fica de fora", 50, canais.size)
        assertEquals(urlAntiga(boa.xtream!!, "100"), canais[0].url)
        assertEquals("sem tempos, igual", canais, PlayerDados.canaisDeGuardados(guardados, boa))
    }
}
