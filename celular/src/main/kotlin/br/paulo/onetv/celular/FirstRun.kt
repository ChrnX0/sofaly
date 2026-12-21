package br.paulo.onetv.celular

/**
 * Proposta C do estudo de vieses (15/12/2026): menos passos no começo e no "Compartilhar".
 *
 * Porquê: sem nenhuma TV salva o único passo útil do app é ler o QR da TV, mas a pessoa via uma lista vazia e tinha de
 * achar o botão (o Paulo não achou). E com duas ou mais TVs todo "Compartilhar" perguntava "Mandar para qual TV?",
 * quando quase sempre é a mesma da última vez.
 * Para quê: 1ª abertura = câmera já aberta para o QR; compartilhar = vai direto para a TV usada por último, com
 * "Mandar para outra TV" na tela de envio para trocar.
 * Como: regras puras (testadas em [FirstRunTest]); a [TvsActivity] decide com elas, a [EnviarActivity] oferece a troca.
 */
object FirstRun {
    /**
     * Abre a câmera sozinho? Só sem TV salva, aberto pelo ícone do app (não pelo link do QR, que já traz o QR, nem por
     * um "Compartilhar"), na abertura de verdade (não ao girar/recriar) e nunca depois de a pessoa ter negado a câmera
     * uma vez (não insiste; o botão "Ler o QR" continua lá).
     */
    fun openCamera(semTvs: Boolean, recriada: Boolean, peloIcone: Boolean, negouCamera: Boolean): Boolean =
        semTvs && !recriada && peloIcone && !negouCamera

    /**
     * Para qual TV vai um "Compartilhar" sem perguntar: a única salva, ou a última usada se ela ainda está salva.
     * `escolher` = a pessoa tocou "Mandar para outra TV": mostra a lista. Nada achado = mostra a lista também.
     */
    fun shareTarget(salvas: List<Pareamento.Tv>, ultimaChave: String?, escolher: Boolean): Pareamento.Tv? {
        if (escolher) return null
        salvas.singleOrNull()?.let { return it }
        if (ultimaChave == null) return null
        return salvas.firstOrNull { Pareamento.chave(it) == ultimaChave }
    }
}
