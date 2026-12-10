package br.paulo.tvlauncher.games

import br.paulo.tvlauncher.DeviceName
import android.content.Context
import br.paulo.tvlauncher.Http

/**
 * A parte Android de "Sua turma" (regra pura em [TurmaDiscord]): guarda o ID do servidor e o webhook nas prefs "jogos"
 * (as mesmas da tela Jogos, que já vão no backup cifrado), busca o widget e manda o chamado.
 *
 * Nada aqui roda sozinho: só a tela Jogos aberta busca a turma (no máximo uma vez por minuto; o próprio Discord só
 * atualiza o widget de tempos em tempos). Sem servidor configurado, a TV nunca fala com o Discord.
 */
object TurmaDiscordTv {
    private const val PREFS = "jogos"
    private const val CHAVE_ID = "turma_id"
    private const val CHAVE_WEBHOOK = "turma_webhook"
    private const val INTERVALO_MS = 60_000L
    private const val ESPERA_CHAMADO_MS = 60_000L   // um chamado por minuto: o botão não vira spam no canal

    /** O que a tela mostra: a turma, o widget desligado, sem servidor configurado ou sem conseguir falar com o Discord. */
    sealed class Estado {
        object SemServidor : Estado()
        object Desligado : Estado()
        object SemRede : Estado()
        class Pronta(val turma: TurmaDiscord.Turma) : Estado()
    }

    // A última busca, com o ID do servidor de onde veio: trocar o ID no meio de uma busca não mistura as turmas.
    private val ultimo = TurmaDiscord.PorServidor<Estado>(INTERVALO_MS)
    private val vagaDoChamado = TurmaDiscord.UmPorJanela(ESPERA_CHAMADO_MS)

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun servidor(ctx: Context): String = prefs(ctx).getString(CHAVE_ID, "") ?: ""
    fun temWebhook(ctx: Context): Boolean = (prefs(ctx).getString(CHAVE_WEBHOOK, "") ?: "").isNotEmpty()

    /** Guarda o ID do servidor ("" apaga). false = não é um ID do Discord. */
    fun guardarServidor(ctx: Context, id: String): Boolean {
        val t = id.trim()
        if (t.isNotEmpty() && !TurmaDiscord.idValido(t)) return false
        prefs(ctx).edit().putString(CHAVE_ID, t).apply()
        return true
    }

    /** Guarda o webhook do chamado ("" apaga). false = não é um webhook de canal do Discord. */
    fun guardarWebhook(ctx: Context, url: String): Boolean {
        val t = url.trim()
        if (t.isNotEmpty() && !TurmaDiscord.webhookValido(t)) return false
        prefs(ctx).edit().putString(CHAVE_WEBHOOK, t).apply()
        return true
    }

    /** O último estado conhecido, sem rede (para a tela abrir já desenhada). null = nunca buscou. */
    fun guardado(ctx: Context): Estado? = if (servidor(ctx).isEmpty()) Estado.SemServidor else ultimo.qualquer(servidor(ctx))

    /** Busca a turma. Fora da thread da tela. Repete o último resultado se ele tem menos de um minuto. */
    fun buscar(ctx: Context): Estado {
        val id = servidor(ctx)
        if (id.isEmpty()) return Estado.SemServidor
        ultimo.recente(id, System.currentTimeMillis())?.let { return it }
        val e = try {
            Http.call(Http.Request(TurmaDiscord.urlWidget(id), headers = mapOf("Accept" to "application/json"),
                connectMs = 6000, readMs = 8000)) { r ->
                // 403 com código 50004 = widget desligado; o corpo de erro também é JSON.
                val corpo = r.text(512 * 1024, cut = true) ?: ""   // teto na leitura (antes lia tudo e cortava depois)
                Estado.Pronta(TurmaDiscord.ler(corpo))
            }
        } catch (_: TurmaDiscord.WidgetDesligado) {
            Estado.Desligado
        } catch (_: Exception) {
            // Sem rede, servidor que não existe, resposta estranha: a tela mostra "sem conexão" e tenta no próximo minuto.
            Estado.SemRede
        }
        ultimo.guardar(id, e, System.currentTimeMillis())
        return e
    }

    /** Para o teste de tela (JogosTurmaTelaTest): a turma como se tivesse acabado de chegar do Discord. */
    @androidx.annotation.VisibleForTesting
    fun lembrar(id: String, e: Estado) { ultimo.guardar(id, e, System.currentTimeMillis()) }

    enum class Chamado { ENVIADO, ESPERE, SEM_WEBHOOK, FALHOU }

    /** Manda [texto] no canal do webhook, com o nome da TV. Fora da thread da tela. */
    fun chamar(ctx: Context, texto: String): Chamado {
        val url = prefs(ctx).getString(CHAVE_WEBHOOK, "") ?: ""
        if (url.isEmpty() || !TurmaDiscord.webhookValido(url)) return Chamado.SEM_WEBHOOK
        val agora = System.currentTimeMillis()
        if (!vagaDoChamado.reservar(agora)) return Chamado.ESPERE   // confere e marca num passo: dois OK seguidos mandam um só
        val nomeTv = DeviceName.of(ctx) ?: ""
        return try {
            Http.call(Http.Request(url.trim(), method = "POST", body = TurmaDiscord.corpoChamado(texto, nomeTv).toByteArray(),
                contentType = "application/json; charset=utf-8", connectMs = 6000, readMs = 8000,
                redirects = Http.Redirects.None)) { r ->   // o POST vai só ao endereço validado
                if (r.code in 200..299) Chamado.ENVIADO else { vagaDoChamado.devolver(agora); Chamado.FALHOU }
            }
        } catch (_: Exception) { vagaDoChamado.devolver(agora); Chamado.FALHOU }
    }
}
