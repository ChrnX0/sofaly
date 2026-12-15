package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.ContinuarOutraTv

/** O cartão "Continuar de onde parou?" (processo principal). */
class ContinuarActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        // Sem convite valendo (venceu enquanto a pessoa chegava aqui): diz o motivo em vez de piscar e sumir.
        val c = ContinuarOutraTv.pendente() ?: run {
            TvNotice.quick(this, getString(R.string.aviso_continuar_titulo), getString(R.string.aviso_continuar_texto)); finish(); return
        }
        val tipo = JuntoRegras.tipoDaChave(c.chave)
        val podeAbrir = c.url != null || tipo == JuntoRegras.Tipo.CANAL
        val depois = Estilo.botao(this, getString(R.string.junto_agora_nao), primario = false).apply {
            setOnClickListener { ContinuarOutraTv.esquecer(); finish() }
        }
        val continuar = Estilo.botao(this, getString(if (podeAbrir) R.string.cont_continuar else R.string.cont_buscar)).apply {
            setOnClickListener {
                ContinuarOutraTv.esquecer()
                try {
                    val url = c.url   // local: o Kotlin não faz smart cast em propriedade de outro módulo (JuntoRegras mora no :system)
                    when {
                        url != null -> VodActivity.abrirUrlEm(this@ContinuarActivity, url, c.titulo, c.posMs)
                        tipo == JuntoRegras.Tipo.CANAL -> startActivity(Intent(this@ContinuarActivity, PlayerActivity::class.java)
                            .putExtra(PlayerActivity.EXTRA_CANAL_NOME, c.chave.removePrefix("canal:")))
                        else -> startActivity(Intent(this@ContinuarActivity, BuscaActivity::class.java))
                    }
                } catch (_: Exception) {} // prévia opcional do item; sem ela a lista continua usável
                finish()
            }
        }
        val texto = getString(if (tipo == JuntoRegras.Tipo.CANAL) R.string.cont_texto_canal else R.string.cont_texto,
            c.titulo, JuntoRegras.tempo(c.posMs), EntreTvs.nome(this, c.de))
        setContentView(Estilo.dialogo(this, null, getString(R.string.cont_pergunta), texto, listOf(depois, continuar), larguraDp = 760))
        continuar.post { continuar.requestFocus() }
    }
}
