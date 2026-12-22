package br.paulo.tvlauncher.player

/**
 * O que estava agendado num canal de uma conta que foi apagada (22/12/2026). Porquê: o lembrete e a gravação guardam o id
 * do canal; sem a conta eles disparavam na hora marcada para um canal que não existe mais. Para quê: se outra conta tem o
 * mesmo canal, o agendamento passa para ela; se não tem, sai. Como: "mesmo canal" é o mesmo nome (sem acento, caixa e
 * espaços sobrando). O resto do id não serve: o número de um canal Xtream se repete entre provedores diferentes.
 * Lógica pura, testada em ContaApagadaTest.
 */
object ContaApagada {
    fun daConta(canalId: String, conta: String) = canalId.startsWith("$conta:")   // PlayerDados.juntar põe a conta na frente

    /** O id do mesmo canal em outra conta, ou null se só a conta apagada o tinha. */
    fun substituto(conta: String, canalNome: String, canais: List<Canal>): String? {
        val nome = IdCanal.normalizar(canalNome)
        if (nome.isEmpty()) return null
        return canais.firstOrNull { !daConta(it.id, conta) && IdCanal.normalizar(it.nome) == nome }?.id
    }

    /**
     * A lista sem os itens da conta que não têm substituto, e com os demais dela apontando para o canal que fica. Um item
     * que passaria a repetir outro já agendado (mesmo canal e início) sai.
     */
    fun <T> mover(lista: List<T>, conta: String, canais: List<Canal>, canalDe: (T) -> String, nomeDe: (T) -> String,
                  inicioDe: (T) -> Long, comCanal: (T, String) -> T): List<T> {
        val ocupados = lista.filterNot { daConta(canalDe(it), conta) }.mapTo(HashSet()) { canalDe(it) to inicioDe(it) }
        return lista.mapNotNull { item ->
            if (!daConta(canalDe(item), conta)) return@mapNotNull item
            val novo = substituto(conta, nomeDe(item), canais) ?: return@mapNotNull null
            if (ocupados.add(novo to inicioDe(item))) comCanal(item, novo) else null
        }
    }
}
