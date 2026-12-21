package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.optText
import java.io.File
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.json.JSONObject

/**
 * O servidor da lista (ou o de uma conta Xtream) parou de responder (07/12/2026: o provedor do dono saiu do ar, o domínio
 * deixou de existir, e a TV seguiu mostrando TV, Séries e Filmes do cache, sem tocar nada e sem dizer por quê; a pessoa
 * achava que o app tinha quebrado).
 *
 * Guarda, por conta, desde quando as tentativas de baixar a lista falham e por quê, para as telas e a Ilha explicarem:
 * "o servidor não responde desde 5/12, peça o endereço novo ao provedor". Só conta falha DE REDE (nome que não resolve,
 * conexão recusada ou sem resposta, certificado) e só quando a TV tem internet de verdade (rede validada pelo Android):
 * sem Wi-Fi a culpa não é do provedor. Conta recusada (vencida, banida) tem o aviso próprio e não passa por aqui. Um
 * sucesso apaga tudo. O arquivo não leva endereço, usuário nem senha: só o id da conta, a data, o número e a causa.
 *
 * As regras puras ([causaDe], [aposFalha], [deveAvisar]) não têm Android e têm teste na JVM.
 */
object ServidorSaude {
    private const val TAG = "TvLauncher.ServidorSaude"

    /** NOME_NAO_RESOLVE: o endereço não existe mais (DNS). SEM_RESPOSTA: existe mas não atende (recusa, tempo, certificado). */
    enum class Causa { NOME_NAO_RESOLVE, SEM_RESPOSTA }

    data class Estado(val desde: Long, val falhas: Int, val causa: Causa)

    /** Falhas seguidas para avisar: uma só pode ser um soluço (a mesma conta do "serviço fora do ar" da HOME). */
    const val FALHAS_PARA_AVISAR = 2

    /** O que a tela mostra: [conta] é o nome que a pessoa deu, [reservas] quantos servidores reserva a conta tem. */
    data class Aviso(val fonteId: String, val conta: String, val desde: Long, val causa: Causa, val reservas: Int)

    /** A causa de rede da falha (procura na corrente de causas), ou null se não é falha de rede do servidor. Pura. */
    fun causaDe(t: Throwable?): Causa? {
        var x = t
        var n = 0
        while (x != null && n++ < 16) {
            when (x) {
                is UnknownHostException -> return Causa.NOME_NAO_RESOLVE
                is SocketException, is SSLException, is InterruptedIOException -> return Causa.SEM_RESPOSTA
            }
            x = x.cause
        }
        return null
    }

    /** O estado depois de mais uma falha: a data da primeira se mantém, o número cresce, a causa é a mais recente. Pura. */
    fun aposFalha(antes: Estado?, causa: Causa, agora: Long) = Estado(antes?.desde ?: agora, (antes?.falhas ?: 0) + 1, causa)

    fun deveAvisar(e: Estado?): Boolean = e != null && e.falhas >= FALHAS_PARA_AVISAR

    // ---------------------------------------------------------------- arquivo (files/player/servidor-saude.json)

    private fun arquivo(ctx: Context) = File(PlayerArmazem.pasta(ctx), "servidor-saude.json")

    private fun ler(ctx: Context): Map<String, Estado> = runCatching {
        val f = arquivo(ctx)
        if (!f.exists()) return emptyMap()
        val o = JSONObject(f.readText())
        o.keys().asSequence().mapNotNull { id ->
            val e = o.optJSONObject(id) ?: return@mapNotNull null
            val causa = runCatching { Causa.valueOf(e.optText("causa")) }.getOrNull() ?: return@mapNotNull null
            id to Estado(e.optLong("desde"), e.optInt("falhas"), causa)
        }.toMap()
    }.getOrDefault(emptyMap())

    private fun gravar(ctx: Context, mapa: Map<String, Estado>) {
        if (mapa.isEmpty()) { arquivo(ctx).delete(); return }
        val o = JSONObject()
        mapa.forEach { (id, e) -> o.put(id, JSONObject().put("desde", e.desde).put("falhas", e.falhas).put("causa", e.causa.name)) }
        PlayerCarga.gravarAtomico(arquivo(ctx), o.toString())
    }

    /** A rede ativa tem internet de verdade (validada pelo Android)? Sem como saber, conta como sim. */
    private fun redeValidada(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

    /**
     * Baixar a lista da conta falhou com [t]. Conta se for falha de rede do servidor e a TV tem internet. Fora da thread da
     * tela (lê e grava um arquivo pequeno). Os processos da TV e da HOME gravam o mesmo arquivo: a troca é atômica e o
     * pior caso de uma corrida é perder uma contagem.
     */
    @Synchronized
    fun falhou(ctx: Context, fonteId: String, t: Throwable?, agora: Long = System.currentTimeMillis(), rede: Boolean = redeValidada(ctx)) {
        val causa = causaDe(t) ?: return
        if (!rede) return
        val mapa = ler(ctx).toMutableMap()
        mapa[fonteId] = aposFalha(mapa[fonteId], causa, agora)
        gravar(ctx, mapa)
        android.util.Log.w(TAG, "servidor da conta sem resposta (${causa.name}), falha ${mapa[fonteId]?.falhas}")
    }

    /** A lista da conta baixou: o servidor voltou. */
    @Synchronized
    fun deuCerto(ctx: Context, fonteId: String) {
        val mapa = ler(ctx)
        if (fonteId !in mapa) return
        gravar(ctx, mapa - fonteId)
    }

    /** Os avisos de hoje: contas que ainda existem e falharam [FALHAS_PARA_AVISAR] vezes seguidas, a mais antiga primeiro. */
    fun avisos(ctx: Context): List<Aviso> {
        val mapa = ler(ctx)
        if (mapa.isEmpty()) return emptyList()
        return PlayerArmazem.fontes(ctx).mapNotNull { f ->
            val e = mapa[f.id]?.takeIf { deveAvisar(it) } ?: return@mapNotNull null
            Aviso(f.id, f.nome, e.desde, e.causa, f.reservas.size)
        }.sortedBy { it.desde }
    }
}
