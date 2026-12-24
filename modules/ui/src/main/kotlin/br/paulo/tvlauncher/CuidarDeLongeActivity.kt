package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.home.ExtrasPlugin
import br.paulo.tvlauncher.settings.diasNaTv
import br.paulo.tvlauncher.settings.horaNaTv
import br.paulo.tvlauncher.settings.textoNaTv

/**
 * Configurações > Família > Cuidar de longe (ideias 77, 78, 79). Tudo desligado de fábrica. Aqui se escolhe quem recebe,
 * quais avisos, a tecla de ajuda, prazos, a hora de costume e os lembretes (escrever, mudar e apagar, desde 21/12/2026; o
 * celular continua como atalho). Ligar = a pergunta grande de consentimento (CuidarTelaActivity), que só aceita
 * o controle de verdade. Desligar retira o consentimento na hora.
 */
class CuidarDeLongeActivity : Activity() {
    // Molde das telas de ajuste em três colunas (Paulo, 26/11/2026; passada da Sala 27/11/2026: esta ainda era a
    // coluna única esticada): seções no trilho à esquerda, os ajustes com o valor no meio e, à direita, o que o item faz.
    private var tela: ColumnsScreen? = null
    private lateinit var lista: LinearLayout
    /** As linhas na ordem em que entram: o foco volta para a mesma depois de [montar] (que refaz a tela inteira). */
    private val linhas = mutableListOf<android.view.View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        montar()   // volta do consentimento ou do QR: o estado pode ter mudado
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tela?.back() != true) @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** [naLinha] = o detalhe fica embaixo do título (o estado, que precisa estar à vista); senão vai para a coluna da direita. */
    private fun linha(titulo: String, detalhe: String?, valor: String? = null, naLinha: Boolean = false, explica: String? = null, acao: () -> Unit) {
        val l = Estilo.linhaOpcao(this, titulo, if (naLinha) detalhe else null, valor?.let { Estilo.valor(this, it) }).apply { setOnClickListener { acao() } }
        if (!detalhe.isNullOrEmpty() && !naLinha) tela?.describe(l) { ColumnsScreen.Info(null, titulo, detalhe) }
        // [explica]: a linha com o estado à vista ainda diz, na coluna da direita, como funciona (antes ficava vazia).
        if (explica != null) tela?.describe(l) { ColumnsScreen.Info(null, getString(R.string.cl_como_funciona), explica) }
        lista.addView(l, tela!!.lpRow())
        linhas += l
    }

    private fun secao(nome: String) { lista = tela!!.section(nome) }

    private fun sim(b: Boolean) = getString(if (b) R.string.cuidar_sim else R.string.cuidar_nao)

    private fun montar() {
        val foco = currentFocus?.let { f -> linhas.indexOfFirst { it === f } } ?: -1
        linhas.clear()
        tela = ColumnsScreen(this, getString(R.string.cuidar_titulo), getString(R.string.cuidar_subtitulo))
        secao(getString(R.string.cl_ci_situacao))
        val c = CuidarDeLongeTv.config(this)
        val e = CuidarDeLongeTv.estado(this)
        val consentido = CuidarDeLonge.consentido(c)

        // Estado e o botão principal (ligar = perguntar; desligar = retirar)
        val estado = when {
            consentido -> getString(R.string.cuidar_estado_ligado, c.nome, android.text.format.DateFormat.getDateFormat(this).format(java.util.Date(c.consentidoEm)))
            c.consentimento.isNotEmpty() -> getString(R.string.cuidar_estado_mudou)
            else -> getString(R.string.cuidar_estado_desligado)
        }
        if (consentido) linha(getString(R.string.cuidar_desligar), estado, naLinha = true, explica = getString(R.string.cuidar_como)) {
            // Confirma: é a 1ª linha (onde o foco cai ao entrar); um OK por hábito não pode desligar o cuidado.
            Estilo.lista(this, getString(R.string.cuidar_desligar_pergunta, c.nome), listOf(getString(R.string.cuidar_desligar), getString(R.string.cuidar_cancelar)),
                listOf(1)) { i -> if (i == 0) { CuidarDeLongeTv.retirar(this, "tv"); montar() } }
        } else linha(getString(R.string.cuidar_ligar), estado, naLinha = true, explica = getString(R.string.cuidar_como)) {
            when (CuidarDeLongeTv.pedirConsentimento(this)) {
                CuidarDeLonge.Falta.NOME -> pedirNome()
                CuidarDeLonge.Falta.APARELHO -> escolherAparelhos()
                CuidarDeLonge.Falta.AVISO -> AvisoTv.rapido(this, getString(R.string.cuidar_titulo), getString(R.string.cuidar_falta_aviso))
                null -> {}
            }
        }

        secao(getString(R.string.cuidar_sec_quem))
        linha(getString(R.string.cuidar_nome), getString(R.string.cuidar_nome_det), c.nome.ifEmpty { getString(R.string.cuidar_ninguem) }) { pedirNome() }
        val nomes = CuidarDeLongeTv.aparelhos(this).filter { it.first in c.aparelhos }.joinToString(", ") { it.second }
        linha(getString(R.string.cuidar_aparelhos), getString(R.string.cuidar_aparelhos_det), nomes.ifEmpty { getString(R.string.cuidar_ninguem) }) { escolherAparelhos() }

        secao(getString(R.string.cuidar_sec_avisos))
        fun alternar(a: CuidarDeLonge.Aviso) { CuidarDeLongeTv.mudar(this) { it.copy(avisos = if (a in it.avisos) it.avisos - a else it.avisos + a) }; montar() }
        val tecla = getString(if (c.tecla == CuidarDeLonge.Tecla.OK) R.string.cuidar_tecla_ok else R.string.cuidar_tecla_voltar)
        linha(getString(R.string.cuidar_aviso_ajuda), getString(R.string.cuidar_aviso_ajuda_det, tecla), sim(CuidarDeLonge.Aviso.AJUDA in c.avisos)) { alternar(CuidarDeLonge.Aviso.AJUDA) }
        if (BuildConfig.CUIDAR_FAMILIA) linha(getString(R.string.cuidar_aviso_lembrete), getString(R.string.cuidar_aviso_lembrete_det, c.prazoMin), sim(CuidarDeLonge.Aviso.LEMBRETE in c.avisos)) { alternar(CuidarDeLonge.Aviso.LEMBRETE) }
        if (BuildConfig.CUIDAR_FAMILIA || ExtrasPlugin.autorizado(this)) linha(getString(R.string.cuidar_aviso_nao_ligou), getString(R.string.cuidar_aviso_nao_ligou_det), sim(CuidarDeLonge.Aviso.NAO_LIGOU in c.avisos)) { alternar(CuidarDeLonge.Aviso.NAO_LIGOU) }
        linha(getString(R.string.cuidar_aviso_bem), getString(R.string.cuidar_aviso_bem_det), sim(CuidarDeLonge.Aviso.ESTOU_BEM in c.avisos)) { alternar(CuidarDeLonge.Aviso.ESTOU_BEM) }
        if (c.aparelhos.isNotEmpty()) linha(getString(R.string.cuidar_testar), getString(R.string.cuidar_testar_det)) { testar() }

        secao(getString(R.string.cuidar_sec_ajuda))
        linha(getString(R.string.cuidar_tecla), getString(R.string.cuidar_tecla_det), tecla) {
            val opcoes = CuidarDeLonge.Tecla.values().toList()
            Estilo.lista(this, getString(R.string.cuidar_tecla), opcoes.map { getString(if (it == CuidarDeLonge.Tecla.OK) R.string.cuidar_tecla_ok else R.string.cuidar_tecla_voltar) },
                listOf(opcoes.indexOf(c.tecla))) { i -> CuidarDeLongeTv.mudar(this) { it.copy(tecla = opcoes[i]) }; montar() }
        }

        secao(getString(R.string.cuidar_sec_lembretes))
        if (c.lembretes.isEmpty()) lista.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.cuidar_sem_lembretes)).apply {
            textSize = Estilo.Leitura.ITEM_DETALHE; setPaddingRelative(Estilo.dp(context, 8), 0, 0, Estilo.dp(context, Estilo.E1)) })
        for (l in c.lembretes) linha("${l.hhmm}  ${l.texto}", diasTexto(l.dias), naLinha = true) {
            Estilo.lista(this, "${l.hhmm}  ${l.texto}", listOf(getString(R.string.tvl_mudar), getString(R.string.cuidar_apagar), getString(R.string.cuidar_cancelar))) { i ->
                when (i) {
                    0 -> escreverLembrete(l)
                    1 -> { CuidarDeLongeTv.removerLembrete(this, l.id); montar() }
                }
            }
        }
        linha(getString(R.string.tvl_lembrete_novo), getString(R.string.tvl_lembrete_novo_det)) {
            if (c.lembretes.size >= CuidarDeLonge.MAX_LEMBRETES) AvisoTv.rapido(this, getString(R.string.cuidar_titulo), getString(R.string.tvm_cheia))
            else escreverLembrete(null)
        }
        linha(getString(R.string.cuidar_lembrete_celular), getString(R.string.cuidar_lembrete_celular_det)) { qrPainel() }
        linha(getString(R.string.cuidar_prazo), getString(R.string.cuidar_prazo_det), getString(R.string.cuidar_minutos, c.prazoMin)) {
            Estilo.lista(this, getString(R.string.cuidar_prazo), CuidarDeLonge.PRAZOS.map { getString(R.string.cuidar_minutos, it) },
                listOf(CuidarDeLonge.PRAZOS.indexOf(c.prazoMin))) { i -> CuidarDeLongeTv.mudar(this) { it.copy(prazoMin = CuidarDeLonge.PRAZOS[i]) }; montar() }
        }
        linha(getString(R.string.cuidar_acender), getString(R.string.cuidar_acender_det), sim(c.acender)) {
            CuidarDeLongeTv.mudar(this) { it.copy(acender = !it.acender) }; montar()
        }

        secao(getString(R.string.cuidar_sec_costume))
        val hoje = CuidarDeLonge.dia(System.currentTimeMillis(), java.util.TimeZone.getDefault())
        val costume = CuidarDeLonge.horaCostume(c, e.ligadas, hoje)
        val amostras = e.ligadas.keys.count { it < hoje }
        val valorCostume = when {
            c.horaFixa >= 0 -> TimeText.minuteOfDay(c.horaFixa)
            costume != null -> getString(R.string.cuidar_aprendida, TimeText.minuteOfDay(costume))
            else -> getString(R.string.cuidar_aprendendo, amostras, CuidarDeLonge.MIN_AMOSTRAS)
        }
        linha(getString(R.string.cuidar_costume), getString(R.string.cuidar_costume_det), valorCostume) {
            val horas = (5 * 60..14 * 60 step 30).toList()
            val itens = listOf(getString(R.string.cuidar_aprender)) + horas.map { TimeText.minuteOfDay(it) }
            val marcada = if (c.horaFixa < 0) 0 else horas.indexOf(c.horaFixa).let { if (it < 0) 0 else it + 1 }
            Estilo.lista(this, getString(R.string.cuidar_costume), itens, listOf(marcada)) { i ->
                CuidarDeLongeTv.mudar(this) { it.copy(horaFixa = if (i == 0) -1 else horas[i - 1]) }; montar()
            }
        }
        linha(getString(R.string.cuidar_margem), getString(R.string.cuidar_margem_det), getString(R.string.cuidar_horas, c.margemMin / 60)) {
            Estilo.lista(this, getString(R.string.cuidar_margem), CuidarDeLonge.MARGENS.map { getString(R.string.cuidar_horas, it / 60) },
                listOf(CuidarDeLonge.MARGENS.indexOf(c.margemMin))) { i -> CuidarDeLongeTv.mudar(this) { it.copy(margemMin = CuidarDeLonge.MARGENS[i]) }; montar() }
        }

        val t = tela!!
        setContentView(t.root)
        t.start(linhas.getOrNull(if (foco >= 0) foco.coerceAtMost(linhas.size - 1) else 0))
    }

    /** Texto, dias e hora, na mesma regra do painel ([CuidarDeLonge.salvarLembrete]). Mudar mantém o id e o "Feito". */
    private fun escreverLembrete(antes: CuidarDeLonge.Lembrete?) {
        textoNaTv(getString(R.string.tvl_texto), getString(R.string.tvl_texto), antes?.texto, CuidarDeLonge.MAX_TEXTO) { texto ->
            diasNaTv(antes?.dias ?: CuidarDeLonge.TODO_DIA) { dias ->
                // "O dia todo" só existe sem o Feito (sem hora não há prazo para confirmar).
                horaNaTv(antes?.takeIf { !it.diaTodo }?.let { it.hora * 60 + it.minuto }, diaTodo = antes?.feito == false) { minuto ->
                    val l = CuidarDeLonge.Lembrete(antes?.id ?: 0, minuto?.div(60) ?: -1, minuto?.rem(60) ?: -1, dias, texto, antes?.feito ?: true)
                    CuidarDeLongeTv.mudar(this) { it.copy(lembretes = CuidarDeLonge.salvarLembrete(it.lembretes, l)) }
                    montar()
                }
            }
        }
    }

    private fun diasTexto(dias: Int): String {
        if (dias == CuidarDeLonge.TODO_DIA) return getString(R.string.cuidar_todo_dia)
        val nomes = java.text.DateFormatSymbols.getInstance().shortWeekdays   // [1] = domingo
        return (0..6).filter { dias and (1 shl it) != 0 }.joinToString(", ") { nomes[it + 1] }
    }

    private fun pedirNome() {
        val campo = EditText(this).apply {
            filters = arrayOf(InputFilter.LengthFilter(CuidarDeLonge.MAX_NOME))
            hint = getString(R.string.cuidar_nome_dica); setText(CuidarDeLongeTv.config(context).nome); setSingleLine()
            textSize = Estilo.Leitura.ITEM + 2
        }
        CaixaTv(this).setTitle(getString(R.string.cuidar_nome)).setView(LinearLayout(this).apply {
            setPaddingRelative(dp(24), dp(8), dp(24), 0); addView(campo)
        }).setPositiveButton(getString(R.string.cuidar_ok)) { _, _ ->
            CuidarDeLongeTv.mudar(this) { it.copy(nome = CuidarDeLonge.limparNome(campo.text.toString())) }; montar()
        }.setNegativeButton(getString(R.string.cuidar_cancelar), null).show()
        campo.requestFocus()
    }

    private fun escolherAparelhos() {
        val disp = CuidarDeLongeTv.aparelhos(this)
        if (disp.isEmpty()) {
            Estilo.lista(this, getString(R.string.cuidar_nenhum_aparelho), listOf(getString(R.string.cuidar_nenhum_aparelho_det))) { qrPainel() }
            return
        }
        val c = CuidarDeLongeTv.config(this)
        Estilo.lista(this, getString(R.string.cuidar_aparelhos), disp.map { it.second }, disp.indices.filter { disp[it].first in c.aparelhos }) { i ->
            val id = disp[i].first
            CuidarDeLongeTv.mudar(this) { it.copy(aparelhos = if (id in it.aparelhos) it.aparelhos - id else it.aparelhos + id) }
            montar()
        }
    }

    private fun testar() {
        val app = applicationContext
        Fundo.rodar("cuidar-teste") {
            val (aceitos, total) = CuidarDeLongeTv.testar(app)
            AvisoTv.rapido(app, getString(R.string.cuidar_titulo), getString(R.string.cuidar_teste_resultado, aceitos, total))
        }
    }

    private fun qrPainel() {
        if (!PainelArmazem.podeLigar(this) || !PainelWeb.ligado()) {
            AvisoTv.rapido(this, getString(R.string.cuidar_titulo), getString(R.string.cl_ligue_painel)); return
        }
        startActivity(TvScreens.intent(this, TvScreens.PANEL_QR)
            .putExtra(TvScreens.PANEL_QR_EXTRA_TARGET, DestinoPainel.CUIDAR.name)
            .putExtra(TvScreens.PANEL_QR_EXTRA_TITLE, getString(R.string.cuidar_titulo)))
    }
}
