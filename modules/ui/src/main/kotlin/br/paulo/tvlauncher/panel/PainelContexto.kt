package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingIsland
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Agora na TV" do painel com a mesma fila da ilha (Paulo gostou da ilha no descanso; 03/12/2026).
 *
 * Porquê: quem está no celular vê só o app aberto na TV; o compromisso das 15:00, o despertador e o recado da família
 * ficavam só na tela. Para quê: o Início do painel mostra, sob "o que está na TV", as mesmas linhas que a ilha mostraria
 * (mesma ordem e mesmas janelas de tempo, [BarraIlha.fila]), então TV, descanso e celular nunca discordam.
 * Como: [SleepingIsland.ler] monta o estado (os mesmos dados do descanso) e [BarraIlha.fila] decide o que entra; aqui só
 * vira JSON. Só leitura: não muda nada na TV. Os textos já vêm traduzidos pela TV, então o painel não precisa de linha nova
 * nas 26 línguas.
 */
object PainelContexto {
    /** Pura (PainelContextoTest): a fila vira {"itens":[{tipo, texto, atencao, tocando}]}. */
    fun json(fila: List<BarraIlha.Evento>): JSONObject = JSONObject().put("itens", JSONArray().also { a ->
        fila.forEach { e ->
            a.put(JSONObject().put("tipo", e.tipo.name.lowercase()).put("texto", e.texto)
                .put("atencao", e.atencao).put("tocando", e.tocando))
        }
    })

    fun json(app: Context): JSONObject =
        json(runCatching { BarraIlha.fila(SleepingIsland.ler(app).estado) }.getOrDefault(emptyList()))
}
