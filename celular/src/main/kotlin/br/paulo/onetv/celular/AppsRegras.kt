package br.paulo.onetv.celular

import br.paulo.tvlauncher.optText
import java.text.Normalizer
import org.json.JSONObject

/**
 * Lista de apps para abrir da TV pelo celular (02/12/2026, comparação com o app do Google TV, que tem "Apps").
 *
 * Porquê: para abrir a Netflix era preciso entrar no painel completo, achar Apps e rolar a lista inteira (centenas de
 * pacotes, com os do sistema). Para quê: uma lista curta, só com o que se abre, com busca, a 1 toque do controle.
 * Como: a TV já responde GET /api/apps (PainelApps.listar) e POST /api/apps/<pacote>/abrir; aqui só se escolhe o que
 * mostrar e se ordena. Puro, sem Android (AppsRegrasTest). Só em casa: fora dela o relay leva apenas tecla e texto.
 */
object AppsRegras {
    class App(val pacote: String, val nome: String)

    /** Só o que abre: abrível, não oculto, não desativado, com nome. Ordem alfabética sem acento nem caixa. */
    fun lista(resposta: JSONObject?): List<App> {
        val a = resposta?.optJSONArray("apps") ?: return emptyList()
        val saida = ArrayList<App>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (!o.optBoolean("abrivel", false) || o.optBoolean("oculto", false) || o.optBoolean("desativado", false)) continue
            val pacote = o.optText("pacote", "")
            if (pacote.isEmpty() || !pacoteValido(pacote)) continue
            val nome = o.optText("nome", "").trim().ifEmpty { pacote }
            saida.add(App(pacote, nome))
        }
        return saida.sortedWith(compareBy({ chave(it.nome) }, { it.pacote }))
    }

    /** O que a TV aceita em /api/apps/<pacote>/ (PainelSeguranca.pacoteValido): letras, números, ponto e sublinhado. */
    fun pacoteValido(p: String) = p.length <= 200 && Regex("[A-Za-z0-9_.]+").matches(p)

    /** Busca por parte do nome, sem acento nem caixa. Texto vazio = todos. */
    fun buscar(todos: List<App>, texto: String): List<App> {
        val q = chave(texto)
        return if (q.isEmpty()) todos else todos.filter { q in chave(it.nome) }
    }

    private fun chave(s: String) = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
}
