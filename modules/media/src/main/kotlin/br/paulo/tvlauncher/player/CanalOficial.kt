package br.paulo.tvlauncher.player

import java.text.Normalizer

/**
 * Catálogo curado de canais abertos (TV ao vivo grátis, decisão do Paulo em 01/12/2026: "o caminho mais seguro").
 *
 * Porquê: o Sofaly não traz canais de fábrica (o usuário cola a própria lista M3U/Xtream) e o iptv-org mistura canais
 * legais com vazados, risco jurídico nosso se for embutido. Para quê: dar TV ao vivo grátis sem esse risco, só com canais
 * cuja transmissão a própria emissora (ou dono dos direitos) publicou ou enviou pelo formulário do site. Como: cada
 * [CanalOficial] leva quem enviou e quando foi conferido; [paraCanal] vira o mesmo [Canal] das listas do usuário, então
 * o guia, o zapping, os favoritos e o parental já valem. [juntar] põe o catálogo ao lado da lista do usuário sem
 * canal repetido, e [porPais] dá a navegação por país/região (como nas rádios).
 *
 * Só lógica pura (sem Android e sem rede), testada em CanalOficialTest. A lista de fábrica começa VAZIA: cada canal só
 * entra depois de ter os termos da emissora conferidos um por um.
 */
data class CanalOficial(
    val id: String,              // chave estável (ex.: "br-tv-senado"); vira "oficial:<id>" no Canal
    val nome: String,
    val pais: String,            // código ISO 3166-1 alfa-2 em minúsculas ("br")
    val regiao: String = "",     // estado/região, opcional ("sp")
    val url: String,             // transmissão oficial (http/https)
    val logo: String = "",
    val guiaId: String = "",     // tvg-id, para ligar ao guia XMLTV
    val fonte: String,           // página da emissora que publica a transmissão ou aceita o envio
    val enviadoPor: String,      // "equipe" (curadoria nossa) ou o contato de quem enviou pelo formulário
    val conferidoEm: String,     // data da última conferência dos termos, AAAA-MM-DD
)

object CanalOficiais {
    /** Lista de fábrica: vazia até cada canal ter os termos conferidos (ver PR da lista inicial). */
    val DE_FABRICA: List<CanalOficial> = emptyList()

    private val DATA = Regex("""\d{4}-\d{2}-\d{2}""")

    /** Um canal só vale com endereço http(s), fonte, quem enviou e data de conferência no formato certo. */
    fun valido(c: CanalOficial): Boolean =
        c.id.isNotBlank() && c.nome.isNotBlank() && c.pais.length == 2 &&
            ehHttp(c.url) && ehHttp(c.fonte) && c.enviadoPor.isNotBlank() && DATA.matches(c.conferidoEm)

    /** Do catálogo, só os válidos e sem id repetido (o primeiro vence). */
    fun limpar(lista: List<CanalOficial>): List<CanalOficial> =
        lista.filter(::valido).distinctBy { it.id }

    /** Só os países escolhidos ("br", "pt"...); conjunto vazio = todos (a pessoa ainda não escolheu nenhum). */
    fun dosPaises(lista: List<CanalOficial>, paises: Set<String>): List<CanalOficial> {
        if (paises.isEmpty()) return lista
        val p = paises.map { it.trim().lowercase() }.toSet()
        return lista.filter { it.pais.lowercase() in p }
    }

    /** O mesmo canal das listas do usuário: o resto do player não precisa saber que ele é do catálogo. */
    fun paraCanal(c: CanalOficial, numero: Int): Canal = Canal(
        id = "oficial:" + c.id,
        nome = c.nome,
        numero = numero,
        grupo = c.pais.uppercase() + if (c.regiao.isNotBlank()) " · " + c.regiao.uppercase() else "",
        logo = c.logo,
        url = c.url,
        guiaId = c.guiaId,
    )

    /** País (código em minúsculas) -> canais, países em ordem alfabética e canais pelo nome. */
    fun porPais(lista: List<CanalOficial>): Map<String, List<CanalOficial>> =
        limpar(lista).groupBy { it.pais.lowercase() }.toSortedMap()
            .mapValues { (_, v) -> v.sortedBy { normalizar(it.nome) } }

    /**
     * Catálogo ao lado da lista do usuário. Canal do catálogo que o usuário já tem (mesmo guiaId, ou mesmo nome sem
     * acento e maiúscula) não aparece duas vezes: vale o do usuário. Os do catálogo vêm depois, numerados em seguida.
     */
    fun juntar(doUsuario: List<Canal>, catalogo: List<CanalOficial>): List<Canal> {
        // Sem catálogo (a lista de fábrica começa vazia): nada a juntar. Antes normalizava os nomes das 2.779 canais do
        // usuário à toa (Normalizer + Regex novo a cada nome): 830 ms na Sala 32 bits (#1595).
        if (catalogo.isEmpty()) return doUsuario
        val guias = doUsuario.mapNotNull { it.guiaId.takeIf(String::isNotBlank) }.toSet()
        val nomes = doUsuario.map { normalizar(it.nome) }.toSet()
        var numero = (doUsuario.maxOfOrNull { it.numero } ?: 0)
        val novos = limpar(catalogo).filter { c ->
            (c.guiaId.isBlank() || c.guiaId !in guias) && normalizar(c.nome) !in nomes
        }.map { paraCanal(it, ++numero) }
        return doUsuario + novos
    }

    private fun ehHttp(u: String) = u.startsWith("http://", true) || u.startsWith("https://", true)

    private val MARCAS = Regex("\\p{Mn}+")

    private fun normalizar(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARCAS, "").lowercase().trim()
}
