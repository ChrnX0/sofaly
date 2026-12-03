package br.paulo.tvlauncher

import android.app.Activity
import android.os.Bundle
import br.paulo.tvlauncher.resources.R

/**
 * Aviso proeminente do ouvinte de notificações (03/12/2026): diz o que é lido e para quê, separado de outros avisos, com
 * "Concordo" e "Agora não". O foco começa em "Agora não". "Concordo" guarda o consentimento e liga o ouvinte (fora da tela).
 */
class NotificacaoAvisoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val concordo = Estilo.botao(this, getString(R.string.notif_aviso_sim)).apply {
            setOnClickListener {
                NotificationConsent.remember(this@NotificacaoAvisoActivity)
                val app = applicationContext
                Fundo.rodar { TocandoAgoraTv.ajustar(app, true) }
                finish()
            }
        }
        val agoraNao = Estilo.botao(this, getString(R.string.notif_aviso_nao)).apply { setOnClickListener { finish() } }
        setContentView(Estilo.dialogo(this, null, getString(R.string.notif_aviso_titulo), getString(R.string.notif_aviso_texto),
            listOf(agoraNao, concordo), larguraDp = 720))
        agoraNao.requestFocus()
    }
}
