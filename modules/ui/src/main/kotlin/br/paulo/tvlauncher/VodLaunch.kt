package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.LegendaExterna

/**
 * Como se abre o player de filmes e séries ([VodActivity]): os pedidos (Intent) de filme, episódio, endereço da rede,
 * add-on e trailer, em arquivo próprio (Refatoração G, 10/12/2026: VodActivity.kt tinha 694 linhas). O corpo veio sem
 * mudar uma letra, dentro de `with(VodActivity)`, para enxergar os EXTRA_* pelos mesmos nomes (o mesmo jeito do
 * StyleList e do StyleCard). Quem chama continua chamando `VodActivity.abrir...`: lá cada função só repassa para cá.
 */
object VodLaunch {
    /**
     * "Áudios que não mudam" (Paulo, 18/11/2026): visto na Sala, os filmes da lista têm UMA faixa de áudio só ("Duna":
     * AAC estéreo; "Sem Deixar Vestígios LEG": inglês). O dublado e o legendado são arquivos diferentes. Com isto o ▼
     * do player oferece a outra versão e troca na hora, no mesmo ponto do filme.
     */
    fun comOutraVersao(i: Intent, fonteId: String, id: String, extensao: String, titulo: String, versao: Idioma.Versao): Intent = with(VodActivity) {
        i.putExtra(EXTRA_ALT_FONTE, fonteId).putExtra(EXTRA_ALT_ID, id).putExtra(EXTRA_ALT_EXT, extensao)
                .putExtra(EXTRA_ALT_TITULO, titulo).putExtra(EXTRA_ALT_VERSAO, versao.name)
    }

    /** Põe no Intent o que a busca de legenda precisa (sem nada, a busca usa o título da tela). */
    fun comBusca(i: Intent, b: LegendaExterna.Busca?): Intent = with(VodActivity) {
        if (b == null) i else i.putExtra(EXTRA_LEG_NOME, b.nome)
            .putExtra(EXTRA_LEG_ANO, b.ano ?: 0).putExtra(EXTRA_LEG_TEMP, b.temporada ?: -1).putExtra(EXTRA_LEG_EP, b.episodio ?: -1).putExtra(EXTRA_TMDB, b.tmdb ?: 0)
            .putExtra(EXTRA_LEG_VERSAO, b.versao.name)
    }

    /** Põe a cortina de abertura no pedido (imagem pode faltar: aí só o título sobre o fundo). */
    fun comCortina(i: Intent, imagem: String?, linha: String, titulo: String): Intent = with(VodActivity) {
        i.putExtra(EXTRA_CORTINA_IMAGEM, imagem).putExtra(EXTRA_CORTINA_LINHA, linha).putExtra(EXTRA_CORTINA_TITULO, titulo)
    }

    fun abrir(ctx: Context, tipo: String, fonteId: String, id: String, extensao: String, titulo: String, doComeco: Boolean = false,
              busca: LegendaExterna.Busca? = null, mexer: (Intent) -> Intent = { it }) { with(VodActivity) {
                ctx.startActivity(mexer(comBusca(intent(ctx, tipo, fonteId, id, extensao, titulo, doComeco), busca)))
    } }

    /** Mídia da rede (07/11/2026): toca um endereço da rede (http do DLNA, smb://, jellyfin://, plex://, webdav://; ver FontesMidia). */
    fun abrirUrl(ctx: Context, url: String, titulo: String) { with(VodActivity) {
                ctx.startActivity(Intent(ctx, VodActivity::class.java)
                    .putExtra(EXTRA_TIPO, TIPO_FILME).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITULO, titulo))
    } }

    /** Vídeo achado no navegador (01/12/2026): leva o Referer e o User-Agent da página, que muitos servidores exigem. */
    fun abrirUrlComCabecalhos(ctx: Context, url: String, titulo: String, cabecalhos: Map<String, String>) { with(VodActivity) {
                val b = android.os.Bundle()
                cabecalhos.filterKeys { AddonsProtocolo.cabecalhoPermitido(it) }.forEach { (k, v) -> b.putString(k, v) }
                ctx.startActivity(Intent(ctx, VodActivity::class.java)
                    .putExtra(EXTRA_TIPO, TIPO_FILME).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITULO, titulo).putExtra(EXTRA_CABECALHOS, b))
    } }

    /**
     * Fonte de um addon (16/11/2026, AddonsActivity): endereço http(s) direto, a posição guardada pelo id do vídeo no
     * addon ([chavePos], ex.: "addon:tt123:1:2"; o endereço muda a cada pedido) e os cabeçalhos que o addon pediu
     * (só os de [AddonsProtocolo.cabecalhoPermitido]). Com resultado: o fim do episódio decide o próximo.
     */
    fun abrirAddon(act: Activity, codigo: Int, url: String, titulo: String, chavePos: String, episodio: Boolean,
                   cabecalhos: Map<String, String>, addonTipo: String? = null, addonId: String? = null) { with(VodActivity) {
                val b = android.os.Bundle()
                cabecalhos.filterKeys { AddonsProtocolo.cabecalhoPermitido(it) }.forEach { (k, v) -> b.putString(k, v) }
                act.startActivityForResult(Intent(act, VodActivity::class.java)
                    .putExtra(EXTRA_TIPO, if (episodio) TIPO_EPISODIO else TIPO_FILME).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITULO, titulo)
                    .putExtra(EXTRA_CHAVE_POS, chavePos).putExtra(EXTRA_CABECALHOS, b)
                    .putExtra(EXTRA_ADDON_TIPO, addonTipo).putExtra(EXTRA_ADDON_ID, addonId).putExtra(EXTRA_DE_ADDON, true), codigo)
    } }

    /** "Continuar de onde parou?" vindo de outra TV da casa (degrau 4): o mesmo endereço, a partir de [posMs]. */
    fun abrirUrlEm(ctx: Context, url: String, titulo: String, posMs: Long) { with(VodActivity) {
                ctx.startActivity(Intent(ctx, VodActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_TIPO, TIPO_FILME).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITULO, titulo).putExtra("inicio_ms", posMs))
    } }

    /** Endereço da rede com resultado (ideia 29: a pasta do "Na rede" emenda o próximo arquivo). */
    fun abrirUrlComResultado(act: Activity, codigo: Int, url: String, titulo: String) { with(VodActivity) {
                act.startActivityForResult(Intent(act, VodActivity::class.java)
                    .putExtra(EXTRA_TIPO, TIPO_FILME).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITULO, titulo), codigo)
    } }

    /** Para quem quer saber se o vídeo foi até o fim (séries: próximo episódio). */
    fun abrirComResultado(act: Activity, codigo: Int, tipo: String, fonteId: String, id: String, extensao: String, titulo: String,
                          doComeco: Boolean = false, chaveIdioma: String = "", busca: LegendaExterna.Busca? = null,
                          extra: (Intent) -> Intent = { it }) { with(VodActivity) {
                act.startActivityForResult(extra(comBusca(intent(act, tipo, fonteId, id, extensao, titulo, doComeco).putExtra(EXTRA_IDIOMA, chaveIdioma), busca)), codigo)
    } }

    /** Um construtor só para o pedido do título (TvScreens.vodIntent): o VodTv, no :system, abre pelo mesmo. */
    internal fun intent(ctx: Context, tipo: String, fonteId: String, id: String, extensao: String, titulo: String, doComeco: Boolean) = with(VodActivity) {
        TvScreens.vodIntent(ctx, tipo, fonteId, id, extensao, titulo, doComeco)
    }

    /**
     * Trailer no app do YouTube (11/11/2026; 18/11/2026: TrailerTv). Aceita qualquer forma de link do YouTube
     * (TrailerLink.codigo). Antes de abrir, avisa o processo principal (VigiaTrailer): VOLTAR ou o fim do trailer
     * fecham o YouTube e devolvem esta ficha. Sem o app do YouTube para TV, o Android escolhe quem abre o link.
     */
    fun abrirTrailer(ctx: Context, link: String) { with(VodActivity) {
                val codigo = TrailerLink.codigo(link) ?: return
                val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(TrailerLink.link(codigo))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val noApp = Intent(i).setPackage(TrailerLink.YOUTUBE_TV)
                val temApp = runCatching { ctx.packageManager.getPackageInfo(TrailerLink.YOUTUBE_TV, 0) }.isSuccess
                if (temApp) TrailerReceiver.avisar(ctx, (ctx as? Activity)?.javaClass?.name)
                runCatching { ctx.startActivity(if (temApp) noApp else i) }.recoverCatching { ctx.startActivity(i) }
                    .onFailure { android.widget.Toast.makeText(ctx, R.string.trailer_sem_app, android.widget.Toast.LENGTH_SHORT).show() }
    } }
}
