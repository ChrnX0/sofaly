package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.panel.PainelArmazem

/**
 * Lembretes no celular (15/12/2026): a TV pré-cifra o aviso de cada lembrete e entrega ao api.sofaly.tv, que o dispara
 * no celular na hora marcada, mesmo com a TV desligada. Porquê: lembrete de TV desligada nunca chega. Para quê: a pessoa
 * é avisada onde estiver. Como: LembretesPush monta o plano (próximas 24 h) e o servidor só guarda blocos cifrados que
 * não consegue ler; desligar apaga o plano. Desligado por padrão; só funciona com um celular inscrito em Avisos.
 * Mesmo molde de VaultActivity.
 */
class LembretesPushActivity : Activity() {
    private lateinit var tela: ColumnsScreen
    private lateinit var coluna: LinearLayout
    private val linhas = mutableListOf<Triple<LinearLayout, TextView, () -> String>>()
    private var pinOk = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        tela = ColumnsScreen(this, getString(R.string.lpush_titulo), getString(R.string.lpush_explica))
        coluna = tela.section(getString(R.string.lpush_titulo))
        linha(getString(R.string.lpush_titulo)) {
            if (LembretesPush.on(this)) getString(R.string.vlt_ligado) else getString(R.string.vlt_desligado)
        }.setOnClickListener { comPin { alternar() } }
        linha(getString(R.string.lpush_celular)) {
            if (Avisos.inscricoes(this).isNotEmpty()) getString(R.string.lpush_celular_sim) else getString(R.string.lpush_celular_nao)
        }
        linha(getString(R.string.lpush_agendados)) { LembretesPush.cobertos(this).toString() }
        setContentView(tela.root)
        tela.start(linhas.firstOrNull()?.first)
    }

    override fun onResume() { super.onResume(); atualizar() }

    private fun alternar() {
        val app = applicationContext
        val novo = !LembretesPush.on(this)
        LembretesPush.set(this, novo)
        // Ligar: monta e envia o plano em seguida. Desligar: apaga o plano do servidor (rede fora da thread de tela).
        if (novo) LembretesPush.sincronizarDepois(app) else Fundo.rodar { LembretesPush.apagar(app) }
    }

    private fun linha(rotulo: String, valor: () -> String): LinearLayout {
        val (row, label, value) = tela.valueRow()
        label.text = rotulo
        value.text = valor()
        coluna.addView(row, tela.lpRow())
        linhas += Triple(row, value, valor)
        return row
    }

    private fun atualizar() { for ((_, v, valor) in linhas) v.text = valor() }

    private fun comPin(acao: () -> Unit) {
        if (pinOk || !PainelArmazem.temPin(this)) { acao(); atualizar(); return }
        PinTv.pedir(this, getString(R.string.bkn_pin)) { certo ->
            if (certo) { pinOk = true; acao(); atualizar() }
            else CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setMessage(getString(R.string.trava_home_errado))
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }
}
