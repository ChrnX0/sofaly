package br.paulo.tvlauncher.network

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.JsonSeguro
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.player.JuntoRegras
import org.json.JSONObject

/**
 * Conversa entre as TVs da mesma conta Tailscale (degrau 4, 17/11/2026): Sessão junto e "Continuar em outra TV".
 * Regras em [JuntoRegras]. Desligado de fábrica: [ligado] é o opt-in "TVs da família" em Configurações › Família ›
 * Família conectada. Ligado, o servidor do túnel sobe (McpServidor.precisaServidor) e o túnel publica a lista de
 * aparelhos da conta (TUNEL_PARES), sem abrir o painel na rede Tailscale.
 *
 * Cada TV fala com a outra pelo endereço PÚBLICO dela (https://sofaly-<nome>.<rede>.ts.net, ou onetv- nas TVs de antes, o mesmo do link da
 * família), com TLS verificado normalmente. Quem recebe um convite confere de volta, na TV que diz ter mandado, que o
 * convite existe (ninguém se passa por outra TV da conta). Só vão comandos e posições; nenhum vídeo.
 */
object EntreTvs {
    private const val TAG = "TvLauncher.EntreTvs"

    /** O opt-in mora no [BetweenTvs] (:system), que o processo do player também lê. */
    fun ligado(ctx: Context) = BetweenTvs.on(ctx)

    fun definir(ctx: Context, sim: Boolean) {
        BetweenTvs.save(ctx, sim)
        Fundo.rodar("entre-tvs") { McpServidor.ajustar(ctx); TunelTailscale.reiniciar(); TunelTailscale.ajustar(ctx) }
    }

    /** As outras TVs da conta (lista que o túnel publica). Vazio: opção desligada, túnel parado ou sem outras TVs. */
    fun outras(ctx: Context): List<JuntoRegras.Tv> =
        if (!ligado(ctx)) emptyList() else tvsDeTeste ?: JuntoRegras.outrasTvs(TunelTailscale.pares, TunelTailscale.nome(ctx))

    /** Só para teste: a lista de TVs da conta no lugar da do túnel (que só existe com o Tailscale rodando). */
    @androidx.annotation.VisibleForTesting @Volatile var tvsDeTeste: List<JuntoRegras.Tv>? = null

    /** Só para teste: a "rede" entre as TVs (host, caminho, corpo) -> resposta, no lugar do https do túnel. */
    @androidx.annotation.VisibleForTesting @Volatile var transporteDeTeste: ((String, String, JSONObject?) -> Resposta)? = null

    /**
     * As TVs com quem dá para assistir junto: as da conta Tailscale ([outras]) e as casas ligadas pelo código de 8
     * letras (relay do api.sofaly.tv, [br.paulo.tvlauncher.relay.RelayCasas]; host "relay:<id>", sempre "online": a
     * caixa postal guarda o convite até a TV de lá ligar). "Continuar em outra TV" segue só com [outras].
     */
    fun paraJunto(ctx: Context): List<JuntoRegras.Tv> =
        outras(ctx) + br.paulo.tvlauncher.relay.RelayCasas.casas(ctx).map { JuntoRegras.Tv(br.paulo.tvlauncher.relay.RelayCasas.host(it.id), true) }

    /** Nome para mostrar: o que a casa do relay disse ao conectar, ou o nome curto do Tailscale. */
    fun nome(ctx: Context, host: String): String =
        br.paulo.tvlauncher.relay.RelayCasas.idDoHost(host)?.let { id -> br.paulo.tvlauncher.relay.RelayCasas.casas(ctx).firstOrNull { it.id == id }?.nome }
            ?: JuntoRegras.nomeBonito(host)

    fun meuHost(ctx: Context): String? = JuntoRegras.hostCurto(TunelTailscale.nome(ctx))

    /** Resposta de uma chamada: código HTTP (0 = sem rede), corpo JSON e quanto levou (ida e volta). */
    data class Resposta(val codigo: Int, val json: JSONObject?, val ms: Long)

    /**
     * POST (ou GET, sem [corpo]) em https://<host da outra TV><caminho>. Bloqueia (até 6 s): chamar fora da thread da
     * tela. Só vai para TV da lista da conta, montada pelo sufixo do NOSSO nome (nada de endereço vindo de fora).
     */
    fun chamar(ctx: Context, host: String, caminho: String, corpo: JSONObject? = null): Resposta {
        transporteDeTeste?.let { return it(host, caminho, corpo) }
        // Casa do relay: vai cifrado pela caixa postal, sem resposta da outra TV (só "o servidor guardou").
        br.paulo.tvlauncher.relay.RelayCasas.idDoHost(host)?.let { id ->
            val t0 = System.currentTimeMillis()
            val ok = br.paulo.tvlauncher.relay.RelayCasas.enviarJunto(ctx, id, caminho, corpo)
            return Resposta(if (ok) 200 else 0, JSONObject().put("ok", ok), System.currentTimeMillis() - t0)
        }
        val endereco = JuntoRegras.enderecoDoPar(TunelTailscale.nome(ctx), host) ?: return Resposta(0, null, 0)
        val inicio = System.currentTimeMillis()
        return try {
            val (cod, texto) = Http.exchange("https://$endereco$caminho", corpo?.toString(), connectMs = 4_000, readMs = 6_000)
            Resposta(cod, texto?.let { JsonSeguro.objeto(it) }, System.currentTimeMillis() - inicio)
        } catch (e: Exception) {
            Log.w(TAG, "$host$caminho: ${e.javaClass.simpleName}")
            Resposta(0, null, System.currentTimeMillis() - inicio)
        }
    }
}
