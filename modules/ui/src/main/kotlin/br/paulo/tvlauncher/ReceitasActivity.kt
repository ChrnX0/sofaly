package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.settings.Receitas
import br.paulo.tvlauncher.settings.ReceitasTv

/**
 * "Para quem é esta TV?": 4 linhas grandes (uma por receita) e, se houver, "Desfazer". OK numa receita mostra antes o
 * que vai mudar e os avisos; confirmar aplica e mostra o resumo com "Desfazer". Abre do assistente inicial, das
 * Configurações (Sistema) e por adb (`EXTRAS --es o receitas_tela`).
 */
class ReceitasActivity : Activity() {
    companion object {
        /** Para o teste de tela: abre direto na confirmação desta receita (nome do enum). */
        const val EXTRA_CONFIRMAR = "confirmar"
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        val r = Receitas.dePalavra(intent.getStringExtra(EXTRA_CONFIRMAR))
        if (r != null) confirmar(r) else escolher()
    }

    /**
     * Os valores de agora ([ReceitasTv.ler]): abrem o parental.json (arquivo cifrado), então vêm do fundo (caça de ANR,
     * TodaTelaSoltaTest 09/12/2026: antes a lista lia no onCreate). null = ainda lendo; [lerAgora] relê depois de
     * aplicar ou desfazer.
     */
    private var agora: Map<Receitas.Ajuste, Int>? = null
    private var desfazivel = false
    private val esperando = mutableListOf<() -> Unit>()
    private var lendo = false

    private fun lerAgora(depois: () -> Unit) {
        agora?.let { depois(); return }
        esperando += depois
        if (lendo) return
        lendo = true
        val app = applicationContext
        Fundo.rodar("receitas-ler") {
            val v = ReceitasTv.ler(app)
            val d = ReceitasTv.temDesfazer(app, v)
            runOnUiThread {
                lendo = false
                if (isDestroyed) return@runOnUiThread
                agora = v; desfazivel = d
                val fila = esperando.toList(); esperando.clear()
                fila.forEach { it() }
            }
        }
    }

    /** true = na lista; false = confirmação ou resumo (VOLTAR volta à lista). */
    private var naLista = true

    private fun escolher() {
        // Molde das telas de ajuste (Paulo, 26/11/2026): as receitas no meio e, à direita, o que cada uma muda nesta TV
        // (antes só se via depois do OK). Uma seção só: sem trilho.
        val tela = ColumnsScreen(this, getString(R.string.rec_titulo), getString(R.string.rec_subtitulo))
        val coluna = tela.section(getString(R.string.rec_titulo))
        val ativa = ReceitasTv.ativa(this)
        for (r in Receitas.Receita.values()) {
            val linha = Estilo.linhaOpcao(this, ReceitasTv.nome(this, r), ReceitasTv.explicacao(this, r),
                if (r == ativa) Estilo.valor(this, "✓", seta = false) else null).apply {
                setOnClickListener { confirmar(r) }
            }
            coluna.addView(linha, tela.lpRow())
            tela.describe(linha) {
                // Ainda lendo: só o título da coluna; a leitura termina em milissegundos e chama tela.refresh().
                val v = agora ?: return@describe ColumnsScreen.Info(getString(R.string.col_changes), null, null)
                val m = ReceitasTv.mudancas(this, r, v)
                ColumnsScreen.Info(getString(R.string.col_changes), null,
                    if (m.isEmpty()) getString(R.string.rec_ja_esta) else m.joinToString("\n") { (a, v) -> "• " + ReceitasTv.linha(this, a, v) })
            }
        }
        setContentView(tela.root)
        naLista = true
        tela.start()
        lerAgora {
            if (!naLista || tela.root.parent == null) return@lerAgora
            if (desfazivel) coluna.addView(Estilo.linhaOpcao(this, getString(R.string.rec_desfazer),
                getString(R.string.rec_desfazer_det, ativa?.let { ReceitasTv.nome(this, it) } ?: "")).apply {
                setOnClickListener { desfazer() }
            }, tela.lpRow())
            tela.refresh()
        }
    }

    /** Antes de aplicar: o que muda e os avisos. Nada muda = já está assim. */
    private fun confirmar(r: Receitas.Receita) {
        val v = agora ?: return lerAgora { confirmar(r) }
        val temPin = PainelArmazem.temPin(this)
        val m = ReceitasTv.mudancas(this, r, v)
        val avisos = Receitas.avisos(r, v, temPin, ReceitasTv.permite(this))
        val texto = StringBuilder()
        if (m.isEmpty()) texto.append(getString(R.string.rec_ja_esta))
        else m.forEach { (a, v) -> texto.append("• ").append(ReceitasTv.linha(this, a, v)).append('\n') }
        if (Receitas.Aviso.PRENDE in avisos) texto.append('\n').append(getString(R.string.rec_aviso_prende))
        if (Receitas.Aviso.SEM_PIN in avisos) texto.append('\n').append(getString(R.string.rec_aviso_sem_pin))
        if (Receitas.Aviso.PLANO in avisos) texto.append('\n').append(getString(R.string.rec_aviso_plano,
            Receitas.bloqueadosPeloPlano(r, ReceitasTv.permite(this)).joinToString(", ") { ReceitasTv.rotulo(this, it) }))
        val voltar = Estilo.botao(this, getString(R.string.rec_voltar), primario = false).apply { setOnClickListener { escolher() } }
        val aplicar = Estilo.botao(this, getString(R.string.rec_aplicar)).apply {
            setOnClickListener {
                // Aplicar grava várias chaves (commit) e as regras do player (Keystore): no fundo, o resumo volta na tela
                // (caça 03/12/2026).
                val feito = {
                    isEnabled = false
                    val app = applicationContext
                    Fundo.rodar("receitas-aplicar") {
                        ReceitasTv.aplicar(app, r)
                        runOnUiThread { agora = null; if (!isDestroyed) resumo(r) }
                    }
                }
                if (Receitas.pedePin(m, temPin)) PinNaTela.pedir(this@ReceitasActivity, getString(R.string.rec_pin)) { feito() } else feito()
            }
        }
        val botoes = if (m.isEmpty()) listOf(voltar) else listOf(voltar, aplicar)
        naLista = false
        setContentView(Estilo.dialogo(this, null, ReceitasTv.nome(this, r), texto.toString().trim(), botoes, larguraDp = 720))
        (if (m.isEmpty()) voltar else aplicar).let { b -> b.post { b.requestFocus() } }   // depois do layout
    }

    private fun resumo(r: Receitas.Receita) {
        val desfazer = Estilo.botao(this, getString(R.string.rec_desfazer), primario = false).apply { setOnClickListener { desfazer() } }
        val ok = Estilo.botao(this, getString(R.string.rec_pronto)).apply { setOnClickListener { finish() } }
        naLista = false
        setContentView(Estilo.dialogo(this, null, getString(R.string.rec_aplicada), getString(R.string.rec_aplicada_det),
            listOf(desfazer, ok), larguraDp = 720))
        ok.post { ok.requestFocus() }
    }

    private fun desfazer() {
        val app = applicationContext
        // O que o "Desfazer" muda também lê o parental.json: no fundo, e o PIN (se preciso) vem depois.
        Fundo.rodar("receitas-desfazer-ler") {
            val m = ReceitasTv.mudancasDesfazer(app)
            runOnUiThread { if (!isDestroyed) desfazer(m) }
        }
    }

    private fun desfazer(m: List<Pair<Receitas.Ajuste, Int>>) {
        val app = applicationContext
        val feito = {
            Fundo.rodar("receitas-desfazer") {
                ReceitasTv.desfazer(app)
                runOnUiThread {
                    agora = null
                    TvNotice.quick(app, getString(R.string.rec_titulo), getString(R.string.rec_desfeita))
                    if (!isDestroyed) escolher()
                }
            }
            Unit
        }
        if (Receitas.pedePin(m, PainelArmazem.temPin(this))) PinNaTela.pedir(this, getString(R.string.rec_pin)) { feito() } else feito()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // VOLTAR na confirmação/resumo volta à lista; na lista, fecha.
        if (keyCode == KeyEvent.KEYCODE_BACK && naLista == false) { escolher(); return true }
        return super.onKeyDown(keyCode, event)
    }
}
