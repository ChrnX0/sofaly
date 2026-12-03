package br.paulo.tvlauncher.player

import android.app.Activity
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.PinCounter
import br.paulo.tvlauncher.family.TentativasPin
import br.paulo.tvlauncher.panel.PainelArmazem

/**
 * Player universal, busca e filtros (06/11/2026): as janelinhas (AlertDialog do próprio Android) de busca, filtros e
 * PIN. São do sistema de propósito: o teclado da TV (com o microfone para ditar) já sabe trabalhar com elas.
 */
class PlayerJanelas(private val act: Activity) {
    private val tema = android.R.style.Theme_DeviceDefault_Dialog_Alert
    // Erros do PIN guardados em preferência (player-11, PinCounter): reabrir a janela ou o player não zera mais.
    // O mesmo contador das Configurações, da trava da HOME e do PinNaTela (03/12/2026): com um contador só para o player
    // ("player_pin"), a criança tinha o dobro de palpites no PIN dos pais, metade aqui e metade nas Configurações.
    // Seguro entre processos: player, Filmes e Séries rodam no ":player" com CrossProcessPrefs.wrap, então ler e gravar
    // "config_pin" daqui passa pelo dono no processo principal (sem cópia velha gravando por cima).
    private companion object { const val AREA_PIN = br.paulo.tvlauncher.Prefs.CONFIG_PIN }

    /** Pede o termo de busca. `aoBuscar` recebe o texto já sem espaços nas pontas (vazio = desistiu). */
    fun buscar(ultimo: String, aoBuscar: (String) -> Unit) {
        val campo = EditText(act).apply {
            setText(ultimo); setSelection(ultimo.length)
            hint = act.getString(R.string.player_busca_dica)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            isSingleLine = true
        }
        val d = CaixaTv(act, tema)
            .setTitle(R.string.player_acao_buscar)
            .setView(moldura(campo))
            .setPositiveButton(R.string.player_acao_buscar) { _, _ -> aoBuscar(campo.text.toString().trim()) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        // "Buscar" do teclado da TV (ou ENTER) já busca, sem ter de descer até o botão.
        campo.setOnEditorActionListener { _, acao, ev ->
            val enter = ev?.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN
            if (acao == EditorInfo.IME_ACTION_SEARCH || enter) { d.dismiss(); aoBuscar(campo.text.toString().trim()); true } else false
        }
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }

    /**
     * Menu de filtros. Mostra só as opções que existem nesta lista (país só se houver 2 ou mais).
     * @param aoMudar recebe o filtro novo
     * @param aoPedirOcultas chamado em "Mostrar categorias ocultas" (a Activity pede o PIN)
     */
    fun filtros(canais: List<Canal>, f: PlayerFiltro.Filtro, temOcultas: Boolean, aoMudar: (PlayerFiltro.Filtro) -> Unit, aoPedirOcultas: () -> Unit) {
        val qualidades = PlayerFiltro.qualidades(canais)
        val paises = PlayerFiltro.paises(canais)
        val qualquer = act.getString(R.string.player_filtro_qualquer)
        val itens = ArrayList<Pair<String, () -> Unit>>()
        if (qualidades.isNotEmpty()) itens += act.getString(R.string.player_filtro_qualidade, f.qualidade?.let { PlayerFiltro.rotulo(it) } ?: qualquer) to {
            escolher(R.string.player_filtro_qualidade_titulo, listOf(qualquer) + qualidades.map { "${PlayerFiltro.rotulo(it.first)}  (${it.second})" },
                1 + qualidades.indexOfFirst { it.first == f.qualidade }) { i -> aoMudar(f.copy(qualidade = qualidades.getOrNull(i - 1)?.first)) }
        }
        if (paises.size >= 2) itens += act.getString(R.string.player_filtro_pais, f.pais ?: qualquer) to {
            escolher(R.string.player_filtro_pais_titulo, listOf(qualquer) + paises.map { "${it.first}  (${it.second})" },
                1 + paises.indexOfFirst { it.first == f.pais }) { i -> aoMudar(f.copy(pais = paises.getOrNull(i - 1)?.first)) }
        }
        if (temOcultas) itens += act.getString(if (f.mostrarOcultas) R.string.player_ocultas_esconder else R.string.player_ocultas_mostrar) to {
            if (f.mostrarOcultas) aoMudar(f.copy(mostrarOcultas = false)) else aoPedirOcultas()
        }
        if (f.ativo) itens += act.getString(R.string.player_filtro_limpar) to { aoMudar(f.copy(qualidade = null, pais = null)) }
        if (itens.isEmpty()) itens += act.getString(R.string.player_filtro_nada) to {}
        Estilo.lista(act, act.getString(R.string.player_acao_filtros), itens.map { it.first }) { i -> itens[i].second() }
    }

    private fun escolher(titulo: Int, opcoes: List<String>, marcada: Int, aoEscolher: (Int) -> Unit) {
        Estilo.lista(act, act.getString(titulo), opcoes, listOf(marcada.coerceAtLeast(0))) { i -> aoEscolher(i) }
    }

    /**
     * Pede o PIN: o das crianças (ideia 34) ou o do painel (o mesmo do navegador e do MCP). Sem PIN definido, libera direto: a categoria oculta
     * é só para limpar a lista, e a mensagem diz como proteger.
     */
    fun pedirPin(aoLiberar: () -> Unit, aviso: (String) -> Unit) {
        if (!PainelArmazem.temPin(act)) { aviso(act.getString(R.string.player_pin_sem)); aoLiberar(); return }
        val espera = PinCounter.waitMs(act, AREA_PIN)
        if (espera > 0) { aviso(act.getString(R.string.player_pin_espere, TentativasPin.minutos(espera))); return }
        val campo = EditText(act).apply {
            hint = act.getString(R.string.player_pin_dica)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            isSingleLine = true
            contentDescription = hint   // PIN não é lido: o leitor de tela diz o nome do campo
        }
        val conferir = {
            // PBKDF2 com 100 mil voltas: pode passar de 1 s nesta TV, então roda fora da thread da tela.
            val pin = campo.text.toString()
            Fundo.rodar {
                // O dos pais primeiro: só ele zera o contador (TentativasPin.conferido, como no PinTv). O das crianças
                // libera, mas não zera: senão a criança que sabe o PIN da família zerava a espera e ia chutando o dos
                // pais sem fim (revisão de 02/12/2026).
                val dosPais = PainelArmazem.conferirPin(act, pin)
                val daFamilia = !dosPais && PainelArmazem.temPinFamilia(act) && PainelArmazem.conferirPinFamilia(act, pin)
                // Grava antes de voltar à tela: fechar o player logo depois de errar não pode apagar o erro. null = a
                // espera começou depois que a caixa abriu: nenhum PIN vale (nem o certo), e o aviso diz quanto falta.
                val aceito = PinCounter.checked(act, AREA_PIN, dosPais, daFamilia) != null
                act.runOnUiThread {
                    if (act.isDestroyed) return@runOnUiThread
                    if (aceito && (dosPais || daFamilia)) { aoLiberar(); return@runOnUiThread }
                    val falta = PinCounter.waitMs(act, AREA_PIN)
                    aviso(if (falta > 0) act.getString(R.string.player_pin_espere, TentativasPin.minutos(falta)) else act.getString(R.string.player_pin_errado))
                }
            }
        }
        val d = CaixaTv(act, tema)
            .setTitle(R.string.player_pin_titulo)
            .setView(moldura(campo))
            .setPositiveButton(android.R.string.ok) { _, _ -> conferir() }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        campo.setOnEditorActionListener { _, acao, _ ->
            if (acao == EditorInfo.IME_ACTION_DONE || acao == EditorInfo.IME_ACTION_GO) { d.dismiss(); conferir(); true } else false
        }
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }

    private fun moldura(campo: EditText) = FrameLayout(act).apply {
        val m = (20 * act.resources.displayMetrics.density).toInt()
        setPaddingRelative(m, m / 2, m, 0)
        addView(campo)
    }
}
