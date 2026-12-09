package br.paulo.tvlauncher

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import br.paulo.tvlauncher.input.TeclaDoControle
import br.paulo.tvlauncher.resources.R

/**
 * A pergunta na TV (Confirmações). Mesmo jeito da ConfirmarIaActivity: foco começa em
 * "Negar", ◀ ▶ trocam, OK escolhe, VOLTAR nega, 60 s sem resposta nega.
 * Pergunta "só controle" (ConfirmacoesTv.atualSoControle, 02/12/2026): "Permitir" só com o OK de um controle de verdade
 * (TeclaDoControle); tecla injetada pelo shell ou clique de acessibilidade não aprovam.
 */
class PerguntaTvActivity : Activity() {
    private var respondido = false
    private var pergunta = 0L
    private val ui = Handler(Looper.getMainLooper())
    private var controle: TeclaDoControle? = null
    // Verdadeiro só DURANTE a entrega de um OK físico (dispatchKeyEvent): o clique que ele gera é síncrono.
    private var okFisicoAgora = false

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        val (titulo, oQue, quem) = ConfirmacoesTv.atual() ?: run { respondido = true; finish(); return }
        pergunta = ConfirmacoesTv.atualId() ?: 0L
        if (ConfirmacoesTv.atualSoControle()) controle = TeclaDoControle()
        fun botao(t: String, aoClicar: () -> Unit) = Estilo.botao(this, t).apply { setOnClickListener { aoClicar() } }
        val negar = botao(getString(R.string.cf_negar)) { responder(false) }
        val permitir = botao(getString(R.string.cf_permitir)) {
            if (controle == null || okFisicoAgora) responder(true)
            else AvisoTv.rapido(this, titulo, getString(R.string.emp_so_controle))
        }
        // Diálogo único do sistema de design (Estilo.dialogo).
        setContentView(Estilo.dialogo(this, titulo, oQue,
            getString(R.string.cf_pedido_por, quem), listOf(negar, permitir)))
        negar.requestFocus()   // o padrão é o seguro
        ui.postDelayed({ responder(false) }, ConfirmacoesTv.ESPERA_MS)
    }

    private fun responder(sim: Boolean) {
        if (respondido) return
        respondido = true
        finish()   // fecha antes: o que a ação abrir fica por cima
        ConfirmacoesTv.responder(pergunta, sim)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        okFisicoAgora = controle?.okFisico(e) == true
        try { return super.dispatchKeyEvent(e) } finally { okFisicoAgora = false }
    }

    @Deprecated("API antiga, mas é a que existe em Activity (sem AndroidX)")
    override fun onBackPressed() = responder(false)

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacksAndMessages(null)
        // Recriada (idioma, tema, tamanho da letra): a tela nova mostra a mesma pergunta; negar aqui a respondia por cima (09/12/2026).
        if (!respondido && !isChangingConfigurations) { respondido = true; ConfirmacoesTv.responder(pergunta, false) }
    }
}
