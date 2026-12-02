package br.paulo.onetv.celular

import android.content.Context

/** As TVs salvas neste celular (prefs privadas do app; só IP, nome e a impressão do certificado: nada secreto). */
object Tvs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tvs", Context.MODE_PRIVATE)
    fun lista(ctx: Context): List<Pareamento.Tv> = Pareamento.deJson(prefs(ctx).getString("lista", null))
    /** [antiga] = a entrada que o QR lido substitui ([Pareamento.guardar]). */
    fun guardar(ctx: Context, tv: Pareamento.Tv, antiga: Pareamento.Tv? = null) {
        val l = lista(ctx)
        val mover = Pareamento.chavesParaMover(l, tv, antiga)
        prefs(ctx).edit().putString("lista", Pareamento.paraJson(Pareamento.guardar(l, tv, antiga))).apply()
        mover.forEach { mudarChave(ctx, it, Pareamento.chave(tv)) }
    }

    /**
     * A TV ganhou nome no Tailscale (ou id) e a [Pareamento.chave] dela mudou: o que o app guarda por TV vai junto, a
     * chave de aparelho, as chaves do relay, a "última TV" e o "já perguntou fora de casa" (caça 02/12/2026). Sem isso o
     * controle pedia o PIN de novo e o relay parava. Não sobrescreve o que já houver na chave nova.
     */
    private fun mudarChave(ctx: Context, de: String, para: String) {
        fun mover(nome: String, kDe: String, kPara: String) {
            val p = ctx.getSharedPreferences(nome, Context.MODE_PRIVATE)
            if (!p.contains(kDe)) return
            val e = p.edit()
            if (!p.contains(kPara)) when (val v = p.all[kDe]) {
                is String -> e.putString(kPara, v)
                is Boolean -> e.putBoolean(kPara, v)
            }
            e.remove(kDe).apply()
        }
        mover("aparelho", de, para)                                  // ChaveAparelho
        mover("relay", "tv:$de", "tv:$para")                         // RelayCelular
        mover("controle", "fora_perguntou:$de", "fora_perguntou:$para")   // ForaDeCasa
        val c = ctx.getSharedPreferences("controle", Context.MODE_PRIVATE)
        if (c.getString("ultima", null) == de) c.edit().putString("ultima", para).apply()   // ApiTv.ultima
    }
    /** Esquecer apaga também o acesso: a chave de aparelho, as chaves do relay e a "última TV" (revisor 26/11). */
    fun esquecer(ctx: Context, tv: Pareamento.Tv) {
        prefs(ctx).edit().putString("lista", Pareamento.paraJson(lista(ctx).filter { !Pareamento.mesma(it, tv) })).apply()
        ChaveAparelho.esquecer(ctx, tv)
        RelayCelular.esquecer(ctx, tv)
        if (ApiTv.ultima(ctx)?.let { Pareamento.mesma(it, tv) } == true) {
            ApiTv.esquecerUltima(ctx)
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(ControleNotificacao.ID)
        }
    }
    /** A TV disse o próprio nome ([Pareamento.renomear]): atualiza a lista sem mudar a ordem. */
    fun renomear(ctx: Context, tv: Pareamento.Tv, nome: String?) {
        val nova = Pareamento.renomear(lista(ctx), tv, nome) ?: return
        prefs(ctx).edit().putString("lista", Pareamento.paraJson(nova)).apply()
    }
    fun porChave(ctx: Context, chave: String?): Pareamento.Tv? = lista(ctx).firstOrNull { Pareamento.chave(it) == chave }
    fun porIp(ctx: Context, ip: String?): Pareamento.Tv? = lista(ctx).firstOrNull { it.ip == ip }
}
