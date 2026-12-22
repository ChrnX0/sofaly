package br.paulo.tvlauncher.settings

import android.app.Activity
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.observer.SofyAi
import br.paulo.tvlauncher.observer.SofyAiRules
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
import org.json.JSONObject

/*
 * A IA que a Sofy usa para se consertar, na TV (21/12/2026): provedor, modelo, chave, teto do mês, teste e a IA reserva.
 * Porquê: só o painel tinha. Como: a mesma gravação ([SofyAi.save]); a chave fica cifrada no Keystore, digita-se em
 * bolinhas e nunca volta à tela. Trocar de provedor ou de endereço apaga a chave guardada (regra do SofyAi.save).
 */

private fun Activity.nomeDaIa(p: SofyAiRules.Provider?): String = when (p) {
    null -> getString(R.string.tvp_ia_nenhuma)
    SofyAiRules.Provider.CLAUDE -> "Claude"
    SofyAiRules.Provider.OPENAI -> "OpenAI"
    SofyAiRules.Provider.PERPLEXITY -> "Perplexity"
    SofyAiRules.Provider.GEMINI -> "Gemini"
    SofyAiRules.Provider.GROQ -> "Groq"
    SofyAiRules.Provider.OPENROUTER -> "OpenRouter"
    SofyAiRules.Provider.CUSTOM -> getString(R.string.tvp_ia_local)
}

/** Quem abre pede o PIN antes ([comPinNaTv]). [reserva] = a segunda IA. */
fun Activity.iaDaSofyNaTv(reserva: Boolean = false) {
    val app = applicationContext
    val titulo = getString(if (reserva) R.string.tvp_ia_reserva else R.string.tvp_ia)
    val slot = if (reserva) SofyAi.BACKUP else ""
    foraDaTela({ SofyAi.json(app) }) { lido ->
        val tudo = lido ?: return@foraDaTela
        val d = if (reserva) tudo.optJSONObject("backup") ?: JSONObject() else tudo
        val provedor = SofyAiRules.Provider.of(d.optText("provider"))
        val base = d.optText("base")
        val modelo = d.optText("model")
        val temChave = d.optBoolean("has_key")
        /** [chave] null = fica a que está; "" = apaga. */
        fun gravar(p: SofyAiRules.Provider?, b: String, m: String, chave: String?) = gravarNaTv(titulo, depois = { iaDaSofyNaTv(reserva) }) { c ->
            SofyAi.save(c, p?.code, b, m, chave, slot)
            PainelArmazem.registrar(c, REGISTRO_TV, if (reserva) "IA reserva da Sofy" else "IA da Sofy", p?.code ?: "nenhuma")
            // Chave que o Keystore não guardou não pode passar por gravada.
            if (chave.isNullOrBlank() || SofyAi.json(c).let { if (reserva) it.optJSONObject("backup") else it }?.optBoolean("has_key") == true) null
            else getString(R.string.tvp_nao_gravou)
        }
        val opcoes = ArrayList<OpcaoTv>()
        opcoes += OpcaoTv(getString(R.string.tvp_ia_provedor), nomeDaIa(provedor)) {
            val todos = listOf<SofyAiRules.Provider?>(null) + SofyAiRules.Provider.values()
            Estilo.lista(this, titulo, todos.map { nomeDaIa(it) }, marcadas = listOf(todos.indexOf(provedor)), aoVoltar = { iaDaSofyNaTv(reserva) }) { i ->
                if (todos[i] == provedor) iaDaSofyNaTv(reserva) else gravar(todos[i], "", "", null)
            }
        }
        if (provedor == SofyAiRules.Provider.CUSTOM) opcoes += OpcaoTv(getString(R.string.tvp_endereco), base.ifEmpty { getString(R.string.cl_nao_definido) }) {
            textoNaTv(titulo, getString(R.string.tvp_ia_endereco), base, max = 200, endereco = true) { gravar(provedor, it, modelo, null) }
        }
        if (provedor != null) {
            opcoes += OpcaoTv(getString(R.string.tvp_ia_modelo), modelo.ifEmpty { provedor.model }.ifEmpty { null }) {
                textoNaTv(titulo, getString(R.string.tvp_ia_modelo), modelo, max = 80, endereco = true, vazio = true) { gravar(provedor, base, it, null) }
            }
            opcoes += OpcaoTv(getString(R.string.tvp_ia_chave), getString(if (temChave) R.string.cl_definido else R.string.cl_nao_definido)) {
                textoNaTv(titulo, getString(R.string.tvp_ia_chave), max = 300, senha = true) { gravar(provedor, base, modelo, it) }
            }
            if (temChave) opcoes += OpcaoTv(getString(R.string.tvp_ia_esquecer)) {
                confirmarNaTv(getString(R.string.tvp_ia_esquecer), null, getString(R.string.tvp_esquecer), { iaDaSofyNaTv(reserva) }) { gravar(provedor, base, modelo, "") }
            }
            opcoes += OpcaoTv(getString(R.string.tvp_ia_testar)) {
                AvisoTv.rapido(this, titulo, getString(R.string.extras_aguarde))
                foraDaTela({ SofyAi.test(app, slot) }) { ok ->
                    AvisoTv.rapido(this, titulo, getString(if (ok == true) R.string.tvp_ia_respondeu else R.string.tvp_ia_calada), 8)
                    iaDaSofyNaTv(reserva)
                }
            }
        }
        if (!reserva) {
            // Em centavos, como está guardado: cortar para dólares inteiros fazia US$ 0,50 virar 0, que é "sem teto".
            val teto = Math.round(d.optDouble("budget_usd", 0.0) * 100)
            opcoes += OpcaoTv(getString(R.string.tvp_ia_teto), "US$ ${d.optDouble("month_usd", 0.0)} / " + if (teto > 0) "US$ ${SofyAiRules.usdText(teto)}" else "∞") {
                textoNaTv(titulo, getString(R.string.tvp_ia_teto), SofyAiRules.usdText(teto), max = 9, numero = true, decimal = true) { t ->
                    gravarNaTv(titulo, depois = { iaDaSofyNaTv() }) { c ->
                        val centavos = SofyAiRules.centsFromText(t) ?: return@gravarNaTv getString(R.string.tvp_nao_gravou)
                        SofyAi.setBudgetCents(c, centavos)
                        PainelArmazem.registrar(c, REGISTRO_TV, "IA da Sofy: teto", "US$ $t")
                        null
                    }
                }
            }
            opcoes += OpcaoTv(getString(R.string.tvp_ia_reserva), nomeDaIa(SofyAiRules.Provider.of(tudo.optJSONObject("backup")?.optText("provider")))) { iaDaSofyNaTv(reserva = true) }
        }
        listaNaTv(titulo, opcoes)
    }
}
