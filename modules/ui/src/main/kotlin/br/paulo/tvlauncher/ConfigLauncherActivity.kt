package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.proximaDentro
import br.paulo.tvlauncher.settings.abaEnergia
import br.paulo.tvlauncher.settings.linhasEnergia
import br.paulo.tvlauncher.settings.abaFamilia
import br.paulo.tvlauncher.settings.secaoHospede
import br.paulo.tvlauncher.settings.pedirRegrasHospede
import br.paulo.tvlauncher.settings.abaCasa
import br.paulo.tvlauncher.settings.vpnAtiva
import br.paulo.tvlauncher.settings.abaRede
import br.paulo.tvlauncher.settings.abaRemoto
import br.paulo.tvlauncher.settings.abrirQrPainel
import br.paulo.tvlauncher.settings.linhaQr
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.PlanosTv
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.family.UsoLocal
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.home.SofalyWordmark
import br.paulo.tvlauncher.home.WrapRow
import br.paulo.tvlauncher.settings.linhasAoLigar
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.HomeVpn
import br.paulo.tvlauncher.network.Velocidade
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.MtpNaRede
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.player.ContaIptv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.screensaver.SleepingLookNomes
import br.paulo.tvlauncher.settings.AjudaQr
import br.paulo.tvlauncher.settings.BuscaAjustes
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.Fontes
import br.paulo.tvlauncher.settings.Manual
import br.paulo.tvlauncher.settings.VisualCodigoTv
import br.paulo.tvlauncher.settings.abaAjuda
import br.paulo.tvlauncher.settings.abaAparencia
import br.paulo.tvlauncher.settings.abaAvancado
import br.paulo.tvlauncher.settings.abaConta
import br.paulo.tvlauncher.settings.abaParental
import br.paulo.tvlauncher.settings.abaSistema
import br.paulo.tvlauncher.settings.itemDaBusca
import br.paulo.tvlauncher.settings.lembrarRecente
import br.paulo.tvlauncher.settings.mostrarBusca
import br.paulo.tvlauncher.settings.pedirPinParental
import br.paulo.tvlauncher.settings.voltarAoMenu
import br.paulo.tvlauncher.settings.SidePanel
import br.paulo.tvlauncher.settings.PortasConfig
import br.paulo.tvlauncher.settings.menuDaPorta
import br.paulo.tvlauncher.settings.mostrarPortas
import br.paulo.tvlauncher.settings.guiaDaAba
import br.paulo.tvlauncher.settings.naGrade
import br.paulo.tvlauncher.settings.recolherNoSimples
import br.paulo.tvlauncher.weather.LocalClima
import java.util.concurrent.Executors
import br.paulo.tvlauncher.settings.focaveis
import br.paulo.tvlauncher.settings.ehAncestral
import br.paulo.tvlauncher.settings.mostrarDica
import br.paulo.tvlauncher.settings.entrarNoConteudo
import br.paulo.tvlauncher.settings.montarConversas
import br.paulo.tvlauncher.settings.montarIndice
import br.paulo.tvlauncher.settings.teclaNoPainel
import br.paulo.tvlauncher.settings.irmaNaLinha
import br.paulo.tvlauncher.settings.secao
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.settings.VigiaDesfazer

/** Código do requestPermissions dos recursos (Recursos.kt): a aba Sistema pede, esta tela recebe. */
internal const val PEDIDO_RECURSOS = 41

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/**
 * "Configurações do launcher": tudo que é nosso (não do sistema). Aberta pelo tile "Launcher" do painel rápido (ver
 * PainelRapidoActivity.kt).
 *
 * 07/11/2026 (pedido do dono: "aquela área é bem feia e desorganizada"): refeita em ABAS, no jeito das Configurações do
 * próprio Google TV. À esquerda, o menu das abas; à direita, as opções da aba em foco. Opção de liga/desliga tem uma
 * chave (bolinha que corre para a direita quando liga); opção de escolher mostra o valor à direita; opção que abre outra
 * tela tem uma seta. Embaixo, a dica fixa das teclas, no mesmo estilo das dicas do player.
 *
 * Abas novas: "Conta" (os dados da conta de IPTV, como a área de usuário do 1-Stream, ver ContaIptv.kt) e
 * "Controle parental" (canais bloqueados com o PIN, ver ControleParental.kt). O resto são as opções que já existiam,
 * só agrupadas.
 */
class ConfigLauncherActivity : Activity() {
    companion object {
        const val EXTRA_ABA = TvScreens.CONFIG_EXTRA_TAB
        /** Termo para abrir já na busca dos ajustes (vem da busca da TV, Brainstorm item 13, 26/11/2026). */
        const val EXTRA_BUSCA = TvScreens.SEARCH_EXTRA
        /** Índices das abas que outras telas abrem direto (a ordem mudou em 14/11/2026: use estes, não números). */
        const val ABA_CONTA = TvScreens.CONFIG_TAB_ACCOUNT
        const val ABA_REMOTO = TvScreens.CONFIG_TAB_REMOTE
        const val ABA_AVANCADO = TvScreens.CONFIG_TAB_ADVANCED
        internal const val PIN_VALE_MS = 2 * 60_000L   // depois de acertar o PIN aqui, 2 min sem pedir de novo
        private const val ESTADO_LIBERADO = "hospede_liberado"
        private const val ESTADO_LINHA = "linha_foco"
        private const val ESTADO_LINHA_NOME = "linha_foco_nome"
        private const val ESTADO_GRADE = "na_grade"
        internal const val TAG = "TvLauncher.Config"
        /** [abaMontada] quando o conteúdo mostra a busca nos ajustes (12.2), não uma aba. */
        internal const val BUSCA = -2
    }

    internal val trabalho = Executors.newSingleThreadExecutor()   // rede, PBKDF2 e PackageManager fora da thread da tela
    /** Leituras locais rápidas (contas de TV no Keystore): fila separada, para não esperar uma consulta de rede da `trabalho`. */
    internal val leitura = Executors.newSingleThreadExecutor()
    @Volatile internal var medindoVelocidade = false
    internal val ui = Handler(Looper.getMainLooper())

    private val textoClaro = Estilo.TEXTO     // cores do sistema de design
    private val textoSuave = Estilo.TEXTO_2
    internal val coral = Estilo.ERRO
    private val fonteMedia = Fontes.nunito(500)

    /** Uma aba do menu: título, explicação curta (aparece no alto do conteúdo) e quem monta o conteúdo. */
    /** [area] = cor da área (estudo do painel 20/11/2026, regra "cor quer dizer área"): a mesma do ícone da página no
     *  painel web, num ponto antes do nome. null = neutra de propósito (Sistema, Ajuda, Avançado: técnico).
     *  [icone] (23/11/2026, caminho B "Azulejos"): o desenho do azulejo da aba, na cor da área (neutra = cinza quente). */
    internal class Aba(val titulo: String, val explica: String, val area: Int?, val icone: IconeCruz.Tipo, val montar: (LinearLayout) -> Unit)

    internal val abas: List<Aba> by lazy {
        // 14/11/2026 (pedido do dono: "complexo demais"): abas por assunto, na ordem do uso do dia a dia; o técnico
        // (rede, permissões, shell, limpeza de fábrica, confirmações) foi para "Avançado", a última. Antes: 8 abas
        // por origem do código (Conta, Controle parental, Aparência, Tela e energia, Visitas, Rede, Remoto, Sistema).
        listOf(
            Aba(getString(R.string.cfg2_aba_inicio), getString(R.string.cfg2_aba_inicio_det), DesignTokens.WORLD_APPS, IconeCruz.Tipo.APLICATIVOS, this::abaAparencia),
            // Na Play a aba não tem a conta de IPTV (PlayPolicy.Power.LIVE_TV_LISTS): a explicação não a cita.
            Aba(getString(R.string.cl_aba_conta), getString(if (PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY))
                R.string.cl_aba_conta_det else R.string.cl_aba_conta_det_play), DesignTokens.WORLD_WATCH, IconeCruz.Tipo.TV, this::abaConta),   // ABA_CONTA
            Aba(getString(R.string.cfg2_aba_familia), getString(R.string.cfg2_aba_familia_det), DesignTokens.AREA_HOME, IconeCruz.Tipo.SOFA, this::abaFamilia),
            Aba(getString(R.string.cl_aba_energia), getString(R.string.cl_aba_energia_det), DesignTokens.AREA_HOME, IconeCruz.Tipo.DORMIR, this::abaEnergia),
            Aba(getString(R.string.cfg2_aba_casa), getString(R.string.cfg2_aba_casa_det), DesignTokens.WORLD_NETWORK, IconeCruz.Tipo.CASA, this::abaCasa),
            Aba(getString(R.string.cl_aba_remoto), getString(R.string.cl_aba_remoto_det), DesignTokens.WORLD_NETWORK, IconeCruz.Tipo.REDE, this::abaRemoto),
            Aba(getString(R.string.cl_aba_sistema), getString(R.string.cfg2_aba_sistema_det), null, IconeCruz.Tipo.CONFIG, this::abaSistema),
            // Ajuda (14/11/2026, pedido do dono): o manual de tudo o que o launcher faz, antes do Avançado.
            Aba(getString(R.string.aj_aba), getString(R.string.aj_aba_det), null, IconeCruz.Tipo.AJUDA, this::abaAjuda),
            Aba(getString(R.string.cfg2_aba_avancado), getString(R.string.cfg2_aba_avancado_det), null, IconeCruz.Tipo.AJUSTE, this::abaAvancado),   // ABA_AVANCADO
        )
    }

    var abaAtual = 0
    /** Painel ao lado (ScreenStyle.PANEL, 25/11/2026): a tela é um vidro à direita por cima da HOME viva ([SidePanel]). */
    internal var painel = false
    /** A janela é mesmo o vidro ao lado da HOME (só no jeito PANEL); [painel] também vale no GUIADO (lista estreita). */
    internal var janelaPainel = false

    override fun onResume() {
        super.onResume()
        // No Android 10 o SidePanel.janela não consegue tirar a translucidez do tema (setTranslucent só do 11 em diante).
        br.paulo.tvlauncher.family.KidsBreakTv.translucidaNaFrente = janelaPainel || android.os.Build.VERSION.SDK_INT < 30
    }
    /** Jeito GUIADO (ScreenStyle.GUIDED, 26/11/2026, molde do Projectivy): explicação à esquerda, lista estreita à direita. */
    internal var guiado = false
    internal var guia: br.paulo.tvlauncher.settings.GuidedPane? = null
    /** O que segura o menu das abas (no painel, uma fileira em cima que some quando a porta tem uma aba só). */
    internal lateinit var caixaMenu: View
    private var naGradeAoAbrir = false
    var abaMontada = -1   // qual aba está desenhada no conteúdo agora
    // Elevação 12.2: busca nos ajustes. [indexando] = a aba sendo montada só para o índice (-1 = montagem de verdade).
    internal var indexando = -1
    internal var indice: List<BuscaAjustes.Entrada>? = null
    /**
     * A linha que a busca pediu ([irPara]) e que ainda não estava na aba: as linhas da limpeza (aba Avançado) chegam do
     * fundo depois da montagem, e quem chega procura o alvo aqui (revisão da caça 03/12/2026).
     */
    internal var alvoAdiado: String? = null
    internal var itemBusca: TextView? = null
    internal var campoBusca: android.widget.EditText? = null
    internal val prefsBusca by lazy { getSharedPreferences("config_busca", MODE_PRIVATE) }
    internal lateinit var menu: LinearLayout
    /** Menu + conteúdo (a porta aberta) e a grade das seis portas (ConfigDoors.kt): um dos dois aparece. */
    internal lateinit var colunas: LinearLayout
    internal lateinit var grade: LinearLayout
    /** Abas em que a pessoa abriu "Mais ajustes" (modo Simples) ou chegou pela busca: mostram tudo até fechar a tela. */
    internal val abasAbertas = HashSet<Int>()
    internal lateinit var conteudo: LinearLayout
    internal lateinit var rolagem: ScrollView
    internal lateinit var dica: FrameLayout
    val itensMenu = ArrayList<TextView>()
    /** Como estava a cara da HOME antes do 1º visual pronto desta visita ("Como estava" volta a ela; ConfigLooksRow). */
    internal var fotoVisuais: Map<String, Int?>? = null
    internal var reconstruirAoVoltar = false   // voltou de outra tela (Android, canais bloqueados): redesenha a aba
    internal var pinValidoAte = 0L
    private var liberadoHospede = false   // modo hóspede: o PIN já foi acertado nesta visita às Configurações

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        guiado = br.paulo.tvlauncher.home.ScreenStyle.guided(this)
        janelaPainel = SidePanel.janela(this, br.paulo.tvlauncher.home.ScreenStyle.panel(this))
        // O GUIADO usa a mesma lista estreita do painel (abas numa fileira em cima, ◀▶ mudam o valor), em tela cheia.
        painel = janelaPainel || guiado
        // Elevação 2.11: toda mudança feita aqui vira um passo com "Desfazer" por 10 s (Desfazer.kt).
        VigiaDesfazer.ligar(this, getString(R.string.desf_rot_config), mostrarBarra = false) { if (::conteudo.isInitialized) recarregarAba() }
        abaAtual = (savedInstanceState?.getInt(EXTRA_ABA) ?: intent.getIntExtra(EXTRA_ABA, 0)).coerceIn(0, abas.size - 1)
        linhaSalva = savedInstanceState?.getInt(ESTADO_LINHA, -1) ?: -1
        nomeLinhaSalva = savedInstanceState?.getString(ESTADO_LINHA_NOME)
        naGradeAoAbrir = savedInstanceState?.getBoolean(ESTADO_GRADE) ?: (!intent.hasExtra(EXTRA_ABA) && !intent.hasExtra(EXTRA_BUSCA))
        if (savedInstanceState == null) buscaPedida = intent.getStringExtra(EXTRA_BUSCA)?.trim()?.takeIf { it.isNotEmpty() }
        // Modo hóspede (degrau 2): as Configurações só abrem com o PIN (o hóspede não desliga a limpeza nem mexe na TV).
        // "liberado" vem do estado salvo só quando a tela foi recriada com o PIN já certo (controle/teclado ligado, giro);
        // antes valia "savedInstanceState == null", e qualquer recriação abria sem PIN (achado de 17/11/2026).
        liberadoHospede = savedInstanceState?.getBoolean(ESTADO_LIBERADO, false) ?: false
        if (ModoHospede.ativo(this) && !liberadoHospede) { pedirPinHospede(); return }
        abrirTela()
    }

    /** Tela vazia + PIN; acertou = libera e desenha; errou ou cancelou = fecha. */
    private fun pedirPinHospede() {
        setContentView(View(this).apply { background = Estilo.fundoTela(context) })
        PinNaTela.pedir(this, getString(R.string.hos_pin_config), aoCancelar = { finish() }) {
            liberadoHospede = true
            pinValidoAte = System.currentTimeMillis() + PIN_VALE_MS
            abrirTela()
        }
    }

    /** Linha das opções que tinha o foco quando a tela se refez (alto contraste, tamanho do texto, visual pronto). */
    private var linhaSalva = -1
    /** O título da linha focada antes de a tela se refazer: a posição muda quando a mudança mostra ou esconde linhas acima. */
    private var nomeLinhaSalva: String? = null

    /** O 1º texto visível dentro de [v] (o título de uma linha, o texto de uma pílula). */
    private fun primeiroTexto(v: View): String? {
        if (v.visibility != View.VISIBLE) return null
        if (v is TextView) return v.text?.toString()?.takeIf { it.isNotBlank() }
        if (v is ViewGroup) for (k in 0 until v.childCount) primeiroTexto(v.getChildAt(k))?.let { return it }
        return null
    }

    /** Termo vindo da busca da TV: abre a busca dos ajustes já com ele (uma vez; a tela recriada não repete). */
    private var buscaPedida: String? = null

    private fun abrirTela() {
        val tela = montarTela()
        setContentView(tela)
        if (janelaPainel) SidePanel.entrar(this, tela, previa = !naGradeAoAbrir && PortasConfig.daAba(abaAtual) == 0)
        // Abrindo nas portas, a aba fica escondida e abrirPorta a monta de novo: montá-la aqui custava um quadro de ~350 ms
        // na abertura (Sala, 03/12/2026: a 1ª aba consulta os pacotes de ícones e monta todas as linhas à toa).
        if (!naGradeAoAbrir || buscaPedida != null) mostrarAba(abaAtual)
        buscaPedida?.let { termo ->
            buscaPedida = null
            mostrarBusca(termo)   // já com o termo: o foco vai para o 1º resultado, sem chamar o teclado por cima da lista
            // Como em abrirBuscaDasPortas: o menu foi montado antes da busca e escondia o "Buscar"; sem ele à vista,
            // ◀ e VOLTAR nos resultados não tinham para onde ir e a tela ficava presa (caça r31, 03/12/2026).
            mostrarAbasDoUso()
            return
        }
        // Sem aba pedida (abriu pelo painel rápido ou pela cruz): começa nas seis portas. Com aba (atalho de outra tela, ou a
        // tela recriada dentro de uma porta): abre direto na porta dela.
        if (naGradeAoAbrir) { mostrarAbasDoUso(); mostrarPortas(); return }
        // Mesmo padrão de [recarregarAba]: quem mudou uma opção que refaz a tela continua na MESMA linha (pela posição),
        // não volta para a aba (visto na Sala 20/11/2026 ao ligar o alto contraste).
        val linha = linhaSalva.also { linhaSalva = -1 }
        val nomeLinha = nomeLinhaSalva.also { nomeLinhaSalva = null }
        // A aba pedida fica guardada aqui: ao ganhar a janela, o Android dá o foco inicial ao 1º item visível do menu
        // (a 1ª aba da porta), e o ouvinte do item trocava abaAtual para ela. Aberta na aba 5 mostrava a Casa; na 7, o
        // Sistema (fotos com dados, 28/11/2026). Aqui a aba pedida volta, se o foco inicial a trocou.
        val pedida = abaAtual
        itensMenu[pedida].post {
            if (abaAtual != pedida) { ui.removeCallbacks(trocarAba); abaAtual = pedida; mostrarAba(pedida); mostrarAbasDoUso() }
            // Pelo título primeiro (item 594 do checklist, 03/12/2026: ligar o alto contraste caía em "Tema" ou "Ilha nos
            // vídeos", porque a troca muda as linhas de cima e a posição deixava de ser a mesma); a posição é a reserva.
            val todas = focaveis(conteudo)
            val alvo = nomeLinha?.let { n -> todas.firstOrNull { primeiroTexto(it) == n } }
                ?: if (linha >= 0) todas.getOrNull(linha) else null
            (alvo ?: itensMenu[pedida]).requestFocus()
            itensMenu.forEachIndexed { j, t -> pintarItemMenu(t, foco = t.hasFocus(), escolhido = j == abaAtual) }
        }
    }

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        estado.putInt(EXTRA_ABA, abaAtual)
        if (::conteudo.isInitialized) conteudo.findFocus()?.let { f ->
            val l = focaveis(conteudo).firstOrNull { it === f || ehAncestral(it, f) }
            estado.putInt(ESTADO_LINHA, focaveis(conteudo).indexOf(l))
            l?.let { primeiroTexto(it) }?.let { estado.putString(ESTADO_LINHA_NOME, it) }
        }
        estado.putBoolean(ESTADO_LIBERADO, liberadoHospede)
        if (::grade.isInitialized) estado.putBoolean(ESTADO_GRADE, naGrade)
    }

    private var saindo = false

    /** Painel: sai deslizando em 150 ms antes de fechar (sem a animação de janela do sistema, que cortava o vidro). */
    override fun finish() {
        val raiz = (findViewById<ViewGroup>(android.R.id.content))?.getChildAt(0)
        if (!janelaPainel || saindo || raiz == null || !raiz.isAttachedToWindow) { super.finish(); semAnimacaoDeJanela(); return }
        saindo = true
        SidePanel.sair(this, raiz) { super.finish(); semAnimacaoDeJanela() }
    }

    @Suppress("DEPRECATION")
    private fun semAnimacaoDeJanela() { if (janelaPainel) overridePendingTransition(0, 0) }

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacksAndMessages(null)
        trabalho.shutdownNow()
        leitura.shutdownNow()
    }

    override fun onStop() {
        super.onStop()
        pinValidoAte = 0L   // saiu da tela: o PIN vale de novo só depois de digitar
        // Saiu de verdade (HOME, outro app; não é só a tela sendo recriada): no modo hóspede, voltar pede o PIN de novo.
        if (!isChangingConfigurations) liberadoHospede = false
    }

    override fun onRestart() {
        super.onRestart()
        // Volta pelos recentes ou pelo botão voltar de outra tela: com o hóspede ligado, o PIN de novo.
        if (ModoHospede.ativo(this) && !liberadoHospede) { pedirPinHospede(); return }
        if (reconstruirAoVoltar && ::conteudo.isInitialized) { reconstruirAoVoltar = false; recarregarAba() }
    }

    @Deprecated("Activity simples, sem AndroidX")
    override fun onRequestPermissionsResult(codigo: Int, permissoes: Array<out String>, resultados: IntArray) {
        if (codigo == PEDIDO_RECURSOS) recarregarAba()
    }

    // ================================================================ esqueleto: menu à esquerda, conteúdo à direita

    private fun montarTela(): View {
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
        if (!guiado) raiz.addView(Estilo.tituloTela(this, getString(R.string.cfg_titulo)))   // no guiado o título mora na explicação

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
        caixaMenu = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipChildren = false; addView(menu)
            // Igual ao conteúdo: corta embaixo (a última aba não passa por cima da barra de dicas; achado do teste de tela,
            // ideia 96) e deixa 16 dp dos lados para a pílula com foco crescer.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.clipBounds = android.graphics.Rect(-dp(16), 0, v.width + dp(16), v.height) } }
        mostrarAbasDoUso()
        colunas.addView(caixaMenu, LinearLayout.LayoutParams(dp(270), MATCH))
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

    /** Uso "Simples"/"Para quem cuida" (UsoTv, degrau 2): as abas técnicas somem do menu (a aberta agora fica). */
    internal fun mostrarAbasDoUso() {
        // 23/11/2026: dentro de uma porta, o menu mostra só as abas dela (ConfigDoors.kt), já filtradas pelo uso.
        menuDaPorta()
    }

    internal fun nomeUso(u: UsoTv) = getString(when (u) {
        UsoTv.SIMPLES -> R.string.uso_simples
        UsoTv.COMPLETO -> R.string.uso_completo
        UsoTv.CUIDA -> R.string.uso_cuida
    })

    private fun itemMenu(i: Int, aba: Aba): TextView = TextView(this).apply {
        text = aba.titulo
        Estilo.aplicar(this, Estilo.Papel.CORPO)
        setPaddingRelative(dp(20), dp(11), dp(20), dp(11))
        // 2 linhas (23/11/2026): com o azulejo antes do nome, "Home and automations" não cabia numa linha em inglês.
        // 3 linhas (02/12/2026): na fileira dividida em indonésio, "Akses jarak jauh" saía "Akses / jarak ja…" (TelasTest).
        maxLines = 3; ellipsize = TextUtils.TruncateAt.END
        isFocusable = true; isClickable = true
        // Azulejo da aba (23/11/2026, caminho B; antes um ponto da cor da área): o mesmo quadrado colorido da cruz, com
        // o desenho do assunto. A cor continua sendo a da área (a mesma do painel web); aba técnica fica no cinza quente.
        val icone = dp(28)
        setCompoundDrawablesRelative(br.paulo.tvlauncher.settings.iconeDoMenu(aba.icone).apply {
            setBounds(0, 0, icone, icone)
        }, null, null, null)
        compoundDrawablePadding = dp(10)
        pintarItemMenu(this, foco = false, escolhido = i == abaAtual)
        setOnFocusChangeListener { v, temFoco ->
            if (temFoco && abaAtual != i) {
                abaAtual = i
                // Espera um instante: descer o menu rápido não monta todas as abas no caminho.
                ui.removeCallbacks(trocarAba)
                ui.postDelayed(trocarAba, 140)
            }
            itensMenu.forEachIndexed { j, t -> pintarItemMenu(t, foco = t.hasFocus(), escolhido = j == abaAtual) }
            if (temFoco) mostrarDica(noMenu = true)
            v.animate().scaleX(if (temFoco) Estilo.ESCALA_LINHA else 1f).scaleY(if (temFoco) Estilo.ESCALA_LINHA else 1f)
                .setDuration(Estilo.FOCO_MS).start()
        }
        setOnClickListener { entrarNoConteudo() }
        Estilo.semPartirPalavra(this)   // "Siste/ma", "Avanç/ado" nas pílulas agrupadas (fotos com dados, 27/11/2026)
        itensMenu += this
    }

    /** Menu das abas no sistema de design: foco = pílula branca com texto escuro; aba aberta = pílula clara. */
    internal fun pintarItemMenu(t: TextView, foco: Boolean, escolhido: Boolean) {
        // Régua 22/11/2026: o foco no jeito escolhido (Fio, Véu ou Quadro); só o Quadro escurece o texto.
        t.setTextColor(when { foco && Estilo.focoEscurece(this) -> Estilo.TEXTO_NO_FOCO; foco || escolhido -> Estilo.TEXTO; else -> Estilo.TEXTO_2 })
        t.typeface = Estilo.fonte(if (foco || escolhido) 400 else 300)
        (t.compoundDrawablesRelative[0] as? IconeCruz)?.let { br.paulo.tvlauncher.settings.acenderIcone(this, it, foco) }
        t.background = when {
            foco -> Estilo.fundoFocado(this, Estilo.RAIO, if (escolhido) Estilo.fundo(this, Estilo.SUPERFICIE_ALTA, Estilo.RAIO) else null)
            escolhido -> Estilo.fundo(this, Estilo.SUPERFICIE_ALTA, Estilo.RAIO)
            else -> null
        }
    }

    internal val trocarAba = Runnable { mostrarAba(abaAtual) }

    internal fun mostrarAba(i: Int) {
        abaMontada = i
        conteudo.removeAllViews()
        rolagem.scrollTo(0, 0)
        val aba = abas[i]
        if (guiado) { if (indexando < 0) guiaDaAba(i) }   // título e explicação vão para a coluna da esquerda
        else {
        conteudo.addView(Estilo.texto(this, Estilo.Papel.TITULO, aba.titulo).apply { textSize = 24f; setPaddingRelative(dp(8), dp(4), 0, 0) })   // menor que o título da tela (crítica 19/11/2026)
        conteudo.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, aba.explica).apply { setPaddingRelative(dp(8), dp(6), 0, dp(12)) })
        }
        secoesDaAba.clear()
        // Onde começam as linhas da aba: 2 com título e explicação no conteúdo, 0 no guiado (eles vão para a coluna da
        // esquerda). Antes era sempre 2, e no guiado as duas primeiras opções nunca recolhiam no Simples (caça r31).
        val inicio = conteudo.childCount
        aba.montar(conteudo)
        // Modo Simples (23/11/2026): até 8 linhas e "Mais ajustes"; sem índice nem "Conversa com", que são para quem explora.
        if (UsoTv.atual(this) == UsoTv.SIMPLES) recolherNoSimples(i, inicio)
        else { montarConversas(i); if (!painel) montarIndice() }   // no painel estreito o índice em pílulas não cabe
        // Ajuda por QR (degrau 2): no fim de cada aba, o assunto do manual dela, com o QR para ler no celular.
        AjudaQr.topicoDaAba(i, BuildConfig.PLAY)?.let { id ->
            val n = Manual.topicos(BuildConfig.PLAY).indexOf(id)
            if (n >= 0) conteudo.addView(linha(getString(R.string.ajq_linha), getString(R.string.ajq_linha_det,
                AjudaActivity.texto(this, id, Manual.Parte.TITULO)), seta = true) {
                startActivity(Intent(this, AjudaActivity::class.java).putExtra(AjudaActivity.EXTRA_TOPICO, n))
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16); bottomMargin = dp(8) })
        }
        if (painel && indexando < 0 && !recarregando) SidePanel.escalonar(this, conteudo)
    }

    /** Redesenho no lugar (uma opção mudou): as linhas não entram de novo uma a uma, só na troca de aba. */
    private var recarregando = false

    /** Redesenha a aba atual no lugar (depois de voltar de outra tela ou de mudar algo que mexe em várias linhas). */
    internal fun recarregarAba() {
        // 15/11/2026 (visto na Sala): tirar as linhas com o foco numa delas deixava o Android escolher outro foco, às
        // vezes outra aba do menu, que então abria (Avançado > ligar um empréstimo > caía em "TV e filmes" com o foco
        // numa linha de lá, e o próximo OK mudava uma opção que ninguém escolheu). Agora o foco espera na aba atual e
        // volta para a MESMA linha (pela posição) depois de redesenhar.
        val antes = focaveis(conteudo)
        val focado = conteudo.findFocus()
        val indice = antes.indexOfFirst { it === focado || (focado != null && ehAncestral(it, focado)) }
        val tinhaFocoNoConteudo = focado != null
        if (tinhaFocoNoConteudo) itensMenu[abaAtual].requestFocus()
        recarregando = true
        try { mostrarAba(abaAtual) } finally { recarregando = false }
        if (tinhaFocoNoConteudo) conteudo.post {
            val depois = focaveis(conteudo)
            (depois.getOrNull(indice) ?: depois.firstOrNull())?.requestFocus()
        }
    }

    internal fun View.dentroDe(pai: View): Boolean {
        var v: View? = this
        while (v != null) { if (v === pai) return true; v = v.parent as? View }
        return false
    }

    internal var engoliuVoltar = false   // o VOLTAR que só levou o foco ao menu não pode fechar a tela ao soltar

    /** ◀ nas opções volta ao menu; ▶ no menu entra nas opções; ▲▼ não escapam de um lado para o outro. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!::conteudo.isInitialized) return super.dispatchKeyEvent(e)   // modo hóspede: ainda esperando o PIN
        // VOLTAR segurado: só a 1ª descida conta. A repetição chegava com o foco já no menu e pulava direto para as
        // portas (um VOLTAR subia dois níveis; caça r31, 03/12/2026).
        if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_DOWN && e.repeatCount > 0) return true
        if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP && engoliuVoltar) { engoliuVoltar = false; return true }
        if (painel && e.action == KeyEvent.ACTION_DOWN) teclaNoPainel(e)?.let { return it }
        if (!painel && e.action == KeyEvent.ACTION_DOWN) {
            val foco = currentFocus
            val noConteudo = foco != null && foco.dentroDe(conteudo)
            val noMenu = foco != null && foco.dentroDe(menu)
            when (Rtl.tecla(e.keyCode, window.decorView)) {   // 16.8: no árabe o menu fica à direita
                KeyEvent.KEYCODE_DPAD_LEFT -> if (noConteudo && foco !is android.widget.EditText && !irmaNaLinha(foco!!, e.keyCode)) { voltarAoMenu(); return true }
                KeyEvent.KEYCODE_BACK -> if (noConteudo) { engoliuVoltar = true; voltarAoMenu(); return true }
                    else if (noMenu) { engoliuVoltar = true; mostrarPortas(); return true }   // do menu, volta às seis portas
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (noMenu) {
                    if (foco === itemBusca) { if (abaMontada != BUSCA) mostrarBusca(); campoBusca?.requestFocus() } else entrarNoConteudo()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (foco != null && (noConteudo || noMenu)) {
                    // ▼ na caixa da busca vai para o primeiro resultado (23/11/2026, Sala: o foco ficava preso na caixa).
                    if (foco is android.widget.EditText && e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        focaveis(conteudo).firstOrNull { it !is android.widget.EditText }?.let { it.requestFocus(); return true }
                    }
                    val dir = if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) View.FOCUS_UP else View.FOCUS_DOWN
                    val raiz: ViewGroup = if (noConteudo) conteudo else menu
                    val prox = proximaDentro(raiz, foco, dir)   // item 592: a busca do Android escapava da coluna
                    if (prox == null) {
                        // Sem mais opção para aquele lado: no conteúdo, rola para mostrar o texto que sobra (ex.: "Como funciona").
                        if (noConteudo) rolagem.smoothScrollBy(0, if (dir == View.FOCUS_UP) -dp(240) else dp(240))
                        return true
                    }
                    if (prox !== foco.focusSearch(dir)) { prox.requestFocus(dir); return true }
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    // ================================================================ aba: Conta

    // ================================================================ aba: Controle parental

    // ================================================================ aba: Aparência

    // ================================================================ aba: Tela e energia

    // ================================================================ aba: Visitas e rotinas

    // ================================================================ aba: Rede

    // ================================================================ aba: Acesso remoto

    // ================================================================ QR que abre o painel na página certa (ideia 43)

    // ================================================================ chaves de Extras dentro das abas (ideia 46)

    /**
     * As chaves de [Extras] que moram em [aba] ([ExtrasAbas]), numa seção "Mais opções" no fim dela. As que o painel
     * protege pedem o PIN aqui também (o mesmo PIN, com as mesmas tentativas, do controle parental).
     */
    internal fun extrasDaAba(c: LinearLayout, aba: ExtrasAbas.Aba, comSecao: Boolean = true) {
        val porNome = Extras.Chave.values().associateBy { it.name }
        val chaves = ExtrasAbas.daAba(aba, porNome.keys).mapNotNull { porNome[it] }
            // "Entradas HDMI" num Chromecast (sem entrada) era uma chave que não faz nada (visto na Sala, 17/11/2026).
            .filter { it != Extras.Chave.ENTRADAS_TV || EntradasTv.existe(this) }
        if (chaves.isEmpty()) return
        if (comSecao) secao(c, getString(R.string.cfg_extras_secao))
        for (k in chaves) {
            lateinit var l: LinhaCfg
            val (tituloK, detalheK0) = Extras.titleAndDetail(Extras.label(this, k))
            // Hora de dormir e tempo de tela travam o relógio só com o Device Owner (TravaRelogio): sem ele, avisa que
            // mudar a data ou a hora da TV ainda dá a volta (revisão de 02/12/2026).
            // Janela de atualização e diário de DNS só agem com o dono (Extras.OWNER_ONLY): sem ele, a chave diz isso em
            // vez de parecer ligada e funcionando (caça 03/12/2026).
            val avisoDono = when {
                (k == Extras.Chave.HORA_DORMIR || k == Extras.Chave.TEMPO_TELA) && !TvOwner.isOwner(this) -> getString(R.string.tela_relogio_sem_dono)
                Extras.needsOwnerNote(k, TvOwner.isOwner(this)) -> getString(R.string.cl_vpn_precisa_dono)
                else -> null
            }
            val detalheK = if (avisoDono != null)
                listOf(detalheK0, avisoDono).filter { it.isNotBlank() }.joinToString("\n")   // o aviso na linha de baixo, sem ". " colado
            else detalheK0
            l = linha(tituloK, detalheK, chave = Extras.ligado(this, k)) {
                val mudar0 = { Extras.alternar(this, k); l.ligado(Extras.ligado(this, k)) }
                // Aviso de segurança por cima do filme (08/12/2026): na hora de LIGAR, explica que aparece por cima de tudo, toca
                // som e só funciona com a acessibilidade ligada. Desligar não pergunta nada.
                val mudar = if (k.avisoPorCima && !Extras.ligado(this, k)) { { avisarAvisoPorCima(mudar0) } } else mudar0
                val titulo = getString(if (k == Extras.Chave.HORA_DORMIR) R.string.dormir_pin else R.string.player_pin_titulo)
                when {
                    !Extras.precisaPinNaTv(k, Extras.ligado(this, k), PainelArmazem.temPin(this)) -> mudar()
                    // Chaves de família (ideia 34): o PIN das crianças também vale, como na tela Extras antes.
                    k in Extras.CHAVES_FAMILIA -> PinTv.pedir(this, titulo, familia = true) { certo -> if (certo) mudar() }
                    else -> pedirPinParental(titulo, mudar)
                }
            }
            c.addView(l, lp())
            // Watts e tarifa logo abaixo da Retrospectiva da semana, que transforma as horas em kWh (caça 03/12/2026).
            if (k == Extras.Chave.RETROSPECTIVA) linhasEnergia(c)
        }
    }

    /** Pessoa desconhecida e alarme da casa: os dois que aparecem por cima do que a pessoa está vendo. */
    private val Extras.Chave.avisoPorCima get() = this == Extras.Chave.AVISO_PESSOA || this == Extras.Chave.AVISO_ALARME

    /** Caixa de aviso antes de ligar um alerta de segurança por cima dos apps (o texto diz que precisa da acessibilidade e de um sensor). */
    private fun avisarAvisoPorCima(ligar: () -> Unit) {
        CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(R.string.casa_aviso_dlg_titulo).setMessage(R.string.casa_aviso_dlg_corpo)
            .setPositiveButton(R.string.casa_aviso_dlg_ligar) { _, _ -> ligar() }
            .setNegativeButton(R.string.cl_cancelar, null).show()
    }

    // ================================================================ aba: Sistema

    // ================================================================ caixas de texto (PIN, endereço)

    /** Recado curto: o aviso padrão do app (pílula no canto de cima), não mais um texto trocado no rodapé. */
    internal fun aviso(t: String) = AvisoTv.rapido(this, getString(R.string.cfg_titulo), t, 4)

    // ================================================================ textos de objetos puros (idioma da TV)

    /** Rótulos da área Conta no idioma da TV (ContaIptv é puro e testado na JVM; o padrão dele é o português). */
    internal val textosConta by lazy {
        ContaIptv.Textos(
            lista = getString(R.string.cl_ci_lista), semNome = getString(R.string.cl_ci_sem_nome),
            usuario = getString(R.string.cl_ci_usuario), tipoLogin = getString(R.string.cl_ci_tipo),
            servidor = getString(R.string.cl_ci_servidor), situacao = getString(R.string.cl_ci_situacao),
            naoRespondeu = getString(R.string.cl_ci_nao_respondeu), m3uComum = getString(R.string.cl_ci_m3u_comum),
            criada = getString(R.string.cl_ci_criada), naoInformado = getString(R.string.cl_ci_nao_informado),
            vence = getString(R.string.cl_ci_vence), semValidade = getString(R.string.cl_ci_sem_validade),
            conexoes = getString(R.string.cl_ci_conexoes), emUso = { max, uso -> getString(R.string.cl_ci_em_uso, max, uso) },
            recado = getString(R.string.cl_ci_recado), m3uXtream = getString(R.string.cl_ci_m3u_xtream),
            ativa = getString(R.string.cl_ci_ativa), ativaTeste = getString(R.string.cl_ci_ativa_teste),
            desativada = { motivo -> getString(R.string.cl_ci_desativada, motivo) },
            vencida = getString(R.string.cl_ci_vencida), banida = getString(R.string.cl_ci_banida),
            desligada = getString(R.string.cl_ci_desligada), recusado = getString(R.string.cl_ci_recusado),
            faltam = { d -> getString(R.string.cl_ci_faltam, d) }, falta1 = getString(R.string.cl_ci_falta1),
            venceHoje = getString(R.string.cl_ci_vence_hoje), venceuOntem = getString(R.string.cl_ci_venceu_ontem),
            venceuHa = { d -> getString(R.string.cl_ci_venceu_ha, d) },
            formatoData = getString(R.string.cl_ci_formato_data), local = resources.configuration.locales[0],
        )
    }

    /** Confirmacoes é puro (testado na JVM, também usado pelo painel): o texto da tela vem daqui, no idioma da TV. */
    internal fun tituloAcao(a: Confirmacoes.Acao): String = getString(ConfirmacoesTv.tituloRes(a))
    internal fun explicaAcao(a: Confirmacoes.Acao): String = getString(ConfirmacoesTv.explicacaoRes(a))
    internal fun rotuloModo(m: Confirmacoes.Modo): String = getString(ConfirmacoesTv.modoRes(m))

    /** Nome e "o que se perde" da limpeza (Debloat.LISTA guarda o português; nome de marca fica como está). */
    internal fun nomeDebloat(i: Debloat.Item): String = when (i.pacote) {
        "com.google.android.videos" -> getString(R.string.cl_db_videos)
        "com.google.android.tvrecommendations" -> getString(R.string.cl_db_recom)
        else -> i.nome
    }

    internal fun perdeDebloat(i: Debloat.Item): String = when (i.pacote) {
        "com.google.android.marvin.talkback" -> getString(R.string.cl_db_talkback_perde)
        "com.google.android.videos" -> getString(R.string.cl_db_videos_perde)
        "com.google.android.youtube.tvkids" -> getString(R.string.cl_db_kids_perde)
        "com.google.android.play.games" -> getString(R.string.cl_db_games_perde)
        "com.google.android.tvrecommendations" -> getString(R.string.cl_db_recom_perde)
        // Ideia 70: item da comunidade traz o português e, se houver, o inglês.
        else -> if (resources.configuration.locales[0].language == "pt") i.perde else i.perdeEn ?: i.perde
    }

    // ================================================================ busca nos ajustes (elevação 12.2)

    internal val indiceMontando = ArrayList<BuscaAjustes.Entrada>()

    // ================================================================ peças

    @Suppress("DEPRECATION")
    internal fun versaoInstalada(): Long = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    } catch (e: Exception) { 0L }

    /**
     * Uma linha de opção: título e explicação à esquerda; à direita, conforme o tipo:
     *  - [chave] não nulo: a chave de liga/desliga (ligada = verde à direita);
     *  - [valor] não nulo: o valor atual em destaque (ex.: "5 min");
     *  - [seta]: "›", para o que abre outra tela ou faz uma ação.
     */
    internal fun linha(titulo: String, detalhe: String, chave: Boolean? = null, valor: String? = null, seta: Boolean = false,
                      anterior: (() -> Unit)? = null, aoClicar: () -> Unit): LinhaCfg =
        LinhaCfg(this, focavel = true).apply {
            this.anterior = anterior
            chaveUso = "opcao:$titulo"
            if (indexando >= 0) indiceMontando += BuscaAjustes.Entrada(indexando, titulo, detalhe)
            montarLinha(titulo, detalhe)
            if (chave != null) ligado(chave)
            if (valor != null) this.valor(valor)
            if (seta && chave == null && valor == null) this.seta()
            setOnClickListener {
                UsoLocal.contar(this@ConfigLauncherActivity, "opcao:$titulo")   // ideia 67
                if (abaMontada >= 0) lembrarRecente(abaMontada, titulo)          // elevação 12.2: "mexidos há pouco"
                aoClicar()
            }
        }

    /** Uma linha só informativa, sem foco nem clique (para ler, não para apertar OK). */
    internal fun info(titulo: String, detalhe: String, maxLinhas: Int = Int.MAX_VALUE): LinhaCfg =
        LinhaCfg(this, focavel = false).apply { montarLinha(titulo, detalhe, maxLinhas) }

    /** Cartão de vidro que agrupa linhas de "rótulo: valor" (dados da conta, sobre). */
    internal fun cartao() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Estilo.superficie(this@ConfigLauncherActivity, false)
        setPaddingRelative(dp(24), dp(12), dp(24), dp(12))
    }

    /** "Rótulo ........ valor" numa linha do cartão. [cor] pinta o valor (alerta). */
    internal fun valor(rotulo: String, valor: String, cor: Int? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(0, dp(6), 0, dp(6))
        // Rótulo e valor dividem a largura (passada da Sala 27/11: com o rótulo fixo em 230 dp, na coluna estreita do jeito
        // guiado sobravam ~100 dp para o valor e "28/04/2027 · faltam 152 dias" quebrava em 3 linhas e era cortado).
        addView(texto(18f, textoSuave, fonteMedia).apply { text = rotulo }, LinearLayout.LayoutParams(0, WRAP, 0.42f).apply { marginEnd = dp(12) })
        // Sem corte (24/11/2026): com "…" depois de 3 linhas, a explicação do PIN da Família sumia pela metade em francês,
        // húngaro, russo e ucraniano. O valor quebra quantas linhas precisar.
        addView(texto(18f, cor ?: textoClaro, fonteMedia).apply { text = valor },
            LinearLayout.LayoutParams(0, WRAP, 0.58f))
    }

    // ================================================================ índice e "Conversa com" (iguais ao painel web)
    // PR 6 do estudo "painel com a identidade Sofaly" (20/11/2026): as Configurações da TV com a mesma leitura do painel.
    // O ponto colorido da área já está no menu (PR 1); aqui entram o índice ("Nesta página") no alto das abas longas e,
    // no fim de um grupo, as pílulas "Conversa com" que levam ao grupo que mexe na mesma coisa (regra 3: porta, não sala).

    /** Os grupos (cabeçalhos de seção) da aba montada agora, na ordem da tela. */
    internal val secoesDaAba = ArrayList<Pair<String, TextView>>()

    /**
     * Grupos que conversam (aba, título da seção). O primeiro de cada lista aponta para os outros, e cada outro aponta de
     * volta para o primeiro, como a tabela RELACOES do painel (shortcuts.js). Só pares conferidos no código:
     * o painel abre pelo QR do "Pelo celular"; as Confirmações valem para o Claude pela internet e para o empréstimo.
     */
    internal val relacoes: List<List<Pair<Int, Int>>> = listOf(
        listOf(ABA_REMOTO to R.string.cl_painel_navegador, 4 to R.string.cfg2_sec_celular),
        listOf(2 to R.string.cfg2_sec_visitas, 2 to R.string.hos_titulo),
        listOf(ABA_AVANCADO to R.string.cl_sec_confirmacoes, ABA_AVANCADO to R.string.emp_secao, ABA_REMOTO to R.string.cl_claude_internet),
    )

    internal fun lp() = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) }

    internal fun dp(valor: Int): Int = (valor * resources.displayMetrics.density + 0.5f).toInt()

    private fun texto(sp: Float, cor: Int, fonte: Typeface? = null): TextView = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(cor)
        if (fonte != null) typeface = fonte
    }

    /** Superfície das linhas e cartões (sistema de design): repouso = branco 6% com fio; foco = branco sólido. */
    // Régua 22/11/2026: a linha não tem caixa (um fio embaixo separa); o foco segue Ajuste fino > Foco.

    internal fun vidro(focado: Boolean): android.graphics.drawable.Drawable? = when {
        // Guiado (molde do Projectivy): sem fio entre as linhas; foco = pílula clara de ponta a ponta, sem borda.
        // Padrão único (Paulo, 26/11/2026: "sem exceção"): o foco é a caixa clara com a borda creme de todas as telas.
        guiado -> if (focado) Estilo.fundoFocado(this, Estilo.RAIO) else null
        focado -> Estilo.fundoFocado(this, Estilo.RAIO, Estilo.fioBaixo(this))
        else -> Estilo.fioBaixo(this)
    }

    /**
     * A linha das Configurações: [título / detalhe] à esquerda e um acessório à direita (chave, valor ou seta).
     * Fica clara e cresce um pouco com o foco, como as linhas do popup e da tela de DNS.
     */
    internal inner class LinhaCfg(ctx: Context, focavel: Boolean) : LinearLayout(ctx) {
        // 2 linhas: título longo ("Travar Forçar parada…") cortava no meio (teste 100%, 23/11/2026)
        private val tTitulo = Estilo.texto(ctx, Estilo.Papel.CORPO).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        // Sem "…" (passada da Sala 27/11: "A tel…", "O PIN d…" e "O…" escondiam o fim da explicação em 3 abas): a
        // explicação quebra quantas linhas precisar, como o valor do quadro da conta (regra de 24/11).
        private val tDetalhe = Estilo.texto(ctx, Estilo.Papel.LEGENDA).apply {
            setPaddingRelative(0, dp(4), 0, 0)
        }
        private var tSeta: TextView? = null
        private var focada = false
        private var ligadoAgora: Boolean? = null
        private val direita = FrameLayout(ctx)
        private var trilho: View? = null
        private var bolinha: View? = null
        private var tValor: TextView? = null
        /** Guiado: o valor escolhido na 2ª linha, embaixo do nome ("Escuro", "5 min"), como no Projectivy. */
        private val tValorBaixo = Estilo.texto(ctx, Estilo.Papel.CORPO).apply {
            // 2 linhas (02/12/2026): em russo o modo "Для близкого, о котором я забочусь" saía "о …ром я забочусь"
            // (teste de submenus medidos). O meio cortado só ajuda em nome de arquivo, que em 2 linhas cabe inteiro.
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE; setPaddingRelative(0, dp(2), 0, 0)
        }
        /** ◀ numa linha de valor: volta um passo (quem monta a linha diz como; sem isto, ◀ não muda nada). */
        var anterior: (() -> Unit)? = null
        /** O nome com que o UsoLocal conta esta linha ("opcao:<título>"); o modo Simples mostra as mais usadas. */
        var chaveUso: String? = null

        /**
         * Painel ao lado: ◀▶ mudam a linha sem entrar nela. Chave: ▶ liga, ◀ desliga. Valor: ▶ = próximo (o mesmo do OK),
         * ◀ = [anterior]. Devolve se mudou algo.
         */
        fun mudaComSeta(direita: Boolean): Boolean {
            val lig = ligadoAgora
            return when {
                lig != null -> if (lig != direita) { performClick(); true } else false
                tValor != null -> if (direita) { performClick(); true } else anterior?.let { it(); true } ?: false
                else -> false
            }
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(Estilo.E3), dp(14), dp(Estilo.E3), dp(14))
            val textos = LinearLayout(ctx).apply { orientation = VERTICAL; addView(tTitulo); addView(tValorBaixo); addView(tDetalhe) }
            addView(textos, LayoutParams(0, WRAP, 1f))
            addView(direita, LayoutParams(WRAP, WRAP).apply { marginStart = dp(16) })
            if (focavel) {
                isFocusable = true
                isClickable = true
                background = vidro(false)
                setOnFocusChangeListener { v, temFoco ->
                    focada = temFoco
                    v.background = vidro(temFoco)
                    pintarTextos()
                    // Guiado: a pílula não cresce (no Projectivy só a faixa clara aparece; a linha fica parada no lugar).
                    val escala = if (temFoco && !guiado) Estilo.ESCALA_LINHA else 1f
                    v.animate().scaleX(escala).scaleY(escala).setDuration(Estilo.FOCO_MS).start()
                    if (temFoco) mostrarDica(noMenu = false)
                }
                // Linha de valor ("Protetor de tela, 5 min") lida pelo nome (Revisão na Sala, 03/12/2026: vinha sem texto).
                // A linha com chave já escreve "<título>: ligado" no contentDescription, e o delegate respeita.
                Estilo.nomePelosTextos(this)
            }
        }

        // 3 linhas: com a letra maior (18/11/2026) a explicação não pode cortar
        fun montarLinha(titulo: String, detalhe: String, maxLinhas: Int = Int.MAX_VALUE) {
            tTitulo.text = titulo
            tDetalhe.text = detalhe
            tDetalhe.maxLines = maxLinhas
            tDetalhe.visibility = if (detalhe.isEmpty()) View.GONE else View.VISIBLE
        }

        fun detalhe(novo: String) = montarLinha(tTitulo.text.toString(), novo, tDetalhe.maxLines)

        /** Foco = linha branca: os textos escurecem (o valor também; laranja ficou só para marca, foco e progresso). */
        private fun pintarTextos() {
            // Só o Quadro (fundo branco) escurece o texto. Vale também no guiado (28/11/2026, Sala v477422: no Vidro
            // colorido, que vem de fábrica com o Quadro, a linha focada do guiado ficava branca com o texto creme).
            val escura = focada && Estilo.focoEscurece(context)
            tValorBaixo.setTextColor(when { escura -> Estilo.ACENTO_NO_FOCO; guiado -> Estilo.ACENTO; else -> Estilo.TEXTO_2 })
            tTitulo.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO)
            tDetalhe.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_2)
            tValor?.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_2)   // valor sem laranja (crítica de design 19/11/2026)
            tSeta?.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_3)
            ligadoAgora?.let { pintarChave(it) }
        }

        /** Mostra a chave de liga/desliga no estado [sim]. */
        fun ligado(sim: Boolean) {
            if (trilho == null) {
                direita.removeAllViews()
                trilho = View(context)
                bolinha = View(context)
                direita.addView(trilho, FrameLayout.LayoutParams(dp(50), dp(28), Gravity.CENTER_VERTICAL))
                direita.addView(bolinha, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL))
            }
            ligadoAgora = sim
            pintarChave(sim)
            (bolinha!!.layoutParams as FrameLayout.LayoutParams).apply {
                gravity = Gravity.CENTER_VERTICAL or if (sim) Gravity.END else Gravity.START
                marginStart = if (sim) 0 else dp(3); marginEnd = if (sim) dp(3) else 0
            }
            bolinha!!.requestLayout()
            contentDescription = "${tTitulo.text}: ${if (sim) getString(R.string.cl_ligado) else getString(R.string.cl_desligado)}"
        }

        /** Interruptor: ligado = acento (no foco, acento escuro); desligado = trilho apagado. */
        private fun pintarChave(sim: Boolean) {
            val focada = focada && Estilo.focoEscurece(context)   // no Fio e no Véu a chave fica como está
            trilho?.background = Estilo.fundo(context,
                when { sim && focada -> Estilo.ACENTO_NO_FOCO; sim -> Estilo.ACENTO; focada -> 0x33121212; else -> 0x33FFFFFF },
                Estilo.RAIO)
            bolinha?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (sim) (if (focada) Estilo.FOCO else Estilo.FUNDO) else (if (focada) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO))
            }
        }

        /** Mostra o valor atual à direita (ex.: "5 min", "Escuro"). */
        fun valor(v: String) {
            // Uma linha só e largura com teto: um valor longo (ex.: nome de arquivo do "Meu fundo") espremia o título
            // em "Meu…" (visto na Sala, 17/11/2026). MIDDLE guarda o começo, a extensão e o "›".
            val t = tValor ?: Estilo.texto(context, Estilo.Papel.CORPO).apply {
                setSingleLine(true); ellipsize = TextUtils.TruncateAt.MIDDLE; maxWidth = dp(if (painel) 220 else 360)
            }.also {
                direita.removeAllViews()
                // WRAP explícito: o padrão do FrameLayout é MATCH_PARENT, e aí o TextView refaz o texto novo na largura
                // do ANTERIOR sem pedir layout ("Duotom" -> "Nen…m", visto na Sala, 18/11/2026).
                direita.addView(it, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END))
                tValor = it
            }
            if (guiado) {   // ▾ = abre uma lista de opções; o valor desce para baixo do nome
                tValorBaixo.text = v; tValorBaixo.visibility = View.VISIBLE
                t.text = "▾"
            } else t.text = "$v  ›"
            pintarTextos()
        }

        fun seta() {
            direita.removeAllViews()
            // A mesma seta do valor ("Escuro  ›"): antes era uma seta fina no tamanho de título, de outro desenho.
            // Guiado: ▸ = abre outra página (o sinal do Projectivy); nos outros jeitos, a seta fina de sempre.
            direita.addView(Estilo.texto(context, Estilo.Papel.CORPO, if (guiado) "▸" else "›").also { tSeta = it })
            pintarTextos()
        }
    }

}

/**
 * Fileira de abas que nunca passa da largura: mede as abas do tamanho delas; se a soma não cabe, divide a largura
 * entre as visíveis (peso 1) e o nome quebra em até 2 linhas (maxLines do itemMenu). Cabendo, ficam compactas,
 * sem esticar (regra "caixas compactas, não pílulas esticadas", 26/11/2026).
 */
internal class AbasQueCabem(ctx: android.content.Context) : LinearLayout(ctx) {
    override fun onMeasure(larguraSpec: Int, alturaSpec: Int) {
        for (i in 0 until childCount) (getChildAt(i).layoutParams as LayoutParams).apply { width = LayoutParams.WRAP_CONTENT; weight = 0f }
        val limite = MeasureSpec.getSize(larguraSpec)
        if (MeasureSpec.getMode(larguraSpec) == MeasureSpec.UNSPECIFIED) { super.onMeasure(larguraSpec, alturaSpec); return }
        // 1º a largura que as abas querem (sem limite): medindo já com o limite, a última vem espremida e a soma "cabe".
        super.onMeasure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), alturaSpec)
        val soma = measuredWidth
        val comIcone = (0 until childCount).count { getChildAt(it).visibility != android.view.View.GONE && iconeGuardado(getChildAt(it)) != null }
        // Compacta mas, com o ícone de volta, ainda caberia: volta ao jeito cheio e mede de novo.
        if (compacto && soma + comIcone * folgaDoIcone <= limite) { trocarCompacto(false); onMeasure(larguraSpec, alturaSpec); return }
        if (soma <= limite) { super.onMeasure(larguraSpec, alturaSpec); return }
        // Não cabe: cada aba fica com a fatia proporcional ao que queria. Partes iguais quebravam a aba de nome
        // longo no meio da palavra ("auto/mações"), enquanto a curta sobrava.
        val desejo = IntArray(childCount) { getChildAt(it).measuredWidth }
        // 28/11/2026 (fotos com dados, inglês): só a proporção deixava "Help" sem lugar para o nome ("H e…") e partia
        // "Syst/em", porque o ícone e as margens internas, iguais em todas, entravam na conta. Agora cada aba tem antes o
        // seu mínimo (ícone + margens + a palavra mais longa) e só o que sobra é dividido na proporção.
        val visivel = { i: Int -> getChildAt(i).visibility != android.view.View.GONE }   // abas de outras portas ficam GONE
        val minimo = IntArray(childCount) { if (visivel(it)) minimoSemPartir(getChildAt(it)).coerceAtMost(desejo[it]) else 0 }
        val margens = (0 until childCount).filter(visivel).sumOf { (getChildAt(it).layoutParams as LayoutParams).let { lp -> lp.marginStart + lp.marginEnd } }
        val cabeMinimo = minimo.sum() + margens + paddingStart + paddingEnd <= limite
        // 28/11/2026 (Sala, porta Sistema: "Siste/ma", "Aju/da", "Avança/do"): nem o mínimo cabia, porque o ícone e as
        // margens internas comem ~54 dp de cada aba na coluna estreita. Sem caber, as abas perdem o ícone (o nome fica
        // inteiro, na letra de sempre) e medem de novo.
        if (!cabeMinimo && !compacto && comIcone > 0) { trocarCompacto(true); onMeasure(larguraSpec, alturaSpec); return }
        for (i in 0 until childCount) (getChildAt(i).layoutParams as LayoutParams).apply {
            if (cabeMinimo) { width = minimo[i]; weight = (desejo[i] - minimo[i]).toFloat() } else { width = 0; weight = desejo[i].toFloat() }
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(limite, MeasureSpec.EXACTLY), alturaSpec)
    }

    /** Largura em que o nome da aba cabe sem partir palavra: ícone, margens internas e a palavra mais longa. */
    private fun minimoSemPartir(v: android.view.View): Int {
        val t = v as? android.widget.TextView ?: return v.measuredWidth
        // Mede no peso da aba escolhida/com foco (400), que é mais larga que a de repouso (300): senão a escolhida parte.
        val tinta = android.text.TextPaint(t.paint).apply { typeface = br.paulo.tvlauncher.Estilo.fonte(400) }
        val palavra = t.text?.toString().orEmpty().replace("\u200B", "").split(' ', '\n').maxOfOrNull { tinta.measureText(it) } ?: 0f
        return t.compoundPaddingLeft + t.compoundPaddingRight + kotlin.math.ceil(palavra).toInt() + 1
    }

    /** Sem caber, as abas ficam sem o ícone e com margem interna menor ([trocarCompacto]). */
    private var compacto = false
    private val icones = HashMap<android.view.View, android.graphics.drawable.Drawable>()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    /** O que o ícone ocupa numa aba: 28 dp do desenho, 10 dp até o nome e 2 × 8 dp de margem interna a mais. */
    private val folgaDoIcone get() = dp(28 + 10 + 16)

    private fun iconeGuardado(v: android.view.View): android.graphics.drawable.Drawable? =
        icones[v] ?: (v as? android.widget.TextView)?.compoundDrawablesRelative?.get(0)

    private fun trocarCompacto(sim: Boolean) {
        compacto = sim
        for (i in 0 until childCount) {
            val t = getChildAt(i) as? android.widget.TextView ?: continue
            val icone = iconeGuardado(t) ?: continue
            icones[t] = icone
            t.setCompoundDrawablesRelative(if (sim) null else icone, null, null, null)
            val lado = dp(if (sim) 12 else 20)
            t.setPaddingRelative(lado, t.paddingTop, lado, t.paddingBottom)
        }
    }
}
