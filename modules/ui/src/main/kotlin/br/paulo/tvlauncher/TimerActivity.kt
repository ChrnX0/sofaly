package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.provider.AlarmClock
import android.util.Log

/**
 * Quem atende o "criar timer" do Android (AlarmClock.ACTION_SET_TIMER, com EXTRA_LENGTH em segundos e, às vezes,
 * EXTRA_MESSAGE com o nome) e os atalhos de voz da contagem.
 *
 * Por que os atalhos (05/11/2026, teste do dono na TV): "Ok Google, timer de 2 minutos" NÃO chega aqui. O Gemini
 * desta TV responde que "ainda não consegue alterar o timer neste dispositivo" e nem manda o SET_TIMER. Então, como
 * no "Desligar em 30 minutos", cada duração vira um "app" com nome falável (activity-alias no manifesto):
 * "Ok Google, abrir Avisar em 10 minutos". O nome evita "timer" e "contagem": com "abrir Contagem de 1 minuto" o
 * Gemini entendeu pedido de vídeo e mostrou contagens do YouTube (teste do dono, 05/11/2026).
 * "Ampulheta" (ou o SET_TIMER sem duração) abre a escolha da duração no controle; "Não avisar" cancela.
 */
class TimerActivity : Activity() {
    companion object {
        /** Alias do manifesto -> minutos. */
        val ATALHOS = mapOf("Avisar5" to 5, "Avisar10" to 10, "Avisar15" to 15, "Avisar20" to 20, "Avisar30" to 30)
        /** Opções da tela de escolha, em minutos. */
        val OPCOES = listOf(1, 3, 5, 10, 15, 20, 30, 45, 60)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        val alias = intent.component?.className?.substringAfterLast('.') ?: ""
        val seg = when {
            alias in ATALHOS -> ATALHOS.getValue(alias) * 60
            alias == "NaoAvisar" -> { cancelar(); finish(); return }
            else -> intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
        }
        val nome = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE)?.trim() ?: ""
        Log.i("TvLauncher.Timer", "pedido: alias=$alias length=$seg message='$nome'")
        if (seg in 1..24 * 3600) {
            // Mesma regra do alarme (AlarmesActivity): o Assistente, o sistema e o próprio Sofaly marcam direto; qualquer
            // outro app (ou chamador que o Android não informa) passa por uma confirmação na tela.
            val quem = if (android.os.Build.VERSION.SDK_INT >= 34) launchedFromPackage else null
            if (quem == null || (quem !in AlarmesActivity.CONFIAVEIS && quem != packageName)) { confirmar(seg, nome, quem); return }
            marcar(seg, nome); finish(); return
        }
        setContentView(escolha())   // sem duração: escolher no controle
    }

    private fun marcar(seg: Int, nome: String) {
        Timer.iniciar(this, seg, nome)
        val titulo = if (nome.isNotEmpty()) " ($nome)" else ""
        TvNotice.quick(this, getString(R.string.tm_titulo_timer), getString(R.string.tm_aviso_em, Timer.duracaoTexto(seg)) + titulo)
    }

    /** Pedido de app desconhecido: só marca se a pessoa apertar OK em "Marcar". Voltar/Cancelar = não marca nada. */
    private fun confirmar(seg: Int, nome: String, quem: String?) {
        val nomeApp = quem?.let { p -> try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() } catch (e: Exception) { p } }
            ?: getString(R.string.al_um_app)
        CaixaTv(this)
            .setTitle(getString(R.string.tm_marcar_q, Timer.duracaoTexto(seg)))
            .setMessage(getString(R.string.al_pedido, nomeApp))
            .setPositiveButton(getString(R.string.al_criar)) { _, _ -> marcar(seg, nome); finish() }
            .setNegativeButton(getString(R.string.comum_cancelar)) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun cancelar() = TvNotice.quick(this, getString(R.string.tm_titulo_timer),
        getString(if (Timer.cancelar(this)) R.string.tm_cancelada else R.string.tm_nenhuma))

    /**
     * Uma caixa no meio da tela com um botão por duração (OK marca e fecha; Voltar fecha sem marcar). Mesmo cartão e
     * mesmos botões do diálogo único do sistema de design (Estilo.dialogo / Estilo.botao).
     */
    private fun escolha(): android.view.View {
        fun dp(v: Int) = Estilo.dp(this, v)
        fun botao(rotulo: String, acao: () -> Unit) = Estilo.botao(this, rotulo).apply { setOnClickListener { acao(); finish() } }
        val grade = android.widget.GridLayout(this).apply { columnCount = 3; clipChildren = false }
        OPCOES.forEach { min ->
            grade.addView(botao(if (min < 60) getString(R.string.cfg_min, min) else txtN(R.plurals.dur_horas, 1)) { marcar(min * 60, "") },
                android.widget.GridLayout.LayoutParams().apply { width = dp(150); setMargins(dp(Estilo.E1), dp(Estilo.E1), dp(Estilo.E1), dp(Estilo.E1)) })
        }
        val caixa = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            clipChildren = false; clipToPadding = false
            setPaddingRelative(dp(Estilo.E6 - 8), dp(Estilo.E3 + 8), dp(Estilo.E6 - 8), dp(Estilo.E3 + 8))
            background = Estilo.fundo(this@TimerActivity, Estilo.CARTAO, Estilo.RAIO, Estilo.VIDRO_BORDA)
            addView(Estilo.texto(this@TimerActivity, Estilo.Papel.SECAO, getString(R.string.tm_titulo_timer)),
                android.widget.LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(Estilo.E1) })
            addView(Estilo.texto(this@TimerActivity, Estilo.Papel.TITULO, getString(R.string.tm_titulo)).apply { textSize = 24f },
                android.widget.LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(Estilo.E2) })
            addView(grade)
            // Cronômetro (ideia 31): começa ou para; parado, mostra quanto marcou.
            val crono = Timer.cronometroInicio(this@TimerActivity) > 0
            addView(botao(getString(if (crono) R.string.tm_crono_parar else R.string.tm_crono_iniciar)) {
                if (crono) Timer.pararCronometro(this@TimerActivity)?.let { TvNotice.quick(this@TimerActivity, getString(R.string.tm_crono), getString(R.string.tm_crono_marcou, it)) }
                else { Timer.iniciarCronometro(this@TimerActivity); TvNotice.quick(this@TimerActivity, getString(R.string.tm_crono), getString(R.string.tm_crono_comecou)) }
            }, android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E2) })
            if (Timer.ativo(this@TimerActivity) != null) addView(botao(getString(R.string.tm_cancelar_atual)) { cancelar() },
                android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E1) })
        }
        grade.getChildAt(3)?.post { grade.getChildAt(3).requestFocus() }   // foco em "10 min", a escolha mais comum
        return android.widget.FrameLayout(this).apply {
            setBackgroundColor(Estilo.VEU)
            // Largura fixa: com wrap_content o GridLayout era medido antes dos botões e a 3ª coluna saía cortada (visto na Sala).
            addView(caixa, android.widget.FrameLayout.LayoutParams(dp(3 * (150 + 2 * Estilo.E1) + 2 * (Estilo.E6 - 8)), -2, android.view.Gravity.CENTER))
        }
    }
}
