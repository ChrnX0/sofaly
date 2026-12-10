package br.paulo.tvlauncher

import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.graphics.drawable.Drawable
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.Uso
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.games.TurmaDiscord
import br.paulo.tvlauncher.games.TurmaDiscordTv
import br.paulo.tvlauncher.home.CapaFoco
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.network.Rede
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.settings.Fontes

/**
 * Tela Jogos (Central de jogos). Redesenhada em 18/11/2026 no padrão da cruz da HOME, como Rádio e Podcasts
 * (o dono escolheu "Refazer no visual da cruz": era a única tela grande que ainda parecia outro app).
 * É uma [CruzOuvir]: ◀ ▶ trocam a prateleira, ▲ ▼ andam na coluna, OK abre e segurar OK (ou Y no controle) num jogo
 * troca o grupo dele ou tira ele daqui. Prateleiras, na ordem:
 *  - Jogados por último: os jogos (o ícone do app), o jogado por último primeiro, e "Mais jogos" (Play Store);
 *  - Uma prateleira por console com os jogos que a pessoa tem no pen drive (biblioteca retrô, 21/11/2026,
 *    [RetroLibrary]): os jogados por último primeiro, depois A a Z; OK abre no RetroArch. Só aparece quando há jogos;
 *    o Sofaly não traz, não baixa e não indica jogo nenhum (regra da Play e da lei);
 *  - No sofá: os controles ligados, com o número do jogador e a bateria, e "Parear um controle";
 *  - Sua turma: a sala de voz do Discord (OK = QR grande para o celular entrar), quem está online e jogando o quê,
 *    "Chamar a turma" (com webhook) e a configuração;
 *  - Mais opções: testar a rede, jogar no PC, baixar jogos, escolher apps.
 * O cartão de cima à direita ("Esta semana") mostra a rede e quanto se jogou nos últimos 7 dias.
 * A lista de apps, o uso, os ícones e a turma são lidos fora da thread da tela.
 */
class JogosActivity : Activity() {
    private lateinit var cruz: CruzOuvir
    private val ui = Handler(Looper.getMainLooper())
    internal var rede: JogosTv.Medida? = null
    internal var jogos: List<JogosTv.App> = emptyList()   // já na ordem "jogado por último primeiro"
    internal var uso: Map<String, Long> = emptyMap()
    /** Jogado nos últimos 7 dias (ms) e o jogo mais jogado. */
    internal class Semana(val ms: Long, val topo: String?)
    internal var semana: Semana? = null
    internal var turma: TurmaDiscordTv.Estado? = null
    /** Jogos do pen drive (biblioteca retrô) e a última vez de cada um. Vazio = nenhuma prateleira de console. */
    internal var retro: List<RetroLibrary.Jogo> = emptyList()
    /** A leitura nova (shell) já chegou: a guardada, que lê depois, não a cobre. */
    private var retroRelido = false
    private var retroRedeRelida = false
    internal var retroUltima: Map<String, Long> = emptyMap()
    /** Jogos das pastas da rede (SMB, FTP, NFS...): sem capa e baixados só ao abrir. Vêm de varredura própria, mais lenta que o pen. */
    internal var retroRede: List<RetroLibrary.Jogo> = emptyList()
    /** Pen drive + rede numa lista só (cópia local vence a da rede). */
    internal fun retroTodos(): List<RetroLibrary.Jogo> = RetroLibrary.unir(retro, retroRede)
    /** Cópia de jogo em andamento (Voltar cancela): `retroCopiando` liga ao começar, `retroCancelar` pede o fim. */
    @Volatile internal var retroCopiando = false
    @Volatile internal var retroCancelar = false
    internal var esperandoPc = false
    internal var focoPacote: String? = null   // voltou de mudar o grupo: o foco volta no mesmo jogo
    /** Alguém já apertou uma tecla nesta tela? Antes disso o foco é da tela (ver o 1º carregamento em [carregar]). */
    private var teclou = false
    /** O jogo escolhido por último na 1ª prateleira: Chamar a turma e Jogar no PC usam ele. */
    internal var escolhido: JogosTv.App? = null

    /** O que a tela desenha de cada app: o ícone e a cor dele. */
    internal class Visual(val icone: Drawable?, val cor: Int)
    internal val visuais = HashMap<String, Visual>()   // só na thread da tela

    private val ouvinteControles = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = lerControles()
        override fun onInputDeviceRemoved(id: Int) = lerControles()
        override fun onInputDeviceChanged(id: Int) = lerControles()
    }

    /** Os controles ligados, lidos fora da thread da tela (cada um é uma chamada binder ao sistema de entrada). */
    internal var controles: List<JogosTv.Controle>? = ultimosControles   // null = ainda não lido: a prateleira não aparece (sem piscar "Parear")

    private fun lerControles() {
        Fundo.rodar("jogos-controles") {
            val lidos = runCatching { JogosTv.controlesComBateria() }.getOrDefault(emptyList())
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val igual = lidos.map { it.nome to it.bateria } == controles?.map { it.nome to it.bateria }
                controles = lidos; ultimosControles = lidos
                if (!igual) montar()
            }
        }
    }

    private val repetirTurma = object : Runnable {
        override fun run() { buscarTurma(); ui.postDelayed(this, 60_000) }
    }

    internal fun dp(v: Int) = Estilo.dp(this, v)

    /** Dicas do rodapé conforme a prateleira: "jogar / mudar de grupo" só vale nos jogos; nas outras, OK abre.
     *  Guarda a última para não refazer as views a cada passo do foco. */
    private var dicasDeJogo: Boolean? = null
    private fun dicasDa(jogo: Boolean) {
        if (dicasDeJogo == jogo) return
        dicasDeJogo = jogo
        if (jogo) cruz.definirDicas(getString(R.string.grv_dica_ok) to getString(R.string.jogos_tecla_jogar),
            getString(R.string.jogos_tecla_segurar) to getString(R.string.jogos_tecla_opcoes))
        else cruz.definirDicas(getString(R.string.grv_dica_ok) to getString(R.string.rede_dica_abrir))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro (VigiaAtualizacao)
        cruz = CruzOuvir(this, Fontes.nunito(this, 500), Fontes.nunito(this, 800)).apply {
            definirTitulo(getString(R.string.jogos_titulo))
            aoSom = { s -> SonsCruz.tocar(this@JogosActivity, s, CruzLogica.Categoria.JOGAR) }
            aoMudar = { p, i ->
                if (p.id == P_JOGOS) jogos.firstOrNull { it.pacote == i.id }?.let { escolhido = it }
                dicasDa(p.id == P_JOGOS)
            }
        }
        dicasDa(true)
        setContentView(FrameLayout(this).apply {
            background = Estilo.fundoEntrada(this@JogosActivity)
            addView(cruz, FrameLayout.LayoutParams(-1, -1))
        })
        getSystemService(InputManager::class.java)?.registerInputDeviceListener(ouvinteControles, ui)
        turma = TurmaDiscordTv.guardado(this)
        retroUltima = RetroLibraryTv.ultimaVez(this)
        montar()
        lerControles()
        // A leitura de antes (cresce com os jogos do pen drive: centenas de linhas para separar) vem fora da thread da
        // tela (caça 03/12/2026) e entra assim que chega, se a leitura nova pelo shell ainda não chegou.
        val app = applicationContext
        Fundo.rodar("jogos-guardados") {
            val guardada = RetroLibraryTv.guardada(app)
            if (guardada.isNotEmpty()) runOnUiThread {
                if (isDestroyed || retroRelido) return@runOnUiThread
                retro = guardada; montar()
            }
            // Lista da rede de antes: aparece já, sem tocar na rede (a varredura nova vem abaixo e troca).
            val daRede = RetroLibraryRede.guardada(app)
            if (daRede.isNotEmpty()) runOnUiThread {
                if (isDestroyed || retroRedeRelida) return@runOnUiThread
                retroRede = daRede; montar()
            }
        }
        // Varredura das contas "Na rede": separada da leitura do pen para uma conta lenta não atrasar o pen. Só troca a
        // lista (e remonta a tela) se mudou; conta fora do ar mantém a lista guardada (ver RetroLibraryRede.ler).
        Fundo.rodar("jogos-rede") {
            val lidos = RetroLibraryRede.ler(app)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                retroRedeRelida = true
                if (lidos.map { it.caminho } != retroRede.map { it.caminho }) { retroRede = lidos; montar() }
            }
        }
        cruz.requestFocus()
        testarRede()
    }

    override fun onResume() {
        super.onResume()
        carregar()   // ao voltar de um jogo ou da Play Store: a ordem mudou ou um app foi instalado
        ui.removeCallbacks(repetirTurma)
        repetirTurma.run()
    }

    override fun onPause() {
        ui.removeCallbacks(repetirTurma)   // tela fechada não fala com o Discord
        super.onPause()
    }

    override fun onDestroy() {
        getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(ouvinteControles)
        esperandoPc = false
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    internal fun carregar() {
        val ja = visuais.keys.toSet()
        Fundo.rodar("jogos") {
            val ctx = applicationContext
            val lista = JogosTv.listar(ctx)
            val u = Uso.ultimoUso(ctx)
            val porPacote = lista.associateBy { it.pacote }
            val ordenada = Jogos.ordenarPorUso(lista.map { it.pacote }, u).mapNotNull { porPacote[it] }
            // Mostra a lista já (com as iniciais) e depois os ícones e a semana: tudo junto deixava "Carregando…" ~10 s
            // na Sala (teste 100%, 23/11/2026).
            if (!carregou) runOnUiThread {
                if (isDestroyed || carregou) return@runOnUiThread
                uso = u; jogos = ordenada; carregou = true
                escolhido = reescolhido(ordenada)
                // "Carregando…" não pega foco, então a tela abria com o foco na fileira de baixo ("No sofá") e ficava lá
                // com a lista já pronta (fotos com dados, 28/11/2026). Ninguém mexeu ainda: o foco volta à 1ª fileira.
                if (!teclou) montar(P_JOGOS to (ordenada.firstOrNull()?.pacote))
                else montar()
            }
            val tempos = Uso.tempoNaFrente(ctx).filterKeys { it in porPacote }
            val sem = Semana(tempos.values.sum(), tempos.maxByOrNull { it.value }?.key?.let { porPacote[it]?.nome })
            // Ícones só dos que ainda não foram lidos nesta tela (voltar de um jogo não relê nada).
            val novos = HashMap<String, Visual>()
            for (j in lista) if (j.pacote !in ja) novos[j.pacote] = lerVisual(j.pacote)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                visuais.putAll(novos); uso = u; jogos = ordenada; semana = sem; carregou = true
                escolhido = reescolhido(ordenada)   // a 1ª prateleira abre no jogado por último
                montar()
            }
            // O pen drive pode ter mudado (trocado, jogo novo pelo painel): relê pelo shell (~1 s na Sala com 308 jogos).
            val lidos = RetroLibraryTv.ler(ctx) ?: return@rodar   // sem shell: fica a leitura guardada
            val ultima = RetroLibraryTv.ultimaVez(ctx)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                retroUltima = ultima; retroRelido = true
                if (lidos.map { it.caminho } != retro.map { it.caminho }) { retro = lidos; montar() } else retro = lidos
            }
        }
    }

    /** O escolhido que continua instalado (com os dados novos dele), ou o 1º da lista nova. */
    private fun reescolhido(lista: List<JogosTv.App>): JogosTv.App? =
        Jogos.reescolher(escolhido?.pacote, lista.map { it.pacote })?.let { p -> lista.first { it.pacote == p } }

    private fun lerVisual(pacote: String): Visual {
        val icone = runCatching { Images.systemIcon("JogosActivity", packageManager, pacote) }.getOrNull() ?: OnDemandTv.icon(this, pacote)
        val cor = icone?.let { runCatching { CapaFoco.corDoIcone(it)[0] }.getOrNull() } ?: COR_JOGAR
        return Visual(icone, cor)
    }

    // ================================================================ a cruz

    /** Refaz as prateleiras e o cartão (a cruz guarda o item escolhido de cada uma e só redesenha o que mudou). */
    internal fun montar(focar: Pair<String, String?>? = null) {
        if (!::cruz.isInitialized || isDestroyed) return
        val prats = listOf(prateleiraJogos()) + prateleirasRetro() + listOfNotNull(prateleiraSofa(), prateleiraTurma(), prateleiraOpcoes())
        val foco = focoPacote?.let { P_JOGOS to it } ?: focar
        focoPacote = null
        cruz.definir(prats, foco)
        cruz.tocando(cartaoSemana())
    }

    /** A lista real já chegou? Antes disso a 1ª prateleira mostra "Carregando…" (estudo global 20/11): montar com a lista
     *  vazia mostrava "Para começar" e trocava para "Jogados por último" na cara da pessoa. */
    internal var carregou = false

    // As prateleiras, o cartão "Esta semana" e os textos deles (rede, grupo e tempo jogado): JogosShelves.kt.

    internal fun parear() {
        if (!JogosTv.abrirPareamento(this)) AvisoTv.rapido(this, getString(R.string.jogos_parear), getString(R.string.jogos_parear_falhou))
    }

    /** OK na sala de voz: o QR grande, para o celular ler de longe. */
    internal fun mostrarQrGrande(sala: TurmaDiscord.Sala, servidor: String) {
        val corpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ImageView(this@JogosActivity).apply {
                setImageBitmap(QrCodigo.bitmap(TurmaDiscord.linkSala(servidor, sala.id), dp(240)))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // o QR é para a câmera; o texto abaixo explica
                background = Estilo.fundo(this@JogosActivity, 0xFFFFFFFF.toInt(), 12)
                setPaddingRelative(dp(10), dp(10), dp(10), dp(10))
            }, LinearLayout.LayoutParams(dp(240), dp(240)))
            addView(Estilo.texto(this@JogosActivity, Estilo.Papel.CORPO, getString(R.string.turma_qr_dica)).apply { textSize = 18f; gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E2) })
        }
        CaixaTv(this).setTitle(getString(R.string.turma_na_voz) + " · " + sala.nome).setView(corpo)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    internal fun testarRede(avisar: Boolean = false) {
        rede = null
        montar()
        Fundo.rodar("jogos-rede") {
            val m = JogosTv.medirRede(applicationContext)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                rede = m; montar()
                if (avisar) AvisoTv.rapido(this, getString(R.string.jogos_testar_rede), textoRede(m))
            }
        }
    }

    internal fun nomeGrupo(g: Jogos.Grupo) = getString(when (g) {
        Jogos.Grupo.NUVEM -> R.string.jogos_grupo_nuvem
        Jogos.Grupo.PC -> R.string.jogos_grupo_pc
        Jogos.Grupo.RETRO -> R.string.jogos_grupo_retro
        Jogos.Grupo.TV -> R.string.jogos_grupo_tv
    })

    internal fun juntar(nomes: List<String>): String = when (nomes.size) {
        0 -> ""
        1 -> nomes[0]
        2 -> getString(R.string.turma_dois, nomes[0], nomes[1])
        else -> getString(R.string.turma_e_mais, nomes[0], nomes.size - 1)
    }

    /** Hora (ms) de cada sinal do analógico durante o "teste do controle"; null = teste desligado. */
    internal var sinaisTeste: ArrayList<Long>? = null

    // Ações (abrir, menus do jogo, loja e teste do controle): JogosActions.kt.

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        // O Android junta vários sinais num MotionEvent: o histórico guarda a hora de cada um.
        sinaisTeste?.let { t ->
            if (ev.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
                for (h in 0 until ev.historySize) t += ev.getHistoricalEventTime(h)
                t += ev.eventTime
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) teclou = true
        // Voltar durante a cópia de um jogo cancela a cópia (e fica na tela); só o 2º Voltar sai.
        if (retroCopiando && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) { retroCancelar = true; AvisoTv.rapido(this, getString(R.string.retro_titulo), getString(R.string.retro_cancelando), segundos = 3) }
            return true
        }
        // Botão Y/△ do controle de videogame em cima de um jogo = o mesmo que segurar OK (escolher o grupo).
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_Y && event.action == KeyEvent.ACTION_UP) {
            val p = cruz.itemAtual()?.id
            jogos.firstOrNull { it.pacote == p }?.let { escolherGrupo(it); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        /** Última leitura de controles (vale enquanto o processo vive): a tela reaberta já nasce com ela. */
        @Volatile private var ultimosControles: List<JogosTv.Controle>? = null
        internal const val P_JOGOS = "jogos"
        internal const val P_SOFA = "sofa"
        internal const val P_TURMA = "turma"
        internal const val P_OPCOES = "opcoes"
        /** O quadro sem foto (grafite): o violeta do Jogar saiu com o padrão único (27/11/2026, só a paleta). */
        internal const val COR_JOGAR = Estilo.GRAFITE_QUADRO
        // Avatares: tons claros, nenhum rosado (o dono detesta rosa).
    }
}
