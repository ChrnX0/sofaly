package br.paulo.tvlauncher.home

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.RelogioTela

/**
 * Moldura da HOME nas telas de lista (coerência visual, parte 1, 12/11/2026; proposta B aprovada pelo dono): a hora e
 * a data no MESMO lugar e no mesmo desenho da barra da HOME (alto à direita, hora de 22 sp e a data em duas linhas ao
 * lado). Quem sai da HOME para uma lista vê a hora parada no mesmo ponto e sabe que continua no mesmo sistema.
 *
 * Como: um único gancho no ciclo de vida das telas (registrado no LauncherApp) põe o relógio por cima do conteúdo das
 * telas da lista [TELAS]. Nenhuma tela precisa mudar. O relógio não pega foco (a navegação não muda) e fica fora das
 * telas que já têm hora própria ou que usam o alto à direita (Calendário, Previsão, catálogos, player, diálogos).
 */
object Moldura {
    /** As telas de lista (o "miolo lista" da proposta B). Nome curto da classe. */
    private val TELAS = setOf(
        "AlarmesActivity", "BackupNoturnoActivity", "BoasVindasActivity", "BuscaActivity", "CasaActivity", "CenasActivity",
        "ConectarClaudeActivity", "ConfigLauncherActivity", "DiagnosticoActivity", "DnsActivity", "EntrarPeloQrActivity",
        "ExtrasActivity", "FotoPerfilActivity", "LicencasActivity", "AjudaActivity", "ModoSimplesActivity", "RotinasActivity", "AutomacoesActivity", "TeclasActivity", "TesteTeclasActivity",
        "MidiaRedeActivity",   // parte 2: Na rede já usa a margem e o título do sistema
        // A ilha nunca some (Paulo, 01/12/2026): as outras telas de lista com título curto no alto, onde a pílula cabe sem
        // cobrir o título (a varredura de design achou estas sem a hora). Rádio, Podcasts e Jogos entraram depois (a Revisão
        // não viu a hora na Sala, 01/12). Catálogos e player seguem de fora.
        "GravacoesActivity", "FamiliaConectadaActivity", "ConhecerProActivity", "PlacarActivity", "PluginsActivity",
        "RelatarProblemaActivity", "SofyMemoryActivity", "StorageActivity", "ReceitasActivity", "CuidarDeLongeActivity",
        "AddonsActivity", "AgendaFamiliaActivity", "BluetoothAudioActivity", "BloqueioCanaisActivity", "ConferirTvActivity",
        "VindoDoProjectivyActivity", "PainelBlocosActivity", "RecadoVideoActivity",
        "RadioActivity", "PodcastsActivity", "JogosActivity",
        "LiveTvListActivity", "AppsEscolhaActivity",   // varredura das telas internas (02/12): títulos curtos, sem a hora
        // "Serviços de filmes e séries" (02/12): o título termina antes da metade da tela mesmo com letra 130% (foto
        // auditoria pt-letra130), então a hora cabe; antes ficava de fora por medo de título longo.
        "ServicosFilmesActivity",
    )
    private const val MARCA = "moldura-relogio"

    // A mesma régua da barra da HOME (HomeConstants.TOPO_PALCO e ALTURA_TOPO): a hora não pula na troca de tela.
    private const val TOPO = 28
    private const val ALTURA = 48

    fun instalar(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            // Started e Resumed: a tela já fez o setContentView; e quem refaz a tela inteira (setContentView de novo,
            // ex.: Boas-vindas depois de uma permissão) apaga o relógio, que volta na próxima retomada.
            override fun onActivityStarted(a: Activity) = colocar(a)
            override fun onActivityResumed(a: Activity) = colocar(a)
            override fun onActivityCreated(a: Activity, salvo: Bundle?) {}
            override fun onActivityPaused(a: Activity) { pararTocando(a) }
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private fun colocar(a: Activity) {
        if (a.javaClass.simpleName !in TELAS || a.isFinishing) return
        // Depois do return do painel/guiado abaixo não: lá a pílula também não existe. Aqui só retoma a conferência, e só
        // com a opção ainda ligada: desligada nas Configurações, a legenda das telas que ficaram na pilha sai na volta, em
        // vez de seguir consultando o sistema a cada 20 s (caça r29).
        a.findViewById<ViewGroup>(android.R.id.content)?.findViewWithTag<android.widget.TextView>(MARCA_TOCANDO)?.let {
            if (tocandoLigado(a)) retomarTocando(it) else tirarLegenda(it)
        }
        // Painel ao lado: a HOME de verdade fica à vista atrás, com a hora dela; a moldura no painel seria repetição.
        // Guiado: a coluna da esquerda já diz onde se está e a lista sobe até o alto; a hora em cima só atrapalharia.
        if (a.javaClass.simpleName == "ConfigLauncherActivity" && (ScreenStyle.panel(a) || ScreenStyle.guided(a))) return
        val conteudo = a.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout ?: return
        if (conteudo.childCount == 0 || conteudo.findViewWithTag<android.view.View>(MARCA) != null) return
        if (ScreenStyle.drawer(a)) gaveta(a, conteudo)
        cabecalho(a, conteudo)
        // Barra única: a pílula da hora no alto, no centro, como na barra (coerência das telas, 24/11/2026).
        conteudo.addView(pilula(a), FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Estilo.dp(a, PILULA_ALTURA),
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Estilo.dp(a, TOPO) })
        // "Tocando agora" sob a pílula (opcional, desligado por padrão): a ilha da HOME levada às telas de lista.
        if (tocandoLigado(a)) conteudo.addView(legendaTocando(a, conteudo), FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Estilo.dp(a, TOPO + PILULA_ALTURA + 6) })
    }

    /** Prefs "launcher" (entra no backup): "Tocando agora" sob a pílula das telas de lista. Desligado por padrão. */
    const val KEY_TOCANDO = "screens_now_playing"
    /** De quanto em quanto a legenda confere o que toca (consulta o sistema, fora da thread da tela). */
    private const val TOCANDO_MS = 20_000L
    private const val MARCA_TOCANDO = "moldura-tocando"
    private fun prefs(c: android.content.Context) = c.getSharedPreferences(br.paulo.tvlauncher.Prefs.LAUNCHER, android.content.Context.MODE_PRIVATE)
    fun tocandoLigado(c: android.content.Context): Boolean = prefs(c).getBoolean(KEY_TOCANDO, false)
    fun definirTocando(c: android.content.Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_TOCANDO, v).apply()

    /**
     * A legenda "♪ Música · Artista" (02/12/2026, pedido do Paulo: a inteligência da ilha em outras telas, discreta e opcional).
     * Mesma regra do descanso ([br.paulo.tvlauncher.alarm.TocandoAgora.linhaDescanso]): só tocando de verdade. Nunca por
     * cima do conteúdo: se algum texto, imagem ou item da tela cai no mesmo lugar ([sobrepoe]), ela fica escondida, e a
     * conta se refaz ao rolar e ao trocar o foco. Só desenho: sem foco, fora do leitor de tela (como a pílula).
     */
    private fun legendaTocando(a: Activity, conteudo: FrameLayout) = Estilo.texto(a, Estilo.Papel.LEGENDA).apply {
        tag = MARCA_TOCANDO
        isFocusable = false
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = Estilo.dp(a, 360)
        setShadowLayer(Estilo.dp(a, 8).toFloat(), 0f, Estilo.dp(a, 1).toFloat(), 0x66000000)
        visibility = android.view.View.GONE
        val legenda = this
        val conferirLugar = { if (legenda.text.isNotEmpty()) legenda.post { mostrarSeCouber(conteudo, legenda) } }
        // Os ouvintes vão no observador da janela só enquanto a legenda está nela: quem refaz a tela (setContentView de
        // novo) tira a legenda, e eles saem junto, em vez de somar dois a cada legenda nova guardando a antiga (caça r29).
        val rolar = android.view.ViewTreeObserver.OnScrollChangedListener { conferirLugar() }
        val foco = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> conferirLugar() }
        addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                v.viewTreeObserver.addOnScrollChangedListener(rolar); v.viewTreeObserver.addOnGlobalFocusChangeListener(foco)
            }
            override fun onViewDetachedFromWindow(v: android.view.View) {
                v.viewTreeObserver.takeIf { it.isAlive }?.let { it.removeOnScrollChangedListener(rolar); it.removeOnGlobalFocusChangeListener(foco) }
                (v.getTag(R.id.moldura_tocando_r) as? Runnable)?.let { v.removeCallbacks(it) }
            }
        })
        retomarTocando(this)
    }

    private fun retomarTocando(legenda: android.widget.TextView) {
        val r = (legenda.getTag(R.id.moldura_tocando_r) as? Runnable) ?: object : Runnable {
            override fun run() {
                val a = legenda.context as? Activity ?: return
                if (a.isFinishing || a.isDestroyed) return
                br.paulo.tvlauncher.Fundo.rodar("moldura-tocando") {
                    // A opção da legenda é a chave (como a do descanso): vale sem a pílula da HOME, e sem a capa, que a
                    // legenda não mostra (caça r29: paraHome exigia a pílula e trazia a capa pelo binder a cada 20 s).
                    val p = runCatching { br.paulo.tvlauncher.listen.TocandoAgoraTv.paraDescanso(a.applicationContext) }.getOrNull()
                    val linha = br.paulo.tvlauncher.alarm.TocandoAgora.linhaDescanso(true, p?.titulo.orEmpty(), p?.subtitulo.orEmpty(), p?.tocando == true)
                    legenda.post {
                        legenda.text = linha.orEmpty()
                        val conteudo = legenda.parent as? ViewGroup
                        if (linha == null || conteudo == null) legenda.visibility = android.view.View.GONE
                        else mostrarSeCouber(conteudo, legenda)
                    }
                }
                legenda.postDelayed(this, TOCANDO_MS)
            }
        }.also { legenda.setTag(R.id.moldura_tocando_r, it) }
        legenda.removeCallbacks(r)
        legenda.post(r)
    }

    private fun pararTocando(a: Activity) {
        val legenda = a.findViewById<ViewGroup>(android.R.id.content)?.findViewWithTag<android.view.View>(MARCA_TOCANDO) ?: return
        (legenda.getTag(R.id.moldura_tocando_r) as? Runnable)?.let { legenda.removeCallbacks(it) }
    }

    /** A opção foi desligada: para a conferência e tira a legenda da tela (os ouvintes saem no detach dela). */
    private fun tirarLegenda(legenda: android.view.View) {
        (legenda.getTag(R.id.moldura_tocando_r) as? Runnable)?.let { legenda.removeCallbacks(it) }
        (legenda.parent as? ViewGroup)?.removeView(legenda)
    }

    /** Mede a legenda no lugar dela e só a deixa à vista se nada da tela estiver ali. */
    private fun mostrarSeCouber(conteudo: ViewGroup, legenda: android.widget.TextView) {
        if (legenda.text.isEmpty()) return
        // INVISIBLE (e não GONE) enquanto mede: a legenda guarda o tamanho e a posição para a conta.
        if (legenda.visibility == android.view.View.GONE) { legenda.visibility = android.view.View.INVISIBLE; legenda.post { mostrarSeCouber(conteudo, legenda) }; return }
        val r = android.graphics.Rect()
        if (legenda.width == 0 || !legenda.getGlobalVisibleRect(r)) return
        val pilula = conteudo.findViewWithTag<android.view.View>(MARCA)
        legenda.visibility = if (sobrepoe(conteudo, r, setOfNotNull(legenda, pilula))) android.view.View.INVISIBLE else android.view.View.VISIBLE
    }

    /**
     * Algum texto, imagem ou item focável à vista (fora de [ignorar]) cruza [alvo] (coordenadas da janela)? Só folhas
     * contam: o fundo das telas e as caixas que só agrupam ocupam a tela inteira e não são conteúdo. Pura de Android
     * (ScreenStyleScreenTest).
     */
    fun sobrepoe(raiz: android.view.View, alvo: android.graphics.Rect, ignorar: Set<android.view.View>): Boolean {
        val r = android.graphics.Rect()
        fun andar(v: android.view.View): Boolean {
            if (v in ignorar || v.visibility != android.view.View.VISIBLE || v.alpha <= 0f) return false
            if (v is ViewGroup && v.childCount > 0) {
                // Caixa com filhos não conta por si (a ScrollView é focável e cobre a tela inteira): contam os filhos.
                for (k in 0 until v.childCount) if (andar(v.getChildAt(k))) return true
                return false
            }
            val conta = v is android.widget.TextView || v is android.widget.ImageView || v.isFocusable
            return conta && v.getGlobalVisibleRect(r) && android.graphics.Rect.intersects(r, alvo)
        }
        return andar(raiz)
    }

    /**
     * Jeito Gaveta (proposta B, padrão): a tela de lista desce para a parte de baixo e a foto da barra fica nítida em
     * cima. Como: a foto vai para o fundo do "content" da janela, a raiz da tela perde o vidro e ganha margem de cima
     * de [GlassBackground.GAVETA_TOPO] da altura. Só age quando a raiz usa o fundo do sistema (Estilo.fundoTela): uma
     * tela com fundo próprio fica como está. Chamado de novo na retomada: não faz duas vezes.
     */
    private fun gaveta(a: Activity, conteudo: FrameLayout) {
        val raiz = conteudo.getChildAt(0) ?: return
        if (raiz.background !is GlassDrawable) return
        val lp = raiz.layoutParams as? FrameLayout.LayoutParams ?: return
        val foto = GlassBackground.drawer(a) ?: return
        conteudo.background = foto
        raiz.background = null
        lp.topMargin = topoDaGaveta(a, raiz)
        raiz.layoutParams = lp
    }

    /**
     * Quanto a gaveta desce: o ideal é [GlassBackground.GAVETA_TOPO] da altura, mas a tela precisa caber inteira (na Sala
     * a fileira de baixo das Configurações saía cortada, 24/11/2026). Mede a altura que a tela pede e sobe a gaveta o
     * quanto faltar, até [GAVETA_MINIMO]; listas longas rolam dentro dela.
     */
    private fun topoDaGaveta(a: Activity, raiz: android.view.View): Int {
        val alto = a.resources.displayMetrics.heightPixels
        val largo = a.resources.displayMetrics.widthPixels
        val ideal = (alto * GlassBackground.GAVETA_TOPO).toInt() - Estilo.dp(a, Estilo.MARGEM_VERTICAL)
        val minimo = (alto * GAVETA_MINIMO).toInt() - Estilo.dp(a, Estilo.MARGEM_VERTICAL)
        raiz.measure(android.view.View.MeasureSpec.makeMeasureSpec(largo, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
        return (alto - raiz.measuredHeight).coerceIn(minimo.coerceAtLeast(0), ideal.coerceAtLeast(0))
    }

    /**
     * Cabeçalho da barra única (coerência das telas, parte 2, 24/11/2026; proposta A): o título da tela ganha, ao lado,
     * a mesma linha do mundo da HOME, "Título | Item em foco  descrição". Porquê: na HOME a linha de cima diz onde o
     * foco está; nas listas o olho tinha de achar a linha acesa. Como: um ouvinte global de foco lê os dois primeiros
     * textos do item focado (nome e explicação). Nenhuma tela muda; tela sem [Estilo.tituloTela] fica como está.
     */
    private fun cabecalho(a: Activity, conteudo: FrameLayout) {
        val titulo = conteudo.findViewWithTag<android.widget.TextView>(Estilo.TAG_TITULO) ?: return
        val pai = titulo.parent as? LinearLayout ?: return
        if (pai.getTag(R.id.moldura_cabecalho) != null) return
        val nome = Estilo.texto(a, Estilo.Papel.CORPO).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; typeface = Estilo.fonte(700) }
        val desc = Estilo.texto(a, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val traco = android.view.View(a).apply { setBackgroundColor(Estilo.TEXTO_3) }
        val linha = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = android.view.View.INVISIBLE
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(traco, LinearLayout.LayoutParams(Estilo.dp(a, 2), Estilo.dp(a, 28)).apply { marginEnd = Estilo.dp(a, Estilo.E2) })
            addView(nome, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(desc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Estilo.dp(a, 10) })
        }
        val i = pai.indexOfChild(titulo)
        val lp = titulo.layoutParams
        pai.removeViewAt(i)
        // Na Gaveta o título fica abaixo da pílula da hora e a linha vem logo depois dele. Nos outros jeitos o título fica
        // na altura da pílula (centro do alto): a linha passa para DEPOIS da pílula, na metade direita, que está livre.
        // Antes ela parava antes da pílula e, com "Configurações", sobrava tão pouco que até o nome saía cortado
        // ("Tela inicial ..", Sala, 25/11/2026).
        val faixa: ViewGroup
        if (ScreenStyle.drawer(a)) {
            faixa = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(titulo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(linha, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Estilo.dp(a, Estilo.E2) })
            }
        } else {
            faixa = FrameLayout(a)
            faixa.addView(titulo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START))
            val lpLinha = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START)
            faixa.addView(linha, lpLinha)
            // Onde a linha começa: depois da pílula (centro da tela + meia pílula) e nunca em cima do título.
            faixa.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val xy = IntArray(2); v.getLocationOnScreen(xy)
                val largura = a.resources.displayMetrics.widthPixels
                // Da borda onde o texto começa (à direita em árabe/hebraico) até a faixa.
                val origem = if (v.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) largura - (xy[0] + v.width) else xy[0]
                val inicio = maxOf(largura / 2 + Estilo.dp(a, PILULA_FOLGA) - origem, titulo.width + Estilo.dp(a, Estilo.E2))
                // setLayoutParams: só trocar a margem num LayoutParams já resolvido não move nada (foto da Sala, 25/11/2026).
                if (lpLinha.marginStart != inicio) v.post { lpLinha.marginStart = inicio; linha.layoutParams = lpLinha }
                couberNaPilula(a, titulo, largura)
            }
        }
        pai.addView(faixa, i, LinearLayout.LayoutParams(lp).apply { width = ViewGroup.LayoutParams.MATCH_PARENT })
        pai.setTag(R.id.moldura_cabecalho, true)
        fun linhaDoFoco(novo: android.view.View?) {
            val (n, d) = textosDoFoco(novo) ?: (null to null)
            // Parágrafo (Ajuda, textos longos) não é nome de item: repetir no alto só daria um texto cortado.
            // Nome que a tela já mostra fora do item (a fileira da Barra nas Configurações tem o próprio rótulo, "TV e
            // filmes" acima dos cards; Sala, 25/11/2026): repetir no alto seria eco.
            // Botão de ação (Estilo.botao: texto centrado, sem explicação) não é lugar: "Foto da conta | Fechar" só ecoava o
            // botão em foco (varredura de design 02/12/2026, foto auditoria/en-FotoPerfilActivity).
            if (n.isNullOrBlank() || n == titulo.text.toString() || n.length > NOME_MAX || ehBotao(novo) || jaVisivel(conteudo, n, novo, linha)) {
                linha.visibility = android.view.View.INVISIBLE; return
            }
            nome.text = n; desc.text = d.orEmpty()
            desc.visibility = android.view.View.VISIBLE
            linha.visibility = android.view.View.VISIBLE
            caberNaLinha(linha, nome, desc)
        }
        // post: roda depois dos outros ouvintes de foco (o rótulo da fileira da Barra já trocou de texto).
        conteudo.listenWhileAttached(focus = { _, novo -> conteudo.post { linhaDoFoco(novo) } })   // não prende a tela recriada
    }

    /**
     * O título não passa por baixo da pílula da hora (Revisão, 02/12/2026: "Pendrive e armazenamento" era coberto pela
     * hora no meio da palavra "armazenamento"). O título para onde a pílula começa (centro da tela menos [PILULA_FOLGA]):
     * se não cabe, a letra encolhe até 70% do tamanho de título e, passando disso, o texto termina em "…" (maxWidth).
     */
    private fun couberNaPilula(a: Activity, titulo: android.widget.TextView, largura: Int) {
        if (titulo.width == 0 || titulo.text.isNullOrEmpty()) return
        val xy = IntArray(2); titulo.getLocationOnScreen(xy)
        if (xy[0] >= largura / 2) return   // título que já começa depois do meio (árabe) não está sob a pílula
        // Título mais abaixo, fora da altura da pílula (Entrar pelo celular centraliza a coluna na tela): nada a evitar.
        // Antes ele ganhava o teto mesmo assim e "Mit dem Handy einrichten" saía cortado no meio da tela vazia
        // (caça de defeitos 02/12/2026, TelasTest em alemão).
        if (xy[1] > Estilo.dp(a, PILULA_FUNDO)) return
        val limite = largura / 2 - Estilo.dp(a, PILULA_FOLGA) - xy[0]
        if (limite < Estilo.dp(a, 120)) return
        val cheio = (titulo.getTag(R.id.moldura_titulo_tamanho) as? Float)
            ?: titulo.textSize.also { titulo.setTag(R.id.moldura_titulo_tamanho, it) }
        // Largura do texto no tamanho CHEIO (o pincel pode já estar encolhido por uma passada anterior: medir assim dava
        // um tamanho diferente a cada layout, oscilando em vez de assentar).
        // Medida com um pincel no tamanho cheio: escalar a medida do tamanho atual não é linear (arredondamento das letras)
        // e, perto do limite, alternava entre cheio e encolhido a cada layout sem parar (AuditoriaTelasTest travou, 02/12/2026).
        val medida = android.text.TextPaint(titulo.paint).apply { textSize = cheio }.measureText(titulo.text.toString())
        // O teto (maxWidth) inclui o recuo do texto, e a medida do pincel erra alguns px para o layout: sem a folga de 3%
        // o título encolhia "na conta exata" e ainda ganhava reticências ("Как дела у этого телевизо…", russo, 02/12/2026).
        val util = (limite - titulo.totalPaddingLeft - titulo.totalPaddingRight) * 0.97f
        val alvo = if (medida <= util) cheio else maxOf(cheio * 0.7f, cheio * util / medida)
        // Idempotente: o que já foi aplicado (limite + tamanho) não se aplica de novo, senão cada passada de layout
        // enfileiraria outra troca e o ouvinte de layout giraria sem fim (o teste de telas estourou o tempo).
        val chave = "$limite/${alvo.toInt()}"
        if (titulo.getTag(R.id.moldura_titulo_chave) == chave) return
        titulo.setTag(R.id.moldura_titulo_chave, chave)
        titulo.post {
            titulo.textSize = alvo / android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, a.resources.displayMetrics)   // px -> sp: a regra das telas conta setTextSize escrito à mão
            titulo.maxWidth = limite
        }
    }

    /**
     * Texto cortado no alto é pior que texto ausente (teste de telas, 01/12/2026): depois que o layout mede a linha,
     * se a explicação não coube inteira ela some; se nem o nome coube, a linha toda some e fica só o título.
     */
    private fun caberNaLinha(linha: android.view.View, nome: android.widget.TextView, desc: android.widget.TextView) {
        fun cortado(t: android.widget.TextView) = t.visibility == android.view.View.VISIBLE &&
            (t.layout?.let { l -> l.getEllipsisCount(l.lineCount - 1) > 0 } ?: false)
        linha.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val vto = linha.viewTreeObserver
                if (!vto.isAlive) return true
                vto.removeOnPreDrawListener(this)
                if (linha.visibility != android.view.View.VISIBLE || linha.width == 0) return true
                if (cortado(nome)) { linha.visibility = android.view.View.INVISIBLE; return false }
                if (cortado(desc)) { desc.visibility = android.view.View.GONE; return false }
                return true
            }
        })
    }

    /** Algum texto visível igual a [n] fora do item focado e fora da própria linha do cabeçalho? */
    // Público (não internal): o ScreenStyleScreenTest, no :app, chama.
    fun jaVisivel(raiz: android.view.View, n: String, foco: android.view.View?, linha: android.view.View): Boolean {
        fun dentro(x: android.view.View, de: android.view.View?): Boolean {
            var v: android.view.View? = x
            while (v != null) { if (v === de) return true; v = v.parent as? android.view.View }
            return false
        }
        fun andar(x: android.view.View): Boolean {
            // Só o que a pessoa vê de verdade (revisor, 25/11/2026): texto rolado para fora da tela, transparente ou o
            // campo onde ela digita não contam como "o nome já está na tela".
            if (x.visibility != android.view.View.VISIBLE || x.alpha <= 0f || x === linha || x === foco) return false
            if (x is android.widget.EditText) return false
            if (x is android.widget.TextView) return x.text?.toString()?.trim()?.replace('\n', ' ') == n && !dentro(x, foco) &&
                x.getGlobalVisibleRect(android.graphics.Rect())
            if (x is ViewGroup) for (k in 0 until x.childCount) if (andar(x.getChildAt(k))) return true
            return false
        }
        return andar(raiz)
    }

    /** Os dois primeiros textos visíveis do item focado (nome e explicação), ou a descrição dele. */
    /** O foco está num botão de ação (o TextView centrado do [Estilo.botao]), não num item de lista? */
    internal fun ehBotao(v: android.view.View?): Boolean = v is android.widget.TextView &&
        (v.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL

    internal fun textosDoFoco(v: android.view.View?): Pair<String, String?>? {
        if (v == null) return null
        val achados = ArrayList<String>(2)
        fun andar(x: android.view.View) {
            if (achados.size >= 2 || x.visibility != android.view.View.VISIBLE) return
            if (x is android.widget.TextView && x !is android.widget.EditText) {
                x.text?.toString()?.trim()?.replace('\n', ' ')?.takeIf { it.isNotEmpty() }?.let { achados += it }
            } else if (x is ViewGroup) for (k in 0 until x.childCount) andar(x.getChildAt(k))
        }
        andar(v)
        if (achados.isEmpty()) return v.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { it to null }
        return achados[0] to achados.getOrNull(1)
    }

    /** O mais alto que a gaveta sobe (fração da altura): acima disso a foto quase some e a Gaveta vira o Vidro. */
    private const val GAVETA_MINIMO = 0.2f

    private const val PILULA_ALTURA = 40
    /** Acima disso o primeiro texto do item é um parágrafo, não um nome (a linha do foco some). */
    private const val NOME_MAX = 60
    /** Meia pílula da hora (a mais larga, "00:00" em negrito) + o vão até ela, em dp: onde o cabeçalho tem de parar. */
    private const val PILULA_FOLGA = 80
    /** Até onde (dp do alto da tela) vai a pílula da hora: título que começa abaixo disso não divide a linha com ela. */
    private const val PILULA_FUNDO = 68
    private const val PILULA_HORA_SP = 20f

    /**
     * A pílula da hora da barra única (HomeIsland.montarIlha): ponto calmo + hora em negrito sobre a placa escura. Sem data:
     * na barra também não tem. Só desenho: sem foco, sem clique.
     */
    fun pilula(a: Activity) = LinearLayout(a).apply {
        tag = MARCA
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = false
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = Estilo.dp(a, PILULA_ALTURA / 2).toFloat(); setColor(0xBF0B0B0B.toInt())
        }
        setPaddingRelative(Estilo.dp(a, 16), 0, Estilo.dp(a, 18), 0)
        addView(android.view.View(a).apply {
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(IslandColors.CALM_DOT) }
        }, LinearLayout.LayoutParams(Estilo.dp(a, 6), Estilo.dp(a, 6)).apply { marginEnd = Estilo.dp(a, 12) })
        addView(RelogioTela(a, data = false).apply {
            format12Hour = "HH:mm"; format24Hour = "HH:mm"
            textSize = PILULA_HORA_SP
            setTextColor(android.graphics.Color.WHITE)
            typeface = Estilo.fonte(700)
            includeFontPadding = false
        })
    }

    /** Hora (22 sp) e a data em duas linhas (12 sp), como na HOME. Só desenho: sem foco, sem clique. */
    fun relogio(a: Activity) = LinearLayout(a).apply {
        tag = MARCA
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = false
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO   // o MCP e o leitor de tela pulam
        addView(RelogioTela(a, data = false).apply {
            format12Hour = "HH:mm"; format24Hour = "HH:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(Estilo.TEXTO)
            typeface = Estilo.fonte(500)
            letterSpacing = -0.01f
            includeFontPadding = false
        })
        // 26 dp entre a hora e a data: o mesmo vão da HOME (14 do fim da pílula da hora + 12 do começo da da data).
        // Mesma data que a HOME: em escrita alta (japonês, árabe, híndi…) vira uma linha só (DataDuasLinhas, 24/11/2026).
        addView(DataDuasLinhas(a, android.text.format.DateFormat.getBestDateTimePattern(a.resources.configuration.locales[0], "EEEMMMd")).apply {
            orientation = LinearLayout.VERTICAL
            for (fmt in listOf(R.string.fmt_data_dia, R.string.fmt_data_mes)) addView(RelogioTela(a, data = true).apply {
                format12Hour = a.getString(fmt); format24Hour = a.getString(fmt)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, Estilo.Papel.LEGENDA.sp)   // era 12 sp
                maxLines = 1
                setTextColor(Estilo.TEXTO_2)
                typeface = Estilo.fonte(500)
                includeFontPadding = false
                setLineSpacing(0f, 1.1f)
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Estilo.dp(a, 26)
        })
    }
}
