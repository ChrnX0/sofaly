package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.recreateOnce

import android.text.TextUtils
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.ConfigLauncherActivity.Companion.BUSCA
import br.paulo.tvlauncher.ConfigLauncherActivity.Companion.TAG
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/** Busca nos ajustes (elevação 12.2). Saiu da ConfigLauncherActivity na refatoração de 21/11/2026: funções de extensão; o estado continua lá. */

internal fun ConfigLauncherActivity.voltarAoMenu() { (if (abaMontada == BUSCA) itemBusca else itemDoMenu(abaAtual))?.requestFocus() }

/** "Buscar" no alto do menu: foco nele mostra a caixa e a lista "mexidos há pouco" no lugar da aba. */
internal fun ConfigLauncherActivity.itemDaBusca(): TextView = TextView(this).apply {
    text = "⌕  " + getString(R.string.elv_aj_buscar)
    Estilo.aplicar(this, Estilo.Papel.CORPO)
    setPaddingRelative(dp(20), dp(11), dp(20), dp(11))
    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    isFocusable = true; isClickable = true; Estilo.comoBotao(this)
    pintarItemMenu(this, foco = false, escolhido = false)
    setOnFocusChangeListener { v, temFoco ->
        pintarItemMenu(this, foco = temFoco, escolhido = abaMontada == BUSCA)
        if (temFoco) { ui.removeCallbacks(trocarAba); ui.removeCallbacks(trocarGrupo); if (abaMontada != BUSCA) mostrarBusca(); mostrarDica(noMenu = true) }
        v.animate().scaleX(if (temFoco) Estilo.ESCALA_LINHA else 1f).scaleY(if (temFoco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
    }
    setOnClickListener { if (abaMontada != BUSCA) mostrarBusca(); campoBusca?.requestFocus() }
    itemBusca = this
}

/**
 * [termo]: busca que já chega pronta (a busca da TV abre as Configurações com ele). A lista sai na hora e o foco vai para
 * o 1º resultado, não para a caixa: na TV, a caixa com foco quando a janela abre chama o teclado sozinha (tela grande), a
 * janela encolhe e o teclado cobre a lista; sobrava um resultado à vista (Sala, v484770, 03/12/2026: "tempo" mostrava só
 * "Tempo de tela" e "contagem" só "Contagem do próximo episódio"). ▲ volta à caixa para mudar o termo.
 */
internal fun ConfigLauncherActivity.mostrarBusca(termo: String? = null) {
    abaMontada = BUSCA
    grupoMontado = null
    lerLimpezaAoFundo()   // enquanto a pessoa digita, para o índice já sair com as linhas de cada app
    itensMenu.forEachIndexed { j, t -> pintarItemMenu(t, foco = t.hasFocus(), escolhido = false) }
    if (modoGrupos) pintarGrupos()
    conteudo.removeAllViews()
    rolagem.scrollTo(0, 0)
    conteudo.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(R.string.elv_aj_buscar)).apply { textSize = 24f; setPaddingRelative(dp(8), dp(4), 0, 0) })
    conteudo.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.elv_aj_explica)).apply { setPaddingRelative(dp(8), dp(6), 0, dp(12)) })
    val campo = android.widget.EditText(this).apply {
        hint = getString(R.string.elv_aj_dica)
        setSingleLine()
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextColor(Estilo.TEXTO); setHintTextColor(Estilo.TEXTO_3); textSize = 20f
        background = Estilo.fundo(context, Estilo.SUPERFICIE_ALTA, Estilo.RAIO)
        setPaddingRelative(dp(22), dp(14), dp(22), dp(14))
    }
    campoBusca = campo
    if (termo != null) { campo.setText(termo); campo.setSelection(termo.length) }   // antes do TextWatcher: desenha uma vez só
    conteudo.addView(campo, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(12) })
    val resultados = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    conteudo.addView(resultados, LinearLayout.LayoutParams(MATCH, WRAP))
    fun desenhar() {
        val termo = campo.text.toString().trim()
        resultados.removeAllViews()
        if (termo.length < 2) {
            val rec = BuscaAjustes.ler(prefsBusca.getString("recentes", null)).filter { it.aba in abas.indices }
            if (rec.isEmpty()) { resultados.addView(info(getString(R.string.elv_aj_recentes), getString(R.string.elv_aj_recentes_vazio)), lp()); return }
            secao(resultados, getString(R.string.elv_aj_recentes))
            val agora = System.currentTimeMillis()
            rec.forEach { r ->
                val quando = android.text.format.DateUtils.getRelativeTimeSpanString(r.em, agora, android.text.format.DateUtils.MINUTE_IN_MILLIS)
                resultados.addView(linha(r.titulo, "${ondeFica(r.aba, r.titulo)} · $quando", seta = true) { irPara(r.aba, r.titulo) }, lp())
            }
            return
        }
        // Pedido (onda E, 25/11/2026): "deixa a letra maior" vira um botão que já faz, acima da lista do que achou.
        SettingsIntents.entender(termo, SettingsIntents.modelos(getString(R.string.si_frases)))?.let { pedido(resultados, it) }
        val achados = BuscaAjustes.procurar(indiceDosAjustes(), termo, BuscaAjustes.grupos(getString(R.string.elv_aj_sinonimos)))
        if (achados.isEmpty()) { resultados.addView(info(getString(R.string.elv_aj_nada, termo), getString(R.string.elv_aj_nada_det)), lp()); return }
        achados.forEach { e ->
            // Linha sem explicação (chave do Extras só com o nome): "Tela inicial", sem o " · " solto no fim.
            val onde = listOf(ondeFica(e.aba, e.titulo), e.detalhe).filter { it.isNotBlank() }.joinToString(" · ")
            resultados.addView(linha(e.titulo, onde, seta = true) {
                if (e.extras) startActivity(android.content.Intent(this, br.paulo.tvlauncher.ExtrasActivity::class.java).putExtra(br.paulo.tvlauncher.ExtrasActivity.EXTRA_FOCO, e.titulo))
                else irPara(e.aba, e.titulo)
            }, lp())
        }
    }
    val adiada = Runnable { if (abaMontada == BUSCA) desenhar() }
    atualizarBusca = { if (abaMontada == BUSCA && campoBusca === campo && campo.hasFocus()) desenhar() }
    campo.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(t: android.text.Editable?) { ui.removeCallbacks(adiada); ui.postDelayed(adiada, 300) }
    })
    desenhar()
    if (termo != null) conteudo.post { (focaveis(resultados).firstOrNull() ?: campo).requestFocus() }
}

/**
 * O índice: cada aba montada uma vez num lugar fora da tela, guardando o título e a explicação de cada linha (é o
 * mesmo que a pessoa vê ao descer o menu). Montado na primeira busca e guardado enquanto a tela estiver aberta.
 */
internal fun ConfigLauncherActivity.indiceDosAjustes(): List<BuscaAjustes.Entrada> {
    indice?.let { return it }
    val t0 = System.currentTimeMillis()
    indiceMontando.clear()
    indiceSemLimpeza = false
    abas.forEachIndexed { i, aba ->
        indexando = i
        try { aba.montar(LinearLayout(this)) } catch (e: Exception) { Log.w(TAG, "índice da aba $i: ${e.javaClass.simpleName}") }
    }
    indexando = -1
    return comPalavras(indiceMontando)
        .also { indice = it; Log.i(TAG, "índice dos ajustes: ${it.size} linhas em ${System.currentTimeMillis() - t0} ms") }
}

/** As linhas do índice com as palavras extras de [palavrasDaBusca]. */
private fun ConfigLauncherActivity.comPalavras(linhas: List<BuscaAjustes.Entrada>): List<BuscaAjustes.Entrada> {
    val extras = palavrasDaBusca()
    return linhas.map { e -> extras[e.titulo]?.let { e.copy(palavras = it) } ?: e }
}

/**
 * As linhas da limpeza [d] entram no índice que saiu sem elas. Só elas são montadas: refazer o índice inteiro custava
 * outro meio segundo na thread da tela (Sala, 24/12/2026).
 */
internal fun ConfigLauncherActivity.limpezaNoIndice(d: DadosLimpeza) {
    val pronto = indice ?: return
    if (!indiceSemLimpeza) return
    indiceSemLimpeza = false
    indiceMontando.clear()
    indexando = ConfigLauncherActivity.ABA_AVANCADO
    try { linhasDaLimpeza(LinearLayout(this), d) } finally { indexando = -1 }
    indice = pronto + comPalavras(indiceMontando)
    atualizarBusca?.invoke()
}

/**
 * Palavras extras de algumas linhas (Sala, 03/12/2026: "simples", "falar", "placar" e "Netflix" não achavam nada): o
 * que a pessoa digita para chegar a uma linha cujo nome não tem essa palavra. A tabela liga o ajuste (pelo título que a
 * tela mostra, o mesmo em todas as abas e no Extras) às palavras, que são recursos traduzidos (elv_aj_kw_*, separadas
 * por vírgula). As marcas (elv_aj_kw_marcas) são iguais em toda língua.
 */
internal fun ConfigLauncherActivity.palavrasDaBusca(): Map<String, String> =
    palavrasDaBuscaTabela().groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.joinToString(",") }

/**
 * A tabela de [palavrasDaBusca], uma ligação por item: (título da linha, palavras). Pública para o teste
 * (ConfigBuscaResultadosTest.palavrasExtrasPresasNasLinhas) conferir que cada título ainda é o de uma linha do índice.
 */
fun ConfigLauncherActivity.palavrasDaBuscaTabela(): List<Pair<String, String>> {
    fun extra(k: Extras.Chave) = Extras.titleAndDetail(Extras.label(this, k)).first
    val simples = getString(R.string.elv_aj_kw_simples)
    val voz = getString(R.string.elv_aj_kw_voz)
    val placar = getString(R.string.elv_aj_kw_placar)
    val marcas = getString(R.string.elv_aj_kw_marcas)
    val problema = getString(R.string.elv_aj_kw_problema)
    val tabela = listOf(
        extra(Extras.Chave.MODO_SIMPLES) to "$simples,$voz",          // Tela fácil: cartões grandes e o nome falado
        extra(Extras.Chave.LER_FOCO) to voz,
        extra(Extras.Chave.TOCANDO_AGORA) to voz,                     // lê em voz alta o que está tocando
        getString(R.string.aj_voz_titulo) to voz,                     // ajuda: "Ok Google" e a busca por voz
        extra(Extras.Chave.CARTAO_PLACAR) to placar,                  // próximo jogo do seu time
        getString(R.string.tvc_time_titulo) to placar,                // "Meu time", na TV e pelo celular
        getString(R.string.tec_titulo) to "${getString(R.string.elv_aj_kw_botoes)},$marcas",   // botão Netflix/YouTube do controle
        getString(R.string.su_titulo) to marcas,                      // ao ligar a TV, abrir um app
        getString(R.string.hos_apps) to marcas,                       // logins dos apps de streaming apagados na saída
        // Funções que saem do 1º nível (vieses, fase 2, 11/12/2026): a busca é o socorro de quem não acha, então cada uma
        // atende pelas palavras comuns de quem precisa dela ("travou", "rotina", "assistente", "socorro", "brilho"...).
        getString(R.string.rel_titulo) to problema,                   // Relatar um problema
        getString(R.string.cfg_diag) to problema,                     // Diagnosticar a TV
        getString(R.string.aut_titulo) to getString(R.string.elv_aj_kw_automacao),
        getString(R.string.cl_conectar_qr) to getString(R.string.elv_aj_kw_ia),          // ligar Claude/ChatGPT à TV
        getString(R.string.st_titulo) to getString(R.string.elv_aj_kw_espaco),            // pendrive e armazenamento
        getString(R.string.smem_titulo) to getString(R.string.elv_aj_kw_privacidade),     // o que a Sofy sabe (e esquecer)
        getString(R.string.cuidar_titulo) to getString(R.string.elv_aj_kw_cuidar),        // pedido de ajuda, remédio
        getString(R.string.extras_calibracao) to getString(R.string.elv_aj_kw_imagem),    // padrões de calibração (Extras)
    )
    return tabela.filter { it.first.isNotBlank() }
}

/** Grupo onde a linha [titulo] (montada pela aba [aba]) aparece no menu dos grupos. */
private fun ConfigLauncherActivity.grupoDaLinha(aba: Int, titulo: String) =
    grupoNaAba(grupoDoTituloNaTela()[titulo.trim()], aba)

/**
 * O "onde fica" de um resultado da busca: o mesmo nome que o menu à vista mostra. Com o menu por grupos, o nome do grupo;
 * sem ele (vidro ao lado, Modo simples), o da aba. A busca não tem nome próprio para lugar nenhum (Sala, v511662,
 * 22/12/2026: os resultados citavam "Acesso remoto" e "Tela inicial", abas que o menu não mostrava).
 */
private fun ConfigLauncherActivity.ondeFica(aba: Int, titulo: String): String =
    if (modoGrupos) getString(grupoDaLinha(aba, titulo).titulo) else abas[aba].titulo

/** Abre a aba [aba] e põe o foco na linha [titulo] (rolando até ela). */
internal fun ConfigLauncherActivity.irPara(aba: Int, titulo: String) {
    if (modoGrupos) {   // modo dos grupos: abre o grupo da linha e põe o foco nela
        val tituloLimpo = titulo.trim()
        val alvoGrupo = grupoDaLinha(aba, tituloLimpo)
        grupoAtual = alvoGrupo
        ui.removeCallbacks(trocarAba); ui.removeCallbacks(trocarGrupo)
        itemDoMenu(aba)?.requestFocus()
        ui.removeCallbacks(trocarGrupo)
        mostrarGrupo(alvoGrupo)
        pintarGrupos()
        itemBusca?.let { pintarItemMenu(it, foco = false, escolhido = false) }
        alvoAdiado = null
        conteudo.post {
            var achado = focaveis(conteudo).firstOrNull { temTexto(it, tituloLimpo) }
            if (achado == null && !cartoesAbertos) {
                val escondido = (0 until conteudo.childCount).map { conteudo.getChildAt(it) }
                    .firstOrNull { it.visibility != View.VISIBLE && temTexto(it, tituloLimpo) }
                if (escondido != null) {
                    conteudo.findViewWithTag<View>("cartoes")?.performClick()
                    achado = focaveis(conteudo).firstOrNull { temTexto(it, tituloLimpo) }
                }
            }
            // Linha que ainda vem do fundo (limpeza do Avançado): o foco vai para ela quando chegar ([focarAlvoAdiado]).
            alvoAdiado = if (achado == null && grupoMontado == alvoGrupo) tituloLimpo else null
            focarLinhaDaBusca(achado ?: primeiroFocavel(conteudo))
        }
        return
    }
    abasAbertas += aba   // achado pela busca: a aba inteira, mesmo no modo Simples (a linha pode estar no "Mais ajustes")
    abaAtual = aba
    // O foco sai da linha da busca ANTES de a busca sumir (23/11/2026, achado na Sala): ao apagar o conteúdo, o Android
    // jogava o foco no "Buscar" do menu, e o foco nele remontava a busca por cima da aba aberta (OK "não fazia nada").
    // Agora o menu já vira o da porta da aba, o foco pousa no item dela e só então a aba é montada.
    abaMontada = aba
    mostrarAbasDoUso()
    itensMenu.getOrNull(aba)?.requestFocus()
    ui.removeCallbacks(trocarAba)
    mostrarAba(aba)
    itensMenu.forEachIndexed { j, t -> pintarItemMenu(t, foco = false, escolhido = j == abaAtual) }
    itemBusca?.let { pintarItemMenu(it, foco = false, escolhido = false) }
    alvoAdiado = null
    conteudo.post {
        val achado = focaveis(conteudo).firstOrNull { temTexto(it, titulo) }
        // Linha que ainda vem do fundo (limpeza do Avançado): o foco vai para ela quando chegar ([focarAlvoAdiado]).
        alvoAdiado = if (achado == null && abaMontada == aba) titulo else null
        focarLinhaDaBusca(achado ?: primeiroFocavel(conteudo))
    }
}

/** Foco em [v] (uma linha do [conteudo]) e rola até ela. */
internal fun ConfigLauncherActivity.focarLinhaDaBusca(v: View?) {
    v?.requestFocus()
    v?.let { rolagem.post {
        if (!it.isAttachedToWindow) return@post
        val r = android.graphics.Rect(); it.getDrawingRect(r); conteudo.offsetDescendantRectToMyCoords(it, r)
        rolagem.smoothScrollTo(0, (r.top - dp(80)).coerceAtLeast(0))
    } }
}

/** Linhas que chegaram do fundo em [lugar]: se a busca pediu uma delas e ela ainda não estava lá, o foco vai agora. */
internal fun ConfigLauncherActivity.focarAlvoAdiado(lugar: View) {
    val t = alvoAdiado ?: return
    if (!lugar.isAttachedToWindow) return
    val v = focaveis(lugar).firstOrNull { temTexto(it, t) } ?: return
    alvoAdiado = null
    focarLinhaDaBusca(v)
}

internal fun ConfigLauncherActivity.temTexto(v: View, t: String): Boolean = when (v) {
    is TextView -> v.text?.toString() == t
    is ViewGroup -> (0 until v.childCount).any { temTexto(v.getChildAt(it), t) }
    else -> false
}

internal fun ConfigLauncherActivity.lembrarRecente(aba: Int, titulo: String) {
    val l = BuscaAjustes.lembrar(BuscaAjustes.ler(prefsBusca.getString("recentes", null)), aba, titulo, System.currentTimeMillis())
    prefsBusca.edit().putString("recentes", BuscaAjustes.texto(l)).apply()
}

/** Como estava antes do pedido feito pela busca ("Desfazer" volta a ela). Só enquanto a tela está aberta. */
private var desfazerPedido: (() -> Unit)? = null
private var pedidoFeito: SettingsIntents.Action? = null

/** Tela aberta de novo (não refeita): o pedido da visita anterior não tem mais "Desfazer". */
internal fun esquecerPedidoDaBusca() { desfazerPedido = null; pedidoFeito = null }

private fun ConfigLauncherActivity.nomePedido(a: SettingsIntents.Action): String = getString(when (a) {
    SettingsIntents.Action.TEXT_BIGGER -> R.string.si_maior
    SettingsIntents.Action.TEXT_SMALLER -> R.string.si_menor
    SettingsIntents.Action.GOAL_READ -> R.string.goal_read
    SettingsIntents.Action.GOAL_CLEAN -> R.string.goal_clean
    SettingsIntents.Action.GOAL_ENERGY -> R.string.goal_energy
    SettingsIntents.Action.LOOK_SOFALY -> R.string.hl_sofaly
    SettingsIntents.Action.LOOK_NIGHT -> R.string.hl_night
    SettingsIntents.Action.LOOK_MOUNTAIN -> R.string.hl_mountain
    SettingsIntents.Action.LOOK_MINIMAL -> R.string.hl_minimal
})

/** A linha "Fazer agora" (ou "Desfazer", se já foi feito nesta visita) no topo dos resultados. */
private fun ConfigLauncherActivity.pedido(resultados: LinearLayout, a: SettingsIntents.Action) {
    val nome = nomePedido(a)
    val feito = pedidoFeito == a && desfazerPedido != null
    if (!feito && !SettingsIntents.muda(this, a)) return   // letra já no maior (ou menor) tamanho: não prometer o que não acontece
    resultados.addView(linha(getString(if (feito) R.string.si_desfazer else R.string.si_fazer, nome), getString(R.string.si_fazer_det), seta = true) {
        if (feito) { desfazerPedido?.invoke(); desfazerPedido = null; pedidoFeito = null; aviso(getString(R.string.goal_desfeito, nome)) }
        else { desfazerPedido = SettingsIntents.fazer(applicationContext, a); pedidoFeito = a; aviso(getString(R.string.goal_feito, nome)) }
        // A letra muda a própria tela: refaz (a busca some; a pessoa vê o resultado já maior). O resto redesenha a lista.
        if (a == SettingsIntents.Action.TEXT_BIGGER || a == SettingsIntents.Action.TEXT_SMALLER || a == SettingsIntents.Action.GOAL_READ) recreateOnce()
        else campoBusca?.let { it.text = it.text }
    }, 0, lp())
}

