package br.paulo.tvlauncher.settings

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import br.paulo.tvlauncher.AbasQueCabem
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.SofalyWordmark

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

// ================================================================ esqueleto: menu à esquerda, conteúdo à direita
// (Refatoração G, fase 5: saiu do ConfigLauncherActivity.kt sem mudar nada.)

internal fun ConfigLauncherActivity.montarTela(): View {
    itensMenu.clear()   // a tela pode ser montada de novo (PIN do hóspede ao voltar): o menu antigo sai da lista
    val raiz = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Estilo.fundoTela(context)   // o grafite da HOME (sistema de design)
        setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL - 7))   // a mesma margem da HOME
        // Painel ao lado: o vidro é o fundo da própria janela (SidePanel); aqui só a margem de dentro dele.
        if (painel) { background = null; val m = dp(SidePanel.MARGEM_DP); setPaddingRelative(m, m, m, dp(Estilo.E2)) }
        // Guiado: a lista começa no alto (o foco parado fica a 39% da tela) e encosta na margem da direita.
        if (guiado) setPaddingRelative(0, dp(Estilo.MARGEM_VERTICAL), dp(Estilo.MARGEM_LATERAL), dp(Estilo.E2))
        // A pílula com foco cresce 2% e passa um pouco da margem: sem isto a borda esquerda dela saía cortada (TV, 10/11/2026).
        clipChildren = false; clipToPadding = false
    }
    if (!guiado) raiz.addView(tituloDaTela())   // no guiado o título mora na explicação

    colunas = LinearLayout(this).apply { orientation = if (painel) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; clipChildren = false }
    if (painel) {
        // Painel: as abas da porta numa fileira em cima (Ajustes do tvOS); com uma aba só, a fileira some (menuDaPorta).
        // Sem rolagem para o lado (Sala, 27/11/2026): "Acesso remoto" ficava cortado seco na borda e parecia defeito.
        // As abas ficam compactas quando cabem; quando não cabem, dividem a largura e o nome quebra em 2 linhas.
        menu = AbasQueCabem(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPaddingRelative(dp(4), dp(6), dp(4), dp(6)) }
        menu.addView(itemDaBusca(), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(Estilo.E1) })
        abas.forEachIndexed { i, aba -> menu.addView(itemMenu(i, aba), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(Estilo.E1) }) }
        caixaMenu = menu
        colunas.addView(caixaMenu, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(Estilo.E1) })
        mostrarAbasDoUso()
    } else {
    menu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPaddingRelative(0, dp(4), 0, dp(4)) }
    menu.addView(itemDaBusca(), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
    abas.forEachIndexed { i, aba -> menu.addView(itemMenu(i, aba), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(4) }) }
    // O corte fica numa moldura que não rola: clipBounds num ScrollView é contado com a rolagem no desenho por software
    // (Robolectric, camada de software) e sem ela no por hardware. Com os 11 grupos a lista rola, e no software a parte de
    // cima subia por cima do título e o resto sumia (achado do teste de tela com dados, 15/12/2026).
    caixaMenu = android.widget.FrameLayout(this).apply { clipChildren = false
        addView(ScrollView(this@montarTela).apply { isVerticalScrollBarEnabled = false; clipChildren = false; addView(menu) },
            android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        // Igual ao conteúdo: corta embaixo (a última aba não passa por cima da barra de dicas; achado do teste de tela,
        // ideia 96) e deixa 16 dp dos lados para a pílula com foco crescer.
        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.clipBounds = android.graphics.Rect(-dp(16), 0, v.width + dp(16), v.height) } }
    if (modoGrupos) montarMenuDosGrupos(menu)   // "B + duas colunas" (Paulo, 15/12/2026): os 11 grupos à esquerda
    mostrarAbasDoUso()
    colunas.addView(caixaMenu, LinearLayout.LayoutParams(dp(if (modoGrupos) 300 else 270), MATCH))
    // Sem linha separando menu e conteúdo (nenhuma outra tela tem): o espaço já separa as duas colunas.
    colunas.addView(View(this), LinearLayout.LayoutParams(dp(Estilo.E3 + 8), MATCH))
    }
    conteudo = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false; clipToPadding = false
        setPaddingRelative(dp(12), dp(4), dp(24), dp(24))
        if (painel) setPaddingRelative(dp(4), dp(4), dp(4), dp(Estilo.E3))
    }
    // Guiado: foco parado na mesma altura (FixedFocusScrollView), a lista corre por baixo dele.
    rolagem = (if (guiado) br.paulo.tvlauncher.FixedFocusScrollView(this) else ScrollView(this)).apply {
        isVerticalScrollBarEnabled = false; clipChildren = false; isSmoothScrollingEnabled = true; addView(conteudo)
        // Corta em cima e embaixo (o conteúdo não passa por cima do título nem da barra de dicas), mas deixa 16 dp de folga
        // dos lados para a linha com foco crescer sem ser cortada. A raiz não corta mais na margem (ver acima).
        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.clipBounds = android.graphics.Rect(-dp(16), 0, v.width + dp(16), v.height) }
    }
    colunas.addView(rolagem, if (painel) LinearLayout.LayoutParams(MATCH, 0, 1f) else LinearLayout.LayoutParams(0, MATCH, 1f))
    raiz.addView(colunas, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(if (painel) Estilo.E2 else 18) })
    // As seis portas (23/11/2026, ConfigDoors.kt): no mesmo lugar do menu + conteúdo, uma tela de cada vez.
    grade = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; visibility = View.GONE
        setPaddingRelative(dp(8), dp(4), dp(8), 0) }
    raiz.addView(grade, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(if (painel) Estilo.E2 else 18) })

    // Dica fixa das teclas (mesmo jeito das dicas do player: 11sp, cor apagada). Muda com o lado em foco.
    // Barra de dicas do controle (componente padrão do sistema de design). Muda com o lado em foco.
    dica = FrameLayout(this).apply { setPaddingRelative(0, dp(12), 0, 0) }
    // Logo Sofaly nas Configurações (18/11/2026, pedido do Paulo): no canto de baixo, na linha das dicas. O canto de
    // cima é do relógio; aqui ela fica à vista sem disputar com o título.
    val rodape = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    rodape.addView(dica, LinearLayout.LayoutParams(0, WRAP, 1f))
    rodape.addView(SofalyWordmark(this, dp(26).toFloat()).apply { setPaddingRelative(0, dp(12), 0, 0) },
        LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(Estilo.E3) })
    mostrarDica(noMenu = true)
    if (!guiado) { raiz.addView(rodape, LinearLayout.LayoutParams(MATCH, WRAP)); guia = null; return raiz }
    // Guiado: [explicação | lista]. A barra de dicas e a marca descem para a coluna larga (na lista estreita apertavam).
    val g = br.paulo.tvlauncher.settings.GuidedPane(this)
    g.rodape.addView(rodape, LinearLayout.LayoutParams(MATCH, WRAP))
    guia = g
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = Estilo.fundoTela(context)
        clipChildren = false; clipToPadding = false
        addView(g, LinearLayout.LayoutParams(0, MATCH, 1f))
        addView(raiz, LinearLayout.LayoutParams(dp(br.paulo.tvlauncher.settings.GuidedPane.LISTA_DP + Estilo.MARGEM_LATERAL), MATCH))
    }
}
