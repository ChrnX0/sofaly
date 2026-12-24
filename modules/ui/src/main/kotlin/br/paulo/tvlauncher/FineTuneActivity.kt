package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.settings.BackgroundStyle
import br.paulo.tvlauncher.settings.CameraChoice
import br.paulo.tvlauncher.settings.CardStyle
import br.paulo.tvlauncher.settings.ClockStyle
import br.paulo.tvlauncher.settings.FontChoice

/**
 * Ajuste fino com prévia ao vivo (21/11/2026, proposta B do plano para passar o Projectivy).
 *
 * Porquê: no Projectivy cada ajuste visual se vê na hora; na Sofaly era mudar em Configurações e voltar para ver.
 * Para quê: ajustar letra, hora, cor de destaque, cantos, brilho, tamanho da cruz e o fundo VENDO a tela inicial.
 * Como: um painel de vidro à direita (janela translúcida) por cima da HOME. Cada linha troca o valor com OK, ▶ ou ◀;
 * a HOME ouve as preferências e se refaz atrás do painel (HomePreviewTasks.ouvinteAjuste). Abre a HOME antes, para que a
 * prévia seja dela e não da tela de Configurações. Movimento: painel entra em 400 ms e sai em 350 ms, curva
 * "smooth-out" (0.22, 1, 0.36, 1), os tokens de painel do transitions.dev.
 * Liga com: as mesmas chaves das linhas de Configurações > Aparência (ConfigFineTuneRows.kt).
 */
class FineTuneActivity : Activity() {

    private lateinit var painel: LinearLayout
    private var fechando = false
    private val curva = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    /** Uma linha: título e o valor atual; [trocar] recebe +1/-1 e devolve o nome do novo valor. */
    /** [acao] = linha que faz algo ao apertar OK (exportar/importar): o valor sai sem as setas ‹ ›, que diriam "troque com ◀ ▶". */
    /** [mostra]: a linha só aparece quando a opção faz efeito (relido como o valor, quando outra linha muda). */
    private class Ajuste(val titulo: Int, val valor: () -> String, val acao: Boolean = false, val mostra: () -> Boolean = { true },
                         val trocar: (Int) -> String)

    /** De que lado da tela o painel fica: 1 = direita, -1 = esquerda (árabe). Entra e sai por esse lado, e arredonda o outro. */
    private val lado get() = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1

    override fun onCreate(salvo: Bundle?) {
        super.onCreate(salvo)
        aberto = true
        val d = resources.displayMetrics.density
        fun dp(v: Int) = Estilo.dp(this, v)

        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        painel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(28), dp(32), dp(28), dp(24))
            background = android.graphics.drawable.GradientDrawable().apply {
                // Opaco (teste 100%, 24/11/2026): com 0xEB o texto da HOME vazava por trás da dica e das linhas na Sala.
                setColor(Estilo.VIDRO_TINTA or (0xFF shl 24))   // a tinta do vidro do Estilo, sem transparência
                val r = dp(Estilo.RAIO + 8).toFloat()
                cornerRadii = if (lado > 0) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r) else floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)   // canto arredondado só do lado da HOME
            }
            addView(Estilo.tituloTela(this@FineTuneActivity, getString(R.string.ft_titulo)))
            addView(View(this@FineTuneActivity), LinearLayout.LayoutParams(1, dp(12)))   // sem a linha de teclas: Paulo, 26/11/2026: "essas dicas são absolutamente idiotas. remove de tudo" (as teclas ficam em Configurações > Ajuda)
            addView(ScrollView(this@FineTuneActivity).apply {
                isVerticalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isFocusable = false
                isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(32))
                addView(lista)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        for (a in ajustes()) lista.addView(linha(a), Estilo.lpLinha(this))

        setContentView(FrameLayout(this).apply {
            addView(painel, FrameLayout.LayoutParams(dp(LARGURA), -1, Gravity.END))
        })
        if (salvo == null) {   // refeito por troca de letra: sem entrar de novo
            painel.translationX = lado * dp(LARGURA).toFloat()
            painel.alpha = 0f
            painel.animate().translationX(0f).alpha(1f).setDuration(ABRIR_MS).setInterpolator(curva).start()
        }
        lista.getChildAt(0)?.requestFocus()
    }

    /** Relê o valor de cada linha. Um tema pronto ou um tema importado mudam várias opções de uma vez (Sala, 26/11/2026:
     *  depois de escolher "Padrão", "Arte do card em foco no fundo" ainda mostrava o valor antigo). */
    private val releituras = mutableListOf<Pair<Ajuste, () -> Unit>>()

    private fun linha(a: Ajuste): View {
        val valor = Estilo.valor(this, a.valor(), seta = false).apply {
            // Valor longo ("Caber + fundo borrado") quebra em 2 linhas e não esmaga o título (Sala, 26/11/2026)
            maxWidth = (170 * resources.displayMetrics.density).toInt(); gravity = Gravity.END
        }
        // Espaços sem quebra junto das setas: com espaço comum o "›" ficava sozinho na 2ª linha.
        fun mostrar(t: String) { valor.text = if (a.acao) t else "‹\u00A0\u00A0$t\u00A0\u00A0›" }
        mostrar(a.valor())
        fun trocar(p: Int) { mostrar(a.trocar(p)); releituras.forEach { (outro, reler) -> if (outro !== a) reler() } }
        val v = Estilo.linhaOpcao(this, getString(a.titulo), null, valor)
        // Linha que não faz efeito com as outras escolhas (ex.: Espaço na pele do vidro escuro) some; volta quando faz.
        fun visivel() { v.visibility = if (a.mostra()) View.VISIBLE else View.GONE }
        visivel()
        releituras += a to { mostrar(a.valor()); visivel() }
        return v.apply {
            setOnClickListener { trocar(1) }
            setOnKeyListener { _, code, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                if (a.acao) return@setOnKeyListener false   // ◀ ▶ numa ação não exporta nem importa sem querer
                when (code) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { trocar(1); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { trocar(-1); true }
                    else -> false
                }
            }
        }
    }

    // "Espaçamento da tela inicial" (o ritmo da cruz, CrossRhythm) saiu em 03/12/2026: a barra única não usa essas medidas,
    // a linha só refazia a HOME igual e mexia nas telas de Ouvir/Jogos sem dizer (varredura de 03/12/2026).
    private fun ajustes(): List<Ajuste> = ajustesFaixa() + listOf(
        // Continuar no topo de cada categoria (Paulo, 22/11/2026): desligado de fábrica (ContinueOption).
        Ajuste(R.string.co_titulo, { getString(if (br.paulo.tvlauncher.home.ContinueOption.on(this)) R.string.co_mostrar else R.string.co_esconder) }) { _ ->
            val on = !br.paulo.tvlauncher.home.ContinueOption.on(this)
            br.paulo.tvlauncher.home.ContinueOption.set(this, on)
            getString(if (on) R.string.co_mostrar else R.string.co_esconder)
        },
        // Forma de "Todos os apps" (22/11/2026, Paulo: as 3; padrão Prateleiras, "mais familiar").
        Ajuste(R.string.aa_layout_titulo, { nomeFormaTodos(br.paulo.tvlauncher.home.AllAppsLayout.mode(this)) }) { passo ->
            val m = br.paulo.tvlauncher.home.AllAppsLayout.Mode.entries
            nomeFormaTodos(m[Math.floorMod(br.paulo.tvlauncher.home.AllAppsLayout.mode(this).ordinal + passo, m.size)]
                .also { br.paulo.tvlauncher.settings.Extras.definirNumero(this, br.paulo.tvlauncher.home.AllAppsLayout.KEY, it.ordinal) })
        },
        // Tamanho dos cartões de "Todos os apps" (pedido nº 1 dos concorrentes: escolher quantos cabem por fileira).
        Ajuste(R.string.aa_tam_titulo, { getString(tamanhosTodos[br.paulo.tvlauncher.home.AllAppsLayout.size(this)]) }) { passo ->
            val n = Math.floorMod(br.paulo.tvlauncher.home.AllAppsLayout.size(this) + passo, 3)
            br.paulo.tvlauncher.home.AllAppsLayout.setSize(this, n)
            getString(tamanhosTodos[n])
        },
        // Cartões dos apps (itens 3+4, 21/11/2026): as duas propostas para o Paulo comparar vendo a tela.
        Ajuste(R.string.ac_cartoes, { nomeCartoes(br.paulo.tvlauncher.home.AppChannels.mode(this)) }) { passo ->
            val m = br.paulo.tvlauncher.home.AppChannels.CHOICES   // sem "Desligado": a barra única sempre mostra os cartões
            nomeCartoes(m[Math.floorMod(m.indexOf(br.paulo.tvlauncher.home.AppChannels.mode(this)) + passo, m.size)]
                .also { br.paulo.tvlauncher.settings.Extras.definirNumero(this, br.paulo.tvlauncher.home.AppChannels.KEY_MODE, it.ordinal) })
        },
        Ajuste(R.string.fc_titulo, { FontChoice.current(this).name }) { passo -> trocarFonte(passo) },
        Ajuste(R.string.ck_formato, { nomeFormato(ClockStyle.format(this)) }) { passo ->
            nomeFormato(ClockStyle.Format.entries[Math.floorMod(ClockStyle.format(this).ordinal + passo, ClockStyle.Format.entries.size)]
                .also { br.paulo.tvlauncher.settings.Extras.definirNumero(this, ClockStyle.KEY_FORMAT, it.ordinal) })
        },
        Ajuste(R.string.ck_cor, { nomeCorHora(ClockStyle.color(this)) }) { passo ->
            nomeCorHora(ClockStyle.Color.entries[Math.floorMod(ClockStyle.color(this).ordinal + passo, ClockStyle.Color.entries.size)]
                .also { br.paulo.tvlauncher.settings.Extras.definirNumero(this, ClockStyle.KEY_COLOR, it.ordinal) })
        },
        Ajuste(R.string.cs_destaque, { nomeDestaque(CardStyle.accent(this)) }) { passo ->
            nomeDestaque(CardStyle.next(this, CardStyle.KEY_ACCENT, CardStyle.accent(this), passo))
        },
        Ajuste(R.string.cs_cantos, { nomeCantos(CardStyle.corners(this)) }) { passo ->
            nomeCantos(CardStyle.next(this, CardStyle.KEY_CORNERS, CardStyle.corners(this), passo))
        },
    ) + listOf(
        // Fundo (BackgroundStyle, item 2): cor por cima / sólida, cor, desfoque, transição e "novo fundo agora".
        Ajuste(R.string.bg_tintura, { nomeTintura(BackgroundStyle.tint(this)) }) { passo ->
            nomeTintura(BackgroundStyle.Tint.entries[BackgroundStyle.next(this, BackgroundStyle.KEY_TINT, BackgroundStyle.tint(this), BackgroundStyle.Tint.entries.size, passo)])
        },
        Ajuste(R.string.bg_cor, { nomeCorFundo(BackgroundStyle.tintColor(this)) }) { passo ->
            nomeCorFundo(BackgroundStyle.TintColor.entries[BackgroundStyle.next(this, BackgroundStyle.KEY_TINT_COLOR, BackgroundStyle.tintColor(this), BackgroundStyle.TintColor.entries.size, passo)])
        },
    ) + (if (BackgroundStyle.blurPossivel) listOf(
        Ajuste(R.string.bg_desfoque, { nomeDesfoque(BackgroundStyle.blur(this)) }) { passo ->
            nomeDesfoque(BackgroundStyle.Blur.entries[BackgroundStyle.next(this, BackgroundStyle.KEY_BLUR, BackgroundStyle.blur(this), BackgroundStyle.Blur.entries.size, passo)])
        }) else emptyList()) + listOf(
        Ajuste(R.string.bg_transicao, { nomeTransicao(BackgroundStyle.fade(this)) }) { passo ->
            nomeTransicao(BackgroundStyle.Fade.entries[BackgroundStyle.next(this, BackgroundStyle.KEY_FADE, BackgroundStyle.fade(this), BackgroundStyle.Fade.entries.size, passo)])
        },
        Ajuste(R.string.bg_novo, { "OK" }) { _ ->
            getString(if (BackgroundStyle.proximoFundo?.invoke() == true) R.string.bg_trocado else R.string.bg_nao_troca)
        },
    ) + listOf(
        // Câmera da casa (Home Assistant) no fundo, e a da campainha quando ela toca (CameraBackground). A linha aparece
        // sempre (02/12/2026, comparação com os rivais: quem não sabe que dá, não procura): sem o Home Assistant ligado,
        // OK abre a tela da Casa, onde ele se liga, e a linha diz o que falta.
        Ajuste(R.string.bg_camera, { if (CasaHA.configurado(this)) nomeCamera else getString(R.string.bg_camera_sem_ha) }) { _ ->
            if (CasaHA.configurado(this)) { escolherCamera(); nomeCamera }
            else { startActivity(Intent(this, CasaActivity::class.java)); getString(R.string.bg_camera_sem_ha) }
        },
    ) + (if (CasaHA.configurado(this)) listOf(
        Ajuste(R.string.bg_campainha, { getString(if (BackgroundStyle.doorbell(this)) R.string.bg_ligado else R.string.cs_sem) }) { _ ->
            BackgroundStyle.setDoorbell(this, !BackgroundStyle.doorbell(this))
            getString(if (BackgroundStyle.doorbell(this)) R.string.bg_ligado else R.string.cs_sem)
        },
    ) else emptyList()) + listOf(
        // Tema do sistema inteiro (Paulo, 28/11/2026): Vidro colorido de fábrica, Aconchego, Azulejos e Vidro. Trocar volta o foco ao do tema.
        Ajuste(R.string.ft_tema, { nomeTema(br.paulo.tvlauncher.settings.SystemLook.ler(this)) }) { passo ->
            val t = br.paulo.tvlauncher.settings.SystemLook.entries
            nomeTema(t[Math.floorMod(br.paulo.tvlauncher.settings.SystemLook.ler(this).ordinal + passo, t.size)]
                .also { br.paulo.tvlauncher.settings.SystemLook.gravar(this, it) })
        },
        // Foco (régua de estilo, 22/11/2026): Fio é o padrão (Paulo); Véu e Quadro para quem quer o foco mais visível.
        Ajuste(R.string.ft_foco, { nomeFoco(br.paulo.tvlauncher.settings.FocusStyle.ler(this)) }) { passo ->
            val f = br.paulo.tvlauncher.settings.FocusStyle.entries
            nomeFoco(f[Math.floorMod(br.paulo.tvlauncher.settings.FocusStyle.ler(this).ordinal + passo, f.size)]
                .also { br.paulo.tvlauncher.settings.FocusStyle.gravar(this, it) })
        },
    )

    /**
     * Opções da barra única (StripHome; Paulo, 24/11/2026: "customizável pelo usuário, como no Projectivy"): descrição do
     * mundo e o jeito dos cards. Cada ◀ ▶ grava; a HOME atrás se refaz na volta (assinatura do layout).
     */
    private fun ajustesFaixa(): List<Ajuste> {
        val S = br.paulo.tvlauncher.home.StripHome
        fun o() = S.options(this)
        fun gira(key: String, atual: Int, total: Int, passo: Int) = S.next(this, key, atual, total, passo)
        // Na pele do vidro escuro o vão e os cantos são os das Fileiras (8 dp, Paulo 28/11/2026): as linhas só aparecem
        // quando mudam a barra de algum mundo (varredura de 03/12/2026).
        fun aplica(regra: (br.paulo.tvlauncher.home.StripHome.Options) -> Boolean) = S.appliesInAnyWorld(this, regra)
        val descs = listOf(R.string.st_desc_fixa, R.string.st_desc_viva)
        val formatos = br.paulo.tvlauncher.home.nomesDosFormatos(this)
        val tamanhos = listOf(R.string.st_pequeno, R.string.st_medio, R.string.st_grande)
        val espacos = listOf(R.string.st_justo, R.string.st_normal, R.string.st_largo)
        val cantos = listOf(R.string.st_retos, R.string.st_suaves, R.string.st_redondos)
        val simNao = listOf(R.string.st_sem, R.string.st_com)
        val proprios = listOf(R.string.st_proprios_branco, R.string.st_proprios_vidro, R.string.st_proprios_escuro)
        val personalidades = listOf(R.string.st_pers_cor, R.string.st_pers_brilho, R.string.cruz_azulejo)
        val animsMundo = listOf(R.string.st_anim_cena, R.string.st_anim_luz, R.string.st_anim_pulo)
        val B = br.paulo.tvlauncher.home.StripBackground
        val jeitos = listOf(R.string.st_telas_gaveta, R.string.st_telas_vidro, R.string.st_telas_barra, R.string.st_telas_painel, R.string.st_telas_guiada)
        val fundos = B.rotulos   // todas as escolhas, na ordem dos índices (inclui "Com o tempo")
        return listOf(
            Ajuste(R.string.st_fundo, { getString(fundos[B.choice(this).ordinal]) }) { p -> getString(fundos[B.next(this, p).ordinal]) },
            // Jeito das outras telas (Paulo, 24/11/2026: Gaveta padrão, Vidro e Barra como opção; ScreenStyle).
            Ajuste(R.string.st_telas, { getString(jeitos[br.paulo.tvlauncher.home.ScreenStyle.of(this).ordinal]) }) { p ->
                getString(jeitos[br.paulo.tvlauncher.home.ScreenStyle.next(this, p).ordinal]) },
            Ajuste(R.string.st_desc, { getString(descs[o().desc.ordinal]) }) { p -> getString(descs[gira(S.KEY_DESC, o().desc.ordinal, 2, p)]) },
            Ajuste(R.string.st_formato, { formatos[o().format.ordinal] }) { p -> formatos[gira(S.KEY_FORMAT, o().format.ordinal, formatos.size, p)] },
            Ajuste(R.string.st_tamanho, { getString(tamanhos[o().size.ordinal]) }) { p -> getString(tamanhos[gira(S.KEY_SIZE, o().size.ordinal, 3, p)]) },
            Ajuste(R.string.st_espaco, { getString(espacos[o().gap.ordinal]) }, mostra = { aplica { it.gapApplies } }) { p -> getString(espacos[gira(S.KEY_GAP, o().gap.ordinal, 3, p)]) },
            Ajuste(R.string.st_cantos, { getString(cantos[o().corners.ordinal]) }, mostra = { aplica { it.cornersApply } }) { p -> getString(cantos[gira(S.KEY_CORNERS, o().corners.ordinal, 3, p)]) },
            Ajuste(R.string.st_proprios, { getString(proprios[o().own.ordinal]) }) { p -> getString(proprios[gira(S.KEY_OWN, o().own.ordinal, 3, p)]) },
            Ajuste(R.string.st_personalidade, { getString(personalidades[o().mood.ordinal]) }) { p -> getString(personalidades[gira(S.KEY_MOOD, o().mood.ordinal, 3, p)]) },
            // Animação do ícone grande do mundo (Paulo, 25/11/2026: os 3 estilos como opção, Pequena cena de padrão).
            Ajuste(R.string.st_anim_mundo, { getString(animsMundo[o().worldAnim.ordinal]) }) { p -> getString(animsMundo[gira(S.KEY_WORLD_ANIM, o().worldAnim.ordinal, 3, p)]) },
            Ajuste(R.string.st_placa, { getString(simNao[if (o().glass) 1 else 0]) }) { p -> getString(simNao[gira(S.KEY_GLASS, if (o().glass) 1 else 0, 2, p)]) },
            Ajuste(R.string.st_nome, { getString(simNao[if (o().name) 1 else 0]) }) { p -> getString(simNao[gira(S.KEY_NAME, if (o().name) 1 else 0, 2, p)]) },
            Ajuste(R.string.st_esconder_nomes, { getString(simNao[if (o().hideLabels) 1 else 0]) }) { p -> getString(simNao[gira(S.KEY_HIDE_LABELS, if (o().hideLabels) 1 else 0, 2, p)]) },
        )
    }


    /** Nome da câmera escolhida (o id do HA, sem o "camera."), ou "Nenhuma". */
    private val nomeCamera: String get() = BackgroundStyle.camera(this).removePrefix("camera.").ifEmpty { getString(R.string.bg_nenhuma) }

    /** Busca as câmeras no Home Assistant (fora da tela) e abre a lista; a escolha refaz a HOME atrás e este painel. */
    private fun escolherCamera() {
        Fundo.rodar("camera-fundo") {
            // null = o Home Assistant não respondeu (não é o mesmo que "sem câmeras"; CameraChoice).
            val cams = runCatching { br.paulo.tvlauncher.network.CasaHA.listar(applicationContext).filter { it.camera } }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val atual = BackgroundStyle.camera(this)
                val problema = CameraChoice.problema(cams?.map { it.id })
                if (problema != CameraChoice.Problema.NENHUM) Toast.makeText(this, if (problema == CameraChoice.Problema.FORA_DO_AR)
                    R.string.casa_fora_titulo else R.string.bg_camera_vazia, Toast.LENGTH_LONG).show()
                // Com uma câmera escolhida a lista abre mesmo assim: o "Nenhuma" é o único jeito de tirá-la.
                val ids = CameraChoice.ids(cams?.map { it.id }, atual)
                if (ids.isEmpty()) return@runOnUiThread
                val nomePorId = cams.orEmpty().associate { it.id to it.nome }
                val nomes = ids.map { id -> if (id.isEmpty()) getString(R.string.bg_nenhuma) else nomePorId[id] ?: id.removePrefix("camera.") }
                Estilo.lista(this, getString(R.string.bg_camera), nomes, marcadas = listOf(ids.indexOf(atual).coerceAtLeast(0))) { i ->
                    BackgroundStyle.setCamera(this, ids[i])
                    recreateOnce()
                }
            }
        }
    }

    private fun nomeTintura(k: BackgroundStyle.Tint) = getString(when (k) {
        BackgroundStyle.Tint.OFF -> R.string.cs_sem
        BackgroundStyle.Tint.SOFT -> R.string.cs_suave
        BackgroundStyle.Tint.STRONG -> R.string.cs_forte
        BackgroundStyle.Tint.SOLID -> R.string.bg_solida
    })
    private fun nomeCorFundo(k: BackgroundStyle.TintColor) = getString(when (k) {
        BackgroundStyle.TintColor.ACCENT -> R.string.bg_destaque
        BackgroundStyle.TintColor.NIGHT -> R.string.bg_noite
        BackgroundStyle.TintColor.FOREST -> R.string.bg_mata
        BackgroundStyle.TintColor.EMBER -> R.string.bg_brasa
        BackgroundStyle.TintColor.GRAPHITE -> R.string.bg_grafite
    })
    private fun nomeDesfoque(k: BackgroundStyle.Blur) = getString(when (k) {
        BackgroundStyle.Blur.OFF -> R.string.cs_sem
        BackgroundStyle.Blur.SOFT -> R.string.cs_suave
        BackgroundStyle.Blur.STRONG -> R.string.cs_forte
    })
    private fun nomeTema(k: br.paulo.tvlauncher.settings.SystemLook) = getString(when (k) {
        br.paulo.tvlauncher.settings.SystemLook.GLASS -> R.string.ft_tema_vidro
        br.paulo.tvlauncher.settings.SystemLook.TILES -> R.string.ft_tema_azulejos
        br.paulo.tvlauncher.settings.SystemLook.COZY -> R.string.ft_tema_aconchego
        br.paulo.tvlauncher.settings.SystemLook.GLASS_COLOR -> R.string.ft_tema_vidro_cor
    })
    private fun nomeFoco(k: br.paulo.tvlauncher.settings.FocusStyle) = getString(when (k) {
        br.paulo.tvlauncher.settings.FocusStyle.LINE -> R.string.ft_foco_fio
        br.paulo.tvlauncher.settings.FocusStyle.VEIL -> R.string.ft_foco_veu
        br.paulo.tvlauncher.settings.FocusStyle.BOX -> R.string.ft_foco_quadro
        br.paulo.tvlauncher.settings.FocusStyle.RING -> R.string.ft_foco_anel
    })
    private fun nomeCartoes(k: br.paulo.tvlauncher.home.AppChannels.Mode) = getString(when (k) {
        br.paulo.tvlauncher.home.AppChannels.Mode.OFF -> R.string.cs_sem
        br.paulo.tvlauncher.home.AppChannels.Mode.COLUMN -> R.string.ac_coluna
        br.paulo.tvlauncher.home.AppChannels.Mode.SHOWCASE -> R.string.ac_vitrine
    })


    private val tamanhosTodos = listOf(R.string.st_pequeno, R.string.ck_padrao, R.string.st_grande)
    private fun nomeFormaTodos(k: br.paulo.tvlauncher.home.AllAppsLayout.Mode) = getString(when (k) {
        br.paulo.tvlauncher.home.AllAppsLayout.Mode.SHELVES -> R.string.aa_layout_shelves
        br.paulo.tvlauncher.home.AllAppsLayout.Mode.FOLDERS -> R.string.aa_layout_folders
        br.paulo.tvlauncher.home.AllAppsLayout.Mode.LIBRARY -> R.string.aa_layout_library
    })

    private fun nomeTransicao(k: BackgroundStyle.Fade) = getString(when (k) {
        BackgroundStyle.Fade.CUT -> R.string.bg_corte
        BackgroundStyle.Fade.SOFT -> R.string.cs_suave
        BackgroundStyle.Fade.SLOW -> R.string.bg_lenta
    })

    /** Fonte: a próxima da lista; se precisar baixar, mostra "Baixando…" e só troca quando o arquivo chegou. */
    private fun trocarFonte(passo: Int): String {
        val fontes = FontChoice.FONTS
        val i = Math.floorMod(fontes.indexOfFirst { it.id == FontChoice.currentId(this) } + passo, fontes.size)
        FontChoice.choose(this, fontes[i].id) { ok ->
            if (isDestroyed) return@choose
            if (ok) recreateOnce() else AvisoTv.rapido(this, getString(R.string.ft_titulo), getString(R.string.fc_falhou), 4)
        }
        return if (FontChoice.ready(this, fontes[i])) fontes[i].name else getString(R.string.fc_baixando)
    }

    private fun nomeFormato(f: ClockStyle.Format) = getString(when (f) {
        ClockStyle.Format.AUTO -> R.string.ck_auto
        ClockStyle.Format.H24 -> R.string.ck_24
        ClockStyle.Format.H12 -> R.string.ck_12
        ClockStyle.Format.H12_AMPM -> R.string.ck_12ampm
        ClockStyle.Format.SECONDS -> R.string.ck_seg
    })
    private fun nomeCorHora(k: ClockStyle.Color) = getString(when (k) {
        ClockStyle.Color.DEFAULT -> R.string.ck_padrao
        ClockStyle.Color.ORANGE -> R.string.ck_laranja
        ClockStyle.Color.CREAM -> R.string.ck_creme
        ClockStyle.Color.AMBER -> R.string.ck_ambar
        ClockStyle.Color.TEAL -> R.string.ck_verde
    })

    override fun onDestroy() {
        if (!isChangingConfigurations) aberto = false
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) { fechar(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun fechar() {
        if (fechando) return
        fechando = true
        painel.animate().translationX(lado * painel.width.toFloat()).alpha(0f).setDuration(FECHAR_MS).setInterpolator(curva)
            .withEndAction { finish(); overridePendingTransition(0, 0) }.start()
    }

    companion object {
        /** O painel está na tela: a HOME atrás mostra o ponto e o brilho do escolhido mesmo sem o foco da janela. */
        @Volatile var aberto = false
        const val LARGURA = 400       // dp: a cruz (coluna em 225 dp) fica toda à vista à esquerda
        const val ABRIR_MS = 400L     // transitions.dev: panel open = --duration-slow
        const val FECHAR_MS = 350L    // panel close = --duration-medium

        /** Abre a HOME e o painel por cima dela (a prévia é da tela inicial, não da tela de onde veio). */
        fun abrir(a: Activity) = TvScreens.openFineTune(a)

        fun Activity.nomeDestaque(k: CardStyle.Accent) = getString(when (k) {
            CardStyle.Accent.ORANGE -> R.string.ck_laranja
            CardStyle.Accent.AMBER -> R.string.ck_ambar
            CardStyle.Accent.TEAL -> R.string.ck_verde
            CardStyle.Accent.SKY -> R.string.cs_ceu
            CardStyle.Accent.LILAC -> R.string.cs_lilas
        })
        fun Activity.nomeCantos(k: CardStyle.Corners) = getString(when (k) {
            CardStyle.Corners.SQUARE -> R.string.cs_retos
            CardStyle.Corners.DEFAULT -> R.string.ck_padrao
            CardStyle.Corners.ROUND -> R.string.cs_redondos
        })
    }

}
