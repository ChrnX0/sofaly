package br.paulo.tvlauncher

import android.content.Context
import android.util.Base64
import android.util.Log
import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.backup.VaultTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lembretes que chegam no celular mesmo com a TV desligada (api.sofaly.tv/v1/reminders, 15/12/2026, ideia 3).
 *
 * Porquê: o aviso de "seu programa começa" sai do alarme da TV; TV desligada ou sem energia = nenhum aviso.
 * Para quê: a pessoa que já inscreveu o celular nos avisos (Avisos.kt) recebe o lembrete na hora certa de qualquer jeito.
 * Como: a TV cifra CADA aviso para o celular (Web Push, RFC 8291) e assina o cabeçalho VAPID de cada um, e manda ao servidor só
 * "id, hora, cabeçalho, bloco cifrado". O servidor (um Durable Object por casa) guarda os blocos às cegas, no máximo 24 h, e na
 * hora entrega ao serviço de push do celular. O que está dentro (título, canal) ele não consegue ler. Cada envio SUBSTITUI o plano
 * anterior; desligar apaga tudo; o servidor também apaga sozinho depois da hora.
 *
 * Regras (Paulo, 15/12/2026): (1) vem DESLIGADO, só a pessoa liga na TV; (2) a TV continua avisando sozinha se o servidor falhar;
 * (3) o consentimento fica fora do backup (BackupCompleto.CONSENTIMENTOS_DA_TV); (4) a política de privacidade descreve exatamente isto.
 * Um celular por casa: vale o inscrito mais recente (o servidor guarda um endpoint só).
 */
object LembretesPush {
    private const val TAG = "TvLauncher.LembretesPush"
    const val KEY = "reminders_push"
    const val VERSION = 1
    const val ESTADO = "reminders_push_estado"

    /** Os mesmos tetos do servidor (reminders.js). */
    const val MAX_ITENS = 20
    const val MAX_BLOCO_B64 = 5600
    const val MAX_AUTH = 1024
    const val HORIZONTE_MS = 24 * 3_600_000L
    /** Por casa o servidor aceita 12 gravações por dia; a TV usa no máximo 10 e deixa 2 para ligar/desligar. */
    const val MAX_ENVIOS_DIA = 10
    /** O teto de gravações do servidor por casa e por dia: o DELETE também conta. */
    const val MAX_OPERACOES_DIA = 12
    private const val REENVIO_MS = 20 * 3_600_000L
    private const val COBRE_MS = 26 * 3_600_000L

    fun on(ctx: Context): Boolean = Extras.numero(ctx, KEY, 0) == VERSION
    fun set(ctx: Context, on: Boolean) = Extras.definirNumero(ctx, KEY, if (on) VERSION else 0)

    enum class Res { OK, SEM_CELULAR, LIMITE_DO_DIA, INDISPONIVEL, RECUSADO, SEM_REDE }

    fun resultadoDe(codigo: Int): Res = when {
        codigo in 200..299 -> Res.OK
        codigo == 429 -> Res.LIMITE_DO_DIA
        codigo == 503 -> Res.INDISPONIVEL
        else -> Res.RECUSADO
    }

    /** Um aviso do plano, já cifrado e assinado. */
    data class Item(val id: String, val at: Long, val auth: String, val body: String)

    /** Id estável e dentro do que o servidor aceita (^[A-Za-z0-9_-]{1,40}$): hash da chave do lembrete. */
    fun idDe(chave: String): String {
        val h = MessageDigest.getInstance("SHA-1").digest(chave.toByteArray())
        return "r" + h.take(10).joinToString("") { "%02x".format(it) }
    }

    /**
     * Puro (LembretesPushTest): do que vale mandar (ainda não avisado, sem "trocar sozinho", com hora entre agora e 24 h) até os
     * itens do plano. [fazer] cifra e assina UM lembrete (assinando com a hora do aviso, não a de agora: ver [itemDe]); devolve
     * null se não coube. Mais cedo primeiro; passou de [MAX_ITENS], ficam os mais próximos.
     */
    fun montar(lista: List<Lembretes.Lembrete>, agora: Long, fazer: (Lembretes.Lembrete) -> Item?): List<Item> =
        lista.asSequence()
            .filter { !it.avisado && !it.trocar && it.momento > agora + 5_000 && it.momento <= agora + HORIZONTE_MS }
            .sortedBy { it.momento }
            .mapNotNull { fazer(it)?.takeIf(::cabe) }
            .distinctBy { it.id }
            .take(MAX_ITENS)
            .toList()

    private fun cabe(i: Item) = i.body.length <= MAX_BLOCO_B64 && i.auth.length <= MAX_AUTH

    /** O corpo do PUT. */
    fun corpo(endpoint: String, itens: List<Item>): String = JSONObject().put("v", 1).put("endpoint", endpoint)
        .put("items", JSONArray().apply {
            itens.forEach { put(JSONObject().put("id", it.id).put("at", it.at).put("auth", it.auth).put("body", it.body)) }
        }).toString()

    /** Cifra e assina um lembrete para [i]. O JWT vale 12 h a partir da hora do AVISO (que pode ser daqui a 23 h). */
    private fun itemDe(app: Context, i: Avisos.Inscricao, l: Lembretes.Lembrete): Item? = try {
        val bloco = Avisos.cifrarPara(app, i, Avisos.Tipo.LEMBRETE.name,
            txt(R.string.lb_comeca_as, TimeText.clock(l.inicio)), "${l.titulo} · ${l.canalNome}", marca = idDe(l.chave))
        Item(idDe(l.chave), l.momento, Avisos.autorizacaoVapid(i.endpoint, l.momento / 1000),
            Base64.encodeToString(bloco, Base64.NO_WRAP))
    } catch (e: Exception) {
        Log.w(TAG, "cifrar falhou: ${e.javaClass.simpleName}"); null
    }

    private fun chamar(metodo: String, corpo: String?): Pair<Res, String> = try {
        Http.call(Http.Request("${VaultTv.SERVIDOR}/v1/reminders", method = metodo, body = corpo?.toByteArray(),
            fixedLength = corpo != null, contentType = if (corpo != null) "application/json" else null,
            connectMs = 10_000, readMs = 20_000, signRelay = true)) { r -> resultadoDe(r.code) to r.code.toString() }
    } catch (e: IOException) { Res.SEM_REDE to "" }

    // ---- estado local: o que o servidor tem (só para não repetir envio e para a TV saber o que ele cobre) ----
    class Estado(val hash: String, val em: Long, val chaves: Set<String>, val dia: Long, val envios: Int)

    /** Puro: quantas gravações já foram hoje (o contador zera só quando o dia vira, nunca ao apagar o plano). */
    fun enviosDe(antes: Estado?, hoje: Long): Int = if (antes?.dia == hoje) antes.envios else 0

    /**
     * Puro: o estado local depois de pedir ao servidor para apagar o plano. Deu certo: nada coberto, e o DELETE conta no dia
     * (o servidor limita gravações, e zerar aqui deixava ligar/desligar passar do teto). Falhou: o servidor ainda tem o plano,
     * então o estado fica como estava (a TV sabe o que ele cobre e tenta apagar de novo, em vez de avisar duas vezes).
     */
    fun aposApagar(antes: Estado?, res: Res, hoje: Long, agora: Long): Estado? =
        if (res != Res.OK) antes else Estado("", agora, emptySet(), hoje, enviosDe(antes, hoje) + 1)

    private fun apagarPlano(app: Context, antes: Estado?, agora: Long): Res {
        val r = chamar("DELETE", null).first
        gravar(app, aposApagar(antes, r, agora / 86_400_000L, agora))
        return r
    }

    private fun ler(ctx: Context): Estado? = runCatching {
        val j = JSONObject(Extras.texto(ctx, ESTADO).ifEmpty { return null })
        Estado(j.getString("h"), j.getLong("t"), j.getJSONArray("c").let { a -> (0 until a.length()).mapTo(HashSet()) { a.getString(it) } },
            j.optLong("d"), j.optInt("n"))
    }.getOrNull()

    private fun gravar(ctx: Context, e: Estado?) = Extras.definirTexto(ctx, ESTADO, if (e == null) "" else JSONObject()
        .put("h", e.hash).put("t", e.em).put("c", JSONArray(e.chaves.toList())).put("d", e.dia).put("n", e.envios).toString())

    /** Puro: o plano mudou o bastante para valer um envio? (mudou, ou passaram 20 h; e ainda cabe no teto do dia). */
    fun precisaEnviar(hashNovo: String, ultimo: String?, ultimoEm: Long, agora: Long, enviosHoje: Int): Boolean =
        enviosHoje < MAX_ENVIOS_DIA && (hashNovo != ultimo || ClockAge.elapsed(ultimoEm, agora) >= REENVIO_MS)

    fun hashDe(itens: List<Item>): String = MessageDigest.getInstance("SHA-1")
        .digest(itens.joinToString(";") { "${it.id}@${it.at}" }.toByteArray()).joinToString("") { "%02x".format(it) }

    /** A TV, ao disparar [chave], pergunta: o servidor já cobre este aviso? Se sim, ela não manda o seu (não dobra no celular). */
    fun cobre(ctx: Context, chave: String, agora: Long = System.currentTimeMillis()): Boolean =
        on(ctx) && ler(ctx)?.let { chave in it.chaves && ClockAge.elapsed(it.em, agora) < COBRE_MS } == true

    /** Quantos avisos o servidor tem agendados para esta casa (do último envio; 0 se desligado). Só para a tela de opt-in. */
    fun cobertos(ctx: Context): Int = if (on(ctx)) ler(ctx)?.chaves?.size ?: 0 else 0

    private val pendente = AtomicBoolean(false)

    /**
     * Refaz o plano no servidor logo depois (junta várias mudanças seguidas numa só). Qualquer processo, qualquer thread; não espera.
     * Depois de um aviso da própria TV espere mais: o servidor dispara na mesma hora e um plano novo não pode tirá-lo antes.
     */
    fun sincronizarDepois(ctx: Context, atrasoMs: Long = 5_000) {
        val app = ctx.applicationContext
        if (!on(app) || !pendente.compareAndSet(false, true)) return
        Fundo.rodar("lembretes-push") {
            try { Thread.sleep(atrasoMs) } finally { pendente.set(false) }
            sincronizar(app)
        }
    }

    /** Manda o plano de hoje ao servidor. Bloqueia (rede): fora da thread da tela. */
    fun sincronizar(ctx: Context): Res {
        val app = ctx.applicationContext
        if (!on(app)) return Res.OK
        val agora = System.currentTimeMillis()
        val antes = ler(app)
        val celular = Avisos.inscricoes(app).maxByOrNull { it.desde }
        val hoje = agora / 86_400_000L
        val envios = enviosDe(antes, hoje)
        val temPlano = antes != null && antes.chaves.isNotEmpty()
        if (celular == null) {
            if (temPlano && envios < MAX_OPERACOES_DIA) apagarPlano(app, antes, agora)
            return Res.SEM_CELULAR
        }
        // Sem conseguir ler os lembretes, o plano que o servidor já tem continua valendo.
        val lista = if (Avisos.ligado(app, Avisos.Tipo.LEMBRETE)) LembretesTv.listarOuNull(app) ?: return Res.OK else emptyList()
        val itens = montar(lista, agora) { itemDe(app, celular, it) }
        if (itens.isEmpty()) {
            if (temPlano && envios < MAX_OPERACOES_DIA) apagarPlano(app, antes, agora)
            return Res.OK
        }
        val h = hashDe(itens)
        if (!precisaEnviar(h, antes?.hash, antes?.em ?: 0, agora, envios)) return Res.OK
        val (res, cod) = chamar("PUT", corpo(celular.endpoint, itens))
        Log.i(TAG, "plano de ${itens.size}: $res $cod")
        if (res == Res.OK) {
            val chaves = lista.filter { l -> itens.any { it.id == idDe(l.chave) } }.mapTo(HashSet()) { it.chave }
            gravar(app, Estado(h, agora, chaves, hoje, envios + 1))
        }
        return res
    }

    /** Desligar: apaga o plano no servidor e o estado local. Bloqueia (rede). */
    fun apagar(ctx: Context): Res {
        val app = ctx.applicationContext
        return apagarPlano(app, ler(app), System.currentTimeMillis())
    }
}
