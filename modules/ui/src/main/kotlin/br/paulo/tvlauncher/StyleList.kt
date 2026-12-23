package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.resources.R
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.CrossLook
import br.paulo.tvlauncher.home.SonsCruz

/**
 * A lista de escolha do [Estilo] ([Estilo.lista]), em arquivo próprio (Refatoração G, fase 5, 08/12/2026: Estilo.kt
 * tinha 1403 linhas). O corpo veio sem mudar uma letra, dentro de `with(Estilo)`, para continuar enxergando as cores,
 * letras e medidas do Estilo pelos mesmos nomes. Quem chama continua chamando [Estilo.lista]: ela só repassa para cá.
 */
object StyleList {
    /**
     * Lista de escolha por cima da tela, no jeito da cruz (18/11/2026, Paulo: "todo o sistema tem que ter a mesma leitura
     * visual"; antes era um cartão no meio que cobria o filme inteiro, com uma caixa por linha). Agora:
     *  - um PAINEL à direita sobre um véu em degradê: o vídeo continua à mostra à esquerda (dá para ver a legenda mudar);
     *  - nome da lista em caixa alta no laranja + "3 de 14" na mesma linha, igual ao nome da categoria na HOME;
     *  - uma COLUNA sem caixas: a linha escolhida grande e branca com o ponto laranja à esquerda; as outras menores e
     *    mais apagadas quanto mais longe (a mesma escada de opacidade da cruz, [CrossLook.alfaColuna]);
     *  - a coluna rola para manter a escolhida no meio; marcadas ganham "✓" no acento;
     *  - 2ª passada (Paulo: "dava pra ser melhor"): letra de peso fixo (o texto não pula de largura no foco), linhas entram
     *    em onda ao abrir, o ponto "acende", som de passo da cruz (mudo com som tocando) e as dicas "OK escolher ·
     *    VOLTAR fechar" no pé, como na tela do Rádio.
     * O que entra continua igual para quem chama: OK numa linha fecha e chama [aoEscolher]; VOLTAR fecha sem escolher.
     * Os rótulos guardam spans (ícones de [JanelaIcones.comIcone], que o toString() antigo apagava).
     */
    fun lista(ctx: Context, titulo: CharSequence, itens: List<CharSequence>, marcadas: Collection<Int> = emptyList(),
              aoFechar: (() -> Unit)? = null, rodape: CharSequence? = null, focoNaMarcada: Boolean = true,
              focoInicial: Int? = null, entrar: Boolean = true, separarUltimo: Boolean = false,
              aoVoltar: (() -> Unit)? = null, valores: List<CharSequence?> = emptyList(),
              aoEscolher: (Int) -> Unit): android.app.Dialog {
        with(Estilo) {
            val d = br.paulo.tvlauncher.JanelaTv(ctx)
            val rtl = ctx.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val forte = fonte(800)
            val media = fonte(500)
            val sombra = 0x99000000.toInt()
            val anima = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            val suave = curva()
            val teste = br.paulo.tvlauncher.home.HomeDrawDebug.reducoes   // A/B pelo adb (home_pecas --es reduzir lista_*); vazio = igual
            val nomeLista = titulo.toString()   // régua: sem maiúsculas
            // Cabeçalho só com o nome da lista (crítica de design 19/11/2026: o "3 de 14" ao lado era ruído; o foco já diz onde se está).
            val cabecalho = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, CrossLook.FONTE_ROTULO); typeface = fonte(300); setTextColor(CrossLook.COR_SUB)   // rótulo: cinza (laranja só no mundo da cruz)
                includeFontPadding = false; maxLines = 3; setLineSpacing(dp(ctx, 4).toFloat(), 1f)
                setShadowLayer(dp(ctx, 6).toFloat(), 0f, 0f, sombra)
                text = nomeLista
            }
            val linhas = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(0, dp(ctx, E1), 0, dp(ctx, E1))
            }
            // As dicas vêm logo embaixo da lista; a rolagem deixa o lugar delas (sem isso ela pegava todo o resto do painel).
            val reservaDicas = dp(ctx, LISTA_RESERVA_DICAS)
            val rolagem = object : android.widget.ScrollView(ctx) {
                override fun onMeasure(larg: Int, alt: Int) {
                    val h = View.MeasureSpec.getSize(alt)
                    super.onMeasure(larg, if (View.MeasureSpec.getMode(alt) == View.MeasureSpec.UNSPECIFIED) alt
                        else View.MeasureSpec.makeMeasureSpec((h - reservaDicas).coerceAtLeast(0), View.MeasureSpec.AT_MOST))
                }
            }.apply {
                isVerticalScrollBarEnabled = false
                // Borda que esmaece em cima e embaixo: mostra que há mais itens.
                isVerticalFadingEdgeEnabled = "lista_sem_borda" !in teste; setFadingEdgeLength(dp(ctx, 56))
                addView(linhas)
            }
            class Linha(val raiz: LinearLayout, val ponto: View, val nome: TextView, val valor: TextView? = null) { var dist = -1 }
            val vistas = ArrayList<Linha>()
            var atual = -1
            fun alfaDe(dist: Int) = if (dist == 0) 1f else CrossLook.alfaColuna(altoContraste)[dist] ?: LISTA_ALFA_LONGE
            fun arrumar(focada: Int, animar: Boolean) {
                for ((i, l) in vistas.withIndex()) {
                    val dist = kotlin.math.abs(i - focada)
                    val alfa = alfaDe(dist)
                    val escala = if (dist == 0) 1f else LISTA_ESCALA
                    val ponto = if (dist == 0) 1f else 0f
                    val antes = l.dist; l.dist = dist
                    if (animar && "lista_so_muda" in teste && antes >= 0 && antes != 0 && dist != 0 && alfaDe(antes) == alfa) continue
                    if (animar) {
                        l.nome.animate().alpha(alfa).scaleX(escala).scaleY(escala).setDuration(LISTA_FOCO_MS).setInterpolator(suave).start()
                        l.valor?.animate()?.alpha(alfa)?.setDuration(LISTA_FOCO_MS)?.setInterpolator(suave)?.start()
                        // o ponto "acende": cresce de 40% e aparece
                        if (dist == 0) { l.ponto.scaleX = 0.4f; l.ponto.scaleY = 0.4f }
                        l.ponto.animate().alpha(ponto).scaleX(1f).scaleY(1f).setDuration(LISTA_FOCO_MS).setInterpolator(suave).start()
                    } else {
                        l.nome.alpha = alfa; l.nome.scaleX = escala; l.nome.scaleY = escala; l.ponto.alpha = ponto; l.valor?.alpha = alfa
                    }
                }
            }
            itens.forEachIndexed { i, rotulo ->
                val ponto = View(ctx).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ACENTO) }
                    alpha = 0f
                }
                val nome = TextView(ctx).apply {
                    text = rotulo
                    // peso fixo: trocar a fonte no foco mudava a largura e a quebra de linha (o texto "pulava")
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, LISTA_FONTE); typeface = fonte(700); setTextColor(TEXTO)
                    includeFontPadding = false; setLineSpacing(dp(ctx, 3).toFloat(), 1f)
                    if ("lista_sem_sombra" !in teste) setShadowLayer(dp(ctx, 8).toFloat(), 0f, 0f, sombra)
                    if ("lista_camada" in teste) setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    // encolhe pelo começo da linha (do lado do ponto), como os vizinhos da cruz
                    addOnLayoutChangeListener { v, l, t, r, _, _, _, _, _ -> v.pivotX = if (rtl) (r - l).toFloat() else 0f; v.pivotY = dp(ctx, 14).toFloat() }
                    alpha = LISTA_ALFA_LONGE; scaleX = LISTA_ESCALA; scaleY = LISTA_ESCALA
                }
                // [valores]: o valor de agora à direita, na mesma linha (menu do player, 20/11/2026: "Legenda   Desligada ›",
                // como na Apple TV). Numa linha com ✓ ele não aparece: o ✓ já diz tudo.
                val valorV = valores.getOrNull(i)?.takeIf { it.isNotBlank() && i !in marcadas }?.let { v ->
                    TextView(ctx).apply {
                        text = v; setTextSize(TypedValue.COMPLEX_UNIT_SP, LISTA_FONTE_VALOR); typeface = fonte(600); setTextColor(CrossLook.COR_SUB)
                        includeFontPadding = false; maxLines = 1; maxWidth = dp(ctx, 190)
                        setShadowLayer(dp(ctx, 6).toFloat(), 0f, 0f, sombra)
                    }
                }
                val raiz = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    // em cima: com 2-3 linhas, o ponto e o ✓ ficam na altura da 1ª (como na cruz), não no meio
                    gravity = Gravity.TOP
                    minimumHeight = dp(ctx, 50)
                    setPaddingRelative(0, dp(ctx, 10), 0, dp(ctx, 10))
                    isFocusable = true; isClickable = true; Estilo.comoBotao(this)
                    // Falado sem o "·" e sem a seta "›" (Revisão, TalkBack na Sala, 02/12/2026: lia "Imagem e som · >"): "Legenda, Desligada".
                    val falaValor = valorV?.text?.toString()?.replace("›", "")?.trim()?.takeIf { it.isNotEmpty() }
                    contentDescription = rotulo.toString().trim() + (falaValor?.let { ", $it" } ?: "") + if (i in marcadas) " ✓" else ""
                    addView(ponto, LinearLayout.LayoutParams(dp(ctx, CrossLook.PONTO), dp(ctx, CrossLook.PONTO)).apply { marginEnd = dp(ctx, 14); topMargin = dp(ctx, 11) })
                    addView(nome, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (valorV != null) addView(valorV, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { marginStart = dp(ctx, E2); topMargin = dp(ctx, 1) })
                    if (i in marcadas) addView(TextView(ctx).apply {
                        text = "✓"; setTextSize(TypedValue.COMPLEX_UNIT_SP, LISTA_FONTE_MARCA); typeface = forte; setTextColor(ACENTO)
                        includeFontPadding = false; setShadowLayer(dp(ctx, 6).toFloat(), 0f, 0f, sombra)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(ctx, E2); topMargin = dp(ctx, 3) })
                    setOnClickListener { SonsCruz.tocar(ctx, SonsCruz.Som.ABRIR); d.dismiss(); aoEscolher(i) }
                    setOnFocusChangeListener { v, foco ->
                        if (!foco) return@setOnFocusChangeListener
                        // som de passo da cruz (só quando anda, não ao abrir; mudo com o filme tocando: SonsCruz se cala)
                        if (atual >= 0 && atual != i) SonsCruz.tocar(ctx, SonsCruz.Som.ANDAR)
                        atual = i
                        arrumar(i, animar = anima)
                        // a escolhida fica no meio da coluna (a cruz não deixa o foco grudar na borda)
                        rolagem.post {
                            val y = (v.top + v.height / 2 - rolagem.height / 2).coerceAtLeast(0)
                            val fim = (linhas.height - rolagem.height).coerceAtLeast(0)
                            if ("lista_rolar_se_muda" !in teste || y.coerceAtMost(fim) != rolagem.scrollY) rolagem.smoothScrollTo(0, y)
                        }
                    }
                }
                vistas += Linha(raiz, ponto, nome, valorV)
                // [separarUltimo]: a ação destrutiva (Desinstalar) fica afastada das comuns, por último (crítica 19/11/2026).
                linhas.addView(raiz, LinearLayout.LayoutParams(-1, -2).apply {
                    if (i > 0) topMargin = dp(ctx, if (separarUltimo && i == itens.size - 1) 22 else 2)
                })
            }
            // Dicas logo embaixo da lista, no mesmo desenho das do Rádio/Podcasts (tecla numa pílula + o que ela faz).
            // Dicas logo embaixo da lista: a mesma barra de todo o sistema.
            val dicas = barraDicas(ctx, ctx.getString(R.string.grv_dica_ok) to ctx.getString(R.string.lista_dica_escolher),
                // [aoVoltar]: sublista (menu do player, 20/11/2026): VOLTAR volta à lista de cima em vez de fechar tudo.
                ctx.getString(R.string.rede_tecla_voltar) to (if (aoVoltar != null) ctx.getString(R.string.lista_dica_voltar)
                    else ctx.getString(R.string.fp_fechar)).lowercase())
            val recuo = dp(ctx, CrossLook.PONTO + 14)   // textos do cabeçalho alinhados com o texto das linhas, não com o ponto
            val painel = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                // embaixo sobra a faixa da legenda do filme: nem a lista nem as dicas passam por cima dela
                setPaddingRelative(dp(ctx, 8), dp(ctx, 44), dp(ctx, 56), dp(ctx, 96))
                addView(cabecalho, LinearLayout.LayoutParams(-1, -2).apply { marginStart = recuo })
                // Crédito de quem forneceu os itens (ex.: "Subtitles provided by OpenSubtitles.com"), embaixo do nome da lista:
                // no pé ele sumia quando a lista enchia o painel (a rolagem fica com todo o espaço que sobra).
                if (rodape != null) addView(TextView(ctx).apply {
                    text = rodape; setTextSize(TypedValue.COMPLEX_UNIT_SP, LISTA_FONTE_POSICAO); typeface = media; setTextColor(CrossLook.COR_SUB)
                    alpha = 0.85f; includeFontPadding = false; setShadowLayer(dp(ctx, 6).toFloat(), 0f, 0f, sombra)
                }, LinearLayout.LayoutParams(-1, -2).apply { marginStart = recuo; topMargin = dp(ctx, 8) })
                addView(rolagem, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, E2) })
                addView(dicas, LinearLayout.LayoutParams(-2, -2).apply { marginStart = recuo; topMargin = dp(ctx, 14) })
            }
            val raiz = FrameLayout(ctx).apply {
                // Véu só do lado do painel: transparente à esquerda, quase opaco atrás do texto. O meio ficou mais forte
                // (19/11/2026, Sala): o ícone "Aplicativos" da cruz aparecia através de "Trocar ícone".
                background = GradientDrawable(if (rtl) GradientDrawable.Orientation.RIGHT_LEFT else GradientDrawable.Orientation.LEFT_RIGHT,
                    // 19/11/2026 (crítica de design): ainda vazava; agora fica quase opaco já do meio da tela para a direita.
                    intArrayOf(0x00000000, 0x40000000, 0xE60B0B0B.toInt(), 0xF50B0B0B.toInt(), 0xF50B0B0B.toInt()))
                // com valores à direita o painel alarga: na TV (20/11/2026) "Volume parecido entre canais" quebrava em 2 linhas
                addView(painel, FrameLayout.LayoutParams(dp(ctx, if (valores.any { !it.isNullOrBlank() }) LISTA_LARGURA_VALORES else LISTA_LARGURA), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
            }
            // Jeito "Painel ao lado" (25/11/2026, menus no mesmo vidro das Configurações): a janela vira o próprio painel de
            // vidro à direita (borrando a tela atrás; no player o vídeo fica nítido) e o véu em degradê sai.
            // Guiado (molde do Projectivy, 26/11/2026): os menus também abrem no painel lateral dele, por cima da tela.
            val vidro = br.paulo.tvlauncher.home.ScreenStyle.panel(ctx) || br.paulo.tvlauncher.home.ScreenStyle.guided(ctx)
            val noVideo = ctx.javaClass.name.contains(".player.")
            val larguraPainel = if (valores.any { !it.isNullOrBlank() }) LISTA_LARGURA_VALORES else LISTA_LARGURA
            if (vidro) {
                raiz.background = null
                painel.setPaddingRelative(dp(ctx, 28), dp(ctx, 44), dp(ctx, 28), dp(ctx, if (noVideo) 96 else 40))
                (painel.layoutParams as FrameLayout.LayoutParams).width = ViewGroup.LayoutParams.MATCH_PARENT
            }
            d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            d.setContentView(raiz)
            d.window?.apply {
                setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setWindowAnimations(0)   // a entrada é nossa (abaixo); a do sistema somava um "pulo" cinza
                if (vidro) br.paulo.tvlauncher.settings.SidePanel.vidroNoDialogo(ctx, this, larguraPainel + 28, noVideo)
            }
            // focoNaMarcada: numa escolha única o foco começa na opção atual; numa lista de liga/desliga (opções do player)
            // começa no topo, senão o foco caía no meio da lista, no primeiro efeito ligado (visto na Sala, 17/11/2026).
            d.setOnShowListener {
                // focoInicial: a lista reaberta logo depois de uma escolha (dias do despertador) volta na mesma linha, sem a entrada.
                val i = focoInicial?.takeIf { it in vistas.indices } ?: marcadas.firstOrNull { focoNaMarcada && it in vistas.indices } ?: 0
                arrumar(i, animar = false)
                vistas.getOrNull(i)?.raiz?.requestFocus()
                if (!anima || !entrar) return@setOnShowListener
                // Entrada: o véu aparece, o painel desliza da direita e as linhas chegam em onda (como os vizinhos da cruz).
                val lado = if (rtl) -1 else 1
                raiz.background?.alpha = 0; android.animation.ValueAnimator.ofInt(0, 255).apply {
                    duration = LISTA_ENTRAR_MS; interpolator = suave
                    addUpdateListener { raiz.background?.alpha = it.animatedValue as Int }
                }.start()
                painel.translationX = dp(ctx, 48).toFloat() * lado; painel.alpha = 0f
                painel.animate().translationX(0f).alpha(1f).setDuration(LISTA_ENTRAR_MS).setInterpolator(suave).start()
                for ((k, l) in vistas.withIndex()) {
                    val atraso = (kotlin.math.abs(k - i) * LISTA_ONDA_MS).coerceAtMost(LISTA_ONDA_MAX_MS)
                    l.raiz.translationX = dp(ctx, 28).toFloat() * lado
                    l.raiz.animate().translationX(0f).setStartDelay(atraso).setDuration(LISTA_ENTRAR_MS).setInterpolator(suave).start()
                }
                dicas.alpha = 0f
                dicas.animate().alpha(1f).setStartDelay(LISTA_ENTRAR_MS / 2).setDuration(LISTA_ENTRAR_MS).start()
            }
            if (aoFechar != null) d.setOnDismissListener { aoFechar() }
            // só a tecla VOLTAR cancela; escolher um item fecha sem cancelar
            if (aoVoltar != null) d.setOnCancelListener { aoVoltar() }
            d.show()
            return d
        }
    }
}
