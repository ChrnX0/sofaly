package br.paulo.tvlauncher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import br.paulo.tvlauncher.resources.R

/**
 * Aviso proeminente da Acessibilidade (03/12/2026). A política da Play exige, de app que não é ferramenta de
 * acessibilidade (launcher não é), um aviso DENTRO do app, que diga o que o serviço acessa e para quê, separado de
 * outros avisos e com ação afirmativa de quem usa. Toda porta que leva às configurações de Acessibilidade passa por aqui
 * (Boas-vindas, Recursos, painel do celular, migração do Projectivy). "Concordo" abre as configurações do Android na linha do nosso serviço (AccessibilityPage);
 * "Agora não" fecha. O foco começa em "Agora não": ninguém concorda sem querer.
 */
class AcessibilidadeAvisoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val concordo = Estilo.botao(this, getString(R.string.acc_aviso_sim)).apply {
            setOnClickListener {
                // Já na linha do nosso serviço (página dele no API 31+, ou a lista com a nossa linha em destaque).
                startActivity(AccessibilityPage.intent(this@AcessibilidadeAvisoActivity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
        }
        val agoraNao = Estilo.botao(this, getString(R.string.acc_aviso_nao)).apply { setOnClickListener { finish() } }
        setContentView(Estilo.dialogo(this, null, getString(R.string.acc_aviso_titulo),
            // O caminho em texto: o Google TV abre a lista no topo (foco no TalkBack) e ignora o destaque da nossa linha, e
            // não tem a página do serviço (Revisão na Sala, 03/12/2026, play-test-485028).
            getString(R.string.acc_aviso_texto) + "\n\n" + getString(R.string.acc_aviso_onde, getString(R.string.lbl_teclas)) +
                (if (BuildConfig.PLAY) "\n\n" + getString(R.string.acc_aviso_ia_play) else ""),
            listOf(agoraNao, concordo), larguraDp = 720))
        agoraNao.requestFocus()
    }
}
