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
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.listen.MenuSom
import br.paulo.tvlauncher.listen.PodcastPlayerLogic
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.listen.SleepNoise
import br.paulo.tvlauncher.alarm.NightVolume
import br.paulo.tvlauncher.alarm.NoiteCasa
import br.paulo.tvlauncher.settings.Fontes
import br.paulo.tvlauncher.weather.Localizacao
import java.util.Locale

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
        private const val PREFS = "ouvir"   // no backup completo (BackupCompleto.PREFS_EXTRAS)
        private const val CHAVE_CONTINUAR = "continuar_fora"
        /** A última cor e o último timer do ruído para dormir (a lista do timer abre neles). */
        private const val CHAVE_RUIDO_COR = "ruido_cor"
        private const val CHAVE_RUIDO_MIN = "ruido_min"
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
    private lateinit var cruz: CruzOuvir
    private lateinit var veu: LinearLayout
    private lateinit var veuCapa: CapaOuvir
    private lateinit var veuNome: TextView
    private lateinit var veuMusica: TextView
    private val tocando: Radios.Radio? get() = OuvirServico.instancia?.radio
    /** O ruído para dormir tocando (ou pausado), ou null. */
    private val ruido: SleepNoise.Cor? get() = OuvirServico.instancia?.ruido
    /** Algum som nosso nesta tela (rádio ou ruído). */
    private val algoTocando: Boolean get() = tocando != null || ruido != null
    /** Saindo pelo "Descansar a tela" (o onStop não para o ruído no jeito antigo). */
    private var descansando = false
    /** O que a tela mostrou por último (id, música, pausado): só refaz quando muda. */
    private var visto: List<Any?>? = null   // [chaveTela]
    private val mudou: () -> Unit = { aoMudarSom() }
    private var favoritas: List<Radios.Radio> = emptyList()
    private var recentes: List<Radios.Radio> = emptyList()
    private var perto: List<Radios.Radio>? = null
    private var doPais: List<Radios.Radio>? = null
    private var paises: List<Triple<String, String, Int>>? = null
    private var carregando = true
    private var resultado: Pair<String, List<Radios.Radio>>? = null
    private val pais: String = Locale.getDefault().country.uppercase().takeIf { it.length == 2 } ?: ""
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

    override fun onResume() {
        super.onResume()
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
            visto = agora
            montar()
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

    private fun mexeu() {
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

    private fun buscar(titulo: String, montarUrl: (String) -> String) {
        val app = applicationContext
        resultado = titulo to emptyList()
        montar(focar = "res" to null)
        Fundo.rodar("radios") {
            val r = Radios.estacoes(Radios.pedir(montarUrl))
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                resultado = titulo to r
                montar(focar = "res" to null)
                if (r.isEmpty()) AvisoTv.rapido(app, titulo, getString(R.string.ra_nada), 5)
            }
        }
    }

    // ---------------------------------------------------------------- tela

    /** "Voz clara · dorme em 20 min", ou a explicação do menu quando nada está ligado. */
    private fun somDetalhe(s: OuvirServico): String {
        val m = PodcastPlayerLogic.minutosParaDormir(s.dormirAte, android.os.SystemClock.elapsedRealtime())
        return listOfNotNull(getString(R.string.som_voz_clara).takeIf { OuvirServico.vozClara(this) },
            m.takeIf { it > 0 }?.let { getString(R.string.pl_dorme_em, it) }).joinToString(" · ").ifEmpty { getString(R.string.som_det_radio) }
    }

    /** Rádios parecidas com a que toca (id da que toca → lista; vazia = carregando). */
    private var parecidas: Pair<String, List<Radios.Radio>>? = null

    /** Busca as parecidas no Radio Browser: os 2 primeiros gêneros, no país da rádio e no mundo, e ordena por afinidade. */
    private fun carregarParecidas(r: Radios.Radio) {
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

    private fun montar(focar: Pair<String, String?>? = null, focarInicio: Boolean = false) {
        val l = ArrayList<CruzOuvir.Prateleira>()
        val s = OuvirServico.instancia
        val r = tocando
        if (r != null && parecidas?.first != r.id) carregarParecidas(r)
        if (r != null && s != null) {
            val fav = favoritas.any { it.id == r.id }
            l += CruzOuvir.Prateleira("tocando", getString(R.string.ouv_prat_tocando), IconeOuvir.Tipo.TOCANDO, listOf(
                CruzOuvir.Item("pausar", getString(if (s.pausado) R.string.ouv_continuar else R.string.ouv_pausar),
                    CruzLogica.linhas(r.nome, s.musica, detalhe(r)), if (s.pausado) IconeOuvir.Tipo.CONTINUAR else IconeOuvir.Tipo.PAUSAR,
                    abrir = { OuvirServico.instancia?.alternar() }),
                CruzOuvir.Item("favoritar", getString(if (fav) R.string.ouv_desfavoritar else R.string.ouv_favoritar),
                    // Sem "Tecla 2 do controle": dica de tecla saiu de tudo (Paulo, 26/11/2026); as teclas de número seguem funcionando.
                    if (fav) "" else getString(R.string.ouv_favoritar_det),
                    IconeOuvir.Tipo.FAVORITAS, abrir = { favoritar(r) }),
                // Voltar 30 s / Ao vivo (21/11/2026, [AtrasoRadio]): só quando a gravação paralela está de pé.
                *listOfNotNull(
                    CruzOuvir.Item("voltar30", getString(R.string.ra_voltar), if (s.atrasoS > 0) getString(R.string.ra_atras, tempo(s.atrasoS)) else getString(R.string.ra_voltar_det),
                        IconeOuvir.Tipo.VOLTAR, abrir = { OuvirServico.instancia?.voltarRadio() }).takeIf { s.podeVoltar },
                    CruzOuvir.Item("aovivo", getString(R.string.ra_ao_vivo), getString(R.string.ra_atras, tempo(s.atrasoS)),
                        IconeOuvir.Tipo.AVANCAR, abrir = { OuvirServico.instancia?.aoVivo() }).takeIf { s.atrasoS > 0 },
                ).toTypedArray(),
                // Som (21/11/2026): voz clara e timer para dormir, como no player de podcast ([MenuSom]).
                CruzOuvir.Item("som", getString(R.string.som_titulo), somDetalhe(s), IconeOuvir.Tipo.OPCOES,
                    abrir = { MenuSom.abrir(this) { montar() } }),
                // Transmitir para um Chromecast / TV da casa (03/12/2026): a rádio toca lá e aqui fica em silêncio.
                CruzOuvir.Item("transmitir", if (CastToTv.transmitindo) getString(R.string.cast_parar, CastToTv.destino?.name.orEmpty()) else getString(R.string.cast_menu),
                    r.nome, IconeOuvir.Tipo.REDE, abrir = { transmitirRadio(r) }),
                CruzOuvir.Item("parar", getString(R.string.ra_parar),
                    getString(if (continuarFora(this)) R.string.ra_parar_det else R.string.ra_parar_det_antigo), IconeOuvir.Tipo.PARAR,
                    abrir = { OuvirServico.instancia?.parar() }),
                CruzOuvir.Item("ao_sair", getString(R.string.ouv_ao_sair),
                    getString(if (continuarFora(this)) R.string.ouv_ao_sair_continua else R.string.ouv_ao_sair_para), IconeOuvir.Tipo.SAIR,
                    abrir = {
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(CHAVE_CONTINUAR, !continuarFora(this)).apply()
                        montar()
                    }),
            ))
        }
        val rc = s?.ruido
        if (rc != null && s != null) l += prateleiraTocandoRuido(s, rc)
        // Já tocou (21/11/2026): as músicas que esta rádio anunciou desde que começou a tocar, a mais nova primeiro.
        if (r != null && s != null) {
            val jt = s.tocadas(r.id)
            if (jt.isNotEmpty()) {
                val hora = android.text.format.DateFormat.getTimeFormat(this)
                l += CruzOuvir.Prateleira("ja_tocou", getString(R.string.ra_ja_tocou), IconeOuvir.Tipo.RECENTES, jt.mapIndexed { i, t ->
                    CruzOuvir.Item("jt:$i:${t.horaMs}", t.texto,
                        CruzLogica.linhas(if (i == 0 && !s.pausado) "● " + getString(R.string.ouv_tocando_agora) else null, hora.format(java.util.Date(t.horaMs))),
                        IconeOuvir.Tipo.RECENTES)
                })
            }
            parecidas?.takeIf { it.first == r.id && it.second.isNotEmpty() }?.let { (_, lista) ->
                l += CruzOuvir.Prateleira("parecidas", getString(R.string.ra_parecidas), IconeOuvir.Tipo.GENEROS, lista.map { itemRadio("par:", it) })
            }
        }
        resultado?.let { (titulo, lista) ->
            l += CruzOuvir.Prateleira("res", titulo, IconeOuvir.Tipo.BUSCAR,
                if (lista.isEmpty()) listOf(aviso("res:carregando", getString(R.string.ra_carregando), "", IconeOuvir.Tipo.BUSCAR))
                else lista.map { itemRadio("res:", it) })
        }
        // Sons para dormir: à noite, logo depois do que toca (a primeira coisa vista); de dia, depois das Recentes.
        val noite = naNoite()
        val dormir = prateleiraDormir(noite)
        if (noite) l.add(l.indexOfFirst { it.id == "tocando" } + 1, dormir)
        l += CruzOuvir.Prateleira("fav", getString(R.string.ra_favoritas), IconeOuvir.Tipo.FAVORITAS,
            if (favoritas.isEmpty()) listOf(aviso("fav:vazio", getString(R.string.ouv_sem_favoritas), "", IconeOuvir.Tipo.FAVORITAS))
            else favoritas.mapIndexed { i, x -> itemRadio("fav:", x, numero = if (i < 9) i + 1 else null) })
        l += CruzOuvir.Prateleira("rec", getString(R.string.ouv_recentes), IconeOuvir.Tipo.RECENTES,
            if (recentes.isEmpty()) listOf(aviso("rec:vazio", getString(R.string.ouv_sem_recentes), getString(R.string.ouv_sem_recentes_det), IconeOuvir.Tipo.RECENTES))
            else recentes.map { itemRadio("rec:", it) })
        if (!noite) l += dormir
        if (carregando) {
            l += CruzOuvir.Prateleira("perto", getString(R.string.ra_perto), IconeOuvir.Tipo.PERTO,
                listOf(aviso("perto:carregando", getString(R.string.ra_carregando), "", IconeOuvir.Tipo.PERTO)))
        } else {
            perto?.takeIf { it.isNotEmpty() }?.let { lista ->
                l += CruzOuvir.Prateleira("perto", getString(R.string.ra_perto), IconeOuvir.Tipo.PERTO, lista.map { itemRadio("perto:", it) })
            }
            val d = doPais.orEmpty()
            val nomePais = if (pais.isEmpty()) "" else Locale("", pais).getDisplayCountry(Locale.getDefault())
            l += CruzOuvir.Prateleira("pais", nomePais.ifEmpty { getString(R.string.ra_mundo) }, IconeOuvir.Tipo.PAIS,
                if (d.isEmpty()) listOf(aviso("pais:nada", getString(R.string.ra_nada), getString(R.string.ra_sem_catalogo), IconeOuvir.Tipo.PAIS))
                else d.map { itemRadio("pais:", it) })
        }
        l += CruzOuvir.Prateleira("generos", getString(R.string.ra_generos), IconeOuvir.Tipo.GENEROS, Radios.GENEROS.map { g ->
            val nome = g.replaceFirstChar { it.titlecase(Locale.getDefault()) }
            // Ícone do gênero e não as iniciais ("SE", "MP"): letras soltas pareciam fora do padrão (passada da Sala 27/11).
            CruzOuvir.Item("gen:$g", nome, "", icone = IconeOuvir.Tipo.GENEROS,
                abrir = { buscar(nome) { Radios.urlGenero(it, g) } })
        })
        paises?.takeIf { it.isNotEmpty() }?.let { ps ->
            l += CruzOuvir.Prateleira("paises", getString(R.string.ouv_paises), IconeOuvir.Tipo.PAIS, ps.map { (c, n, q) ->
                val nome = Locale("", c).getDisplayCountry(Locale.getDefault()).ifEmpty { n }
                CruzOuvir.Item("pa:$c", nome, getString(R.string.ouv_n_radios, q), cor = corDe(c), monograma = CapaOuvir.bandeira(c).ifEmpty { c },
                    abrir = { buscar(nome) { Radios.urlPais(it, c) } })
            })
        }
        l += CruzOuvir.Prateleira("buscar", getString(R.string.ra_procurar), IconeOuvir.Tipo.BUSCAR, listOf(
            CruzOuvir.Item("buscar", getString(R.string.ra_buscar), getString(R.string.ra_buscar_det), IconeOuvir.Tipo.BUSCAR, abrir = { pedirNome() }),
            CruzOuvir.Item("globo", getString(R.string.ra_globo), getString(R.string.ra_globo_det), IconeOuvir.Tipo.PAIS, abrir = { abrirGlobo() })))
        // Abrindo: o que toca (se toca), senão as favoritas (se há), senão as mais ouvidas do país.
        val inicio = when {
            !focarInicio -> null
            r != null || rc != null -> "tocando" to null
            noite -> "dormir" to null
            favoritas.isNotEmpty() -> "fav" to null
            recentes.isNotEmpty() -> "rec" to null
            else -> "pais" to null
        }
        cruz.definir(l, focar ?: inicio)
        cruz.tocando(cartao())
    }

    private fun cartao(): CruzOuvir.Tocando? {
        val s = OuvirServico.instancia ?: return null
        s.ruido?.let { c ->
            return CruzOuvir.Tocando(nomeRuido(c), CruzLogica.linhas(faltaRuido(s), getString(R.string.sn_shelf)), "", corRuido(c), "",
                cobrir = false, progresso = null, tempo = null, pausado = s.pausado, chave = "sn:" + c.name)
        }
        val r = s.radio ?: return null
        return CruzOuvir.Tocando(r.nome, CruzLogica.linhas(s.musica, detalhe(r)), r.logo, corDe(r.id), CapaOuvir.iniciais(r.nome),
            cobrir = false, progresso = null, tempo = null, pausado = s.pausado,
            aoVivo = if (s.pausado) null else if (s.atrasoS > 0) "−" + tempo(s.atrasoS) else getString(R.string.ouv_ao_vivo), chave = r.id)
    }

    private fun aviso(id: String, nome: String, sub: String, icone: IconeOuvir.Tipo) = CruzOuvir.Item(id, nome, sub, icone)

    /** 90 → "1:30". */
    private fun tempo(s: Int) = "%d:%02d".format(s / 60, s % 60)

    /** "Brasil": só o país (o "128 kbps" saiu: jargão que não ajuda a escolher a rádio; crítica de design 19/11/2026). */
    private fun detalhe(r: Radios.Radio): String =
        r.pais.takeIf { it.length == 2 }?.let { Locale("", it).getDisplayCountry(Locale.getDefault()) }.orEmpty()

    private fun itemRadio(prefixo: String, r: Radios.Radio, numero: Int? = null): CruzOuvir.Item {
        val tocandoEsta = tocando?.id == r.id
        val s = OuvirServico.instancia
        val estado = when {
            tocandoEsta && s?.pausado == true -> getString(R.string.ouv_pausado)
            tocandoEsta -> "● " + getString(R.string.ouv_tocando_agora)
            numero != null -> null   // já está na fileira das Favoritas (era "Tecla 2 do controle": sem dica de tecla)
            favoritas.any { it.id == r.id } -> "★ " + getString(R.string.ra_favoritas)
            else -> null
        }
        return CruzOuvir.Item(prefixo + r.id, r.nome,
            CruzLogica.linhas(estado, if (tocandoEsta) s?.musica else null, r.tags.ifEmpty { null }, detalhe(r)),
            capa = r.logo, cor = corDe(r.id), monograma = CapaOuvir.iniciais(r.nome),
            abrir = { tocar(r) }, opcoes = { favoritar(r) })
    }

    // ---------------------------------------------------------------- sons para dormir (01/12/2026, SleepNoise)

    private fun minutoAgora(): Int = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }

    /** Agora é a noite da casa ([NoiteCasa], a mesma do Não perturbe e do teto de volume)? */
    private fun naNoite(): Boolean = NightVolume.naNoite(minutoAgora(), NoiteCasa.inicio(this), NoiteCasa.fim(this))

    private fun nomeRuido(c: SleepNoise.Cor) = getString(when (c) {
        SleepNoise.Cor.BRANCO -> R.string.sn_white
        SleepNoise.Cor.ROSA -> R.string.sn_pink
        SleepNoise.Cor.MARROM -> R.string.sn_brown
    })

    private fun detRuido(c: SleepNoise.Cor) = getString(when (c) {
        SleepNoise.Cor.BRANCO -> R.string.sn_white_det
        SleepNoise.Cor.ROSA -> R.string.sn_pink_det
        SleepNoise.Cor.MARROM -> R.string.sn_brown_det
    })

    /** O quadro de cada cor: grafite claro, âmbar quente (nunca rosa) e sépia; o ícone da lua por cima. */
    private fun corRuido(c: SleepNoise.Cor): Int = when (c) {
        SleepNoise.Cor.BRANCO -> 0xFF8E8A84.toInt()
        SleepNoise.Cor.ROSA -> 0xFFB7793A.toInt()
        SleepNoise.Cor.MARROM -> 0xFF6E4E35.toInt()
    }

    /** "Fades out in 25 min", ou "No timer". */
    private fun faltaRuido(s: OuvirServico): String {
        val m = SleepNoise.minutosRestantes(s.dormirAte, android.os.SystemClock.elapsedRealtime())
        return if (m > 0) getString(R.string.sn_ends_in, m) else getString(R.string.sn_no_timer)
    }

    private fun prateleiraDormir(noite: Boolean): CruzOuvir.Prateleira {
        val atual = ruido
        return CruzOuvir.Prateleira("dormir", getString(R.string.sn_shelf), IconeOuvir.Tipo.DORMIR, SleepNoise.Cor.entries.map { c ->
            val esta = atual == c
            val estado = when {
                esta && OuvirServico.instancia?.pausado == true -> getString(R.string.ouv_pausado)
                esta -> "● " + getString(R.string.ouv_tocando_agora)
                else -> null
            }
            CruzOuvir.Item("sn:" + c.name, nomeRuido(c), CruzLogica.linhas(estado, detRuido(c)), IconeOuvir.Tipo.DORMIR, cor = corRuido(c),
                abrir = { escolherTimer(c, noite) })
        })
    }

    /** O que toca é ruído: Pausar/Continuar, Som (o timer, [MenuSom]), Descansar a tela e Parar. */
    private fun prateleiraTocandoRuido(s: OuvirServico, c: SleepNoise.Cor) =
        CruzOuvir.Prateleira("tocando", getString(R.string.ouv_prat_tocando), IconeOuvir.Tipo.TOCANDO, listOf(
            CruzOuvir.Item("pausar", getString(if (s.pausado) R.string.ouv_continuar else R.string.ouv_pausar),
                CruzLogica.linhas(nomeRuido(c), faltaRuido(s)), if (s.pausado) IconeOuvir.Tipo.CONTINUAR else IconeOuvir.Tipo.PAUSAR,
                abrir = { OuvirServico.instancia?.alternar() }),
            CruzOuvir.Item("som", getString(R.string.som_titulo), faltaRuido(s), IconeOuvir.Tipo.DORMIR,
                abrir = { MenuSom.abrir(this) { montar() } }),
            CruzOuvir.Item("descansar", getString(R.string.sn_rest), getString(R.string.sn_rest_det), IconeOuvir.Tipo.SAIR,
                abrir = { descansarTela() }),
            CruzOuvir.Item("parar", getString(R.string.ra_parar), getString(R.string.sn_stop_det), IconeOuvir.Tipo.PARAR,
                abrir = { OuvirServico.instancia?.parar() }),
        ))

    /**
     * O timer do ruído [c]: "até a noite acabar (07:00)" no topo (só dentro da noite), 15/30/60/90 min e sem timer. A
     * última escolha fica marcada (prefs "ouvir", no backup). Escolher toca.
     */
    private fun escolherTimer(c: SleepNoise.Cor, noite: Boolean) {
        val ops = SleepNoise.opcoes(noite)
        val fim = NoiteCasa.fim(this)
        val itens = ops.map { o ->
            when (o) {
                SleepNoise.ATE_FIM_DA_NOITE -> getString(R.string.sn_until_night_end, TimeText.minuteOfDay(fim))
                SleepNoise.SEM_TIMER -> getString(R.string.sn_no_timer)
                else -> getString(R.string.pl_dormir_min, o)
            } as CharSequence
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val ultimo = prefs.getInt(CHAVE_RUIDO_MIN, if (noite) SleepNoise.ATE_FIM_DA_NOITE else 30)
        val foco = ops.indexOf(ultimo).takeIf { it >= 0 } ?: ops.indexOf(30)
        Estilo.lista(this, nomeRuido(c), itens, listOf(foco), focoInicial = foco, separarUltimo = true, rodape = getString(R.string.sn_footer)) { i ->
            val escolha = ops[i]
            // A noite acabou com a lista aberta (6:59 -> 7:00): não vira "daqui a 20 horas" nem fecha calada; toca 30 min
            // (revisão do #809).
            val ms = SleepNoise.duracaoMs(escolha, minutoAgora(), NoiteCasa.inicio(this), fim)
                ?: SleepNoise.duracaoMs(30, minutoAgora(), NoiteCasa.inicio(this), fim) ?: (30 * 60_000L)
            prefs.edit().putString(CHAVE_RUIDO_COR, c.name).putInt(CHAVE_RUIDO_MIN, escolha).apply()
            OuvirServico.tocarRuido(this, c, ms)
            mexeu()
        }
    }

    /**
     * Descansar a tela: o :player não tem adb próprio, então pede à HOME (MainActivity, extra "descansar"), que abre o
     * protetor de tela pelo shell (ou o modo ambiente). O protetor mostra o que o Ouvir toca; a tela escurece, não apaga.
     */
    private fun descansarTela() {
        descansando = true
        runCatching {
            startActivity(TvScreens.intent(this, TvScreens.MAIN)
                .putExtra(TvScreens.MAIN_EXTRA_REST, true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun pedirNome() {
        val campo = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT; isSingleLine = true; textSize = 20f }
        val moldura = FrameLayout(this).apply { setPaddingRelative(Estilo.dp(this@RadioActivity, 20), Estilo.dp(this@RadioActivity, 8), Estilo.dp(this@RadioActivity, 20), 0); addView(campo) }
        val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(getString(R.string.ra_buscar)).setView(moldura)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val t = campo.text.toString().trim()
                if (t.length >= 2) buscar(getString(R.string.ra_resultado, t)) { Radios.urlNome(it, t) }
            }
            .setNegativeButton(android.R.string.cancel, null).create()
        CampoTv.enterConfirma(campo, d)
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }

    private fun favoritar(r: Radios.Radio) {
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

    private var globo: FrameLayout? = null
    /** O globo aberto: o som mudou (tocou, pausou, parou) e a linha da rádio na mira se reescreve. */
    private var globoVista: GloboRadiosView? = null

    /** Abre o globo das rádios ([GloboRadiosView]) por cima da tela: busca as ~1.500 mais ouvidas com lugar no mapa. */
    private fun abrirGlobo() {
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
            sub.text = r?.let { CruzLogica.linhas(estado, detalhe(it), it.tags.ifEmpty { null }) }.orEmpty()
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

    private fun transmitirRadio(r: Radios.Radio) {
        val aviso = { t: String -> AvisoTv.rapido(applicationContext, r.nome, t, 6) }
        val aqui = { OuvirServico.instancia?.takeIf { !it.pausado }?.alternar(); Unit }   // silencia aqui (e só se estava tocando)
        val volta = { OuvirServico.instancia?.takeIf { it.pausado }?.alternar(); Unit }
        if (CastToTv.transmitindo) { CastFlow.parar(this, aviso, volta); montar(); return }
        val plano = CastPlan.of(r.url, live = true, title = r.nome, imageUrl = r.logo.takeIf { it.startsWith("https://") }, audio = true, codec = r.codec)
        if (plano !is CastPlan.Result.Ok) { aviso(getString(R.string.cast_nao_da)); return }
        CastFlow.transmitir(this, plano.job, aviso, aqui, volta)
    }

    private fun tocar(r: Radios.Radio) {
        if (tocando?.id == r.id) { OuvirServico.instancia?.alternar(); return }
        OuvirServico.tocarRadio(this, r)
        veuNome.text = r.nome; veuMusica.text = ""
        // A recente nova entra na lista já (o serviço grava o arquivo; a tela não espera ele).
        recentes = Radios.comRecente(recentes, r)
        mexeu()
    }
}
