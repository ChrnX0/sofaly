package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.player.JuntoRegras
import org.json.JSONObject
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.JsonSeguro
import br.paulo.tvlauncher.SessaoJuntoActivity
import br.paulo.tvlauncher.TvNotice

/**
 * Sessão junto (degrau 4, 17/11/2026): duas casas assistem a mesma coisa ao mesmo tempo. Pausou aqui, pausou lá;
 * reações (5 emojis) aparecem no canto. Só comandos (título, posição, tocando/pausado, reação) passam, pelo túnel
 * Tailscale que a família conectada já usa ([EntreTvs]); cada casa toca da própria fonte. Regras em [JuntoRegras].
 *
 * Dois processos: o player (VodActivity, PlayerActivity) roda em ":player"; o servidor do túnel e o serviço de
 * acessibilidade (que mostra as reações) rodam no principal. Eles conversam por broadcast DENTRO do app
 * ([JuntoRegras.ACAO_LOCAL] player -> principal; [JuntoRegras.ACAO_REMOTO] principal -> player), nunca exportado.
 * O lado do player é o [JuntoNoPlayer] (no :ui).
 *
 * Fluxo: no player, "Assistir junto" -> escolhe a TV -> o principal cria o token e manda o convite. A outra TV confere
 * de volta que o convite existe, mostra o cartão ("Sala chama para assistir X junto") e, no OK, guarda a sessão.
 * Quando o player de lá começa o mesmo título (mesma chave), as duas andam juntas. Qualquer lado sai a qualquer hora.
 */
object SessaoJunto {
    private const val TAG = "TvLauncher.Junto"

    /** A sessão (só no processo principal). [aceita] = a outra TV já mandou um evento (ou somos o convidado e aceitamos). */
    data class Sessao(val token: String, val par: String, val titulo: String, @Volatile var chave: String, val anfitriao: Boolean,
                      val criada: Long, @Volatile var aceita: Boolean = false, @Volatile var ultimo: Long = criada,
                      @Volatile var seqRecebido: Long = -1, @Volatile var atraso: Long = 0)

    @Volatile var atual: Sessao? = null; private set
    @Volatile private var convitePendente: JuntoRegras.Convite? = null
    private val convitesHora = ArrayList<Long>()

    // ---------------------------------------------------------------- lado do anfitrião

    /** Player pediu "Assistir junto" com [host]. Bloqueia (rede): fora da thread da tela. Devolve null ou o erro. */
    fun convidar(ctx: Context, host: String, titulo: String, chave: String): String? {
        val app = ctx.applicationContext
        // Casa do relay: o "de" do convite nem é lido lá (vale quem o envelope prova que mandou).
        val eu = if (br.paulo.tvlauncher.relay.RelayCasas.idDoHost(host) != null) "relay" else EntreTvs.meuHost(app) ?: return "sem_tunel"
        if (JuntoRegras.tipoDaChave(chave) == null) return "titulo"
        if (EntreTvs.paraJunto(app).none { it.host == host }) return "tv"
        val s = Sessao(Cenas.gerarToken(), host, titulo, chave, anfitriao = true, criada = System.currentTimeMillis())
        atual = s
        val r = EntreTvs.chamar(app, host, "/junto/convite",
            JuntoRegras.conviteParaJson(JuntoRegras.Convite(s.token, eu, titulo, chave, s.criada)))
        if (r.codigo != 200) { atual = null; return if (r.codigo == 0) "rede" else "recusado" }
        avisarPlayer(app, s, null)
        return null
    }

    // ---------------------------------------------------------------- servidor (rotas do túnel, McpServidor)

    /** POST /junto/convite. Devolve (código HTTP, JSON). */
    fun receberConvite(ctx: Context, corpo: JSONObject?): Pair<Int, JSONObject> {
        val app = ctx.applicationContext
        if (!EntreTvs.ligado(app)) return 403 to JSONObject().put("erro", "desligado")
        val agora = System.currentTimeMillis()
        synchronized(convitesHora) {
            val (pode, nova) = JuntoRegras.contarConvite(convitesHora, agora)
            convitesHora.clear(); convitesHora.addAll(nova)
            if (!pode) return 429 to JSONObject().put("erro", "limite")
        }
        val c = JuntoRegras.conviteDeJson(corpo, agora) ?: return 400 to JSONObject().put("erro", "convite")
        // Versão da Play: canal ao vivo não existe lá (PlayPolicy.Power.LIVE_TV_LISTS).
        if (!JuntoRegras.chaveNestaVersao(c.chave, BuildConfig.PLAY)) return 403 to JSONObject().put("erro", "versao")
        if (!JuntoRegras.aceitarConvite(c, EntreTvs.outras(app), agora)) return 403 to JSONObject().put("erro", "tv")
        // Confere de volta: a TV que diz ter mandado tem mesmo este convite?
        val volta = EntreTvs.chamar(app, c.de, "/junto/${c.token}/estado")
        if (volta.codigo != 200 || volta.json?.optBoolean("ok") != true) return 403 to JSONObject().put("erro", "conferir")
        mostrarConvite(app, c)
        return 200 to JSONObject().put("ok", true)
    }

    private fun mostrarConvite(app: Context, c: JuntoRegras.Convite) {
        convitePendente = c
        try {
            app.startActivity(Intent(app, SessaoJuntoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(SessaoJuntoActivity.EXTRA_MODO, SessaoJuntoActivity.MODO_CONVITE))
        } catch (_: Exception) {
            TvNotice.show(app, app.getString(R.string.junto_convite_titulo, EntreTvs.nome(app, c.de)), c.titulo, 30,
                sound = true, keepIfScreenOff = false)
        }
    }

    /**
     * Chegou pelo relay ([br.paulo.tvlauncher.relay.RelayCasas], já aberto e conferido: [de] é a casa que mandou).
     * Mesmas regras das rotas do túnel, menos a conferência de volta (o envelope cifrado já prova quem mandou) e a
     * chave "TVs da família" (a casa foi ligada de propósito, pelo código).
     */
    fun doRelay(ctx: Context, de: String, caminho: String, corpo: JSONObject) {
        val app = ctx.applicationContext
        if (caminho == "/junto/convite") {
            val agora = System.currentTimeMillis()
            synchronized(convitesHora) {
                val (pode, nova) = JuntoRegras.contarConvite(convitesHora, agora)
                convitesHora.clear(); convitesHora.addAll(nova)
                if (!pode) return
            }
            val c = JuntoRegras.conviteDeJson(corpo.put("de", "relay"), agora)?.copy(de = de) ?: return
            if (!JuntoRegras.chaveNestaVersao(c.chave, BuildConfig.PLAY)) return
            mostrarConvite(app, c)
            return
        }
        val partes = caminho.split('/')   // "", "junto", token, acao
        if (partes.size == 4) receberEvento(app, partes[2], partes[3], corpo, de)
    }

    fun convitePendente(): JuntoRegras.Convite? = convitePendente?.takeIf { ClockAge.of(it.quando) < JuntoRegras.CONVITE_MS }

    /** O convidado disse OK: guarda a sessão; quando o player começar o mesmo título, entra sozinho. */
    fun aceitar(ctx: Context) {
        val c = convitePendente() ?: return
        convitePendente = null
        val s = Sessao(c.token, c.de, c.titulo, c.chave, anfitriao = false, criada = System.currentTimeMillis(), aceita = true)
        atual = s
        avisarPlayer(ctx.applicationContext, s, null)
    }

    fun recusar() { convitePendente = null }
    @androidx.annotation.VisibleForTesting
    fun conviteParaTeste(c: JuntoRegras.Convite?) { convitePendente = c }

    /** GET /junto/<token>/estado: a outra TV conferindo que o convite é nosso. */
    fun estado(token: String): Pair<Int, JSONObject> {
        val s = atual?.takeIf { java.security.MessageDigest.isEqual(it.token.toByteArray(), token.toByteArray()) }
            ?: return 404 to JSONObject().put("erro", "não existe")
        return 200 to JSONObject().put("ok", true).put("titulo", s.titulo)
    }

    /** POST /junto/<token>/evento e /sair vindos da outra TV. */
    fun receberEvento(ctx: Context, token: String, acao: String, corpo: JSONObject?, de: String? = null): Pair<Int, JSONObject> {
        val app = ctx.applicationContext
        val s = atual?.takeIf { java.security.MessageDigest.isEqual(it.token.toByteArray(), token.toByteArray()) }
            ?.takeIf { de == null || it.par == de }   // pelo relay: só a casa da sessão
            ?: return 404 to JSONObject().put("erro", "não existe")
        if (acao == "sair") {
            encerrar(app, avisarOutra = false)
            TvNotice.quick(app, app.getString(R.string.junto_titulo), app.getString(R.string.junto_saiu, EntreTvs.nome(app, s.par)))
            return 200 to JSONObject().put("ok", true)
        }
        val e = JuntoRegras.eventoDeJson(corpo) ?: return 400 to JSONObject().put("erro", "evento")
        if (!JuntoRegras.novoEvento(s.seqRecebido, e.seq)) return 200 to JSONObject().put("ok", true)   // atrasado: ignora
        s.seqRecebido = e.seq; s.ultimo = System.currentTimeMillis()
        val chave = e.chave   // local: sem smart cast em propriedade de outro módulo (JuntoRegras mora no :system)
        if (chave != null && chave != s.chave && JuntoRegras.valeNaSessao(s.chave, chave)) s.chave = chave
        if (!s.aceita) {
            s.aceita = true
            TvNotice.quick(app, app.getString(R.string.junto_titulo), app.getString(R.string.junto_entrou, EntreTvs.nome(app, s.par)))
        }
        e.reacao?.let { TvNotice.quick(app, EntreTvs.nome(app, s.par), it, 4) }
        avisarPlayer(app, s, e)
        return 200 to JSONObject().put("ok", true)
    }

    // ---------------------------------------------------------------- ponte com o processo do player

    /** Principal -> player: o estado da sessão e, se houver, o evento que chegou. */
    private fun avisarPlayer(app: Context, s: Sessao?, e: JuntoRegras.Evento?) {
        val i = Intent(JuntoRegras.ACAO_REMOTO).setPackage(app.packageName)
            .putExtra("ativa", s != null).putExtra("chave", s?.chave).putExtra("par", s?.par?.let { EntreTvs.nome(app, it) })
        if (e != null) i.putExtra("evento", JuntoRegras.eventoParaJson(e).toString())
        app.sendBroadcast(i)
    }

    /** Player -> principal ([JuntoReceiver]): convidar, evento local, reação, sair, consultar. */
    fun doPlayer(ctx: Context, i: Intent) {
        val app = ctx.applicationContext
        when (i.getStringExtra("op")) {
            "consultar" -> Fundo.rodar("junto-consultar") { avisarPlayer(app, vigente(app), null) }
            "convidar" -> Fundo.rodar("junto-convite") {
                val erro = convidar(app, i.getStringExtra("host") ?: "", i.getStringExtra("titulo") ?: "", i.getStringExtra("chave") ?: "")
                val nome = EntreTvs.nome(app, i.getStringExtra("host") ?: "")
                TvNotice.quick(app, app.getString(R.string.junto_titulo),
                    if (erro == null) app.getString(R.string.junto_convidou, nome) else app.getString(R.string.junto_falhou, nome))
            }
            "evento" -> {
                val s = atual ?: return
                if (JuntoRegras.parada(s.ultimo, System.currentTimeMillis())) { Fundo.rodar("junto-parada") { vigente(app) }; return }
                val e = JuntoRegras.eventoDeJson(i.getStringExtra("evento")?.let { JsonSeguro.objeto(it) }) ?: return
                // Filme/arquivo: só o MESMO título. Canal: qualquer canal (a outra TV acompanha). Série: qualquer episódio
                // da mesma série (a sessão segue para o próximo episódio).
                if (!JuntoRegras.valeNaSessao(s.chave, e.chave)) return
                s.chave = e.chave!!
                Fundo.rodar("junto-evento") {
                    val r = EntreTvs.chamar(app, s.par, "/junto/${s.token}/evento", JuntoRegras.eventoParaJson(e.copy(atrasoMs = s.atraso)))
                    if (r.codigo == 200) { s.atraso = JuntoRegras.atraso(r.ms); s.ultimo = System.currentTimeMillis() }
                    if (r.codigo == 404) { encerrar(app, avisarOutra = false) }
                }
            }
            "sair" -> Fundo.rodar("junto-sair") { encerrar(app, avisarOutra = true) }
        }
    }

    /** A sessão atual, ou null se ela parou (ver [JuntoRegras.parada]): encerra avisando a outra TV e quem está aqui. */
    fun vigente(app: Context): Sessao? {
        val s = atual ?: return null
        if (!JuntoRegras.parada(s.ultimo, System.currentTimeMillis())) return s
        encerrar(app, avisarOutra = true)
        TvNotice.quick(app, app.getString(R.string.junto_titulo), app.getString(R.string.junto_saiu, EntreTvs.nome(app, s.par)))
        return null
    }

    fun encerrar(app: Context, avisarOutra: Boolean) {
        val s = atual ?: return
        atual = null
        if (avisarOutra) EntreTvs.chamar(app, s.par, "/junto/${s.token}/sair", JSONObject())
        avisarPlayer(app, null, null)
        Log.i(TAG, "sessão encerrada")
    }

    /** Para o adb. */
    fun texto(): String = atual?.let { "par=${it.par} chave=${it.chave} anfitriao=${it.anfitriao} aceita=${it.aceita} atraso=${it.atraso}ms" }
        ?: (convitePendente()?.let { "convite de ${it.de}: ${it.titulo}" } ?: "nenhuma")
}
