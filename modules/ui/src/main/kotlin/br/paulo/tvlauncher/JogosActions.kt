package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.player.OnDemandTv

// Ações da JogosActivity: abrir um jogo (com aviso de rede fraca na nuvem), o menu de segurar OK num jogo
// (grupo, tirar, sob demanda), a lista de opções, a loja de sugestões e o teste do controle. Saiu da
// JogosActivity.kt na fase 5 da refatoração G (09/12/2026): extensões da tela, mesmo comportamento.

internal fun JogosActivity.abrir(pacote: String): Boolean {
    // Congelado sob demanda (OnDemandTv): descongela e abre fora da tela; volta a congelar 2 min depois de sair.
    if (OnDemandTv.marked(this, pacote)) { OnDemandTv.open(this, pacote) {
        if (!isDestroyed) AvisoTv.rapido(this, getString(R.string.jogos_titulo), getString(R.string.jogos_nao_abriu))
    }; return true }
    val i = packageManager.getLeanbackLaunchIntentForPackage(pacote) ?: packageManager.getLaunchIntentForPackage(pacote) ?: return false
    return try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
}

/** Jogo na nuvem com a rede fraca: avisa antes (ideia 4 da especificação). Os outros abrem direto. */
internal fun JogosActivity.abrirJogo(j: JogosTv.App) {
    val r = rede?.rede
    if (j.grupo == Jogos.Grupo.NUVEM && (r == Jogos.Rede.FRACA || r == Jogos.Rede.SEM)) {
        CaixaTv(this).setTitle(if (r == Jogos.Rede.SEM) R.string.jogos_rede_sem else R.string.jogos_aviso_fraca_titulo)
            .setMessage(R.string.jogos_aviso_fraca)
            .setPositiveButton(R.string.jogos_jogar_assim) { _, _ -> abrirOuAvisar(j.pacote) }
            .setNegativeButton(android.R.string.cancel, null).show()
        return
    }
    abrirOuAvisar(j.pacote)
}

internal fun JogosActivity.abrirOuAvisar(pacote: String) {
    if (!abrir(pacote)) AvisoTv.rapido(this, getString(R.string.jogos_titulo), getString(R.string.jogos_nao_abriu))
}

/** Segurar OK num jogo: em que grupo ele fica, tirar do card ou voltar ao automático. */
internal fun JogosActivity.escolherGrupo(j: JogosTv.App) {
    // App de PC: "Ligar o PC e jogar" com este app vem primeiro (era o botão ao lado do Jogar).
    val pc = if (j.grupo == Jogos.Grupo.PC) listOf(getString(R.string.jogos_ligar_pc_jogar) to { jogarNoPc(j.pacote) }) else emptyList()
    lista(j.nome, pc + Jogos.Grupo.values().map { g -> ((if (g == j.grupo) "✓ " else "") + nomeGrupo(g)) to { escolherValor(j, g.name) } } +
        listOf(getString(R.string.jogos_tirar) to { escolherValor(j, Jogos.FORA) }, getString(R.string.jogos_automatico) to { escolherValor(j, null) }) +
        sobDemanda(j))
}

/** Congelar sob demanda (OnDemandTv), como no menu dos apps da HOME: jogos moram aqui, não na lista de apps. */
internal fun JogosActivity.sobDemanda(j: JogosTv.App): List<Pair<String, () -> Unit>> {
    val marcado = OnDemandTv.marked(this, j.pacote)
    // Versão da Play: só tirar do sob demanda (descongelar); pôr não existe (OnDemandTv.available).
    if (!marcado && (!OnDemandTv.available() || !OnDemandTv.eligible(this, j.pacote))) return emptyList()
    return listOf(getString(if (marcado) R.string.home_sob_demanda_tirar else R.string.home_sob_demanda) to {
        Fundo.rodar("sob-demanda-jogos") {
            val motivo = if (marcado) OnDemandTv.unmark(this, j.pacote) else OnDemandTv.mark(this, j.pacote)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                AvisoTv.rapido(this, j.nome, getString(when {
                    motivo != null -> R.string.sob_demanda_falhou
                    marcado -> R.string.sob_demanda_desligado
                    else -> R.string.sob_demanda_ligado
                }))
                focoPacote = j.pacote
                carregar()
            }
        }
    })
}

internal fun JogosActivity.escolherValor(j: JogosTv.App, valor: String?) {
    JogosTv.escolher(this, j.pacote, valor)
    focoPacote = j.pacote
    carregar()
}

/** Lista de opções numa caixa: OK numa linha fecha a caixa e faz a ação. */
internal fun JogosActivity.lista(titulo: String, itens: List<Pair<String, () -> Unit>>, mensagem: String? = null) {
    val corpo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    var janela: CaixaTv.Janela? = null
    for ((rotulo, ao) in itens) corpo.addView(Estilo.linhaTexto(this, rotulo).apply {
        setOnClickListener { janela?.dismiss(); ao() }
    }, Estilo.lpLinha(this))
    janela = CaixaTv(this).setTitle(titulo).apply { if (mensagem != null) setMessage(mensagem) }.setView(corpo)
        .setNegativeButton(android.R.string.cancel, null).show()
    corpo.getChildAt(0)?.requestFocus()
}

/** Sugestões que ainda não estão na TV. A Play Store decide se roda neste aparelho (dono: "problema dele"). */
internal fun JogosActivity.mostrarLoja() {
    val faltam = Jogos.SUGESTOES.filter { !JogosTv.instalado(this, it.pacote) }
    if (faltam.isEmpty()) { AvisoTv.rapido(this, getString(R.string.jogos_baixar), getString(R.string.jogos_loja_tudo)); return }
    lista(getString(R.string.jogos_baixar), faltam.map { s -> (s.nome + "  ·  " + nomeGrupo(s.grupo)) to { abrirNaLoja(s.pacote) } },
        getString(R.string.jogos_loja_explica))
}

internal fun JogosActivity.abrirNaLoja(pacote: String) {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pacote")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { startActivity(i) } catch (_: Exception) {
        AvisoTv.rapido(this, getString(R.string.jogos_baixar), getString(R.string.jogos_sem_loja))
    }
}

/** Teste do controle: 10 s girando o analógico, depois o veredito ([ControleLatencia]). */
internal fun JogosActivity.testarControle() {
    if (sinaisTeste != null) return
    sinaisTeste = ArrayList()
    AvisoTv.rapido(this, getString(R.string.teste_controle), getString(R.string.teste_controle_mexa), segundos = 10)
    Handler(Looper.getMainLooper()).postDelayed({
        val t = sinaisTeste ?: return@postDelayed
        sinaisTeste = null
        if (isDestroyed) return@postDelayed
        val r = ControleLatencia.resumo(t)
        val texto = when (r.veredito) {
            ControleLatencia.Veredito.BOM -> getString(R.string.teste_controle_bom, r.media)
            ControleLatencia.Veredito.JOGAVEL -> getString(R.string.teste_controle_ok, r.media)
            ControleLatencia.Veredito.LENTO -> getString(R.string.teste_controle_ruim, r.media, r.pausas)
            ControleLatencia.Veredito.PARADO -> getString(R.string.teste_controle_parado)
        }
        AvisoTv.rapido(this, getString(R.string.teste_controle), texto, segundos = 12)
        // Controle com atraso (Sofy, ideia 32): o resultado vai ao barramento e ao relato da casa (MCP).
        if (r.veredito != ControleLatencia.Veredito.PARADO) br.paulo.tvlauncher.observer.SofyBusTv.emit(this,
            br.paulo.tvlauncher.observer.SofyBus.Source.DEVICE, "controller_lag", ok = r.veredito != ControleLatencia.Veredito.LENTO,
            detail = "${r.veredito.name.lowercase()} ${r.media} ms, ${r.pausas} pausas")
    }, 10_000)
}
