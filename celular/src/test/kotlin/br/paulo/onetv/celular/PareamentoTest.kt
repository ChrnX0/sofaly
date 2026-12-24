package br.paulo.onetv.celular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PareamentoTest {
    /**
     * "Digitar o endereço": só um IPv4 escrito certo é de casa. "10.x.1.2.3" e "10.999.1.1" passavam, e em "010.1.2.3" o
     * WebView lê o 010 como octal: abria 8.1.2.3, um endereço público, por http dentro do app (24/12/2026).
     */
    @Test fun privadoExigeUmIpv4Certo() {
        listOf("10.0.0.5", "172.16.0.1", "172.31.255.254", "192.168.1.20").forEach { assertTrue(it, Pareamento.privado(it)) }
        listOf("010.1.2.3", "10.999.1.1", "10.x.1.2.3", "10.1.2.3.", "192.168.01.20", "192.168.1.-1", " 10.0.0.5", "8.8.8.8", "172.32.0.1", "")
            .forEach { assertFalse(it, Pareamento.privado(it)) }
    }

    private val cod = "0123456789abcdef0123456789abcdef0123456789abcdef"
    private val fp = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun `le o QR completo da TV`() {
        val l = Pareamento.ler("http://192.168.1.50:8080/#qr=$cod&ir=controle&fp=$fp&ts=onetv-sala.tail1.ts.net")!!
        assertEquals("192.168.1.50", l.ip); assertEquals(cod, l.codigo); assertFalse(l.primeira)
        assertEquals(fp, l.fp); assertEquals("onetv-sala.tail1.ts.net", l.ts); assertEquals("controle", l.ir)
        assertEquals("#qr=$cod&ir=controle", Pareamento.fragmento(l))   // fp/ts não vão para o painel
    }

    @Test fun `QR da primeira configuracao`() {
        val l = Pareamento.ler("http://10.0.0.7:8080/#primeira=$cod")!!
        assertTrue(l.primeira); assertEquals("", l.fp); assertEquals("#primeira=$cod", Pareamento.fragmento(l))
    }

    @Test fun `recusa QR que nao e da TV`() {
        assertNull(Pareamento.ler("http://8.8.8.8:8080/#qr=$cod"))            // IP público
        assertNull(Pareamento.ler("http://010.1.2.3:8080/#qr=$cod"))          // octal: o WebView abriria 8.1.2.3
        assertNull(Pareamento.ler("http://10.01.2.3:8080/#qr=$cod"))
        assertNull(Pareamento.ler("https://192.168.1.50:8080/#qr=$cod"))      // não é o QR da TV
        assertNull(Pareamento.ler("http://192.168.1.50:80/#qr=$cod"))         // porta errada
        assertNull(Pareamento.ler("http://192.168.1.50:8080/#qr=123"))        // código curto
        assertNull(Pareamento.ler("http://evil.com@192.168.1.50:8080/#qr=$cod"))
        assertNull(Pareamento.ler(null))
    }

    @Test fun `campos estranhos sao ignorados, nao aceitos`() {
        val l = Pareamento.ler("http://192.168.1.50:8080/#qr=$cod&fp=xyz&ts=evil.com")!!
        assertEquals("", l.fp); assertEquals("", l.ts)
    }

    @Test fun `enderecos de casa e de fora`() {
        assertEquals("https://192.168.1.50:8444/", Pareamento.enderecoCasa(Pareamento.Tv("TV", "192.168.1.50", fp)))
        assertEquals("http://192.168.1.50:8080/", Pareamento.enderecoCasa(Pareamento.Tv("TV", "192.168.1.50")))
        assertNull(Pareamento.enderecoFora(Pareamento.Tv("TV", "192.168.1.50")))
        assertEquals("https://a.b.ts.net:8443/", Pareamento.enderecoFora(Pareamento.Tv("TV", "1.2.3.4", ts = "a.b.ts.net")))
    }

    @Test fun `so os enderecos que a TV serve ficam no app`() {
        val par = Pareamento.Tv("TV", "192.168.1.50", fp, ts = "a.b.ts.net")
        val achada = Pareamento.Tv("TV", "192.168.1.50")
        assertTrue(Pareamento.daTv(par, "https", "192.168.1.50", 8444))
        assertTrue(Pareamento.daTv(par, "http", "192.168.1.50", 8080))
        assertTrue(Pareamento.daTv(par, "https", "a.b.ts.net", 8443))
        assertFalse(Pareamento.daTv(par, "http", "192.168.1.50", 9000))      // outro programa no mesmo IP
        assertFalse(Pareamento.daTv(par, "http", "a.b.ts.net", 8443))
        assertFalse(Pareamento.daTv(achada, "https", "192.168.1.50", 8444))  // sem certificado fixado
        assertFalse(Pareamento.daTv(par, "https", "192.168.1.51", 8444))
    }

    @Test fun `confere so o certificado lido no QR`() {
        val tv = Pareamento.Tv("TV", "192.168.1.50", fp)
        assertTrue(Pareamento.confere(tv, "abc".toByteArray()))
        assertFalse(Pareamento.confere(tv, "abd".toByteArray()))
        assertFalse(Pareamento.confere(tv, null))
        assertFalse(Pareamento.confere(Pareamento.Tv("TV", "192.168.1.50"), "abc".toByteArray()))  // sem fp, nunca
    }

    @Test fun `lista guarda a mais recente no topo, sem repetir e no maximo 8`() {
        var l = emptyList<Pareamento.Tv>()
        for (i in 1..10) l = Pareamento.guardar(l, Pareamento.Tv("TV$i", "192.168.1.$i"))
        assertEquals(8, l.size); assertEquals("TV10", l[0].nome)
        l = Pareamento.guardar(l, Pareamento.Tv("Nova", "192.168.1.5"))
        assertEquals(1, l.count { it.ip == "192.168.1.5" }); assertEquals("Nova", l[0].nome)
        assertEquals(l, Pareamento.deJson(Pareamento.paraJson(l)))
        assertEquals(emptyList<Pareamento.Tv>(), Pareamento.deJson("lixo"))
    }

    @Test fun `varias casas - mesmo IP em casas diferentes sao duas TVs`() {
        val sala = Pareamento.Tv("Sala", "192.168.1.50")
        val praia = Pareamento.Tv("Praia", "192.168.1.50", casa = "Praia")
        var l = Pareamento.guardar(Pareamento.guardar(emptyList(), sala), praia)
        assertEquals(2, l.size)
        assertEquals(listOf("Praia", ""), Pareamento.casas(l))
        assertEquals(2, Pareamento.porCasa(l).size)
        assertTrue(Pareamento.chave(sala) != Pareamento.chave(praia))
        // A mesma TV (nome no Tailscale) lida de novo em outro IP é atualizada, não duplicada.
        val a = Pareamento.Tv("Sala", "192.168.1.50", ts = "onetv-sala.tail1.ts.net")
        l = Pareamento.guardar(Pareamento.guardar(emptyList(), a), a.copy(ip = "192.168.0.9"))
        assertEquals(1, l.size); assertEquals("192.168.0.9", l[0].ip)
        assertEquals(l, Pareamento.deJson(Pareamento.paraJson(l)))
        assertEquals("Casa da mãe", Pareamento.nomeCasa("  Casa   da mãe <>"))
        assertEquals("Praia", Pareamento.deJson(Pareamento.paraJson(listOf(praia)))[0].casa)
    }

    // Caça 02/12/2026: a TV que seguia para um IP novo apagava a outra TV, sem id, que tinha usado aquele IP.
    @Test fun `TV com id nao apaga a TV sem id que usava o mesmo IP`() {
        val velha = Pareamento.Tv("Quarto", "192.168.1.77")
        val sala = Pareamento.Tv("Sala", "192.168.1.77", fp = "f".repeat(64), id = "1a2b3c4d")
        assertFalse(Pareamento.mesma(velha, sala))
        assertEquals(2, Pareamento.guardar(listOf(velha), sala).size)
        assertTrue(Pareamento.mesma(velha, velha.copy(nome = "Outro")))   // as duas sem id: pelo IP na casa
    }

    // Caça 02/12/2026: o QR lido de novo traz id e nome no Tailscale para uma TV salva só pelo IP.
    @Test fun `QR novo substitui a entrada antiga e leva as chaves dela`() {
        val velha = Pareamento.Tv("Sala", "192.168.1.50", fp = "f".repeat(64))
        val outra = Pareamento.Tv("Quarto", "192.168.1.60", fp = "e".repeat(64))
        val nova = velha.copy(ts = "onetv-sala.tail1.ts.net", id = "1a2b3c4d")
        val l = Pareamento.guardar(listOf(velha, outra), nova, antiga = velha)
        assertEquals(listOf(nova, outra), l)
        assertEquals(listOf("ip:|192.168.1.50"), Pareamento.chavesParaMover(listOf(velha, outra), nova, velha))
        // Pareada com id, depois ligou o túnel: "id:" vira "ts:" pela própria Pareamento.mesma.
        val comId = velha.copy(id = "1a2b3c4d")
        assertEquals(listOf("id:1a2b3c4d"), Pareamento.chavesParaMover(listOf(comId), nova))
        // Outro certificado: nada passa (a chave de aparelho nunca vai para quem tem outro certificado).
        assertEquals(emptyList<String>(), Pareamento.chavesParaMover(listOf(comId), nova.copy(fp = "d".repeat(64))))
        // Mesma chave: nada a mover.
        assertEquals(emptyList<String>(), Pareamento.chavesParaMover(listOf(nova), nova.copy(ip = "192.168.1.9")))
    }

    // Revisor 02/12/2026: com várias casas, o QR lido de novo (agora com id) duplicava a TV salva só pelo IP.
    @Test fun `QR de novo com varias casas acha a TV sem id na casa escolhida`() {
        val f = "f".repeat(64)
        val sala = Pareamento.Tv("Sala", "192.168.1.50", fp = f)
        val praia = Pareamento.Tv("Praia", "192.168.1.50", fp = "e".repeat(64), casa = "Praia")
        val salvas = listOf(sala, praia)
        val antiga = Pareamento.semIdNaCasa(salvas, "192.168.1.50", "")
        assertEquals(sala, antiga)
        assertFalse(Pareamento.certificadoMudou(antiga!!, f))
        val nova = sala.copy(id = "1a2b3c4d", ts = "onetv-sala.tail1.ts.net")
        val l = Pareamento.guardar(salvas, nova, antiga)
        assertEquals("sem duplicar, e a TV da outra casa fica", listOf(nova, praia), l)
        assertEquals(listOf("ip:|192.168.1.50"), Pareamento.chavesParaMover(salvas, nova, antiga))
        // Sem certificado salvo: é ela (nada a comparar), mas nenhuma chave passa.
        val semFp = sala.copy(fp = "")
        assertEquals(semFp, Pareamento.semIdNaCasa(listOf(semFp, praia), "192.168.1.50", ""))
        assertFalse(Pareamento.certificadoMudou(semFp, f))
        assertEquals(emptyList<String>(), Pareamento.chavesParaMover(listOf(semFp, praia), nova, semFp))
        // Cada casa tem a sua: a escolhida decide, e uma casa sem TV naquele IP não acha nada.
        assertEquals(praia, Pareamento.semIdNaCasa(salvas, "192.168.1.50", "Praia"))
        assertNull(Pareamento.semIdNaCasa(salvas, "192.168.1.50", "Casa da mãe"))
        // Já com id, ou duas sem id no mesmo IP da casa: nunca adivinha.
        assertNull(Pareamento.semIdNaCasa(listOf(sala.copy(id = "99999999"), praia), "192.168.1.50", ""))
        assertNull(Pareamento.semIdNaCasa(listOf(sala.copy(ts = "onetv-sala.tail1.ts.net"), praia), "192.168.1.50", ""))
        assertNull(Pareamento.semIdNaCasa(listOf(sala, sala.copy(nome = "Quarto", fp = ""), praia), "192.168.1.50", ""))
        // Sem a antiga (o defeito): a mesma TV ficava duas vezes.
        assertEquals(3, Pareamento.guardar(salvas, nova).size)
    }

    // Revisor 02/12/2026: mesma casa e IP, mas a TV renovou o certificado. A velha (presa ao certificado morto) é
    // esquecida, não herdada, e a lista fica só com a nova; antes ficavam duas entradas da mesma TV.
    @Test fun `QR de novo com certificado novo esquece a TV sem id e nao duplica`() {
        val a = "a".repeat(64); val b = "b".repeat(64)
        val sala = Pareamento.Tv("Sala", "192.168.1.50", fp = a)
        val praia = Pareamento.Tv("Praia", "192.168.1.50", fp = "e".repeat(64), casa = "Praia")
        val salvas = listOf(sala, praia)
        val achada = Pareamento.semIdNaCasa(salvas, "192.168.1.50", "")
        assertEquals("achada mesmo com outro certificado", sala, achada)
        assertTrue(Pareamento.certificadoMudou(achada!!, b))
        // O que Tvs.esquecer faz com a lista, e depois Tvs.guardar sem antiga (nada herdado: nem id, nem ts, nem chaves).
        val semElas = salvas.filter { !Pareamento.mesma(it, achada) }
        assertEquals(listOf(praia), semElas)
        val nova = Pareamento.Tv(achada.nome, "192.168.1.50", fp = b, id = "1a2b3c4d")
        assertEquals("só a nova, e a TV da outra casa fica", listOf(nova, praia), Pareamento.guardar(semElas, nova, null))
        assertEquals(emptyList<String>(), Pareamento.chavesParaMover(semElas, nova, null))
        // Sem esquecer (o defeito): a mesma TV ficava duas vezes, a velha com o certificado morto.
        assertEquals(3, Pareamento.guardar(salvas, nova, null).size)
        // Mesmo certificado, ou um dos lados sem certificado: não é troca.
        assertFalse(Pareamento.certificadoMudou(achada, a))
        assertFalse(Pareamento.certificadoMudou(achada, ""))
        assertFalse(Pareamento.certificadoMudou(achada.copy(fp = ""), b))
    }

    // Caça 02/12/2026: a TV nova da rede sumia da lista quando outra casa tinha uma TV naquele IP.
    @Test fun `TV anunciada ja salva pelo id, nao pelo IP de outra casa`() {
        val praia = Pareamento.Tv("Praia", "192.168.1.50", fp = "f".repeat(64), id = "99999999", casa = "Praia")
        val sala = Pareamento.Tv("Sala", "192.168.0.10", id = "1a2b3c4d")
        assertFalse(Pareamento.jaSalva(listOf(praia, sala), "192.168.1.50", "12345678"))
        assertTrue(Pareamento.jaSalva(listOf(praia, sala), "192.168.1.51", "99999999"))
        assertTrue("anúncio sem id: pelo IP", Pareamento.jaSalva(listOf(praia, sala), "192.168.1.50", ""))
        // Uma casa só e a salva sem id (pareada antes do id): o IP basta.
        assertTrue(Pareamento.jaSalva(listOf(Pareamento.Tv("Sala", "192.168.1.50")), "192.168.1.50", "12345678"))
        // Checklist 403: mesmo id sem certificado fixado em outro IP não segue (seguir), então a do IP novo aparece.
        val semFp = Pareamento.Tv("Sala", "192.168.1.50", id = "12345678")
        assertFalse(Pareamento.jaSalva(listOf(semFp), "192.168.1.60", "12345678"))
        assertTrue(Pareamento.jaSalva(listOf(semFp), "192.168.1.50", "12345678"))
    }

    @Test fun `volume do celular vira tecla da TV`() {
        assertEquals("volume+", Pareamento.teclaDoVolume(true)); assertEquals("volume-", Pareamento.teclaDoVolume(false))
    }

    // Item 8 (Brainstorm 26/11): a TV que muda de IP é achada pelo id do mDNS, só se o certificado estiver fixado.
    @Test fun `QR traz o id da TV`() {
        val cod = "a".repeat(48)
        assertEquals("1a2b3c4d", Pareamento.ler("http://192.168.1.50:8080/#qr=$cod&id=1A2B3C4D")!!.id)
        assertEquals("", Pareamento.ler("http://192.168.1.50:8080/#qr=$cod&id=xyz")!!.id)
    }

    @Test fun `TV com certificado fixado segue para o IP novo`() {
        val tv = Pareamento.Tv("Sala", "192.168.1.50", fp = "f".repeat(64), id = "1a2b3c4d")
        assertEquals("192.168.1.77", Pareamento.seguir(listOf(tv), "1a2b3c4d", "192.168.1.77")!!.ip)
        assertNull(Pareamento.seguir(listOf(tv), "1a2b3c4d", "192.168.1.50"))     // mesmo IP: nada muda
        assertNull(Pareamento.seguir(listOf(tv), "99999999", "192.168.1.77"))     // outra TV
        assertNull(Pareamento.seguir(listOf(tv), "1a2b3c4d", "8.8.8.8"))          // IP público nunca
        assertNull(Pareamento.seguir(listOf(tv.copy(fp = "")), "1a2b3c4d", "192.168.1.77"))   // sem certificado: o IP é a prova
    }

    // Caça 27/11: a TV pareada pelo QR ficava "TV" (o mDNS não tinha achado antes) e a achada mostrava o id no nome.
    @Test fun `nome anunciado sem o id e sem o (2) do Android`() {
        assertEquals("Sala de estar", Pareamento.nomeAnunciado("Sala de estar 1a2b3c4d", null, "1a2b3c4d"))
        assertEquals("Sala de estar", Pareamento.nomeAnunciado("Sala de estar 1a2b3c4d (2)", null, "1a2b3c4d"))
        assertEquals("Quarto", Pareamento.nomeAnunciado("Sala 1a2b3c4d", "Quarto", "1a2b3c4d"))   // o TXT ganha
        assertEquals("TV velha", Pareamento.nomeAnunciado("TV velha", null, ""))
        assertEquals("", Pareamento.nomeAnunciado(null, " \n ", ""))
    }

    @Test fun `nome limpo tira controle, junta espacos e corta em 40`() {
        assertEquals("Sala de estar", Pareamento.nomeLimpo("  Sala\u0000 de\t\testar \n"))
        assertEquals(40, Pareamento.nomeLimpo("x".repeat(80)).length)
        assertEquals("", Pareamento.nomeLimpo(null))
    }

    @Test fun `renomear troca so a mesma TV, no mesmo lugar`() {
        val a = Pareamento.Tv("TV", "192.168.1.153", fp, id = "1a2b3c4d")
        val b = Pareamento.Tv("Quarto", "192.168.1.60", fp, id = "99999999")
        val nova = Pareamento.renomear(listOf(b, a), a, "Sala de estar")!!
        assertEquals(listOf("Quarto", "Sala de estar"), nova.map { it.nome })   // ordem mantida
        assertEquals(a.copy(nome = "Sala de estar"), nova[1])                    // só o nome muda
        assertNull(Pareamento.renomear(nova, a, "Sala de estar"))                // já igual: nada a gravar
        assertNull(Pareamento.renomear(nova, a, "  "))                           // vazio nunca apaga o nome
        assertNull(Pareamento.renomear(listOf(b), a, "Sala"))                    // TV não salva
    }

    @Test fun `QR de outra TV no mesmo IP nao e a TV salva`() {
        val casa = Pareamento.Tv("Sala", "192.168.1.50", "a".repeat(64), "", "aaaa0001", "")
        fun lido(id: String, ts: String = "") = Pareamento.Lido("192.168.1.50", "0".repeat(48), false, "b".repeat(64), ts, "", id)
        assertNull(Pareamento.antigaDoQr(listOf(casa), lido("cccc0003")))                 // outro id: TV da casa dos pais
        assertEquals(casa, Pareamento.antigaDoQr(listOf(casa), lido("aaaa0001")))          // mesmo id
        assertEquals(casa, Pareamento.antigaDoQr(listOf(casa), lido("")))                  // QR sem id: só o IP diz
        val semId = casa.copy(id = "")
        assertEquals(semId, Pareamento.antigaDoQr(listOf(semId), lido("cccc0003")))       // salva sem id: o IP diz
        val comTs = casa.copy(id = "", ts = "onetv-sala.tail1.ts.net")
        assertNull(Pareamento.antigaDoQr(listOf(comTs), lido("", "onetv-pais.tail2.ts.net")))
        // Duas casas: o IP sozinho nunca decide.
        assertNull(Pareamento.antigaDoQr(listOf(semId, semId.copy(ip = "192.168.0.9", casa = "Praia")), lido("")))
    }

    @Test fun `nome digitado de casa vira a casa que ja existe`() {
        val casas = listOf("", "Casa da Praia")
        assertEquals("Casa da Praia", Pareamento.casaDigitada("  casa   DA praia ", casas, "Casa"))
        assertEquals("", Pareamento.casaDigitada("casa", casas, "Casa"))                    // o nome da casa sem nome
        assertEquals("", Pareamento.casaDigitada(" !! ", casas, "Casa"))
        assertEquals("Pais", Pareamento.casaDigitada("Pais", casas, "Casa"))
        assertEquals("Casa", Pareamento.casaDigitada("Casa", listOf("", "Casa"), "Casa"))   // já existe uma "Casa" salva
    }

    @Test fun linkQueNaoEDaTvSoAbreNoNavegador() {
        assertTrue(Pareamento.abreFora("https"))
        assertTrue(Pareamento.abreFora("http"))
        for (e in listOf("tel", "sms", "intent", "market", "file", "content", "javascript", "", null)) assertFalse("esquema $e", Pareamento.abreFora(e))
    }

    /** Viés 11/12/2026: o QR comum abre o controle; a 1ª configuração, um "ir" para uma aba e o QR sem certificado ficam no painel. */
    @Test
    fun qrComumAbreOControle() {
        val c = "0".repeat(48); val fp = "b".repeat(64)
        assertTrue(Pareamento.controleAposQr(Pareamento.Lido("192.168.1.50", c, false, fp, "", "")))
        assertFalse(Pareamento.controleAposQr(Pareamento.Lido("192.168.1.50", c, true, fp, "", "")))
        assertFalse(Pareamento.controleAposQr(Pareamento.Lido("192.168.1.50", c, false, fp, "", "extras.cartaoCasa")))
        assertFalse(Pareamento.controleAposQr(Pareamento.Lido("192.168.1.50", c, false, "", "", "")))
        // O que a TV mostra hoje: o QR de "Entrar pelo celular" lido pelo app chega aqui com o certificado.
        val lido = Pareamento.ler("http://192.168.1.50:8080/#qr=$c&fp=$fp")
        assertTrue(lido != null && Pareamento.controleAposQr(lido))
    }
}
