package br.paulo.tvlauncher.player

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pedido de uma emissora para entrar no catálogo oficial de TV ao vivo (01/12/2026).
 *
 * Porquê: o catálogo só vale com a transmissão que a própria emissora publica; sem registro de QUEM pediu e QUANDO
 * conferimos, não há como provar a origem (e a Play e os detentores de direitos pedem essa prova). Para quê: receber o
 * link oficial por um formulário (o site e o painel), conferir à mão e só então virar [CanalOficial]. Como: o pedido
 * nasce [Estado.PENDENTE]; só vira canal depois de [conferir], que grava a data da conferência. Recusado nunca entra.
 * Nada é cobrado nem destacado (destaque pago fica para depois, com o advogado). Só lógica pura (EnvioEmissoraTest).
 */
data class EnvioEmissora(
    val id: String,
    val nome: String,
    val pais: String,
    val regiao: String = "",
    val url: String,             // transmissão que a emissora diz ser oficial
    val paginaOficial: String,   // página da emissora (prova da origem)
    val contato: String,         // e-mail de quem enviou
    val recebidoEm: String,      // AAAA-MM-DD
    val estado: Estado = Estado.PENDENTE,
    val conferidoEm: String = "",
) {
    enum class Estado { PENDENTE, CONFERIDO, RECUSADO }

    companion object {
        private val DATA = Regex("""\d{4}-\d{2}-\d{2}""")
        private val EMAIL = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")

        /** Motivo de o pedido não servir, ou null se está completo (a conferência de verdade continua sendo humana). */
        fun problema(e: EnvioEmissora): String? = when {
            e.id.isBlank() -> "sem id"
            e.nome.trim().length < 2 -> "nome curto"
            e.pais.length != 2 -> "país deve ter 2 letras"
            !http(e.url) -> "endereço da transmissão deve ser http(s)"
            !http(e.paginaOficial) -> "página oficial deve ser http(s)"
            !EMAIL.matches(e.contato.trim()) -> "contato sem e-mail"
            !DATA.matches(e.recebidoEm) -> "data de recebimento inválida"
            else -> null
        }

        private fun http(u: String) = u.startsWith("http://", true) || u.startsWith("https://", true)

        /** Confere (humano): só um pedido completo e ainda pendente, com data válida. */
        fun conferir(e: EnvioEmissora, hoje: String): EnvioEmissora? =
            if (e.estado == Estado.PENDENTE && problema(e) == null && DATA.matches(hoje)) e.copy(estado = Estado.CONFERIDO, conferidoEm = hoje) else null

        fun recusar(e: EnvioEmissora): EnvioEmissora = e.copy(estado = Estado.RECUSADO, conferidoEm = "")

        /** O canal do catálogo: só de pedido CONFERIDO; guarda quem enviou e a data da conferência. */
        fun paraCatalogo(e: EnvioEmissora): CanalOficial? =
            if (e.estado == Estado.CONFERIDO && DATA.matches(e.conferidoEm) && problema(e) == null)
                CanalOficial(id = e.id, nome = e.nome.trim(), pais = e.pais.lowercase(), regiao = e.regiao.lowercase(), url = e.url.trim(),
                    fonte = e.paginaOficial.trim(), enviadoPor = e.contato.trim(), conferidoEm = e.conferidoEm)
            else null

        fun paraJson(l: List<EnvioEmissora>): String = JSONArray().also { a ->
            l.forEach { e ->
                a.put(JSONObject().put("id", e.id).put("nome", e.nome).put("pais", e.pais).put("regiao", e.regiao).put("url", e.url)
                    .put("pagina", e.paginaOficial).put("contato", e.contato).put("recebido", e.recebidoEm)
                    .put("estado", e.estado.name).put("conferido", e.conferidoEm))
            }
        }.toString()

        fun deJson(texto: String): List<EnvioEmissora> = runCatching {
            val a = JSONArray(texto)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                EnvioEmissora(o.optString("id"), o.optString("nome"), o.optString("pais"), o.optString("regiao"), o.optString("url"),
                    o.optString("pagina"), o.optString("contato"), o.optString("recebido"),
                    runCatching { Estado.valueOf(o.optString("estado")) }.getOrDefault(Estado.PENDENTE), o.optString("conferido"))
            }
        }.getOrDefault(emptyList())
    }
}
