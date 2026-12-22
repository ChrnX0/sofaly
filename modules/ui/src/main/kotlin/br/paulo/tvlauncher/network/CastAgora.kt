package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastFailure
import br.paulo.tvlauncher.cast.CastPlan
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.OuvirServico
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.resources.R
import org.json.JSONObject

/**
 * "Transmitir o que está tocando" para outra TV, pedido de fora do player (painel web, depois o celular).
 * Porquê: o player e a rádio rodam no processo `:player`; o painel roda no principal e não enxerga o que toca nem o endereço
 * do canal (que traz usuário e senha da lista: não vai para disco nem para outro processo).
 * Para quê: o celular manda "transmitir isto para a TV do quarto" sem ninguém mexer no controle.
 * Como: o painel só manda o aparelho de destino (host, porta, id) por broadcast explícito; esta classe, DENTRO do `:player`,
 * pega o que toca (canal ao vivo da tela do player, senão a rádio do serviço), monta o plano e usa [CastToTv]. O resultado volta
 * como texto JSON no resultado do broadcast ordenado; avisos na TV usam os mesmos textos do menu.
 * Liga com: [CastComandoReceiver] (entrada), PlayerActivity (registra o canal), [CastToTv]/[CastPlan], PanelCast (quem pede).
 */
object CastAgora {
    class Candidato(val titulo: String, val job: CastSession.Job, val silenciar: () -> Unit, val voltar: () -> Unit)

    /** Preenchido pela tela do player (no `:player`) enquanto ela existe; null = sem canal ao vivo na tela. */
    @Volatile var canal: (() -> Candidato?)? = null
    @Volatile private var enviado: Candidato? = null

    private fun radio(): Candidato? {
        val s = OuvirServico.instancia ?: return null
        val r = s.radio ?: return null
        if (s.pausado) return null
        val plano = CastPlan.of(r.url, live = true, title = r.nome, imageUrl = r.logo.takeIf { it.startsWith("https://") }, audio = true, codec = r.codec)
        val job = (plano as? CastPlan.Result.Ok)?.job ?: return null
        return Candidato(r.nome, job, { if (!s.pausado) s.alternar() }, { OuvirServico.instancia?.takeIf { it.pausado }?.alternar() })
    }

    fun atual(): Candidato? = runCatching { canal?.invoke() }.getOrNull() ?: radio()

    /** Resposta ao painel: {"titulo": "..."} ou {} se nada toca que dê para transmitir. */
    fun consulta(): String = JSONObject().apply { atual()?.let { put("titulo", it.titulo) } }.toString()

    @Volatile private var situacao = ""

    /** Resposta ao painel: o que o :player sabe da transmissão (a do "que toca agora" mora aqui, não no processo principal). */
    fun estado(): String = JSONObject().put("transmitindo", CastToTv.transmitindo)
        .put("destino", CastToTv.destino?.takeIf { CastToTv.transmitindo }?.name ?: JSONObject.NULL)
        .put("situacao", situacao).toString()

    fun enviar(ctx: Context, d: CastDevice): String {
        val c = atual() ?: return JSONObject().put("erro", "nada").toString()
        val aviso = { t: String -> AvisoTv.rapido(ctx, c.titulo, t, 6) }
        enviado = c
        aviso(ctx.getString(R.string.cast_enviando, d.name))
        c.silenciar()
        var tocou = false
        situacao = "enviando"
        try { CastToTv.enviar(ctx, d, c.job) { st, identidadeMudou ->
            situacao = when {
                st is CastSession.State.Playing -> "tocando"
                st is CastSession.State.Failed -> if (identidadeMudou) "identidade" else CastFailure.situacao(CastFailure.of(st.reason, tocou))
                st == CastSession.State.Ended || st == CastSession.State.Finished -> "acabou"
                else -> situacao
            }
            when {
                st is CastSession.State.Playing && !tocou -> { tocou = true; aviso(ctx.getString(R.string.cast_tocando, d.name)) }
                st == CastSession.State.Ended || st == CastSession.State.Finished -> { voltouUmaVez(c); aviso(ctx.getString(R.string.cast_parou)) }
                st is CastSession.State.Failed -> { voltouUmaVez(c); aviso(CastFlow.textoDaFalha(ctx, st, identidadeMudou, tocou, d.name)) }
            }
        } } catch (e: Exception) {
            // O envio nem saiu: o que tocava aqui já foi silenciado; volta e o painel recebe o erro (antes: sem resposta e rádio muda).
            android.util.Log.w("TvLauncher.Cast", "enviar: ${e.safeSummary()}")
            situacao = "falhou"; c.voltar(); enviado = null; aviso(ctx.getString(R.string.cast_falhou, d.name))
            return JSONObject().put("erro", "falhou").toString()
        }
        return JSONObject().put("ok", true).put("titulo", c.titulo).toString()
    }

    /**
     * Fim ou falha já devolveram o que tocava aqui. Esquecer o candidato impede que "Parar" (painel) chame `voltar` outra vez e
     * religue a rádio que a pessoa pausou depois disso (caça 10/12/2026).
     */
    private fun voltouUmaVez(c: Candidato) {
        c.voltar()
        if (enviado === c) enviado = null
    }

    fun parar(ctx: Context): String {
        CastToTv.parar(); situacao = ""
        enviado?.voltar?.invoke(); enviado = null
        return JSONObject().put("ok", true).toString()
    }
}
