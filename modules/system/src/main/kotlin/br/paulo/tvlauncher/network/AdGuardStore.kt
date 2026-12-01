package br.paulo.tvlauncher.network

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.KeystoreAes

/**
 * O que a ligação com a conta AdGuard DNS do dono guarda na TV (27/11/2026; lógica em [AdGuardDns], no :core).
 * Mesma receita da chave do UniFi ([UnifiArmazem]):
 * - Preferências PRÓPRIAS, "adguard_seguro": o backup comum do painel não leva; o backup completo cifrado leva a chave
 *   (BackupCompleto, junto com a do UniFi).
 * - A chave fica CIFRADA (AES-GCM) com uma chave do Android Keystore, que nunca sai do aparelho.
 * - O painel nunca recebe a chave de volta: só os 4 últimos caracteres.
 */
object AdGuardStore {
    private const val TAG = "TvLauncher.AdGuard"
    private const val ARQUIVO = "adguard_seguro"
    private const val APELIDO = "adguard_chave_api"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARQUIVO, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- a ligação com a conta

    fun servidorId(ctx: Context): String? = prefs(ctx).getString("servidor", null)
    fun aparelhoId(ctx: Context): String? = prefs(ctx).getString("aparelho", null)
    fun hostDot(ctx: Context): String? = prefs(ctx).getString("host", null)
    fun ligada(ctx: Context): Boolean = temChave(ctx) && servidorId(ctx) != null && hostDot(ctx) != null

    fun guardarLigacao(ctx: Context, l: AdGuardDns.Ligacao) {
        prefs(ctx).edit().putString("servidor", l.servidorId).putString("aparelho", l.aparelhoId).putString("host", l.hostDot).commit()
    }

    /** DNS que a TV usava antes de ligar (para voltar ao desligar). "modo|host". */
    fun dnsAnterior(ctx: Context): Dns.Estado? = lerDns(ctx, "dns_antes")

    private fun lerDns(ctx: Context, chave: String): Dns.Estado? {
        val t = prefs(ctx).getString(chave, null) ?: return null
        val modo = runCatching { Dns.Modo.valueOf(t.substringBefore('|')) }.getOrNull() ?: return null
        return Dns.Estado(modo, t.substringAfter('|', "").ifEmpty { null })
    }
    fun guardarDnsAnterior(ctx: Context, e: Dns.Estado) {
        if (!prefs(ctx).contains("dns_antes")) prefs(ctx).edit().putString("dns_antes", "${e.modo}|${e.host.orEmpty()}").apply()
    }

    // ---------------------------------------------------------------- pausa de 5 minutos (AdGuardPause)

    /** Até quando o bloqueio está pausado (ms), ou null sem pausa. Porquê guardar: o alarme e o boot precisam saber. */
    fun pausaAte(ctx: Context): Long? = prefs(ctx).getLong("pausa_ate", 0L).takeIf { it > 0L }

    /** O DNS que a pausa pôs na TV ("modo|host"): o retomar só devolve o AdGuard se o DNS ainda for este. */
    fun dnsPostoNaPausa(ctx: Context): Dns.Estado? = lerDns(ctx, "pausa_dns")

    /**
     * Grava (ou apaga, com null) a pausa e o DNS que ela pôs. commit: o alarme que retoma pode rodar logo depois,
     * noutro processo vivo.
     */
    fun guardarPausa(ctx: Context, ate: Long?, dns: Dns.Estado? = null) {
        val e = prefs(ctx).edit()
        if (ate == null) e.remove("pausa_ate").remove("pausa_dns").remove("pausa_falhas") else e.putLong("pausa_ate", ate).remove("pausa_falhas")
        if (ate != null) { if (dns == null) e.remove("pausa_dns") else e.putString("pausa_dns", "${dns.modo}|${dns.host.orEmpty()}") }
        e.commit()
    }

    /**
     * Quantas vezes seguidas a volta do bloqueio falhou (AdGuardPause.recuoMs decide a espera seguinte). Zera ao pausar
     * e ao apagar a pausa. Devolve o número de antes de somar.
     */
    fun somarFalhaDaPausa(ctx: Context): Int {
        val n = prefs(ctx).getInt("pausa_falhas", 0)
        prefs(ctx).edit().putInt("pausa_falhas", n + 1).commit()
        return n
    }

    // ---------------------------------------------------------------- o que a Família manda para o DNS

    fun familiaLigada(ctx: Context) = prefs(ctx).getBoolean("familia", false)
    fun dormirNoDns(ctx: Context) = prefs(ctx).getBoolean("dormir", true)
    fun youtubeSeguro(ctx: Context) = prefs(ctx).getBoolean("youtube_seguro", true)
    fun buscaSegura(ctx: Context) = prefs(ctx).getBoolean("busca_segura", true)
    fun bloquearAdulto(ctx: Context) = prefs(ctx).getBoolean("adulto", true)
    fun servicos(ctx: Context): Set<String> = prefs(ctx).getStringSet("servicos", emptySet())!!.toSet()

    fun guardarFamilia(ctx: Context, ligada: Boolean, dormir: Boolean, youtube: Boolean, busca: Boolean, adulto: Boolean, servicos: Set<String>) {
        prefs(ctx).edit().putBoolean("familia", ligada).putBoolean("dormir", dormir).putBoolean("youtube_seguro", youtube)
            .putBoolean("busca_segura", busca).putBoolean("adulto", adulto).putStringSet("servicos", servicos).commit()
    }

    /** Última vez que a Família foi gravada no AdGuard (ms) e o que deu ("ok" ou o nome do erro). */
    fun ultimaSincronia(ctx: Context): Pair<Long, String>? =
        prefs(ctx).getString("sincronia", null)?.let { (it.substringBefore('|').toLongOrNull() ?: 0L) to it.substringAfter('|') }
    fun guardarSincronia(ctx: Context, resultado: String) {
        prefs(ctx).edit().putString("sincronia", "${System.currentTimeMillis()}|$resultado").apply()
    }
    /** Assinatura das regras gravadas por último: só grava de novo quando algo mudou. */
    fun assinatura(ctx: Context): String? = prefs(ctx).getString("assinatura", null)
    fun guardarAssinatura(ctx: Context, a: String?) { prefs(ctx).edit().putString("assinatura", a).apply() }

    // ---------------------------------------------------------------- a chave

    fun temChave(ctx: Context): Boolean = prefs(ctx).contains("chave_cifrada")
    fun finalDaChave(ctx: Context): String? = prefs(ctx).getString("chave_final", null)?.let { "…$it" }

    /** Grava a chave (já validada por [AdGuardDns.chaveValida]), cifrada. Trocar a chave esquece a ligação antiga. */
    fun definirChave(ctx: Context, chave: String): Boolean = try {
        val s = KeystoreAes.cifrar(APELIDO, chave.toByteArray(Charsets.US_ASCII))
        val e = prefs(ctx).edit()
        if (chave.takeLast(4) != prefs(ctx).getString("chave_final", null)) e.remove("servidor").remove("aparelho").remove("host").remove("assinatura")
        e.putString("chave_cifrada", s.dadosB64)
            .putString("chave_iv", s.ivB64)
            .putString("chave_final", chave.takeLast(4))
            .commit()
    } catch (e: Exception) {
        Log.w(TAG, "não consegui cifrar a chave: ${e.javaClass.simpleName}")
        false
    }

    /** A chave em claro, só para montar o pedido. Null sem chave ou se o Keystore perdeu a dele. */
    fun chave(ctx: Context): String? {
        val p = prefs(ctx)
        val cifrada = p.getString("chave_cifrada", null) ?: return null
        val iv = p.getString("chave_iv", null) ?: return null
        return try {
            String(KeystoreAes.decifrarB64(APELIDO, cifrada, iv), Charsets.US_ASCII)
        } catch (e: Exception) {
            Log.w(TAG, "não consegui decifrar a chave: ${e.javaClass.simpleName}")   // nunca a chave no log
            null
        }
    }

    /** Apaga tudo da TV (a conta AdGuard não é tocada: o servidor "Sofaly · …" fica lá para o dono apagar no site). */
    fun esquecer(ctx: Context) { prefs(ctx).edit().clear().commit() }
}
