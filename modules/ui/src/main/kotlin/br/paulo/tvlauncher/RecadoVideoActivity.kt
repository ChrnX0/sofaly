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
        val v = intent.getStringExtra(EXTRA_ARQUIVO)?.let { n -> RecadoVideo.lista(this).firstOrNull { it.arquivo == n } }
        if (v != null) cartao(v) else montarLista()
    }

    override fun onRestart() { super.onRestart(); if (intent.getStringExtra(EXTRA_ARQUIVO) == null) montarLista() else finish() }

    private fun cartao(v: RecadoVideo.Video) {
        val depois = Estilo.botao(this, getString(R.string.vid_depois), primario = false).apply { setOnClickListener { finish() } }
        val ver = Estilo.botao(this, getString(R.string.vid_assistir)).apply { setOnClickListener { RecadoVideo.tocar(this@RecadoVideoActivity, v) } }
        setContentView(Estilo.dialogo(this, null, getString(R.string.vid_de, v.quem),
            v.texto, listOf(depois, ver), larguraDp = 720))
        ver.post { ver.requestFocus() }   // depois do layout: senão o Android devolve o foco ao primeiro botão
    }

    private fun montarLista() {
        val (raiz, coluna) = Estilo.telaLista(this, getString(R.string.vid_lista), getString(R.string.vid_lista_det))
        val l = RecadoVideo.lista(this)
        if (l.isEmpty()) coluna.addView(Estilo.linhaTexto(this, getString(R.string.vid_nenhum)), Estilo.lpLinha(this))
        val fmt = android.text.format.DateFormat.getMediumDateFormat(this)
        for (v in l) {
            val det = fmt.format(java.util.Date(v.quando)) + (if (v.texto.isNotEmpty()) " · ${v.texto}" else "")
            coluna.addView(Estilo.linhaOpcao(this, (if (v.visto) "" else "● ") + getString(R.string.vid_de, v.quem), det).apply {
                setOnClickListener { RecadoVideo.tocar(this@RecadoVideoActivity, v) }
                setOnLongClickListener {
                    CaixaTv(this@RecadoVideoActivity).setTitle(getString(R.string.vid_apagar)).setMessage(getString(R.string.vid_de, v.quem))
                        .setPositiveButton(getString(R.string.vid_apagar)) { _, _ -> RecadoVideo.apagar(this@RecadoVideoActivity, v.arquivo); montarLista() }
                        .setNegativeButton(getString(R.string.rec_voltar), null).show()
                    true
                }
            }, Estilo.lpLinha(this))
        }
        setContentView(raiz)
        (coluna.getChildAt(0))?.requestFocus()
    }
}
