package br.paulo.onetv.celular

import android.content.Context

/** As TVs salvas neste celular (prefs privadas do app; só IP, nome e a impressão do certificado: nada secreto). */
object Tvs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tvs", Context.MODE_PRIVATE)
    fun lista(ctx: Context): List<Pareamento.Tv> = Pareamento.deJson(prefs(ctx).getString("lista", null))
    /**
     * [antiga] = a entrada que o QR lido substitui ([Pareamento.guardar]). Quem muda a lista é um por vez (@Synchronized
     * aqui, em [esquecer] e em [renomear]): a tela e as perguntas de fundo leem, mudam e regravam a lista inteira, e ao
     * mesmo tempo uma apagava a TV que a outra acabara de salvar (24/12/2026).
     */
    @Synchronized fun guardar(ctx: Context, tv: Pareamento.Tv, antiga: Pareamento.Tv? = null) {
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
    /**
     * Esquecer apaga também o acesso: a chave de aparelho, as chaves do relay e a "última TV" (revisor 26/11), e ainda o
     * "já perguntou fora de casa", o que o [ApiTv] lembra desta TV na memória e o cookie da sessão do painel (checklist
     * 404, 03/12/2026). Só no celular: quem tira o acesso na TV é o painel dela, em "Celulares com acesso".
     * A "última TV" é conferida ANTES de tirar a TV da lista: [ApiTv.ultima] procura na lista, e depois de regravada ela
     * não achava mais nada, então a notificação do controle e a "última TV" ficavam para uma TV esquecida (caça 03/12).
     */
    @Synchronized fun esquecer(ctx: Context, tv: Pareamento.Tv) {
        val eraUltima = ApiTv.ultima(ctx)?.let { Pareamento.mesma(it, tv) } == true
        val ficam = lista(ctx).filter { !Pareamento.mesma(it, tv) }
        prefs(ctx).edit().putString("lista", Pareamento.paraJson(ficam)).apply()
        ChaveAparelho.esquecer(ctx, tv)
        RelayCelular.esquecer(ctx, tv)
        ctx.getSharedPreferences("controle", Context.MODE_PRIVATE).edit().remove("fora_perguntou:" + Pareamento.chave(tv)).apply()
        ApiTv.esquecer(tv)
        // O cookie do WebView é por endereço: outra TV salva no mesmo IP (outra casa) ainda usa a mesma sessão.
        if (ficam.none { it.ip == tv.ip }) ApiTv.apagarSessao(tv)
        if (eraUltima) {
            ApiTv.esquecerUltima(ctx)
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(ControleNotificacao.ID)
        }
    }
    /** A TV disse o próprio nome ([Pareamento.renomear]): atualiza a lista sem mudar a ordem. */
    /** true = o nome mudou: quem está com a TV na tela precisa redesenhar. */
    @Synchronized fun renomear(ctx: Context, tv: Pareamento.Tv, nome: String?): Boolean {
        val nova = Pareamento.renomear(lista(ctx), tv, nome) ?: return false
        prefs(ctx).edit().putString("lista", Pareamento.paraJson(nova)).apply()
        return true
    }
    fun porChave(ctx: Context, chave: String?): Pareamento.Tv? = lista(ctx).firstOrNull { Pareamento.chave(it) == chave }
    /**
     * A [tv] como está salva AGORA (IP, nome ou certificado novos), ou null se foi esquecida. Pela chave; se ela mudou (a TV
     * ganhou nome no Tailscale), pelo certificado fixado, que é o mesmo.
     */
    fun atual(ctx: Context, tv: Pareamento.Tv): Pareamento.Tv? =
        porChave(ctx, Pareamento.chave(tv)) ?: lista(ctx).firstOrNull { tv.fp.isNotEmpty() && it.fp == tv.fp }
    fun porIp(ctx: Context, ip: String?): Pareamento.Tv? = lista(ctx).firstOrNull { it.ip == ip }
}
