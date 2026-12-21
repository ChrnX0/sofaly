package br.paulo.tvlauncher.player

/**
 * Guia repetido (03/12/2026): 5 canais DC diferentes ("DC 24 Horas Batman", "... Superman"...) mostravam o mesmo
 * programa infantil, porque o provedor deu a todos o mesmo epg_channel_id / tvg-id (o da TV Cultura). O canal só liga
 * ao guia pelo guiaId exato (Xmltv.lerEmFluxo, GuiaBanco "WHERE canal = ?"), então todos ganhavam a grade daquele id.
 *
 * Regra, por conta (uma lista M3U ou uma conta Xtream), depois dos ids prontos (o id nunca muda aqui: favoritos,
 * bloqueios e recentes seguem valendo):
 * - Um guiaId usado por até [MAX_FAMILIES] famílias de nome (VariantesCanal.chave: "Globo SP HD"/"Globo SP SD" são uma
 *   família só; "Warner" e "Warner +1" são duas) é confiável, como sempre foi.
 * - Usado por 3 ou mais famílias diferentes, é suspeito. Fica com ele:
 *   1. o canal cujo nome casa com o id ("TV Cultura HD" com "TVCultura.br", "Globo RJ" com "Globo.br"), o "dono";
 *   2. o canal no MESMO grupo de um dono (afiliadas regionais costumam morar junto da cabeça de rede: "EPTV Campinas"
 *      em "Abertos" ao lado de "Globo SP"; as maratonas "24 Horas" moram num grupo delas).
 *   Os outros perdem o guiaId e ganham [Canal.droppedGuideId] (o id descartado), que também barra o guia curto do
 *   servidor ([allowsShortGuide]): o painel Xtream resolve get_short_epg pelo mesmo epg_channel_id ruim.
 *
 * Troca consciente (SharedGuideIdTest.afiliadaForaDoGrupoDoDonoPerdeOGuia): afiliada com o id da rede, nome sem a rede
 * e num grupo sem nenhum dono fica sem guia (antes tinha a grade nacional, quase certa). Comparar com o display-name
 * do XMLTV não salvaria esse caso ("TV Globo" também não casa com "RBS TV"), e mostrar o programa errado em 5 canais é
 * pior que não mostrar nenhum. No outro sentido, maratona colocada no mesmo grupo do dono continua com o guia errado.
 */
object SharedGuideId {
    /** Até 2 famílias dividindo um id é normal (par regional, "+1"); 3 ou mais diferentes é id de enfeite. */
    const val MAX_FAMILIES = 2

    /**
     * Versão da regra de [clean]. A cópia binária dos canais guarda com qual versão conferiu que a lista já saiu limpa
     * (CatalogBin.lerCanaisComGuia) e a abertura pula a limpeza só com a versão igual: MUDOU A REGRA, SOBE ESTE NÚMERO.
     */
    const val REGRA = 1

    fun clean(canais: List<Canal>): List<Canal> {
        // Id usado por até MAX_FAMILIES canais não tem como ter mais famílias que isso: nem faz a chave do nome deles
        // (regex por nome; na Sala, 2792 canais, era a maior parte da montagem da lista, 15/12/2026). Mesmo resultado.
        val usos = HashMap<String, Int>()
        for (c in canais) if (c.guiaId.isNotEmpty()) usos[c.guiaId] = (usos[c.guiaId] ?: 0) + 1
        val familias = HashMap<String, MutableSet<String>>()
        for (c in canais) {
            if ((usos[c.guiaId] ?: 0) <= MAX_FAMILIES) continue
            val f = familias.getOrPut(c.guiaId) { HashSet() }
            if (f.size <= MAX_FAMILIES) f += VariantesCanal.chaveGuardada(c.nome)   // já suspeito: o resto não muda nada
        }
        val suspeitos = familias.filterValues { it.size > MAX_FAMILIES }.keys
        if (suspeitos.isEmpty()) return canais
        // Grupos onde mora algum dono de cada id suspeito
        val gruposDoDono = HashMap<String, MutableSet<String>>()
        for (c in canais) if (c.guiaId in suspeitos && nameMatches(c.guiaId, c.nome))
            gruposDoDono.getOrPut(c.guiaId) { HashSet() } += grupo(c.grupo)
        return canais.map { c ->
            if (c.guiaId !in suspeitos || nameMatches(c.guiaId, c.nome) || gruposDoDono[c.guiaId]?.contains(grupo(c.grupo)) == true) c
            else c.copy(guiaId = "", droppedGuideId = c.guiaId)
        }
    }

    /** O guia curto do servidor (get_short_epg) só vale para canal que não perdeu o id por aqui. */
    fun allowsShortGuide(c: Canal): Boolean = c.droppedGuideId.isEmpty()

    /**
     * O nome do canal casa com o id? "TVCultura.br" x "TV Cultura HD" -> "tvcultura" nos dois; "Globo.br" x "Globo RJ"
     * -> "globorj" contém "globo". Id sem letra ("12345") nunca casa: número não diz de quem é.
     */
    fun nameMatches(guiaId: String, nome: String): Boolean {
        val id = GuiaExtra.normalizarNome(guiaId.substringBeforeLast('.').ifEmpty { guiaId })
        val n = GuiaExtra.normalizarNome(nome)
        if (id.length < 3 || n.length < 3 || id.none { it.isLetter() }) return false
        return n.contains(id) || id.contains(n)
    }

    private fun grupo(g: String) = g.trim().lowercase()
}
