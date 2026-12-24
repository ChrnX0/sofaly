package br.paulo.tvlauncher

import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import br.paulo.tvlauncher.alarm.AlarmeGarantia
import br.paulo.tvlauncher.alarm.Datas
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.VolumeAlarme
import br.paulo.tvlauncher.home.CrossColumn
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.home.MolaViews
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.network.LgNetcast
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.resources.R
import java.util.Calendar

// A lista da [AlarmesActivity]: os alarmes, "Novo alarme", o volume do toque e os atalhos à direita.
// Saiu de AlarmesActivity.kt (fase 5 da refatoração G) sem mudar comportamento.

/** A lista dos alarmes, "Novo alarme" e o volume do toque, numa coluna da cruz; à direita, o próximo alarme. */
internal class AlarmesLista(private val act: AlarmesActivity, focarId: Int?) {
    val alarmes = Despertador.listar(act).sortedWith(compareBy({ it.hora }, { it.minuto }))
    val cab = act.novoCabecalho()
    val coluna = CrossColumn(act)
    val proxRotulo = act.texto(18f, Estilo.TEXTO_3, 600)   // rótulo de seção: cinza, sem espaçar as letras (régua 22/11)
    val proxHora = act.texto(72f, Estilo.TEXTO, 700)
    val proxDia = act.texto(22f, CrossMeasures.COR_SUB, 600).apply {
        setLineSpacing(act.dp(4).toFloat(), 1f)
    }
    val lg = VolumeLg.configurado(act) && VolumeLg.alarmeLigado(act)
    val iNovo = alarmes.size
    val prox = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(proxRotulo)
        addView(proxHora, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(8) })
        addView(proxDia, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(8) })
    }
    val iVolume = alarmes.size + 1

    /** Três atalhos sob o próximo alarme (variante E, Paulo 02/12/2026): cada um faz numa tecla o que levaria um editor. */
    inner class Atalho(val rotulo: String, val toque: () -> Unit) {
        val rot = act.texto(Estilo.Papel.CORPO.sp, Estilo.TEXTO_2, 600).apply { text = rotulo }
        val pilula = Estilo.pilula(act, focavel = false).apply { addView(rot) }
    }
    val atalhos = listOf(
        Atalho(act.getString(R.string.al_atalho_acordar, TimeText.hourMinute(AlarmesActivity.ATALHO_ACORDAR, 0))) { act.mostrarEditor(null, AlarmesActivity.ATALHO_ACORDAR to 0) },
        Atalho(act.getString(R.string.al_atalho_dormir, TimeText.hourMinute(AlarmesActivity.ATALHO_DORMIR, 0))) { dormirAte(AlarmesActivity.ATALHO_DORMIR) },
        Atalho(act.getString(R.string.al_atalho_em_30)) { alarmeEm(30) })
    /** Atalho escolhido (-1 = a foco está na lista da esquerda). */
    var noAtalho = -1
    val colunaAtalhos = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        atalhos.forEachIndexed { i, a -> addView(a.pilula, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) topMargin = act.dp(8) }) }
    }

    fun descricaoAtual(): CharSequence? = if (noAtalho >= 0) atalhos[noAtalho].rotulo else coluna.descricao()

    fun pintarAtalhos() {
        atalhos.forEachIndexed { i, a ->
            val foco = i == noAtalho
            a.pilula.background = if (foco) Estilo.fundoFocado(act, Estilo.RAIO, Estilo.caixa(act))
                else Estilo.caixa(act)
            a.rot.setTextColor(if (!foco) Estilo.TEXTO_2 else if (Estilo.focoEscurece(act)) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO)
        }
        coluna.alpha = if (noAtalho >= 0) 0.55f else 1f
    }

    /** A TV desliga na próxima [hora]:00 (hoje, ou amanhã se já passou). */
    fun dormirAte(hora: Int) {
        val alvo = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hora); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        Desligamento.agendar(act, maxOf(1, ((alvo.timeInMillis - System.currentTimeMillis()) / 60_000L).toInt()))
        Toast.makeText(act, act.getString(R.string.al_atalho_dormir_ok, TimeText.hourMinute(hora, 0)), Toast.LENGTH_SHORT).show()
    }

    /** Alarme de uma vez só daqui a [min] minutos. */
    fun alarmeEm(min: Int) {
        val c = Calendar.getInstance().apply { add(Calendar.MINUTE, min) }
        val novo = Despertador.salvar(act,
            Despertador.Alarme(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), 0, "", true, 0, 0, true, ""))
        Toast.makeText(act, act.getString(R.string.al_atalho_em_ok, min), Toast.LENGTH_SHORT).show()
        act.mostrarLista(focarId = novo.id)
    }

    init {
        act.conteudo.addView(cab, act.lp(-2, -2, 48, 36))
        act.conteudo.addView(coluna, act.lp(act.dp(520), act.dp(384), 48, 92))
        coluna.topo = act.dp(72).toFloat()
        // O próximo alarme, em pilha (rótulo, hora grande, dia): um embaixo do outro, nunca por cima.
        act.conteudo.addView(prox, act.lp(act.dp(300), -2, 620, 132))
        act.conteudo.addView(colunaAtalhos, act.lp(-2, -2, 620, 376))
        pintarAtalhos()
        act.conteudo.addView(CrossColumn.dicas(act,
            act.getString(R.string.grv_dica_ok) to act.getString(R.string.al_dica_editar),
            act.getString(R.string.grv_dica_segurar) to act.getString(R.string.al_dica_ligar),
            act.getString(R.string.rede_tecla_voltar) to act.getString(R.string.al_dica_sair)), act.lp(-2, -2, 48, 490))
        val i = alarmes.indexOfFirst { it.id == focarId }.takeIf { it >= 0 } ?: if (alarmes.isEmpty()) iNovo else 0
        preencher(i)
        if (!MolaViews.semAnimacao(act.conteudo)) Estilo.entrar(act.conteudo)
    }

    fun itemAlarme(a: Despertador.Alarme): CrossColumn.Item {
        val linhas = ArrayList<String>()
        val dias = Despertador.diasTexto(act, a.dias)
        val prox = Despertador.proximaVez(a)
        linhas += if (prox == null) dias else "$dias · ${act.getString(R.string.al_info_toca, act.quando(prox))}"
        if (a.nome.isNotBlank()) linhas += a.nome
        // "Desligado" ao lado da hora, não só no detalhe (revisor dos dados reais, 25/11/2026: o detalhe só aparece no
        // alarme com foco, e o 15:26 sem foco não dizia se tocava).
        val hora: CharSequence = if (prox != null) Despertador.horaTexto(a) else android.text.SpannableString(
            Despertador.horaTexto(a) + "  " + act.getString(R.string.al_desligado)).apply {
            val i = Despertador.horaTexto(a).length
            setSpan(android.text.style.RelativeSizeSpan(0.45f), i, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return CrossColumn.Item(hora, linhas.joinToString("\n"), apagado = !a.ativo, fonte = 44f)
    }

    fun rotuloVolume(pct: Int) = if (pct <= 0 || (lg && pct == LgNetcast.NAO_MEXER)) act.getString(R.string.al_volume_nao_mexe)
        else if (lg) "$pct" else "$pct%"
    fun volumeAtual() = if (lg) AlarmeGarantia.volumeLg(act) else AlarmeGarantia.volumeMinimo(act)

    fun preencher(escolher: Int) {
        val itens = alarmes.map { itemAlarme(it) } + listOf(
            CrossColumn.Item(act.getString(R.string.al_novo_mais), act.getString(R.string.al_novo_det)),
            CrossColumn.Item(act.opcao(act.getString(R.string.al_volume_rotulo), rotuloVolume(volumeAtual())),
                act.getString(if (lg) R.string.al_volume_lg_det else R.string.al_volume_det)))
        coluna.definir(itens, escolher)
        cabecalhoEProximo()
    }

    fun cabecalhoEProximo() {
        cab.text = act.cabecalho(act.getString(R.string.al_titulo), coluna.escolhido, coluna.tamanho)
        val prox = Despertador.proximo(act)
        proxRotulo.text = act.getString(R.string.al_proximo_rotulo)
        if (prox == null) {
            // Sem alarme: a frase fala por si (varredura de melhorias 01/12/2026: o "--:--" a 35% parecia uma hora quebrada).
            // O tamanho vem do próprio campo da hora (72 sp x 0,45), sem tamanho de letra escrito à mão (RegraTelasTest).
            proxHora.text = android.text.SpannableString(act.getString(R.string.al_nenhum)).apply {
                setSpan(android.text.style.RelativeSizeSpan(0.45f), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            proxHora.alpha = 1f; proxDia.visibility = View.GONE
        } else {
            val c = Calendar.getInstance().apply { timeInMillis = prox.second }
            proxDia.visibility = View.VISIBLE
            proxHora.text = TimeText.hourMinute(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)); proxHora.alpha = 1f
            val dia = when (Datas.diasAte(prox.second, System.currentTimeMillis())) {
                0L -> act.getString(R.string.al_hoje)
                1L -> act.getString(R.string.al_amanha)
                else -> java.text.SimpleDateFormat("EEEE, d", java.util.Locale.getDefault()).format(c.time)
            }.replaceFirstChar { it.uppercase() }
            proxDia.text = if (prox.first.nome.isBlank()) dia else dia + "\n" + prox.first.nome
        }
    }

    fun seta(tecla: Int) {
        val k = Rtl.tecla(tecla, act.conteudo)   // no árabe os atalhos ficam à esquerda da lista
        val d = when (k) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
        if (noAtalho >= 0) {   // na coluna dos atalhos: ▲▼ entre eles, ◀ volta para a lista
            when {
                k == KeyEvent.KEYCODE_DPAD_LEFT -> { noAtalho = -1; pintarAtalhos(); act.som(SonsCruz.Som.ANDAR) }
                d != 0 && noAtalho + d in atalhos.indices -> { noAtalho += d; pintarAtalhos(); act.som(SonsCruz.Som.ANDAR) }
                else -> act.som(SonsCruz.Som.BORDA)
            }
            return
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) { noAtalho = 0; pintarAtalhos(); act.som(SonsCruz.Som.ANDAR); return }
        if (d == 0) { act.som(SonsCruz.Som.BORDA); return }
        if (coluna.mover(d)) { act.som(SonsCruz.Som.ANDAR); cab.text = act.cabecalho(act.getString(R.string.al_titulo), coluna.escolhido, coluna.tamanho) }
        else act.som(SonsCruz.Som.BORDA)
    }

    fun ok() {
        val i = coluna.escolhido
        act.som(SonsCruz.Som.ABRIR)
        if (noAtalho >= 0) { atalhos[noAtalho].toque(); return }
        when {
            i < alarmes.size -> act.mostrarEditor(alarmes[i])
            i == iNovo -> act.mostrarEditor(null)
            i == iVolume -> escolherVolume()
        }
    }

    /** OK segurado num alarme: liga ou desliga ali mesmo (a coisa mais feita nesta tela, sem abrir o editor). */
    fun segurar() {
        if (noAtalho >= 0) { ok(); return }
        val a = alarmes.getOrNull(coluna.escolhido) ?: run { ok(); return }
        val novo = Despertador.salvar(act, a.copy(ativo = !a.ativo))
        act.som(SonsCruz.Som.ABRIR)
        Toast.makeText(act, act.getString(if (novo.ativo) R.string.al_ligou else R.string.al_desligou, Despertador.horaTexto(novo)), Toast.LENGTH_SHORT).show()
        act.mostrarLista(focarId = novo.id)
    }

    /**
     * Volume mínimo ao tocar (alarme à prova de falha, ver AlarmeGarantia): vale para todos os alarmes. Com LG pareada,
     * o volume que conta é o da LG (o do Android é fixo no HDMI): a escolha é o volume FINAL da LG; o toque começa
     * baixo e sobe até ele na rampa de cada alarme. "Não mexer" deixa o volume e o mudo da TV como estiverem.
     */
    fun escolherVolume() {
        val opcoes = if (lg) LgNetcast.OPCOES_ALARME else VolumeAlarme.OPCOES
        val atual = opcoes.indexOf(volumeAtual())
        Estilo.lista(act, act.getString(R.string.al_volume_rotulo), opcoes.map { rotuloVolume(it) },
            marcadas = if (atual >= 0) listOf(atual) else emptyList(), aoFechar = act.cobrir(listOf(prox))) { escolha ->
            if (lg) AlarmeGarantia.definirVolumeLg(act, opcoes[escolha])
            else AlarmeGarantia.definirVolumeMinimo(act, opcoes[escolha])
            preencher(coluna.escolhido)
        }
    }
}
