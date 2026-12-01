package br.paulo.tvlauncher

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import br.paulo.tvlauncher.resources.R

/**
 * A pergunta na TV (Confirmações). Mesmo jeito da ConfirmarIaActivity: foco começa em
 * "Negar", ◀ ▶ trocam, OK escolhe, VOLTAR nega, 60 s sem resposta nega.
 */
class PerguntaTvActivity : Activity() {
    private var respondido = false
    private var pergunta = 0L
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        val (titulo, oQue, quem) = ConfirmacoesTv.atual() ?: run { respondido = true; finish(); return }
        pergunta = ConfirmacoesTv.atualId() ?: 0L
        fun botao(t: String, aoClicar: () -> Unit) = Estilo.botao(this, t).apply { setOnClickListener { aoClicar() } }
        val negar = botao(getString(R.string.cf_negar)) { responder(false) }
        val permitir = botao(getString(R.string.cf_permitir)) { responder(true) }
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

    @Deprecated("API antiga, mas é a que existe em Activity (sem AndroidX)")
    override fun onBackPressed() = responder(false)

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacksAndMessages(null)
        if (!respondido) { respondido = true; ConfirmacoesTv.responder(pergunta, false) }
    }
}
