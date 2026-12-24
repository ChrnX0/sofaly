package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.home.SofalyWordmark
import br.paulo.tvlauncher.observer.MedidasTv
import br.paulo.tvlauncher.observer.Recursos
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.privilege.ShellHealth
import br.paulo.tvlauncher.privilege.VirarDono
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.ReceitasTv

/**
 * Assistente de primeira abertura (05/11/2026, fila longa do brainstorm). Aparece UMA vez, na primeira HOME de quem
 * instalou o launcher sem Device Owner (instalação "comum", ver Recursos.kt). Numa TV já com Device Owner (a Sala) não
 * aparece nunca: ali a configuração já foi feita à mão.
 *
 * Degrau 2 (16/11/2026): antes das linhas, a pergunta "como esta TV vai ser usada?" (UsoTv: Simples, Completo, Para
 * quem cuida). Depois, uma tela só, com as linhas que servem para a escolha: ligar as permissões que dá para pedir na hora, abrir o serviço de teclas
 * (acessibilidade), ver a lista completa (Configurações do launcher) e começar. BACK também conta como "começar":
 * ninguém fica preso aqui.
 */
class BoasVindasActivity : Activity() {
    companion object {
        private const val CHAVE = "boas_vindas_vista"
        private const val PEDIDO = 42

        /** Mostra o assistente se for a primeira vez e o launcher não for Device Owner. Barato: uma leitura de prefs. */
        fun talvezMostrar(ctx: Context) {
            val prefs = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
            if (prefs.getBoolean(CHAVE, false)) return
            if (TvOwner.isOwner(ctx)) { prefs.edit().putBoolean(CHAVE, true).apply(); return }
            ctx.startActivity(Intent(ctx, BoasVindasActivity::class.java))
        }

        fun marcarVista(ctx: Context) =
            ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().putBoolean(CHAVE, true).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MedidasTv.instalacaoComecou(this)   // elevação 20.4: o cronômetro da instalação começa aqui (só na 1ª vez)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        marcarVista(this)   // já na abertura: se o app cair aqui, não reabre em laço
        montar()
    }

    override fun onRestart() { super.onRestart(); montar() }   // voltou das Configurações do Android

    @Deprecated("Activity simples, sem AndroidX")
    override fun onRequestPermissionsResult(codigo: Int, permissoes: Array<out String>, resultados: IntArray) { PermissionAsk.answered(this, permissoes); montar() }

    /**
     * Degrau 2 (UsoTv): antes de tudo, a pergunta "como esta TV vai ser usada?". Três linhas grandes; a escolha some
     * com o que não serve (as abas técnicas das Configurações, os passos de shell/dono deste assistente).
     */
    private fun montarEscolha() {
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        // A marca no topo da 1ª tela que a pessoa vê (crítica de design 19/11/2026: a tela não dizia de quem era).
        raiz.addView(SofalyWordmark(this, dp(34).toFloat()), LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(18) })
        // T3 (17/11/2026): UMA pergunta. A resposta escolhe o menu (UsoTv) e a receita juntos (PrimeiraPergunta).
        raiz.addView(Estilo.tituloTela(this, getString(R.string.rec_titulo)))
        raiz.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.pp_det)),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(8), dp(8), dp(8), dp(8)); clipChildren = false; clipToPadding = false }
        raiz.addView(rolagem(lista), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(16) })
        fun opcao(r: PrimeiraPergunta.Resposta, titulo: Int, det: Int, recomendada: Boolean = false) = lista.addView(linha(
            getString(titulo) + (if (recomendada) "  ·  " + getString(R.string.uso_recomendado) else ""), getString(det)) {
            UsoTv.escolher(this, r.uso)
            // Com receita: a confirmação dela (o que muda, PIN, Desfazer); ao voltar, onRestart monta o resto do assistente.
            val rec = r.receita
            if (rec == null) montar()
            else { montar(); abrir(Intent(this, ReceitasActivity::class.java).putExtra(ReceitasActivity.EXTRA_CONFIRMAR, rec.name)) }
        })
        // Vieses rodada 5 (15/12/2026): a linha vem ANTES das seis respostas. Abaixo delas ficava fora da tela e quem
        // trocou de TV respondia a pergunta antes de ver que podia trazer tudo. O foco continua na Essencial.
        // Brainstorm item 14 (26/11/2026): quem troca de TV não recomeça do zero. Antes da pergunta valer, a TV nova
        // pode receber tudo da antiga (QR, ReceberTvActivity) ou de um backup no Drive (BackupNoturnoActivity).
        // Vieses fase 2 (11/12/2026), regra "uma escolha nova por tela": a origem era uma 2ª pergunta com 2 linhas
        // abaixo das respostas. Agora é UMA linha; com uma origem só ela já abre a tela, com duas abre as duas no lugar.
        val origens = buildList<Triple<String, String, () -> Unit>> {
            add(Triple(getString(R.string.mtv_titulo), getString(R.string.mtv_cfg_det)) { abrir(TvScreens.intent(this@BoasVindasActivity, TvScreens.RECEIVE_TV)) })
            // Só com o login do Google configurado (revisor 26/11): numa TV zerada o id OAuth ainda não existe, e a linha
            // levava a uma tela que só dizia "precisa da conta". Aí sobra "Trazer de outra TV" (ou restaurar pelo painel).
            if (LoginGoogle.configurado(this@BoasVindasActivity)) add(Triple(getString(R.string.drv_restaurar), getString(R.string.bv_backup_det)) {
                abrir(TvScreens.intent(this@BoasVindasActivity, TvScreens.NIGHTLY_BACKUP))
            })
        }
        var focoOrigem: android.view.View? = null
        if (origemAberta) origens.forEachIndexed { i, o ->
            val v = linha(o.first, o.second, o.third)
            lista.addView(v, LinearLayout.LayoutParams(-1, -2).apply { if (i == origens.lastIndex) bottomMargin = dp(12) })
            if (i == 0) focoOrigem = v
        } else {
            val v = linha(getString(R.string.bv_ja_usava), origens.joinToString("  ·  ") { it.first }) {
                if (origens.size == 1) origens[0].third() else { origemAberta = true; montarEscolha() }
            }
            lista.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        }
        // Uma opção recomendada (crítica de design 19/11/2026): quem não sabe escolher fica com a Essencial, que já vem focada.
        val essencial = lista.childCount
        opcao(PrimeiraPergunta.Resposta.ESSENCIAL, R.string.uso_simples, R.string.uso_simples_det, recomendada = true)
        opcao(PrimeiraPergunta.Resposta.CASA, R.string.pp_casa, R.string.uso_completo_det)
        opcao(PrimeiraPergunta.Resposta.VO, R.string.rec_vo, R.string.pp_vo_det)
        opcao(PrimeiraPergunta.Resposta.CRIANCAS, R.string.rec_criancas, R.string.rec_criancas_det)
        opcao(PrimeiraPergunta.Resposta.GAMER, R.string.rec_gamer, R.string.rec_gamer_det)
        opcao(PrimeiraPergunta.Resposta.ALUGUEL, R.string.rec_aluguel, R.string.rec_aluguel_det)
        setContentView(raiz)
        (focoOrigem ?: lista.getChildAt(essencial))?.requestFocus()
    }

    /** A linha "Já usava…" foi aberta: as origens aparecem no lugar dela. */
    private var origemAberta = false

    private fun montar() {
        if (UsoTv.escolhido(this) == null) { listaAberta = null; montarEscolha(); return }
        // "Mais opções" aberto: voltar de um passo continua nele (ou no que tomou o lugar, se ficou feito), não no 1º.
        val antes = listaAberta?.let { it.indexOfChild(it.focusedChild) } ?: -1
        val uso = UsoTv.atual(this)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)   // o grafite da HOME (sistema de design)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        raiz.addView(Estilo.tituloTela(this, getString(R.string.bv_titulo)))
        raiz.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.bv_texto, Recursos.resumo(this@BoasVindasActivity))),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(8), dp(8), dp(8), dp(8)); clipChildren = false; clipToPadding = false }
        raiz.addView(rolagem(lista), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(16) })

        val faltam = Recursos.perigosasFaltando(this)
        // Rede de Sofys (27/11/2026): ao começar, a pergunta "Vamos ajudar outras casas?" uma vez só (opt-in).
        val comecar = linha(getString(R.string.mtv_ir_inicio), getString(R.string.bv_comecar_det)) { HelpOtherHomesActivity.askOnce(this); finish() }
        // Os passos que valem agora, na ordem em que fazem sentido. Cada um é (título, explicação, ação).
        val passos = mutableListOf<Triple<String, String, () -> Unit>>()
        fun passo(titulo: String, det: String, acao: () -> Unit) { passos += Triple(titulo, det, acao) }
        // Ideia 97 (14/11/2026): sem PIN, o primeiro passo (e o que já vem com o foco) é configurar tudo pelo celular.
        if (!PainelArmazem.temPin(this)) passo(getString(R.string.pc_titulo), getString(R.string.pc_linha_det)) {
            abrir(TvScreens.intent(this, TvScreens.PANEL_QR))
        }
        if (faltam.isNotEmpty()) passo(getString(R.string.bv_perm), getString(R.string.bv_perm_det)) { PermissionAsk.ask(this, faltam, PEDIDO) }
        if (!TvAccessibility.on) passo(getString(R.string.bv_teclas), getString(R.string.bv_teclas_det)) {
            abrir(TvScreens.intent(this, TvScreens.ACCESSIBILITY_DISCLOSURE))
        }
        // Passo a passo do "modo completo" (13/11/2026): teclas (acessibilidade) → opções do desenvolvedor → parear o shell
        // → dono do aparelho. Cada linha só aparece quando a de antes está feita, para a pessoa seguir sem pensar.
        // Para quem cuida (UsoTv.CUIDA): o acesso de longe e a tela fácil para quem mora lá, logo depois do celular.
        if (uso == UsoTv.CUIDA) {
            passo(getString(R.string.uso_cuidar_longe), getString(R.string.uso_cuidar_longe_det)) {
                abrir(TvScreens.intent(this, TvScreens.CARE_FROM_AFAR))
            }
            if (!ModoSimples.ligado(this)) passo(getString(R.string.uso_cartoes), getString(R.string.uso_cartoes_det)) {
                Extras.definir(this, Extras.Chave.MODO_SIMPLES, true); montar()
            }
        }
        if (UsoTv.ofereceTecnico(uso) && TvAccessibility.on && !ShellHealth.expected(this)) {
            if (!opcoesDevLigadas()) passo(getString(R.string.bv_dev), getString(R.string.bv_dev_det)) {
                abrir(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            } else passo(getString(R.string.bv_parear), getString(R.string.bv_parear_det)) {
                TvShell.startPairing(this)
            }
        }
        if (UsoTv.ofereceTecnico(uso) && ShellHealth.expected(this) && !TvOwner.isOwner(this) &&
            PlayPolicy.allowed(PlayPolicy.Power.DEVICE_OWNER_TRICK, BuildConfig.PLAY))
            passo(getString(R.string.bv_dono), getString(R.string.bv_dono_det)) {
                VirarDono.perguntar(this, { t -> AvisoTv.rapido(this, getString(R.string.bv_titulo), t, 4) }) { if (!isFinishing && !isDestroyed) montar() }
            }
        // As receitas já vêm da pergunta única (T3); trocar de receita fica em Configurações e em "Para quem é esta TV?" abaixo.
        if (uso != UsoTv.SIMPLES) passo(getString(R.string.bv_claude), getString(R.string.bv_claude_det)) {
            abrir(TvScreens.intent(this, TvScreens.CONNECT_CLAUDE))
        }
        // Sempre no fim, fora da contagem de passos: voltar à pergunta (escolheu errado; também em Configurações > Sistema)
        // e a lista completa.
        val fixos = listOf<Triple<String, String, () -> Unit>>(
            Triple(getString(R.string.rec_titulo), getString(R.string.uso_trocar_det, nomeUso(uso))) { UsoTv.limpar(this); montar() },
            Triple(getString(R.string.bv_tudo), getString(R.string.cfg_titulo)) { abrir(Intent(this, ConfigLauncherActivity::class.java)) })

        // Vieses fase 2 (11/12/2026), regra "no máximo uma escolha nova por tela": a tela mostrava até 11 linhas, cada uma
        // uma decisão. Fechada, mostra só o próximo passo (já com o foco: o padrão faz o trabalho), "Começar" e "Mais
        // opções", que abre a lista inteira de antes no mesmo lugar. Nada some: só fica um nível abaixo.
        fun add(p: Triple<String, String, () -> Unit>) = lista.addView(linha(p.first, p.second, p.third))
        val foco: android.view.View?
        if (tudoAberto) {
            (passos + fixos).forEach(::add)
            lista.addView(comecar)
            foco = lista.getChildAt(if (acabouDeAbrir) minOf(1, passos.size) else antes.coerceIn(0, lista.childCount - 1))
            listaAberta = lista
        } else {
            passos.firstOrNull()?.let(::add)
            lista.addView(comecar)
            val escondidos = passos.drop(1) + fixos
            lista.addView(linha(getString(R.string.pm_mais), escondidos.joinToString("  ·  ") { it.first }) {
                tudoAberto = true; acabouDeAbrir = true; montar()
            })
            foco = lista.getChildAt(0)
        }
        acabouDeAbrir = false
        setContentView(raiz)
        (foco ?: comecar).requestFocus()
    }

    /** "Mais opções" já foi aberto nesta visita: a lista inteira, como era antes de 11/12/2026. */
    private var tudoAberto = false
    /** A lista inteira desenhada agora, para saber em que linha a pessoa estava. */
    private var listaAberta: LinearLayout? = null
    /** Abriu agora: o foco vai para o 1º passo que estava escondido, não volta ao topo. */
    private var acabouDeAbrir = false

    // A resposta de agora como a pessoa a escolheu: a receita ativa, se houver; senão o nome da opção de menu.
    private fun nomeUso(u: UsoTv): String = ReceitasTv.ativa(this)?.let { ReceitasTv.nome(this, it) } ?: getString(when (u) {
        UsoTv.SIMPLES -> R.string.uso_simples
        UsoTv.COMPLETO -> R.string.pp_casa
        UsoTv.CUIDA -> R.string.uso_cuida
    })

    private fun opcoesDevLigadas() =
        Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    private fun abrir(i: Intent) = try { startActivity(i) } catch (e: Exception) {
        AbrirOuAvisar.tela(this, Intent(Settings.ACTION_SETTINGS))
    }

    // ---------------------------------------------------------------- peças (mesmo estilo das Configurações)

    /**
     * A lista que rola embaixo do título. As 6 respostas não cabem em 540 dp (Revisão 03/12/2026: "TV do gamer" saía
     * cortada seca na borda de baixo): a borda esmaece quando há mais a ver (o mesmo de [Estilo.telaLista]) e, com o
     * esmaecer, o ScrollView rola a linha com foco até ela ficar inteira acima do degradê.
     */
    private fun rolagem(lista: LinearLayout) = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false; clipChildren = false; isFocusable = false
        isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(48))
        addView(lista)
    }

    // A linha de opção do sistema de design (título + explicação, foco padrão), a mesma das Configurações.
    private fun linha(titulo: String, detalhe: String, aoClicar: () -> Unit) = Estilo.linhaOpcao(this, titulo, detalhe).apply {
        setOnClickListener { aoClicar() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
    }

}
