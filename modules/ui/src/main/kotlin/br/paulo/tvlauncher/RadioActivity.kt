package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.cast.CastPlan
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.network.CastFlow
import br.paulo.tvlauncher.network.CastToTv
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.AtrasoRadio
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.GloboLogica
import br.paulo.tvlauncher.listen.GloboRadiosView
import br.paulo.tvlauncher.listen.PodcastPlayerLogic
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.listen.SleepNoise
import br.paulo.tvlauncher.settings.Fontes
import br.paulo.tvlauncher.weather.Localizacao

/**
 * Tela "Rádio" (ideia 87, 14/11/2026; redesenhada 18/11/2026 no padrão da cruz da HOME, dono: "a tela de rádio está BEM
 * ruim"). Antes era uma lista de Configurações com 60 linhas; agora é uma cruz ([CruzOuvir]): ◀ ▶ trocam a prateleira,
 * ▲ ▼ andam nas rádios, OK toca, OK segurado guarda/tira das favoritas. Prateleiras, na ordem:
 *  - Tocando (só com som): Pausar/Continuar, Favoritar, Parar e "Ao sair da tela" (continua tocando ou para);
 *  - Resultado da última busca, gênero ou país (some ao sair da tela);
 *  - Favoritas (as teclas 1 a 9 do controle tocam direto, e a linha de baixo diz qual), Recentes;
 *  - Perto de você (100 km da TV), Mais ouvidas no país da TV, Gêneros, Países, Buscar pelo nome.
 * Cada rádio mostra o logo do catálogo (ou as iniciais sobre a cor dela), e o canto de cima à direita mostra a que está
 * tocando com a música do momento (metadados ICY, quando a rádio manda). Sem tecla por [ESCURECER_MS] tocando, a tela
 * escurece (o som segue); qualquer tecla acende. Catálogo e espelhos: [Radios].
 *
 * Quem toca é o [OuvirServico] (17/11/2026): sair da tela NÃO para o som, a não ser que o dono escolha o jeito antigo.
 *
 * Sons para dormir (01/12/2026, [SleepNoise]): prateleira com ruído branco, rosa e marrom feitos na própria TV; OK abre o
 * timer (até a noite da casa acabar, 15/30/60/90 min, sem timer). À noite ela é a primeira prateleira. Tocando, a
 * prateleira Tocando troca para Pausar, Som (timer), Descansar a tela e Parar.
 */
class RadioActivity : Activity() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt). */
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))
    companion object {
        private const val ESCURECER_MS = 3 * 60_000L
        /** Elevação 3.11: aberta pela busca da HOME já procurando este nome. */
        const val EXTRA_BUSCA = TvScreens.SEARCH_EXTRA
        internal const val PREFS = "ouvir"   // no backup completo (BackupCompleto.PREFS_EXTRAS)
        internal const val CHAVE_CONTINUAR = "continuar_fora"
        /** A última cor e o último timer do ruído para dormir (a lista do timer abre neles). */
        internal const val CHAVE_RUIDO_MIN = "ruido_min"
        /** Sair da tela deixa o som tocando? Padrão sim. Prefs lidas só no ":player". */
        fun continuarFora(ctx: android.content.Context) =
            ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(CHAVE_CONTINUAR, true)

        /**
         * O que a tela mostra do som: [0] = o que conta como mexer no som (rádio, ruído, pausa, voltar 30 s), seguido da
         * música (ICY) e dos minutos que faltam no timer do ruído, que só redesenham. Pura (RadioEscuroTest).
         */
        fun chaveTela(radio: String?, musica: String, pausado: Boolean, podeVoltar: Boolean, atrasoPasso: Int,
                      ruido: Any?, minutosRuido: Int?): List<Any?> =
            listOf(listOf(radio, pausado, podeVoltar, atrasoPasso, ruido), musica, minutosRuido)

        /**
         * A mudança de som recomeça a contagem do véu escuro ([ESCURECER_MS])? Só quando o som mudou de fato (caça r31):
         * o timer do ruído para dormir publica a cada minuto e a rádio a cada música nova; se isso recomeçasse a contagem
         * de 3 min, o véu nunca entrava e a tela ficava acesa a noite toda.
         */
        fun reiniciaEscuro(antes: List<Any?>?, agora: List<Any?>): Boolean = antes?.firstOrNull() != agora.firstOrNull()

        /** Cores das rádios sem logo (as iniciais ficam sobre uma delas, sempre a mesma para a mesma rádio). */
        fun corDe(chave: String): Int = Estilo.corCapa(chave)   // só a paleta (27/11/2026)
    }

    private val ui = Handler(Looper.getMainLooper())
    internal lateinit var cruz: CruzOuvir
    private lateinit var veu: LinearLayout
    private lateinit var veuCapa: CapaOuvir
    private lateinit var veuNome: TextView
    private lateinit var veuMusica: TextView
    internal val tocando: Radios.Radio? get() = OuvirServico.instancia?.radio
    /** O ruído para dormir tocando (ou pausado), ou null. */
    internal val ruido: SleepNoise.Cor? get() = OuvirServico.instancia?.ruido
    /** Algum som nosso nesta tela (rádio ou ruído). */
    private val algoTocando: Boolean get() = tocando != null || ruido != null
    /** Saindo pelo "Descansar a tela" (o onStop não para o ruído no jeito antigo). */
    internal var descansando = false
    /** O que a tela mostrou por último (id, música, pausado): só refaz quando muda. */
    private var visto: List<Any?>? = null   // [chaveTela]
    private val mudou: () -> Unit = { aoMudarSom() }
    internal var favoritas: List<Radios.Radio> = emptyList()
    internal var recentes: List<Radios.Radio> = emptyList()
    internal var perto: List<Radios.Radio>? = null
    internal var doPais: List<Radios.Radio>? = null
    internal var paises: List<Triple<String, String, Int>>? = null
    internal var carregando = true
    internal var resultado: Pair<String, List<Radios.Radio>>? = null
    internal val pais: String by lazy { CountryNames.locale(this).country.uppercase().takeIf { it.length == 2 } ?: "" }
    private val escurecer = Runnable { if (OuvirServico.instancia?.tocando == true) veuLigado(true) }

    /**
     * O véu cobre a tela; a cruz por baixo some junto (debug 20/11/2026): ela seguia desenhando o ícone "Tocando" a
     * 30 quadros por segundo debaixo do preto, no Chromecast, a noite toda. Ao acender, o foco volta para ela.
     */
    private fun veuLigado(ligado: Boolean) {
        if ((veu.visibility == View.VISIBLE) == ligado) return
        veu.visibility = if (ligado) View.VISIBLE else View.GONE
        cruz.visibility = if (ligado) View.INVISIBLE else View.VISIBLE
        if (!ligado) cruz.requestFocus()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        val fonte = Fontes.nunito(this, 500)
        val forte = Fontes.nunito(this, 800)
        cruz = CruzOuvir(this, fonte, forte).apply {
            definirTitulo(getString(R.string.ra_coluna))
            definirDicas(getString(R.string.grv_dica_ok) to getString(R.string.ra_dica_ouvir),
                getString(R.string.grv_dica_segurar) to getString(R.string.ra_dica_favoritar),
                "▶❙❙" to getString(R.string.ra_pausar))
            aoSom = { s -> if (OuvirServico.instancia?.tocando != true) SonsCruz.tocar(this@RadioActivity, s, CruzLogica.Categoria.OUVIR) }
        }
        // Véu da tela escura: quase preto, só a capa, o nome e a música, para o quarto ficar escuro com o rádio ligado.
        veuCapa = CapaOuvir(this, 18f).apply { fonte(forte); alpha = 0.5f }
        veuNome = Estilo.texto(this, Estilo.Papel.TITULO, "").apply { textSize = 34f; gravity = Gravity.CENTER; alpha = 0.55f }
        veuMusica = Estilo.texto(this, Estilo.Papel.CORPO, "").apply { textSize = 22f; gravity = Gravity.CENTER; alpha = 0.45f }
        veu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(240, 0, 0, 0)); visibility = View.GONE
            addView(veuCapa, LinearLayout.LayoutParams(Estilo.dp(this@RadioActivity, 120), Estilo.dp(this@RadioActivity, 120)))
            addView(veuNome, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Estilo.dp(this@RadioActivity, 20) })
            addView(veuMusica, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Estilo.dp(this@RadioActivity, 12) })
        }
        setContentView(FrameLayout(this).apply {
            background = Estilo.fundoEntrada(this@RadioActivity)
            addView(cruz, FrameLayout.LayoutParams(-1, -1))
            addView(veu, FrameLayout.LayoutParams(-1, -1))
            // A Ilha no Ouvir (03/12/2026): no véu escuro do rádio, a hora e os avisos da casa (campainha, jogo...) no
            // alto, apagados como o resto do véu; a rádio que toca não se repete ali (PlayerIsland.filaDoPlayer).
            addView(br.paulo.tvlauncher.player.PlayerIsland(this@RadioActivity).also { it.brilho = 0.55f; it.seguir(veu) }.view,
                FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = Estilo.dp(this@RadioActivity, Estilo.MARGEM_VERTICAL)
                })
        })
        montar(focarInicio = true)
        cruz.requestFocus()
        carregarListas()
        intent.getStringExtra(EXTRA_BUSCA)?.trim()?.takeIf { it.length >= 2 }?.let { t ->
            buscar(getString(R.string.ra_resultado, t)) { Radios.urlNome(it, t) }
        }
    }

    private var jaRetomou = false

    override fun onResume() {
        super.onResume()
        // 1ª vez: o onCreate já pediu as listas (carregarListas) e monta ao receber; ler de novo agora só remontaria a cruz com as
        // mesmas listas ainda vazias (abertura a frio, 16/12/2026).
        if (!jaRetomou) { jaRetomou = true; return }
        // Favoritas podem ter mudado pelo painel (rádio colada) e recentes pelo serviço, com a tela atrás.
        val app = applicationContext
        Fundo.rodar("radios") {
            val f = Radios.favoritas(app); val r = Radios.recentes(app)
            runOnUiThread { if (!isDestroyed && (f != favoritas || r != recentes)) { favoritas = f; recentes = r; montar() } }
        }
    }

    override fun onStart() {
        super.onStart()
        descansando = false
        OuvirServico.ouvir(mudou)
        aoMudarSom()   // pode ter mudado com a tela atrás (pausado pela HOME, parado pelo protetor)
    }

    override fun onStop() {
        super.onStop()
        OuvirServico.esquecer(mudou)
        if (!::veu.isInitialized) return   // fechada pela atualização no onCreate
        ui.removeCallbacks(escurecer)
        veuLigado(false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        resultado = null   // a busca não volta na próxima vez (a tela abre limpa)
        // O jeito antigo, para quem escolheu: sair da tela para o som. Tela que só apagou também conta (o serviço já para).
        // "Descansar a tela" do ruído para dormir sai desta tela de propósito: o som segue mesmo no jeito antigo.
        val descansou = descansando && ruido != null
        descansando = false
        // Só o som desta tela (rádio ou ruído): o podcast que tocava antes de abrir a Rádio só para olhar segue (r27 listen-8).
        val s = OuvirServico.instancia
        if (!continuarFora(this) && !descansou && s != null && (s.radio != null || s.ruido != null)) s.parar()
    }

    override fun onDestroy() { ui.removeCallbacksAndMessages(null); OuvirServico.esquecer(mudou); super.onDestroy() }

    /** O serviço mudou (tocou, pausou, música nova, parou): véu, tela acesa, o cartão e a prateleira Tocando. */
    private fun aoMudarSom() {
        if (isDestroyed || !::veu.isInitialized) return
        val s = OuvirServico.instancia
        val r = s?.radio
        veuNome.text = r?.nome.orEmpty(); veuMusica.text = s?.musica.orEmpty()
        r?.let { veuCapa.cor = corDe(it.id); veuCapa.monograma = CapaOuvir.iniciais(it.nome); veuCapa.carregar(it.logo) }
        val rc = s?.ruido
        if (rc != null && s != null) {
            veuNome.text = nomeRuido(rc); veuMusica.text = faltaRuido(s)
            veuCapa.cor = corRuido(rc); veuCapa.monograma = ""; veuCapa.carregar("")
        }
        // Tela acesa só com o som saindo E esta tela na frente; fora dela, o protetor de tela entra normalmente.
        if (s?.tocando == true) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (r == null && rc == null) { ui.removeCallbacks(escurecer); veuLigado(false) }
        globoVista?.let { it.aoMirar(it.mira) }
        // + voltar 30 s: o botão aparece quando a gravação começa, e o "−0:30" muda ao voltar/ir ao vivo.
        val agora = chaveTela(r?.id, s?.musica.orEmpty(), s?.pausado == true, s?.podeVoltar == true, (s?.atrasoS ?: 0) / AtrasoRadio.PASSO_S,
            rc, s?.dormirAte?.let { SleepNoise.minutosRestantes(it, android.os.SystemClock.elapsedRealtime()) })
        if (agora != visto) {
            // Começou a tocar (OK numa rádio): o foco fica onde está; o cartão de cima à direita já mostra o que toca.
            val reinicia = reiniciaEscuro(visto, agora)
            // 1ª leitura (onStart logo após o onCreate): o montar() do onCreate já leu o estado do serviço; montar de novo
            // aqui, antes do 1º quadro, só repetia o trabalho (abertura a frio, 16/12/2026).
            val primeira = visto == null
            visto = agora
            if (!primeira) montar()
            if (reinicia) mexeu()
        }
    }

    /** Já apertou alguma tecla aqui: a entrada não muda mais sozinha quando as listas chegam. */
    private var mexeuNaLista = false

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) {
            mexeuNaLista = true
            mexeu()
            if (veu.visibility == View.VISIBLE) { veuLigado(false); return true }   // 1ª tecla só acende a tela
            val n = e.keyCode - KeyEvent.KEYCODE_1
            // Segurado: só a 1ª conta (a repetição pausava e voltava a rádio sem parar; caça 02/12/2026).
            if (n in 0..8) { if (e.repeatCount == 0) favoritas.getOrNull(n)?.let { tocar(it) }; return true }
            when (e.keyCode) {
                // ⏯ do controle: pausa/continua daqui também (a sessão de mídia já faz isso fora da tela)
                // ▶ e ⏸ separados (controle da LG pelo HDMI) fazem o que dizem; só ⏯ alterna (debug 20/11/2026).
                KeyEvent.KEYCODE_MEDIA_PLAY -> if (algoTocando) { if (e.repeatCount == 0) OuvirServico.instancia?.continuar(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> if (algoTocando) { if (e.repeatCount == 0) OuvirServico.instancia?.pausar(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (algoTocando) { if (e.repeatCount == 0) OuvirServico.instancia?.alternar(); return true }
                // ⏪ volta 30 s no ao vivo; ⏩ volta ao ao vivo ([AtrasoRadio]).
                KeyEvent.KEYCODE_MEDIA_REWIND -> if (tocando != null) { if (e.repeatCount == 0) OuvirServico.instancia?.voltarRadio(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (tocando != null) { if (e.repeatCount == 0) OuvirServico.instancia?.aoVivo(); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    internal fun mexeu() {
        ui.removeCallbacks(escurecer)
        if (algoTocando) ui.postDelayed(escurecer, ESCURECER_MS)
    }

    // ---------------------------------------------------------------- dados

    private fun carregarListas() {
        val app = applicationContext
        Fundo.rodar("radios") {
            val fav = Radios.favoritas(app); val rec = Radios.recentes(app)
            // A 1ª montagem (onCreate) roda com as listas ainda vazias e escolhia a prateleira errada (Sala, 18/11/2026: abria em
            // "Nenhuma favorita ainda" com 2 rádios em Recentes). Com as listas lidas, a entrada é escolhida de novo.
            runOnUiThread { if (!isDestroyed) { favoritas = fav; recentes = rec; montar(focarInicio = !mexeuNaLista) } }
            val ponto = runCatching { Localizacao.atual(app) { null } }.getOrNull()   // sem rede extra: só o que a TV já sabe
            val p = ponto?.let { pt -> Radios.estacoes(Radios.pedir { Radios.urlPerto(it, pt.lat, pt.lon, 30) }) }
            val d = if (pais.isNotEmpty()) Radios.estacoes(Radios.pedir { Radios.urlPais(it, pais) }) else
                Radios.estacoes(Radios.pedir { "https://$it/json/stations/topclick/${Radios.LIMITE}?hidebroken=true" })
            val ps = Radios.paises(Radios.pedir { Radios.urlPaises(it) }).take(60)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                perto = p; doPais = d; paises = ps; carregando = false
                montar()
            }
        }
    }

    internal fun buscar(titulo: String, montarUrl: (String) -> String) {
        val app = applicationContext
        val pedida = titulo to emptyList<Radios.Radio>()
        resultado = pedida
        montar(focar = "res" to null)
        Fundo.rodar("radios") {
            val r = Radios.estacoes(Radios.pedir(montarUrl))
            runOnUiThread {
                // A pessoa já buscou outra coisa (a resposta velha entrava por cima da nova) ou saiu da tela (onStop limpa a busca).
                if (isDestroyed || resultado !== pedida) return@runOnUiThread
                resultado = titulo to r
                montar(focar = "res" to null)
                if (r.isEmpty()) AvisoTv.rapido(app, titulo, getString(R.string.ra_nada), 5)
            }
        }
    }

    // ---------------------------------------------------------------- tela

    /** "Voz clara · dorme em 20 min", ou a explicação do menu quando nada está ligado. */
    internal fun somDetalhe(s: OuvirServico): String {
        val m = PodcastPlayerLogic.minutosParaDormir(s.dormirAte, android.os.SystemClock.elapsedRealtime())
        return listOfNotNull(getString(R.string.som_voz_clara).takeIf { OuvirServico.vozClara(this) },
            m.takeIf { it > 0 }?.let { getString(R.string.pl_dorme_em, it) }).joinToString(" · ").ifEmpty { getString(R.string.som_det_radio) }
    }

    /** Rádios parecidas com a que toca (id da que toca → lista; vazia = carregando). */
    internal var parecidas: Pair<String, List<Radios.Radio>>? = null

    /** Busca as parecidas no Radio Browser: os 2 primeiros gêneros, no país da rádio e no mundo, e ordena por afinidade. */
    internal fun carregarParecidas(r: Radios.Radio) {
        val tags = Radios.tagsDe(r).take(2)
        if (tags.isEmpty()) { parecidas = r.id to emptyList(); return }
        parecidas = r.id to emptyList()
        Fundo.rodar("radios-parecidas") {
            val todas = tags.flatMap { t ->
                (if (r.pais.length == 2) Radios.estacoes(Radios.pedir { Radios.urlGenero(it, t, r.pais, 40) }) else emptyList()) +
                    Radios.estacoes(Radios.pedir { Radios.urlGenero(it, t, null, 40) })
            }
            val l = Radios.parecidas(r, todas)
            runOnUiThread {
                if (isDestroyed || tocando?.id != r.id) return@runOnUiThread
                parecidas = r.id to l
                if (l.isNotEmpty()) montar()
            }
        }
    }

    // ---------------------------------------------------------------- sons para dormir (01/12/2026, SleepNoise)
    // Prateleiras, timer e descansar a tela: RadioSleepNoise.kt. A cor de cada ruído fica aqui.

    /** O quadro de cada cor: grafite claro, âmbar quente (nunca rosa) e sépia; o ícone da lua por cima. */
    internal fun corRuido(c: SleepNoise.Cor): Int = when (c) {
        SleepNoise.Cor.BRANCO -> 0xFF8E8A84.toInt()
        SleepNoise.Cor.ROSA -> 0xFFB7793A.toInt()
        SleepNoise.Cor.MARROM -> 0xFF6E4E35.toInt()
    }

    internal fun pedirNome() {
        val campo = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT; isSingleLine = true; textSize = 20f }
        val moldura = FrameLayout(this).apply { setPaddingRelative(Estilo.dp(this@RadioActivity, 20), Estilo.dp(this@RadioActivity, 8), Estilo.dp(this@RadioActivity, 20), 0); addView(campo) }
        val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(getString(R.string.ra_buscar)).setView(moldura)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val t = campo.text.toString().trim()
                if (t.length >= 2) buscar(getString(R.string.ra_resultado, t)) { Radios.urlNome(it, t) }
            }
            .setNegativeButton(android.R.string.cancel, null).create()
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }

    internal fun favoritar(r: Radios.Radio) {
        val app = applicationContext
        val era = favoritas.any { it.id == r.id }
        Fundo.rodar("radios") {
            val f = Radios.editarFavoritas(app) { Radios.alternar(it, r) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                favoritas = f; montar()
                AvisoTv.rapido(app, r.nome, getString(if (era) R.string.ra_desfavoritada else R.string.ra_favoritada), 3)
            }
        }
    }

    // ---------------------------------------------------------------- som (quem toca é o OuvirServico)

    // ---------------------------------------------------------------- globo (21/11/2026)

    internal var globo: FrameLayout? = null
    /** O globo aberto: o som mudou (tocou, pausou, parou) e a linha da rádio na mira se reescreve. */
    private var globoVista: GloboRadiosView? = null

    /** Abre o globo das rádios ([GloboRadiosView]) por cima da tela: busca as ~1.500 mais ouvidas com lugar no mapa. */
    internal fun abrirGlobo() {
        if (globo != null) return
        AvisoTv.rapido(this, getString(R.string.ra_globo), getString(R.string.ra_carregando), 3)
        Fundo.rodar("radios-globo") {
            val l = Radios.estacoes(Radios.pedir { Radios.urlGlobo(it) }).filter { !it.lat.isNaN() }
            runOnUiThread {
                if (isDestroyed || globo != null) return@runOnUiThread
                if (l.isEmpty()) { AvisoTv.rapido(this, getString(R.string.ra_globo), getString(R.string.ra_nada), 5); return@runOnUiThread }
                mostrarGlobo(l)
            }
        }
    }

    private fun mostrarGlobo(l: List<Radios.Radio>) {
        val raiz = FrameLayout(this)
        val nome = TextView(this).apply {
            setTextColor(Estilo.TEXTO); textSize = 30f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val sub = TextView(this).apply { setTextColor(Estilo.TEXTO_2); textSize = 20f; gravity = Gravity.CENTER; maxLines = 1 }
        val dica = TextView(this).apply { setTextColor(0x99FFFFFF.toInt()); textSize = 18f; gravity = Gravity.CENTER; visibility = View.GONE }   // Paulo, 26/11/2026: dicas de teclas saem
        val v = GloboRadiosView(this, l, GloboLogica.centroDoPais(l, pais), aoTocar = { r -> tocar(r) }, aoFechar = { fecharGlobo() })
        v.aoMirar = { r ->
            nome.text = r?.nome ?: getString(R.string.ra_globo_mar)
            // A rádio carregada pausada diz "Pausado", como o item dela na lista (caça 03/12/2026: dizia "Tocando agora").
            val estado = r?.takeIf { tocando?.id == it.id }?.let {
                if (OuvirServico.instancia?.pausado == true) getString(R.string.ouv_pausado) else "● " + getString(R.string.ouv_tocando_agora)
            }
            sub.text = r?.let { CruzLogica.linhas(estado, detalhe(it), RadioGeneros.linha(this, it)) }.orEmpty()
        }
        raiz.addView(v, FrameLayout.LayoutParams(-1, -1))
        val baixo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nome); addView(sub); addView(dica, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@RadioActivity, 10) })
        }
        raiz.addView(baixo, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            val m = Estilo.dp(this@RadioActivity, 48); setMargins(m, 0, m, Estilo.dp(this@RadioActivity, 24))
        })
        (window.decorView.findViewById<android.view.ViewGroup>(android.R.id.content)).addView(raiz, FrameLayout.LayoutParams(-1, -1))
        globo = raiz; globoVista = v
        raiz.alpha = 0f; raiz.animate().alpha(1f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).start()
        v.requestFocus()
    }

    private fun fecharGlobo() {
        val g = globo ?: return
        globo = null; globoVista = null
        (g.parent as? android.view.ViewGroup)?.removeView(g)
        montar()
    }

    internal fun transmitirRadio(r: Radios.Radio) {
        val aviso = { t: String -> AvisoTv.rapido(applicationContext, r.nome, t, 6) }
        val aqui = { OuvirServico.instancia?.takeIf { !it.pausado }?.alternar(); Unit }   // silencia aqui (e só se estava tocando)
        val volta = { OuvirServico.instancia?.takeIf { it.pausado }?.alternar(); Unit }
        if (CastToTv.transmitindo) { CastFlow.parar(this, aviso, volta); montar(); return }
        val plano = CastPlan.of(r.url, live = true, title = r.nome, imageUrl = r.logo.takeIf { it.startsWith("https://") }, audio = true, codec = r.codec)
        if (plano !is CastPlan.Result.Ok) { aviso(getString(R.string.cast_nao_da)); return }
        CastFlow.transmitir(this, plano.job, aviso, aqui, volta)
    }

    internal fun tocar(r: Radios.Radio) {
        if (tocando?.id == r.id) { OuvirServico.instancia?.alternar(); return }
        OuvirServico.tocarRadio(this, r)
        veuNome.text = r.nome; veuMusica.text = ""
        // A recente nova entra na lista já (o serviço grava o arquivo; a tela não espera ele).
        recentes = Radios.comRecente(recentes, r)
        mexeu()
    }
}
