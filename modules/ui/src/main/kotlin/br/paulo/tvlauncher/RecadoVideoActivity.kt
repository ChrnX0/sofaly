package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import br.paulo.tvlauncher.family.RecadoVideo
import br.paulo.tvlauncher.panel.texto

/**
 * O cartão "Vídeo de Ana · OK para assistir" (com [EXTRA_ARQUIVO]) ou a lista "Vídeos da família" (sem ele). OK
 * assiste no nosso player; na lista, cada linha tem quem mandou, quando e o recado.
 */
class RecadoVideoActivity : Activity() {
    companion object { const val EXTRA_ARQUIVO = TvScreens.VIDEO_MESSAGE_EXTRA_FILE }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        // A lista confere cada arquivo no disco e espera a trava do RecadoVideo (a mesma de quem baixa um vídeo novo):
        // lida no fundo, a tela se monta quando chega (caça 03/12/2026).
        val arquivo = intent.getStringExtra(EXTRA_ARQUIVO)
        recarregar { l ->
            val v = arquivo?.let { n -> l.firstOrNull { it.arquivo == n } }
            if (v != null) cartao(v) else montarLista(l)
        }
    }

    override fun onRestart() { super.onRestart(); if (intent.getStringExtra(EXTRA_ARQUIVO) == null) recarregar { montarLista(it) } else finish() }

    /** Lê a lista fora da thread da tela (e faz [antes] lá, se houver) e entrega a [pronto] na thread da tela. */
    private fun recarregar(antes: ((android.content.Context) -> Unit)? = null, pronto: (List<RecadoVideo.Video>) -> Unit) {
        val app = applicationContext
        Fundo.rodar("recado-lista") {
            antes?.invoke(app)
            val l = RecadoVideo.lista(app)
            runOnUiThread { if (!isFinishing && !isDestroyed) pronto(l) }
        }
    }

    private fun cartao(v: RecadoVideo.Video) {
        val depois = Estilo.botao(this, getString(R.string.vid_depois), primario = false).apply { setOnClickListener { finish() } }
        val ver = Estilo.botao(this, getString(R.string.vid_assistir)).apply { setOnClickListener { RecadoVideo.tocar(this@RecadoVideoActivity, v) } }
        setContentView(Estilo.dialogo(this, null, getString(R.string.vid_de, v.quem),
            v.texto, listOf(depois, ver), larguraDp = 720))
        ver.post { ver.requestFocus() }   // depois do layout: senão o Android devolve o foco ao primeiro botão
    }

    private fun montarLista(l: List<RecadoVideo.Video>) {
        val (raiz, coluna) = Estilo.telaLista(this, getString(R.string.vid_lista), getString(R.string.vid_lista_det))
        if (l.isEmpty()) coluna.addView(Estilo.linhaTexto(this, getString(R.string.vid_nenhum)), Estilo.lpLinha(this))
        val fmt = android.text.format.DateFormat.getMediumDateFormat(this)
        for (v in l) {
            // "Novo" vai na linha de baixo: o "●" na frente do nome somava com a marca de foco (auditoria 24/11/2026)
            val det = listOfNotNull(if (v.visto) null else getString(R.string.vid_novo), fmt.format(java.util.Date(v.quando)),
                v.texto.takeIf { it.isNotEmpty() }).joinToString(" · ")
            coluna.addView(Estilo.linhaOpcao(this, getString(R.string.vid_de, v.quem), det).apply {
                setOnClickListener { RecadoVideo.tocar(this@RecadoVideoActivity, v) }
                setOnLongClickListener {
                    CaixaTv(this@RecadoVideoActivity).setTitle(getString(R.string.vid_apagar)).setMessage(getString(R.string.vid_de, v.quem))
                        .setPositiveButton(getString(R.string.vid_apagar)) { _, _ ->
                            recarregar({ RecadoVideo.apagar(it, v.arquivo) }) { montarLista(it) }
                        }
                        .setNegativeButton(getString(R.string.rec_voltar), null).show()
                    true
                }
            }, Estilo.lpLinha(this))
        }
        setContentView(raiz)
        (coluna.getChildAt(0))?.requestFocus()
    }
}
