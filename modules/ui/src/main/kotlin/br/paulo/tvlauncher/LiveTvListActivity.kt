package br.paulo.tvlauncher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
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
        // 02/12/2026). O card some da HOME; quem chega por outro caminho (busca, voz) volta. As regras são um arquivo
        // (parental.json): lidas em Fundo (03/12/2026); a lista só se monta depois da resposta.
        Fundo.rodar("live-parental") {
            val infantil = runCatching { br.paulo.tvlauncher.player.PlayerArmazem.parental(this).infantil }.getOrDefault(false)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (infantil) finish() else montar()
            }
        }
    }

    private fun montar() {
        val (raiz, coluna) = Estilo.telaLista(this, getString(R.string.live_tv_title), getString(R.string.live_tv_sub))
        // Os do país da TV primeiro, depois os na língua dela (03/12/2026): o país e a língua vêm do idioma do sistema.
        val local = java.util.Locale.getDefault()
        val estados = ArrayList<Pair<LiveChannels.Channel, TextView>>()
        val linhas = LinkedHashMap<String, View>()
        // Filtro de país (03/12/2026) e recusas lembradas do player embutido (10/12/2026): prefs do player, já lidas aqui.
        val prefs = getSharedPreferences(Prefs.PLAYER, MODE_PRIVATE)
        fun embutido(c: LiveChannels.Channel) = LiveChannels.opensEmbedded(c, prefs.getLong(LiveChannels.refusalKey(c), 0L), System.currentTimeMillis())
        for (c in LiveChannels.ordered(local.country, local.language)) {
            val origem = getString(if (embutido(c)) R.string.live_via_youtube else R.string.live_via_youtube_app)
            val estado = Estilo.texto(this, Estilo.Papel.CORPO, rotulo(LiveStatus.cached(c)))
            linhas[c.id] = Estilo.linhaOpcao(this, c.name, origem, estado).apply {
                setOnClickListener {
                    // Canal que não deixa embutir vai direto ao app do YouTube: sem subir o processo :browser e o WebView
                    // só para ouvir o erro 150 (~4 s de tela preta, Sala 10/12/2026). Sem o app, tenta pelo player.
                    val direto = !embutido(c) && runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(LiveChannels.youtubeAppUri(c))))
                    }.isSuccess
                    if (!direto) startActivity(Intent(this@LiveTvListActivity, LiveTvActivity::class.java).putExtra(LiveTvActivity.EXTRA_CANAL, c.id))
                }
            }
            estados += c to estado
        }
        val escolhas = listOf(LiveChannels.ALL_COUNTRIES) + LiveChannels.countryChoices(local.country, local.language)
        var escolha = prefs.getString(CHAVE_PAIS, LiveChannels.ALL_COUNTRIES).orEmpty().let { if (it in escolhas) it else LiveChannels.ALL_COUNTRIES }
        val valorPais = Estilo.texto(this, Estilo.Papel.CORPO, nomePais(escolha))
        val linhaPais = Estilo.linhaOpcao(this, getString(R.string.live_country), null, valorPais)
        fun mostrar() {
            while (coluna.childCount > 1) coluna.removeViewAt(1)
            for (c in LiveChannels.filtered(escolha, local.country, local.language)) linhas[c.id]?.let { coluna.addView(it, Estilo.lpLinha(this)) }
        }
        linhaPais.setOnClickListener {
            Estilo.lista(this, getString(R.string.live_country), escolhas.map { nomePais(it) }, marcadas = listOf(escolhas.indexOf(escolha))) { i ->
                val nova = escolhas.getOrNull(i) ?: return@lista
                escolha = nova
                prefs.edit().putString(CHAVE_PAIS, nova).apply()
                valorPais.text = nomePais(nova)
                mostrar()
                linhaPais.requestFocus()
            }
        }
        coluna.addView(linhaPais, Estilo.lpLinha(this))
        mostrar()
        setContentView(raiz)
        // O foco começa no 1º canal (o filtro fica logo acima, a uma tecla).
        (coluna.getChildAt(1) ?: linhaPais).requestFocus()
        // Uma busca por canal, todas juntas; cada resposta atualiza só a linha dela. Falha de rede = "Fora do ar".
        for ((c, tv) in estados) Fundo.rodar("live-status-${c.id}") {
            val s = LiveStatus.check(c)
            tv.post { if (!isFinishing && !isDestroyed) tv.text = rotulo(s) }
        }
    }

    /** Nome da escolha do filtro no idioma da TV: o país pelo próprio sistema (ICU), "Internacional" e "Todos os países" pelas strings. */
    private fun nomePais(escolha: String): String = when (escolha) {
        LiveChannels.ALL_COUNTRIES -> getString(R.string.live_country_all)
        LiveChannels.INTERNATIONAL -> getString(R.string.live_country_intl)
        else -> CountryNames.nome(escolha, CountryNames.locale(this)).ifBlank { escolha.uppercase() }
    }

    /** null = ainda buscando. Evento agendado conta como fora do ar: não há o que assistir agora. */
    private fun rotulo(s: LiveCheck.State?): String = getString(when (s) {
        null -> R.string.live_checking
        LiveCheck.State.LIVE -> R.string.live_now
        else -> R.string.live_off
    })

    private companion object { const val CHAVE_PAIS = "live_pais" }
}
