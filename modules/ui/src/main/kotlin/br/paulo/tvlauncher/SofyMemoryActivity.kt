package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.DestinoPainel
import android.app.Activity
import android.os.Bundle
import android.view.View
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.observer.SofyHabitsTv
import br.paulo.tvlauncher.observer.SofyNormsTv
import br.paulo.tvlauncher.observer.SofyRulesTv
import br.paulo.tvlauncher.observer.SofyVoice
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.settings.REGISTRO_TV
import br.paulo.tvlauncher.settings.comPinNaTv
import br.paulo.tvlauncher.settings.iaDaSofyNaTv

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
        // O painel também faz o ajuste (cartão Ajudar outras casas), mas a linha abre sempre a tela da TV (regra do
        // Paulo, 14/12/2026: o celular é só um facilitador, nada pode faltar na TV).
        linha(t, lista, getString(R.string.hoh_title_short), null, getString(R.string.hoh_row_det)) {
            startActivity(android.content.Intent(this, HelpOtherHomesActivity::class.java)
                .putExtra(HelpOtherHomesActivity.EXTRA_MODE, HelpOtherHomesActivity.MODE_SETTINGS))
        }
        // A voz e a IA dela (21/12/2026): antes só no painel. A chave da IA fica atrás do PIN.
        val fala = SofyVoice.voiceOn(this)
        val daFala = linhas.size
        linha(t, lista, getString(R.string.tvp_sofy_voz), getString(if (fala) R.string.emd_ligado else R.string.emp_modo_desligado), "") {
            SofyVoice.setVoiceOn(this, !fala)
            Fundo.rodar { PainelArmazem.registrar(applicationContext, REGISTRO_TV, "Sofy fala", if (fala) "desligada" else "ligada") }
            montar(daFala)
        }
        linha(t, lista, getString(R.string.tvp_ia), null, "") { comPinNaTv { iaDaSofyNaTv() } }
        AjustarNoCelular.naColuna(this, t, lista, DestinoPainel.SOFY_MEMORY, getString(R.string.smem_titulo))
        setContentView(t.root)
        t.start(linhas.getOrNull(focar.coerceIn(0, linhas.size - 1)))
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
