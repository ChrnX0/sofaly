package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.alarm.AcenderTela
import br.paulo.tvlauncher.mcp.ComandosIa
import br.paulo.tvlauncher.network.TvWakeRetry
import br.paulo.tvlauncher.player.CanalTv

/**
 * "Começa em 2 min: Palmeiras x Santos, no SporTV. Assistir?" Foco em Assistir (quem marcou quer ver); sem resposta em
 * 90 s fecha sozinha. Com [acordar], acende a tela como o despertador.
 */
class LembreteActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())

    // Players, proposta C, B8 (20/11/2026): com a TV apagada, o lembrete insiste em ligar a TV pelo HDMI-CEC como o
    // despertador (TvWakeRetry): o Android pede uma vez só e a LG às vezes não ouve. Para quando alguém aperta uma tecla.
    @Volatile private var aberta = false
    @Volatile private var alguemMexeu = false
    private var tentativasTv = 0
    private val ligarTv = object : Runnable {
        override fun run() {
            if (!TvWakeRetry.tentar(aberta, alguemMexeu)) return
            tentativasTv++
            val app = applicationContext
            val n = tentativasTv
            Fundo.rodar("lembrete-cec") {
                val r = TvShell.run(app, TvWakeRetry.COMANDO, 15_000)
                Log.i("TvLauncher.Lembrete", "ligar a TV pelo CEC, tentativa $n: ${if (r == null) "sem shell" else "pedido"}")
            }
            TvWakeRetry.proxima(tentativasTv)?.let { ui.postDelayed(this, it) }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        alguemMexeu = true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        if (VigiaAtualizacao.fechada(this)) return
        montar()
    }

    /**
     * Outro programa vai começar com a pergunta anterior ainda na tela (a tela é singleTop: o pedido novo chega aqui). Sem
     * isto o segundo lembrete sumia, até o "Troque sozinho" (24/12/2026). O que saiu da tela vira aviso curto.
     */
    override fun onNewIntent(novo: android.content.Intent) {
        super.onNewIntent(novo)
        val antes = intent
        setIntent(novo)
        ui.removeCallbacksAndMessages(null)
        aberta = false; alguemMexeu = false; tentativasTv = 0
        if (antes.getStringExtra("canal") != novo.getStringExtra("canal") || antes.getLongExtra("inicio", 0L) != novo.getLongExtra("inicio", 0L))
            TvNotice.quick(applicationContext, getString(R.string.lb_comeca_as, TimeText.clock(antes.getLongExtra("inicio", 0L))),
                listOf(antes.getStringExtra("titulo").orEmpty(), antes.getStringExtra("nome").orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), 12)
        montar()
    }

    private fun montar() {
        if (intent.getBooleanExtra("acordar", false)) {
            AcenderTela.em(this)
            aberta = true
            TvWakeRetry.proxima(0)?.let { ui.postDelayed(ligarTv, it) }
        }
        val canal = intent.getStringExtra("canal").orEmpty()
        val titulo = intent.getStringExtra("titulo").orEmpty()
        val nome = intent.getStringExtra("nome").orEmpty()
        val inicio = intent.getLongExtra("inicio", 0L)
        val assistir = Estilo.botao(this, getString(R.string.lb_assistir)).apply {
            setOnClickListener {
                CanalTv.tocar(applicationContext, ComandosIa.Acao.TocarCanal(nome, canalId = canal, nomeCanal = nome))
                finish()
            }
        }
        if (intent.getBooleanExtra("trocar", false)) { montarTroca(canal, nome, titulo); return }
        val fechar = Estilo.botao(this, getString(R.string.lb_agora_nao), primario = false).apply { setOnClickListener { finish() } }
        val quando = if (inicio <= System.currentTimeMillis()) getString(R.string.lb_comecou) else getString(R.string.lb_comeca_as, TimeText.clock(inicio))
        // Sem nome do canal, "Começou agora, em ." era frase quebrada (varredura 01/12).
        setContentView(Estilo.dialogo(this, getString(R.string.lb_lembrete), titulo, if (nome.isBlank()) quando else getString(R.string.lb_quando_em, quando, nome), listOf(fechar, assistir)))
        assistir.requestFocus()
        ui.postDelayed({ if (!isFinishing) finish() }, 90_000L)
    }

    /**
     * "Troque sozinho na hora" (ideia 85): conta 10 s e muda para o canal. O foco começa em "Não trocar": OK ou VOLTAR
     * desistem; "Trocar agora" não espera.
     */
    private fun montarTroca(canal: String, nome: String, titulo: String) {
        var falta = 10
        fun trocar() {
            if (isFinishing) return
            CanalTv.tocar(applicationContext, ComandosIa.Acao.TocarCanal(nome, canalId = canal, nomeCanal = nome))
            finish()
        }
        val agora = Estilo.botao(this, getString(R.string.lb_trocar_agora, falta)).apply { setOnClickListener { trocar() } }
        val nao = Estilo.botao(this, getString(R.string.lb_nao_trocar), primario = false).apply { setOnClickListener { finish() } }
        setContentView(Estilo.dialogo(this, getString(R.string.lb_troca_sobre), titulo, getString(R.string.lb_troca_em, nome), listOf(nao, agora)))
        nao.requestFocus()
        val tique = object : Runnable {
            override fun run() {
                if (isFinishing) return
                falta--
                if (falta <= 0) { trocar(); return }
                agora.text = getString(R.string.lb_trocar_agora, falta)
                ui.postDelayed(this, 1_000)
            }
        }
        ui.postDelayed(tique, 1_000)
    }

    override fun onDestroy() { super.onDestroy(); aberta = false; ui.removeCallbacksAndMessages(null) }
}
