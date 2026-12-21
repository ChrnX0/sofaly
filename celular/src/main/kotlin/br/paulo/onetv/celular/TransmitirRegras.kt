package br.paulo.onetv.celular

import br.paulo.tvlauncher.optText
import java.net.URLEncoder
import org.json.JSONObject

/**
 * "Transmitir para outra TV" pelo celular (03/12/2026): o que a TV toca agora (canal ao vivo, rádio) vai para outra TV da casa.
 *
 * Porquê: no sofá o controle é o celular; ir ao painel no navegador só para mandar o canal ao quarto é caminho longo.
 * Para quê: escolher a TV de destino e transmitir (ou parar) a 2 toques do controle, como já se faz no painel web.
 * Como: a TV já responde GET /api/cast/aparelhos (procura 3 s), POST /api/cast/enviar?de=agora&aparelho=<id>,
 * POST /api/cast/parar e GET /api/cast/estado (PanelCast). Aqui só se lê a resposta e se escolhe o texto; o celular nunca
 * escolhe um endereço (só um id que a TV mesma achou). Puro, sem Android (TransmitirRegrasTest). Só em casa: fora dela o
 * relay leva apenas tecla e texto, então a chamada volta "sem TV".
 */
object TransmitirRegras {
    class Aparelho(val id: String, val nome: String, val modelo: String?)

    /** Os aparelhos que a TV achou; sem id ou nome, descarta. Ordem alfabética sem caixa. */
    fun aparelhos(resposta: JSONObject?): List<Aparelho> {
        val a = resposta?.optJSONArray("aparelhos") ?: return emptyList()
        val saida = ArrayList<Aparelho>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optText("id", "")
            val nome = o.optText("nome", "").trim()
            if (id.isEmpty() || nome.isEmpty()) continue
            saida.add(Aparelho(id, nome, o.optText("modelo", "").takeIf { it.isNotEmpty() && it != "null" }))
        }
        return saida.sortedBy { it.nome.lowercase() }
    }

    const val PARAR = "/api/cast/parar"
    const val ESTADO = "/api/cast/estado"
    const val APARELHOS = "/api/cast/aparelhos"

    /** O id vem da lista da TV, mas vai na consulta de um endereço: sempre codificado. */
    fun caminhoEnviar(id: String) = "/api/cast/enviar?de=agora&aparelho=" + URLEncoder.encode(id, "UTF-8")

    enum class Envio { OK, NADA_TOCANDO, PROCURE_DE_NOVO, ENTRAR, SEM_TV, RECUSOU }

    /** O que a TV disse ao pedido de enviar. 400 = o id não está na última procura; 409 = nada toca; 401 = sem sessão. */
    fun envio(codigo: Int): Envio = when (codigo) {
        in 200..299 -> Envio.OK
        409 -> Envio.NADA_TOCANDO
        400 -> Envio.PROCURE_DE_NOVO
        401 -> Envio.ENTRAR
        0, ApiTv.DEMOROU, ApiTv.CERTIFICADO_TROCOU -> Envio.SEM_TV
        else -> Envio.RECUSOU
    }

    enum class Situacao { PARADA, ENVIANDO, TOCANDO, FALHOU, SEM_REDE, NAO_TOCOU, PERDEU, IDENTIDADE, ACABOU, DESCONHECIDA }

    class Estado(val situacao: Situacao, val destino: String?)

    /**
     * O estado que a TV conta. "desconhecido" (o player não respondeu) NUNCA vira "parada": afirmar que parou sem saber foi
     * o defeito do "estado que mente" (Sala 03/12/2026). Resposta ilegível = desconhecida.
     */
    fun estado(resposta: JSONObject?): Estado {
        if (resposta == null) return Estado(Situacao.DESCONHECIDA, null)
        val destino = resposta.optText("destino", "").takeIf { it.isNotEmpty() && it != "null" }
        val transmitindo = if (resposta.isNull("transmitindo")) null else resposta.optBoolean("transmitindo")
        val s = when (resposta.optText("situacao", "")) {
            "desconhecido" -> Situacao.DESCONHECIDA
            "enviando" -> Situacao.ENVIANDO
            "tocando" -> Situacao.TOCANDO
            "falhou" -> Situacao.FALHOU
            "sem_rede" -> Situacao.SEM_REDE
            "nao_tocou" -> Situacao.NAO_TOCOU
            "perdeu" -> Situacao.PERDEU
            "identidade" -> Situacao.IDENTIDADE
            "acabou" -> Situacao.ACABOU
            else -> when (transmitindo) { true -> Situacao.TOCANDO; false -> Situacao.PARADA; null -> Situacao.DESCONHECIDA }
        }
        return Estado(s, destino)
    }

    /** Já acabou de mudar (nada mais a perguntar)? Enviando e desconhecida continuam perguntando. */
    fun definitivo(s: Situacao) = s != Situacao.ENVIANDO && s != Situacao.DESCONHECIDA

    /**
     * Acabou o prazo de perguntas logo depois de enviar e a TV segue sem dizer o estado: não é falha nem "parada", e a
     * tela não pode ficar em branco. Ao só abrir a tela (aposEnviar = false), desconhecida continua sendo "nada a mostrar".
     */
    fun semConfirmacao(s: Situacao, aposEnviar: Boolean) = aposEnviar && s == Situacao.DESCONHECIDA
}
