package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.view.View
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.observer.SofyHabitsTv
import br.paulo.tvlauncher.observer.SofyNormsTv
import br.paulo.tvlauncher.observer.SofyRulesTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.settings.Extras

/**
 * "O que a Sofy sabe" (Brainstorm item 28, 26/11/2026). Por quê: a Sofy aprende o normal da casa e age sozinha, mas
 * nenhuma tela mostrava o que ela guardou. Transparência segura a confiança numa assistente que age sem perguntar.
 * Para quê: cada coisa que ela aprendeu numa linha (o que é, quanto ela já sabe) e OK = Esquecer (com o PIN, quando
 * a casa tem PIN). Esquecer apaga a memória e a cópia gravada: ela recomeça a aprender do zero.
 * Referência visual: Pi, "Saved memories" com Esquecer (Mobbin), no mesmo molde das listas das Configurações.
 */
class SofyMemoryActivity : Activity() {
    // Molde das telas de ajuste (ColumnsScreen, Paulo 26/11/2026; passada da Sala 27/11/2026: esta ainda era a coluna
    // única esticada). Uma seção só: o trilho some; no meio cada memória com o quanto ela sabe à direita e, na coluna
    // da direita, o que aquele número quer dizer.
    private val linhas = mutableListOf<View>()

    /** Uma memória: título, o que ela sabe agora e como esquecer. */
    private class Memoria(val titulo: Int, val det: Int, val vazio: Int, val quanto: (Activity) -> Int, val esquecer: (Activity) -> Unit)

    private val memorias = listOf(
        Memoria(R.string.smem_uso, R.string.smem_uso_det, R.string.smem_vazio, ObserverTv::knownUseHours, ObserverTv::forgetUseHours),
        Memoria(R.string.smem_rede, R.string.smem_rede_det, R.string.smem_vazio, ObserverTv::knownNetworkSignals, ObserverTv::forgetNetworkNormal),
        Memoria(R.string.smem_pessoas, R.string.smem_pessoas_det, R.string.smem_vazio, SofyHabitsTv::peopleCount, SofyHabitsTv::forget),
        Memoria(R.string.smem_casa, R.string.smem_casa_det, R.string.smem_vazio, SofyNormsTv::daysKnown, SofyNormsTv::forget),
        Memoria(R.string.smem_regras, R.string.smem_regras_det, R.string.smem_vazio, SofyRulesTv::liveCount, SofyRulesTv::forget),
    )

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        montar(focar = 0)
    }

    /** Os números são lidos na hora (cada um é uma leitura curta de prefs já carregadas). Refaz a tela inteira. */
    private fun montar(focar: Int) {
        val t = ColumnsScreen(this, getString(R.string.smem_titulo), getString(R.string.smem_sub))
        val lista = t.section(getString(R.string.smem_titulo))
        linhas.clear()
        memorias.forEachIndexed { i, m ->
            val n = m.quanto(this)
            linha(t, lista, getString(m.titulo), n.toString(),
                if (n > 0) getString(m.det, n) else getString(m.vazio)) { esquecer(listOf(m), i) }
        }
        linha(t, lista, getString(R.string.smem_tudo), null, getString(R.string.smem_tudo_det)) { esquecer(memorias, memorias.size) }
        // Rede de Sofys (27/11/2026): o que ela compartilha com outras casas fica junto do que ela sabe, com o desligar.
        // Vieses fase 2, Forte (11/12/2026): com o painel ligado, o ajuste se faz no celular (#2077 pôs os dois
        // consentimentos no painel; 14/12 os relatórios de falhas e o bloco do Sentry em "O que vai hoje"); sem painel,
        // abre a tela da TV como antes (ela também fica em Extras > Direto na TV).
        val noCelular = PainelArmazem.podeLigar(this) && PainelWeb.ligado()
        linha(t, lista, getString(R.string.hoh_title_short), if (noCelular) getString(R.string.cfg_no_celular) else null,
            getString(R.string.hoh_row_det)) {
            if (PainelArmazem.podeLigar(this) && PainelWeb.ligado()) abrirNoCelular()
            else startActivity(android.content.Intent(this, HelpOtherHomesActivity::class.java)
                .putExtra(HelpOtherHomesActivity.EXTRA_MODE, HelpOtherHomesActivity.MODE_SETTINGS))
        }
        setContentView(t.root)
        t.start(linhas.getOrNull(focar.coerceIn(0, linhas.size - 1)))
    }

    /** O QR que entra no painel já no cartão da Sofy; com trava para criança ligada, pede o PIN antes (como nas Configurações). */
    private fun abrirNoCelular() {
        val titulo = getString(R.string.hoh_title_short)
        val abrir = {
            startActivity(TvScreens.intent(this, TvScreens.PANEL_QR)
                .putExtra(TvScreens.PANEL_QR_EXTRA_TARGET, DestinoPainel.AJUDAR_CASAS.name).putExtra(TvScreens.PANEL_QR_EXTRA_TITLE, titulo))
        }
        val trava = PlayerArmazem.parental(this).ligado || Extras.ligado(this, Extras.Chave.HORA_DORMIR) || Extras.ligado(this, Extras.Chave.PIN_HOME)
        if (trava && PainelArmazem.temPin(this))
            PinTv.pedir(this, getString(R.string.cl_pin_painel)) { certo -> if (certo) abrir() }
        else abrir()
    }

    private fun esquecer(quais: List<Memoria>, linha: Int) {
        val feito = {
            quais.forEach { m -> runCatching { m.esquecer(this) } }
            AvisoTv.rapido(applicationContext, getString(R.string.smem_titulo), getString(R.string.smem_esqueceu))
            montar(linha)
        }
        if (PainelArmazem.temPin(this)) PinTv.pedir(this, getString(R.string.smem_pin)) { certo -> if (certo) feito() }
        else feito()
    }

    /** [valor] = o número à direita da linha (0 = nada aprendido ainda; null nas linhas de ação); [explica] vai para a coluna da direita. */
    private fun linha(t: ColumnsScreen, lista: android.widget.LinearLayout, titulo: String, valor: String?, explica: String, aoClicar: () -> Unit) {
        val l = Estilo.linhaOpcao(this, titulo, null, valor?.let { Estilo.valor(this, it, seta = false) }).apply { setOnClickListener { aoClicar() } }
        t.describe(l) { ColumnsScreen.Info(null, titulo, explica) }
        lista.addView(l, t.lpRow())
        linhas += l
    }
}
