package br.paulo.tvlauncher.home

import android.content.Intent
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.screensaver.WallpaperPluginView
import br.paulo.tvlauncher.preencherContinuar
import br.paulo.tvlauncher.reorganizar
import br.paulo.tvlauncher.atualizarFotoPerfil
import br.paulo.tvlauncher.icCruz
import br.paulo.tvlauncher.montarRelogioCruz

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** Onda 3 da cruz (CruzOnda3): ambiente, paralaxe, "Quem está vendo?" e "Dormir em 30 min". Saiu da MainActivity na refatoração de 21/11/2026. */

internal fun MainActivity.reagendarAmbiente() {
    ui.removeCallbacks(tarefaAmbiente)
    // Com a home que escurece (HomeDimmer, padrão desde 28/11/2026) é ela quem faz o esmaecer, em qualquer home.
    // O ambiente da cruz não entra mais sozinho (03/12/2026): a HOME parada segue só o descanso ditado pelo Paulo
    // (HomeDimmer + ilha, ou o descanso de tela do Android no modo "Descanso de tela").
}

internal fun MainActivity.tocandoAgora() = capsulaPronta && capsulaTocando.visibility == View.VISIBLE && barrasTocando.tocando

/**
 * [pedido] = o descanso foi pedido (Voltar duas vezes, "Descansar a tela" do ruído): entra mesmo com o som tocando e
 * com o esmaecer automático desligado. Sem isso o ruído (a pílula Tocando sempre acesa) recusava e a HOME ficava clara a
 * noite inteira (revisão do #809).
 */
internal fun MainActivity.entrarAmbiente(pedido: Boolean = false) {
    val c = cruz ?: return
    if (ambiente || !homeNaFrente) return
    if (!pedido && !CruzOnda3.entraAmbiente(CruzOnda3.ligado(this, CruzOnda3.CHAVE_AMBIENTE), c.hasFocus() || c.isFocused, todosAbertos,
            menuAberto?.isShowing == true, tocandoAgora())) { reagendarAmbiente(); return }
    ambiente = true
    (fundo as? WallpaperPluginView)?.ocioso(true)
    val d = CruzOnda3.AMBIENTE_FADE_MS
    val alfa = CruzOnda3.ambienteAlfa(this)
    c.animate().alpha(alfa).setDuration(d).start()
    topoRaiz?.animate()?.alpha(alfa)?.setDuration(d)?.start()
    if (!CruzOnda3.ambienteHora(this)) { c.announceForAccessibility(getString(R.string.cruz_ambiente)); return }
    // A hora grande no canto livre de baixo (a mesma da barra "Relógio grande"), com a data e o tempo.
    val r = ambienteEstado.relogioAmbiente ?: montarRelogioCruz().also { v ->
        v.alpha = 0f
        raizCruz?.addView(v, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(Grade.MARGEM); bottomMargin = dp(40)
        })
        ambienteEstado.relogioAmbiente = v
    }
    r.visibility = View.VISIBLE
    r.animate().alpha(1f).setDuration(d).start()
    c.announceForAccessibility(getString(R.string.cruz_ambiente))
}

/** Volta exatamente onde estava (a cruz não mudou de lugar; só a transparência). */
internal fun MainActivity.sairAmbiente(animar: Boolean = true) {
    if (!ambiente) return
    ambiente = false
    (fundo as? WallpaperPluginView)?.ocioso(false)
    val d = if (animar) CruzOnda3.VOLTA_MS else 0L
    cruz?.animate()?.alpha(1f)?.setDuration(d)?.start()
    topoRaiz?.animate()?.alpha(1f)?.setDuration(d)?.start()
    ambienteEstado.relogioAmbiente?.animate()?.alpha(0f)?.setDuration(d)?.withEndAction { ambienteEstado.relogioAmbiente?.visibility = View.GONE }?.start()
    reagendarAmbiente()
}

/** Antes de tudo no dispatchKeyEvent: no modo ambiente, a 1ª tecla só acorda a cruz (volume passa direto). */
internal fun MainActivity.teclaDoAmbiente(e: KeyEvent): Boolean {
    val volume = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
    if (ambiente && !volume) {
        if (e.action == KeyEvent.ACTION_DOWN) { ambienteEstado.engolirTecla = e.keyCode; sairAmbiente() }
        return true
    }
    if (e.keyCode == ambienteEstado.engolirTecla && e.action == KeyEvent.ACTION_UP) { ambienteEstado.engolirTecla = -1; return true }
    if (e.keyCode == ambienteEstado.engolirTecla) return true   // repetição da mesma tecla segurada
    if (e.action == KeyEvent.ACTION_DOWN) reagendarAmbiente()
    return false
}

/** Paralaxe: a arte anda [CruzOnda3.PARALAXE_DP] para o lado oposto da tecla e volta devagar. */
internal fun MainActivity.deslizarArte(t: CruzLogica.Tecla) {
    if (!capaPronta || capa.desligada || !CruzOnda3.ligado(this, CruzOnda3.CHAVE_PARALAXE)) return
    if (android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return
    val (x, y) = CruzOnda3.paralaxe(t)
    if (x == 0 && y == 0) return
    val passo = CruzOnda3.PARALAXE_DP * resources.displayMetrics.density
    capa.animate().cancel()
    capa.alpha = capa.alfaAlvo   // o cancel também parava o esmaecer da capa no meio
    capa.translationX = x * passo; capa.translationY = y * passo
    capa.animate().translationX(0f).translationY(0f).setDuration(CruzOnda3.PARALAXE_MS)
        .setInterpolator(Estilo.curva()).start()
}

internal fun MainActivity.vigiarTela() {
    if (ambienteEstado.vigiaTela != null) return
    val r = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: android.content.Context, i: Intent) {
            val agora = android.os.SystemClock.elapsedRealtime()
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> { ambienteEstado.apagouEm = agora; sairAmbiente(animar = false); TravaCartaoTv.telaApagou(); trancarEscondidos() }
                Intent.ACTION_SCREEN_ON -> {
                    ambienteEstado.acendeuEm = agora
                    ambienteEstado.dormiuMs = if (ambienteEstado.apagouEm > 0) agora - ambienteEstado.apagouEm else 0L
                    ambienteEstado.perguntouNestaVez = false
                    // Logo Sofaly ao acordar a TV (SplashRules): HOME na frente = já; pausada = no onResume dos próximos 3 s.
                    if (SplashRules.onWake(SplashOverlay.enabled(ctx), ambienteEstado.dormiuMs, homeInFront = true)) {
                        if (homeNaFrente) SplashOverlay.show(this@vigiarTela) else ambienteEstado.splashPendenteAte = agora + 3000L
                    }
                    abrirIlhaAoAcordar()
                    // "Abrir ao ligar" ao acordar: é o StartupApp (KEY_WAKE) quem abre, com os freios de lá (caça 03/12/2026).
                    if (homeNaFrente) { ui.removeCallbacks(tarefaQuemVe); ui.postDelayed(tarefaQuemVe, 1500) }
                }
            }
        }
    }
    val f = android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
    runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, android.content.Context.RECEIVER_NOT_EXPORTED) else registerReceiver(r, f)
        ambienteEstado.vigiaTela = r
    }
}

internal fun MainActivity.talvezPerguntarQuemVe() {
    if (ambienteEstado.perguntouNestaVez || !homeNaFrente || isDestroyed) return
    val desde = android.os.SystemClock.elapsedRealtime() - ambienteEstado.acendeuEm
    val contas = Perfil.perfis(this)   // contas Google + perfis locais (01/12/2026)
    if (!CruzOnda3.perguntaQuemVe(CruzOnda3.ligado(this, CruzOnda3.CHAVE_QUEM), contas.size, ambienteEstado.dormiuMs, desde, ModoVisita.ativo(this))) {
        if (desde > CruzOnda3.QUEM_JANELA_MS) ambienteEstado.perguntouNestaVez = true
        return
    }
    if (menuAberto?.isShowing == true) return
    ambienteEstado.perguntouNestaVez = true
    val ativa = Perfil.ativa(this, contas)
    val nomes = contas.map { Perfil.nome(this, it) + if (it == ativa) getString(R.string.pp_ativo) else "" }
    menuAberto = Estilo.lista(this, getString(R.string.cruz_quem_titulo), nomes) { i ->
        val conta = contas[i]
        if (conta != ativa) PerfilCriancaTv.trocar(this, ativa, conta) { trocou ->
            if (trocou && !isDestroyed) { atualizarFotoPerfil(); reorganizar(); preencherContinuar() }
        }
    }
}

/** O horário do timer de sono que o cartão mostra agora (null = sem timer): [conferirDormirNaCruz] compara com o real. */
private var dormirMostradoNaCruz: Long? = null

/**
 * O timer de sono muda fora da HOME (o painel rápido cicla 15 > 30 > 60 > 90 > desligado, a voz, o Claude) e o cartão só era
 * refeito por outros motivos: ficava "Desliga às 22:17" com o timer já desligado (Sala, 02/12/2026). Chamada ao voltar à HOME
 * e a cada tique da Ilha; refaz a cruz só quando o horário mudou.
 */
internal fun MainActivity.conferirDormirNaCruz() {
    if (isDestroyed || cruz == null) return
    if (Desligamento.marcado(this) != dormirMostradoNaCruz) atualizarCruz()
}

/** "Dormir em 30 min" nas Ferramentas, o dia todo (21/11/2026); com um timer marcado vira "Desliga às H" (cancela). */
internal fun MainActivity.itemDormir(): HomeCruz.Item {
    val marcado = Desligamento.marcado(this)
    dormirMostradoNaCruz = marcado
    val ic = icCruz("c:dormir", IconeCruz.Tipo.DORMIR)
    return if (marcado != null) HomeCruz.Item("c:dormir",
        getString(R.string.cruz_desliga_as, android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(marcado))),
        "", ic, { Desligamento.cancelar(this); atualizarCruz() })
    else HomeCruz.Item("c:dormir", getString(R.string.cruz_dormir), getString(R.string.cruz_dormir_sub), ic, {
        Desligamento.agendar(this, CruzOnda3.DORMIR_MIN); atualizarCruz()
    })
}

/**
 * O que a grade de "Todos os apps" mostra e quantos ficaram escondidos (Paulo, 19/11/2026: "3 apps na grade · 5 ocultos").
 * Mesma conta da própria grade ([contagemGrade]): antes a HOME tirava os jogos e contava os apps da visita como
 * escondidos, e a Sala mostrava "8 apps" na HOME e "13 apps" ao abrir a grade (teste de 21/11/2026).
 */
internal fun MainActivity.contaApps(): String {
    val (naGrade, escondidos) = contagemGrade()
    return if (escondidos == 0) getString(R.string.cruz_apps_n, naGrade) else getString(R.string.cruz_apps_ocultos, naGrade, escondidos)
}

/** Apps que a grade de "Todos os apps" mostra e quantos estão escondidos atrás do PIN. Fonte única das duas telas. */
internal fun MainActivity.contagemGrade(): Pair<Int, Int> {
    val visita = ModoVisita.ativo(this)
    val daVisita = if (visita) ModoVisita.apps(this) else emptySet()
    val ocultos = Organizacao.ocultos(this)
    val apps = instalados.filter { it.pacote !in daVisita }
    val escondidos = if (visita) 0 else apps.count { it.pacote in ocultos }
    return apps.count { it.pacote !in ocultos } to escondidos
}

/**
 * Voltar duas vezes na HOME (bloco 7): abre o protetor de tela do sistema (o nosso ProtetorTela) pelo shell próprio;
 * sem shell, entra no modo ambiente da HOME. O 1º Voltar segue o caminho normal (não é engolido).
 */
internal fun MainActivity.voltarDuplo(e: KeyEvent): Boolean {
    if (e.keyCode != KeyEvent.KEYCODE_BACK || e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return false
    if (!CruzOnda3.voltar2(this) || todosAbertos || menuAberto?.isShowing == true) return false
    val agora = android.os.SystemClock.uptimeMillis()
    val duplo = CruzOnda3.voltarDuplo(ambienteEstado.ultimoVoltar, agora)
    ambienteEstado.ultimoVoltar = if (duplo) 0L else agora
    if (!duplo) return false
    ambienteEstado.engolirTecla = KeyEvent.KEYCODE_BACK
    descansarAgora()
    return true
}

/** Extra do Intent para a MainActivity: abre o descanso da tela já (o "Descansar a tela" do ruído para dormir). O nome
 * mora no TvScreens (:core) porque o Rádio, que o manda, está no :ui. */
const val EXTRA_DESCANSAR = TvScreens.MAIN_EXTRA_REST

/**
 * Descansa a tela agora: o protetor de tela do sistema (o nosso ProtetorTela, que mostra o que o Ouvir toca) pelo shell
 * próprio ([br.paulo.tvlauncher.TvShell]); sem shell, o modo ambiente da HOME. Escurece sem apagar: apagar a tela
 * (SCREEN_OFF) pararia o som. Quem chama: Voltar duas vezes na HOME e "Descansar a tela" do ruído para dormir (01/12/2026).
 */
internal fun MainActivity.descansarAgora() {
    // Com a home que escurece (o padrão), o descanso é ela + a ilha: entra direto. Antes chamava primeiro o descanso de tela
    // do Android pelo shell, e com o shell no ar (a Sala) abria o ProtetorTela em vez do descanso que o Paulo ditou (03/12).
    // Vindo de outra tela (o Rádio), a HOME só fica "na frente" depois do onResume: espera um pouco.
    if (HomeDimmer.on(this)) { ui.postDelayed({ if (!isDestroyed) dimmer.descansarAgora() }, 600); return }
    br.paulo.tvlauncher.Fundo.rodar("descansar") {
        // `service call dreams 1` = IDreamManager.dream(), como no painel rápido. O `cmd dreams start-dreaming` exige root:
        // com o shell próprio ligado ele devolvia o erro (não null), e Voltar duas vezes não fazia nada (caça 01/12).
        val r = br.paulo.tvlauncher.TvShell.run(this, "service call dreams 1", 5_000)
        // Vindo de outra tela (o Rádio), a HOME só fica "na frente" depois do onResume: espera um pouco.
        // Com a home que escurece (o padrão), ela escurece já, mesmo com o som tocando; senão, o ambiente da cruz.
        if (!br.paulo.tvlauncher.PainelRapidoActivity.chamadaRespondeu(r)) ui.postDelayed({
            if (isDestroyed) return@postDelayed
            entrarAmbiente(pedido = true)
        }, 600)
    }
}
