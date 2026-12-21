package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.relay.RelayCasas
import br.paulo.tvlauncher.relay.RelayTv
import org.json.JSONObject
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.TvScreens

/**
 * "Enviar para outra TV" (degrau 4, item 5, 17/11/2026): parou na sala, continua no quarto. Para quem não tem Trakt/Simkl
 * e para o que eles não cobrem (arquivos da rede de casa e canais). Só entre TVs da mesma conta ([EntreTvs], mesmo
 * opt-in "TVs da família"). Vai só título, chave, posição e, para arquivo da rede da casa, o endereço (sem senha:
 * FontesMidia não guarda senha em endereço). Regras e validação em [JuntoRegras.Continuar].
 *
 * Na outra TV aparece o cartão "Continuar de onde parou?". Arquivo da rede: abre no mesmo ponto. Canal: abre a TV ao
 * vivo no canal de mesmo nome. Filme/série dos serviços: o cartão diz onde parou e abre a busca (cada casa tem a
 * própria fonte; não dá para abrir o mesmo vídeo de lá).
 */
object ContinuarOutraTv {
    @Volatile private var pendente: Pair<JuntoRegras.Continuar, Long>? = null
    /** Tokens dos pedidos que ESTA TV mandou (5 min): a outra TV confere aqui antes de mostrar o cartão. */
    private val enviados = HashMap<String, Long>()
    /** Pedidos recebidos na última hora (limite igual ao dos convites). */
    private val recebidosHora = ArrayList<Long>()

    fun doPlayer(ctx: Context, i: Intent) {
        val app = ctx.applicationContext
        val host = i.getStringExtra("host") ?: return
        val titulo = i.getStringExtra("titulo").orEmpty()
        val chave = i.getStringExtra("chave") ?: return
        val pos = i.getLongExtra("pos", 0)
        val url = i.getStringExtra("url")
        // Tudo no fundo (caça 03/12/2026): a identidade do relay abre o Keystore na primeira vez, e o receiver que chama
        // isto roda na thread da tela do processo principal.
        Fundo.rodar("continuar-enviar") {
            // Casa do relay: quem recebe usa o remetente que o envelope prova, não este "de".
            val pelaInternet = RelayCasas.idDoHost(host) != null
            val eu = (if (pelaInternet) RelayTv.identidade(app)?.id?.let(RelayCasas::host) else EntreTvs.meuHost(app)) ?: return@rodar
            // Outra casa (#543): o endereço do vídeo fica aqui. Ele aponta para a rede desta casa (ou leva token do
            // servidor de mídia) e lá nem toca; a outra TV abre pelo título/chave, como um canal.
            val c = JuntoRegras.Continuar(titulo, chave, pos, if (pelaInternet) null else url, eu, br.paulo.tvlauncher.network.Cenas.gerarToken())
            synchronized(enviados) {
                val agora = System.currentTimeMillis()
                enviados.entries.removeAll { ClockAge.of(it.value, agora) > 5 * 60_000L }
                enviados[c.token] = agora
            }
            val r = EntreTvs.chamar(app, host, "/continuar", JuntoRegras.continuarParaJson(c))
            val nome = EntreTvs.nome(app, host)
            TvNotice.quick(app, app.getString(R.string.cont_titulo),
                if (r.codigo == 200) app.getString(R.string.cont_enviado, nome) else app.getString(R.string.cont_falhou, nome))
        }
    }

    /**
     * POST /continuar vindo de outra TV da conta ou, com [deRelay] ("relay:<id>"), de uma casa ligada em Outras casas
     * (RelayCasas.receberJunto). Pelo relay o envelope cifrado já prova quem mandou: não confere de volta.
     */
    fun receber(ctx: Context, corpo: JSONObject?, deRelay: String? = null): Pair<Int, JSONObject> {
        val app = ctx.applicationContext
        if ((deRelay == null && !EntreTvs.ligado(app)) || !Planos.permite(app, Planos.Recurso.CONTINUAR_OUTRA_TV))   // plano: Pro
            return 403 to JSONObject().put("erro", "desligado")
        // Pelo relay o "de" do corpo não vale (o remetente é o do envelope); um nome curto qualquer passa na validação.
        val lido = JuntoRegras.continuarDeJson(if (deRelay != null) JSONObject((corpo ?: JSONObject()).toString()).put("de", "relay") else corpo)
            ?: return 400 to JSONObject().put("erro", "pedido")
        // Pelo relay o endereço do vídeo é descartado (#543): seria da rede da outra casa, e abrir um endereço que
        // veio da internet é justamente o que a conferência de volta impede no caminho da rede local.
        val c = if (deRelay != null) lido.copy(de = deRelay, url = null) else lido
        // Versão da Play: canal ao vivo não existe lá (PlayPolicy.Power.LIVE_TV_LISTS).
        if (!JuntoRegras.chaveNestaVersao(c.chave, BuildConfig.PLAY)) return 403 to JSONObject().put("erro", "versao")
        if (deRelay == null && EntreTvs.outras(app).none { it.host == c.de }) return 403 to JSONObject().put("erro", "tv")
        synchronized(recebidosHora) {
            val (pode, nova) = JuntoRegras.contarConvite(recebidosHora, System.currentTimeMillis())
            recebidosHora.clear(); recebidosHora.addAll(nova)
            if (!pode) return 429 to JSONObject().put("erro", "limite")
        }
        // Confere de volta, como o convite da Sessão junto: a TV "de" mandou mesmo este pedido? (revisor de segurança,
        // 24/11/2026: sem isto qualquer um na internet abria o cartão com um endereço dele.)
        if (deRelay == null) {
            val volta = EntreTvs.chamar(app, c.de, "/continuar/${c.token}/estado")
            if (volta.codigo != 200 || volta.json?.optBoolean("ok") != true) return 403 to JSONObject().put("erro", "conferir")
        }
        pendente = c to System.currentTimeMillis()
        try {
            app.startActivity(TvScreens.intent(app, TvScreens.CONTINUE_SCREEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            TvNotice.show(app, app.getString(R.string.cont_pergunta), "${c.titulo} · ${JuntoRegras.tempo(c.posMs)}", 30,
                sound = true, keepIfScreenOff = true)
        }
        return 200 to JSONObject().put("ok", true)
    }

    /** GET /continuar/<token>/estado: a outra TV conferindo que o pedido saiu daqui. Uso único. */
    fun estado(token: String): Pair<Int, JSONObject> {
        val agora = System.currentTimeMillis()
        val ok = synchronized(enviados) {
            val k = enviados.keys.firstOrNull { java.security.MessageDigest.isEqual(it.toByteArray(), token.toByteArray()) }
            val t = k?.let { enviados.remove(it) }
            t != null && ClockAge.of(t, agora) <= 5 * 60_000L
        }
        return if (ok) 200 to JSONObject().put("ok", true) else 404 to JSONObject().put("erro", "não existe")
    }

    /** O pedido vale 30 min (depois disso o cartão não abre mais). */
    fun pendente(): JuntoRegras.Continuar? = pendente?.takeIf { ClockAge.of(it.second) < 30 * 60_000L }?.first
    fun esquecer() { pendente = null }
    @androidx.annotation.VisibleForTesting
    fun paraTeste(c: JuntoRegras.Continuar?) { pendente = c?.let { it to System.currentTimeMillis() } }
}
