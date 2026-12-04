package br.paulo.tvlauncher.relay

/**
 * As duas pontas do pareamento com compromisso antes de revelar (04/12/2026; ver [RelayHouses]). Puro, sem rede nem
 * relógio: o [RelayCasas] cuida de quem escuta, dos prazos e de mandar os bytes; aqui só se decide o que vale.
 *
 *   B (digitou o código):  [LadoB.compromisso]  ->  A
 *   A:                     [LadoA.aoReceberCompromisso] devolve a apresentação dela  ->  B
 *   B:                     [LadoB.aoReceberApresentacao] devolve a dele para revelar  ->  A
 *   A:                     [LadoA.aoReceberRevelacao] confere contra o compromisso
 * Nas duas pontas o resultado traz a outra TV e os 6 números da [RelayHouses.conferenciaV2].
 */
object RelayCompromisso {
    /** O que uma ponta guarda no OK: a outra TV e os números que as duas mostram. */
    class Resultado(val outra: RelayPairing.Pedido, val numeros: String)

    /** B revelou depois de ver a de A: [revelar] são os bytes da apresentação dele, para mandar a A. */
    class Revelacao(val revelar: ByteArray, val resultado: Resultado)

    class LadoB(private val minha: ByteArray) {
        val compromisso: ByteArray = RelayHouses.compromisso(minha)
        private var deA: String? = null
        private var revelou = false

        /** O servidor disse de qual TV é o código (a resposta vem depois de mandar o compromisso). */
        @Synchronized fun esperarDe(id: String) { deA = id }

        /** A apresentação de A chegou ([de] é quem o servidor diz que mandou). Null = não vale; só a primeira vale. */
        @Synchronized fun aoReceberApresentacao(dados: ByteArray, de: String): Revelacao? {
            if (revelou || deA == null || de != deA) return null
            val a = RelayHouses.lerApresentacao(dados, de) ?: return null
            revelou = true
            return Revelacao(minha, Resultado(a, RelayHouses.conferenciaV2(dados, minha)))
        }
    }

    class LadoA(private val minha: ByteArray) {
        private var deB: String? = null
        private var prometido: ByteArray? = null

        /** O compromisso de B chegou. Devolve a apresentação daqui para mandar a B, ou null (mal formado, ou já há um). */
        @Synchronized fun aoReceberCompromisso(dados: ByteArray, de: String): ByteArray? {
            if (prometido != null) return null
            val c = RelayHouses.lerCompromisso(dados) ?: return null
            deB = de; prometido = c
            return minha
        }

        /**
         * B revelou. Só vale de quem se comprometeu e se bate com o compromisso; com qualquer outra coisa a oferta
         * morre (quem pareia tem uma tentativa só: recomeça com código novo).
         */
        @Synchronized fun aoReceberRevelacao(dados: ByteArray, de: String): Resultado? {
            val c = prometido ?: return null
            if (de != deB) return null
            prometido = null
            val b = RelayHouses.lerApresentacao(dados, de) ?: return null
            if (!RelayHouses.confere(c, dados)) return null
            return Resultado(b, RelayHouses.conferenciaV2(minha, dados))
        }
    }
}
