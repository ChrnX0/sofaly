package br.paulo.tvlauncher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.web.LiveChannels
import br.paulo.tvlauncher.web.LiveCheck
import br.paulo.tvlauncher.web.LiveStatus

/**
 * Lista da TV ao vivo oficial (02/12/2026): cada emissora com "Ao vivo agora" ou "Fora do ar agora".
 *
 * Porquê: a pessoa não deve apertar OK num canal e ver tela preta porque a live não está no ar. Para quê: escolher só o
 * que está passando, com a origem dita com clareza (live oficial da emissora no YouTube, ou o sinal que o próprio órgão
 * libera, como a TV Câmara). Como: o estado vem de [LiveStatus] (página /live, de graça, guardada 5 minutos), buscado
 * em paralelo fora da tela; cada linha abre [LiveTvActivity] com o canal. Mesmo molde das outras listas ([Estilo.telaLista]).
 */
class LiveTvListActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        // Versão da Play: o catálogo oficial está desligado (PlayPolicy.Power.OFFICIAL_CATALOG); quem chega por busca,
        // voz ou IA volta (caça 03/12/2026).
        if (!br.paulo.tvlauncher.player.CatalogoOficialConfig.existe()) { finish(); return }
        // Modo infantil: as lives são de emissoras de notícia, fora das categorias que os pais marcaram (caça
        // 02/12/2026). O card some da HOME; quem chega por outro caminho (busca, voz) volta.
        if (runCatching { br.paulo.tvlauncher.player.PlayerArmazem.parental(this).infantil }.getOrDefault(false)) { finish(); return }
        val (raiz, coluna) = Estilo.telaLista(this, getString(R.string.live_tv_title), getString(R.string.live_tv_sub))
        val estados = ArrayList<Pair<LiveChannels.Channel, TextView>>()
        for (c in LiveChannels.ALL) {
            val origem = getString(when { c.hls != null -> R.string.live_via_direct; !c.embeds -> R.string.live_via_youtube_app; else -> R.string.live_via_youtube })
            val estado = Estilo.texto(this, Estilo.Papel.CORPO, rotulo(LiveStatus.cached(c)))
            coluna.addView(Estilo.linhaOpcao(this, c.name, origem, estado).apply {
                setOnClickListener {
                    startActivity(Intent(this@LiveTvListActivity, LiveTvActivity::class.java).putExtra(LiveTvActivity.EXTRA_CANAL, c.id))
                }
            }, Estilo.lpLinha(this))
            estados += c to estado
        }
        setContentView(raiz)
        (coluna.getChildAt(0))?.requestFocus()
        // Uma busca por canal, todas juntas; cada resposta atualiza só a linha dela. Falha de rede = "Fora do ar".
        for ((c, tv) in estados) Fundo.rodar("live-status-${c.id}") {
            val s = LiveStatus.check(c)
            tv.post { if (!isFinishing && !isDestroyed) tv.text = rotulo(s) }
        }
    }

    /** null = ainda buscando. Evento agendado conta como fora do ar: não há o que assistir agora. */
    private fun rotulo(s: LiveCheck.State?): String = getString(when (s) {
        null -> R.string.live_checking
        LiveCheck.State.LIVE -> R.string.live_now
        else -> R.string.live_off
    })
}
