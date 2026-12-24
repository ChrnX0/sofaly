package br.paulo.tvlauncher

import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.widget.EditText
import android.widget.Toast
import br.paulo.tvlauncher.alarm.AlarmScreenLogic
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.OptionList
import br.paulo.tvlauncher.alarm.SomAlarme
import br.paulo.tvlauncher.home.CrossColumn
import br.paulo.tvlauncher.home.MolaViews
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.home.TimeWheel
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.resources.R
import java.util.Calendar

// O editor de um alarme da [AlarmesActivity]: hora em dois roletes e a coluna de opções.
// Saiu de AlarmesActivity.kt (fase 5 da refatoração G) sem mudar comportamento.

/** As opções da coluna da direita do editor, na ordem em que aparecem. */
internal enum class AlarmeOp { LIGADO, REPETIR, SOM, RAMPA, BOM_DIA, CENA, NOME, SALVAR, APAGAR, SAIR }

/** Editor de um alarme ([orig] null = novo). Zona 0 = rolete da hora, 1 = do minuto, 2 = coluna de opções. */
internal class AlarmesEditor(private val act: AlarmesActivity, val orig: Despertador.Alarme?, previa: Pair<Int, Int>? = null) {
    val agora: Calendar = Calendar.getInstance()
    var v = AlarmScreenLogic.Valores(
        orig?.hora ?: previa?.first ?: agora.get(Calendar.HOUR_OF_DAY), orig?.minuto ?: previa?.second ?: 0, orig?.dias ?: 0b0111110, orig?.nome.orEmpty(),
        orig?.ativo ?: true, orig?.som ?: 0, orig?.rampa ?: 0, orig?.bomDia ?: true, orig?.cena ?: "")
    var inicio = v
    val cenas = Cenas.lista(act).map { it.nome }
    val ops = AlarmeOp.entries.filter {
        when (it) {
            AlarmeOp.CENA -> cenas.isNotEmpty() || v.cena.isNotEmpty()   // ideia 5: só com alguma cena criada
            AlarmeOp.LIGADO, AlarmeOp.APAGAR -> orig != null
            else -> true
        }
    }
    var zona = 0
    val cab = act.novoCabecalho()
    // Mistura das propostas A e B (Paulo, 21/11/2026): à esquerda a hora (só o número, com ▲▼), embaixo "Toca hoje às
    // 7:30" e a explicação da opção em foco; à direita a lista "nome cinza · valor branco", todas as opções à vista.
    // "Desligado" aparece UMA vez: na linha "Alarme" (antes também no resumo do topo).
    val resumo = act.texto(24f, Estilo.TEXTO, 700)
    val explica = act.texto(19f, Estilo.TEXTO_2, 600)
    val hora = TimeWheel(act, 24).apply { soCentro = true }
    val minuto = TimeWheel(act, 60).apply { soCentro = true }
    val doisPontos = act.texto(TimeWheel.FONTE, Estilo.TEXTO, 600)
    val coluna = OptionList(act)
    /** No árabe a tela espelha, mas a hora continua "07:30" (a hora à esquerda dos minutos), como em todo relógio. */
    private val rtl = act.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    /** As zonas na ordem em que aparecem, do lado onde a leitura começa para o outro: é por ela que ◀ e ▶ andam. */
    private val ordemZonas = AlarmScreenLogic.ordemZonas(rtl)

    init {
        cab.text = act.getString(if (orig == null) R.string.al_novo else R.string.al_editar)
        act.conteudo.addView(cab, act.lp(-2, -2, 48, 36))
        act.conteudo.addView(hora, act.lp(act.dp(150), act.dp(210), if (rtl) 238 else 48, 96))
        // ":" entre os números, na altura do número
        act.conteudo.addView(doisPontos.apply { text = ":"; gravity = Gravity.CENTER; translationY = -act.dp(6).toFloat() },
            act.lp(act.dp(40), act.dp(210), 198, 96))
        act.conteudo.addView(minuto, act.lp(act.dp(150), act.dp(210), if (rtl) 48 else 238, 96))
        act.conteudo.addView(resumo, act.lp(act.dp(380), -2, 56, 322))
        act.conteudo.addView(explica, act.lp(act.dp(370), -2, 56, 392))
        act.conteudo.addView(coluna, act.lp(act.dp(470), -2, 450, 92))
        coluna.aoMudar = {
            explica.text = when (zona) {
                2 -> it?.info ?: ""
                // Sem dica de tecla (Paulo, 26/11/2026: "remove de tudo"): só o nome do campo.
                0 -> act.getString(R.string.al_op_hora)
                else -> act.getString(R.string.al_op_minuto)
            }
        }
        act.conteudo.addView(CrossColumn.dicas(act,
            "▲▼" to act.getString(R.string.al_dica_mudar), "◀▶" to act.getString(R.string.al_dica_andar),
            act.getString(R.string.grv_dica_ok) to act.getString(R.string.lista_dica_escolher),
            act.getString(R.string.rede_tecla_voltar) to act.getString(R.string.al_dica_salvar)), act.lp(-2, -2, 48, 490))
        hora.definir(v.hora); minuto.definir(v.minuto)
        preencher(0)
        zona(0)
        if (!MolaViews.semAnimacao(act.conteudo)) Estilo.entrar(act.conteudo)
    }

    fun restaurar(rascunho: AlarmScreenLogic.Valores, ini: AlarmScreenLogic.Valores?, z: Int, item: Int) {
        v = rascunho
        if (ini != null && orig == null) inicio = ini   // alarme novo: o "antes" é o do rascunho (a hora de quando abriu)
        hora.definir(v.hora); minuto.definir(v.minuto)
        preencher(item.coerceIn(0, (ops.size - 1).coerceAtLeast(0)))
        zona(z.coerceIn(0, 2))
    }

    fun descricao(): String = when (zona) {
        0 -> act.getString(R.string.al_op_hora) + " " + hora.contentDescription
        1 -> act.getString(R.string.al_op_minuto) + " " + minuto.contentDescription
        else -> coluna.descricao()
    } + ". " + resumo.text

    fun zona(z: Int) {
        zona = z
        hora.ativo = z == 0; minuto.ativo = z == 1; coluna.ativa = z == 2   // ativa repinta e chama aoMudar
    }

    fun nomeDia(i: Int): String = java.text.DateFormatSymbols.getInstance().weekdays[i + 1].replaceFirstChar { it.uppercase() }

    fun item(op: AlarmeOp): OptionList.Item {
        val sim = act.getString(R.string.al_sim); val nao = act.getString(R.string.al_nao)
        fun o(rot: Int, valor: String, det: Int?) = OptionList.Item(act.getString(rot), valor, det?.let { act.getString(it) } ?: "")   // null: sem detalhe (as dicas de tecla saíram, 26/11/2026)
        fun acao(rot: Int, det: Int) = OptionList.Item("", act.getString(rot), act.getString(det))
        return when (op) {
            AlarmeOp.LIGADO -> o(R.string.al_op_alarme, act.getString(if (v.ativo) R.string.al_ligado else R.string.al_desligado), null)
            AlarmeOp.REPETIR -> o(R.string.al_op_repetir, Despertador.diasTexto(act, v.dias), null)
            AlarmeOp.SOM -> o(R.string.al_op_som, SomAlarme.NOMES.getOrElse(v.som) { SomAlarme.NOMES[0] }, null)
            AlarmeOp.RAMPA -> o(R.string.al_op_rampa, SomAlarme.rampaTexto(v.rampa), R.string.al_op_rampa_det)
            AlarmeOp.BOM_DIA -> o(R.string.al_op_bom_dia, if (v.bomDia) sim else nao, R.string.al_op_bom_dia_det)
            AlarmeOp.CENA -> o(R.string.al_op_cena, v.cena.ifBlank { act.getString(R.string.rot_nenhum) }, null)
            AlarmeOp.NOME -> o(R.string.al_op_nome, v.nome.ifBlank { act.getString(R.string.rot_nenhum) }, R.string.al_op_nome_det)
            AlarmeOp.SALVAR -> acao(R.string.rot_salvar, R.string.al_op_salvar_det)
            AlarmeOp.APAGAR -> acao(R.string.al_op_apagar, R.string.al_op_apagar_det)
            AlarmeOp.SAIR -> acao(R.string.al_op_sair, R.string.al_op_sair_det)
        }
    }

    fun preencher(escolher: Int = coluna.escolhido) {
        coluna.definir(ops.map { item(it) }, escolher)
        atualizarResumo()
    }

    fun atualizarResumo() {
        val a = alarme()
        val prox = Despertador.proximaVez(a)
        // Desligado: o resumo some e a hora fica apagada; a palavra "Desligado" já está na linha "Alarme".
        resumo.text = if (prox == null) "" else act.getString(R.string.al_resumo, act.quando(prox))
        val a2 = if (v.ativo) 1f else 0.45f
        hora.alpha = a2; minuto.alpha = a2; doisPontos.alpha = a2
    }

    fun alarme() = Despertador.Alarme(orig?.id ?: 0, v.hora, v.minuto, v.dias, v.nome.trim(), v.ativo, v.som, v.rampa, v.bomDia, v.cena)

    private fun andar(passo: Int) {
        val nova = ordemZonas.getOrNull(ordemZonas.indexOf(zona) + passo)
        if (nova != null) { zona(nova); act.som(SonsCruz.Som.ANDAR) } else act.som(SonsCruz.Som.BORDA)
    }

    fun seta(tecla: Int, segurando: Boolean) {
        val k = if (!rtl) tecla else when (tecla) {
            KeyEvent.KEYCODE_DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_RIGHT
            KeyEvent.KEYCODE_DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_LEFT
            else -> tecla
        }
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> andar(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> andar(1)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val sobe = k == KeyEvent.KEYCODE_DPAD_UP
                when (zona) {
                    0 -> { v = v.copy(hora = AlarmScreenLogic.girarHora(v.hora, if (sobe) 1 else -1)); hora.definir(v.hora, if (sobe) 1 else -1) }
                    1 -> { v = v.copy(minuto = AlarmScreenLogic.girarMinuto(v.minuto, sobe, segurando)); minuto.definir(v.minuto, if (sobe) 1 else -1) }
                    else -> { if (coluna.mover(if (sobe) -1 else 1)) act.som(SonsCruz.Som.ANDAR) else act.som(SonsCruz.Som.BORDA); return }
                }
                if (!segurando) act.som(SonsCruz.Som.ANDAR)
                atualizarResumo()
            }
        }
    }

    fun ok() {
        if (zona < 2) { zona(zona + 1); act.som(SonsCruz.Som.ANDAR); return }   // OK na hora = "pronto, próximo"
        act.som(SonsCruz.Som.ABRIR)
        when (ops[coluna.escolhido]) {
            AlarmeOp.SALVAR -> salvar()
            AlarmeOp.REPETIR -> escolherDias(null)
            AlarmeOp.SOM -> escolher(act.getString(R.string.al_op_som), SomAlarme.NOMES, v.som) { v = v.copy(som = it); ouvir(it) }
            AlarmeOp.RAMPA -> escolher(act.getString(R.string.al_op_rampa), SomAlarme.RAMPAS.map { SomAlarme.rampaTexto(it) },
                SomAlarme.RAMPAS.indexOf(SomAlarme.rampaReal(v.rampa))) { v = v.copy(rampa = SomAlarme.RAMPAS[it]) }
            AlarmeOp.BOM_DIA -> { v = v.copy(bomDia = !v.bomDia); preencher() }
            AlarmeOp.CENA -> {
                val nomes = listOf(act.getString(R.string.rot_nenhum)) + cenas
                escolher(act.getString(R.string.al_op_cena), nomes, if (v.cena.isBlank()) 0 else cenas.indexOf(v.cena) + 1) {
                    v = v.copy(cena = if (it == 0) "" else cenas[it - 1])
                }
            }
            AlarmeOp.NOME -> escreverNome()
            AlarmeOp.LIGADO -> { v = v.copy(ativo = !v.ativo); preencher() }
            AlarmeOp.APAGAR -> confirmarApagar()
            AlarmeOp.SAIR -> act.mostrarLista(focarId = orig?.id)
        }
    }

    fun escolher(titulo: String, nomes: List<String>, atual: Int, aoEscolher: (Int) -> Unit) {
        Estilo.lista(act, titulo, nomes, marcadas = if (atual >= 0) listOf(atual) else emptyList(),
            aoFechar = act.cobrir(listOf(coluna))) {
            aoEscolher(it); preencher()
        }
    }

    /** "Repetir": os 4 prontos e, embaixo, os 7 dias por extenso (✓ = marcado). Um dia avulso reabre a lista nele. */
    fun escolherDias(focar: Int?) {
        val nomes = listOf(act.getString(R.string.dia_uma_vez), act.getString(R.string.dia_todo), act.getString(R.string.dia_seg_sex),
            act.getString(R.string.dia_fim)) + (0..6).map { nomeDia(it) }
        Estilo.lista(act, act.getString(R.string.al_op_repetir), nomes, marcadas = AlarmScreenLogic.marcadasRepetir(v.dias),
            focoInicial = focar, entrar = focar == null, aoFechar = act.cobrir(listOf(coluna))) { linha ->
            val (dias, reabrir) = AlarmScreenLogic.escolherRepetir(v.dias, linha)
            v = v.copy(dias = dias)
            preencher()
            if (reabrir) escolherDias(linha)
        }
    }

    fun ouvir(som: Int) {
        act.pararPrevia()
        // Preparado fora da thread da tela (caça 03/12/2026); toca se ainda for a prévia da vez quando ficar pronto.
        act.previa = SomAlarme.criarSemEsperar(act, som) { mp -> if (mp != null && mp === act.previa && !act.isDestroyed) mp.start() }
        // Um só "parar daqui a 4 s" por vez: o de uma prévia anterior cortaria a nova no meio.
        act.ui.postDelayed(act.fimPrevia, AlarmesActivity.PREVIA_MS)
    }

    fun escreverNome() {
        val campo = EditText(act).apply {
            setText(v.nome); setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            hint = act.getString(R.string.al_op_nome_dica)
        }
        CaixaTv(act)
            .setTitle(act.getString(R.string.al_op_nome))
            .setView(campo)
            .setPositiveButton(act.getString(R.string.rot_salvar)) { _, _ -> v = v.copy(nome = campo.text.toString().trim()); preencher() }
            .setNegativeButton(act.getString(R.string.comum_cancelar), null)
            .show()
        campo.requestFocus()
    }

    fun confirmarApagar() {
        val a = orig ?: return
        CaixaTv(act)
            .setTitle(act.getString(R.string.al_apagar_q, Despertador.horaTexto(alarme())))
            .setPositiveButton(act.getString(R.string.al_apagar)) { _, _ -> Despertador.apagar(act, a.id); act.mostrarLista() }
            .setNegativeButton(act.getString(R.string.comum_cancelar), null)
            .show()
    }

    fun salvar() {
        val a = Despertador.salvar(act, alarme())
        Toast.makeText(act, act.getString(R.string.al_salvo, Despertador.horaTexto(a)), Toast.LENGTH_SHORT).show()
        act.mostrarLista(focarId = a.id)
    }

    /** VOLTAR salva: alarme existente sempre que mudou; novo só se a pessoa mexeu (abrir "Novo" e sair não cria nada). */
    fun voltar() {
        if (AlarmScreenLogic.mudou(inicio, v)) salvar() else act.mostrarLista(focarId = orig?.id)
    }
}
