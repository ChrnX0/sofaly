package br.paulo.tvlauncher.home

import android.content.Intent
import android.view.KeyEvent
import android.view.ViewGroup
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.reorganizar
import br.paulo.tvlauncher.atualizarFotoPerfil
import br.paulo.tvlauncher.icCruz

/** Onda 3 da cruz (CruzOnda3): paralaxe, "Quem está vendo?" e "Dormir em 30 min". Saiu da MainActivity na refatoração de 21/11/2026. */

/** Antes de tudo no dispatchKeyEvent: o "soltar" (e a repetição) do 2º Voltar do Voltar duplo é engolido. */
internal fun MainActivity.teclaEngolida(e: KeyEvent): Boolean {
    if (e.keyCode == telaEstado.engolirTecla && e.action == KeyEvent.ACTION_UP) { telaEstado.engolirTecla = -1; return true }
    return e.keyCode == telaEstado.engolirTecla   // repetição da mesma tecla segurada
}

/** Paralaxe: a arte anda [CruzOnda3.PARALAXE_DP] para o lado oposto da tecla e volta devagar. */
internal fun MainActivity.deslizarArte(t: CruzLogica.Tecla) {
    if (!capaPronta || capa.desligada || !CruzOnda3.ligado(this, CruzOnda3.CHAVE_PARALAXE)) return
    if ("sem_paralaxe" in HomeDrawDebug.reducoes) return   // redução A/B da rolagem ◀▶ (HomeDrawDebug)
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
    if (telaEstado.vigiaTela != null) return
    val r = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: android.content.Context, i: Intent) {
            val agora = android.os.SystemClock.elapsedRealtime()
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> { telaEstado.apagouEm = agora; TravaCartaoTv.telaApagou(); trancarEscondidos() }
                Intent.ACTION_SCREEN_ON -> {
                    telaEstado.acendeuEm = agora
                    telaEstado.dormiuMs = if (telaEstado.apagouEm > 0) agora - telaEstado.apagouEm else 0L
                    telaEstado.perguntouNestaVez = false
                    // Logo Sofaly ao acordar a TV (SplashRules): HOME na frente = já; pausada = no onResume dos próximos 3 s.
                    if (SplashRules.onWake(SplashOverlay.enabled(ctx), telaEstado.dormiuMs, homeInFront = true)) {
                        if (homeNaFrente) SplashOverlay.show(this@vigiarTela) else telaEstado.splashPendenteAte = agora + 3000L
                    }
                    abrirIlhaAoAcordar()
                    // "Abrir ao ligar" ao acordar: é o StartupApp (KEY_WAKE) quem abre, com os freios de lá (caça 03/12/2026).
                    if (homeNaFrente) { ui.removeCallbacks(tarefaQuemVe); ui.postDelayed(tarefaQuemVe, esperaQuemVe(1500L)) }
                }
            }
        }
    }
    val f = android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
    runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, android.content.Context.RECEIVER_NOT_EXPORTED) else registerReceiver(r, f)
        telaEstado.vigiaTela = r
    }
}

/**
 * Quanto esperar para perguntar "Quem está vendo?" ao acordar (14/12/2026). Com a logo na tela (e a parte `quem_depois`
 * ligada, ColdOpenDefer) a pergunta, que lê as contas do sistema, espera a logo sair: antes ela caía no meio do
 * esmaecer, junto com as travadas que o WakeTrace mostrou entre 1,0 e 2,3 s. Sem logo: [semLogoMs], como antes.
 */
internal fun MainActivity.esperaQuemVe(semLogoMs: Long): Long =
    if (SplashOverlay.showing(this) && br.paulo.tvlauncher.observer.ColdOpenDefer.ligada("quem_depois"))
        SplashRules.HOLD_MS + SplashRules.FADE_MS + SplashOverlay.OCIOSO_TETO_MS
    else semLogoMs

internal fun MainActivity.talvezPerguntarQuemVe() {
    if (telaEstado.perguntouNestaVez || !homeNaFrente || isDestroyed) return
    val desde = android.os.SystemClock.elapsedRealtime() - telaEstado.acendeuEm
    val ligado = CruzOnda3.ligado(this, CruzOnda3.CHAVE_QUEM)
    val visita = ModoVisita.ativo(this)
    // As contas (getAccountsAsUser no sistema) só quando o resto já deixa perguntar: a cada volta à HOME fora da janela
    // do acordar elas eram lidas à toa na thread da tela (atrace da Sala, 09/12/2026). Mesma regra, em dois passos.
    val semContar = CruzOnda3.perguntaQuemVe(ligado, CruzOnda3.QUEM_MIN_PERFIS, telaEstado.dormiuMs, desde, visita)
    val t0 = android.os.SystemClock.uptimeMillis()
    val contas = if (semContar) Perfil.perfis(this) else emptyList()   // contas Google + perfis locais (01/12/2026)
    if (semContar) br.paulo.tvlauncher.observer.WakeTrace.custo("quem_contas", t0)
    if (!semContar || !CruzOnda3.perguntaQuemVe(ligado, contas.size, telaEstado.dormiuMs, desde, visita)) {
        if (desde > CruzOnda3.QUEM_JANELA_MS) telaEstado.perguntouNestaVez = true
        return
    }
    if (menuAberto?.isShowing == true) return
    telaEstado.perguntouNestaVez = true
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
    // Lista ainda carregando: nada, em vez de "0 apps" solto no canto (auditoria 24/11/2026)
    if (naGrade == 0 && escondidos == 0) return ""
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
 * Voltar duas vezes na HOME (bloco 7): descansa a tela já ([descansarAgora]: a home que escurece, o padrão, ou o
 * protetor de tela do sistema pelo shell próprio). O 1º Voltar segue o caminho normal (não é engolido).
 */
internal fun MainActivity.voltarDuplo(e: KeyEvent): Boolean {
    if (e.keyCode != KeyEvent.KEYCODE_BACK || e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return false
    if (!CruzOnda3.voltar2(this) || todosAbertos || menuAberto?.isShowing == true) return false
    val agora = android.os.SystemClock.uptimeMillis()
    val duplo = CruzOnda3.voltarDuplo(telaEstado.ultimoVoltar, agora)
    telaEstado.ultimoVoltar = if (duplo) 0L else agora
    if (!duplo) return false
    telaEstado.engolirTecla = KeyEvent.KEYCODE_BACK
    descansarAgora()
    return true
}

/** Extra do Intent para a MainActivity: abre o descanso da tela já (o "Descansar a tela" do ruído para dormir). O nome
 * mora no TvScreens (:core) porque o Rádio, que o manda, está no :ui. */
const val EXTRA_DESCANSAR = TvScreens.MAIN_EXTRA_REST

/**
 * Descansa a tela agora: o protetor de tela do sistema (o nosso ProtetorTela, que mostra o que o Ouvir toca) pelo shell
 * próprio ([br.paulo.tvlauncher.TvShell]), ou a home que escurece com a ilha (o padrão, e a reserva sem shell). Escurece sem apagar: apagar a tela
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
        // Sem shell não há como chamar o descanso de tela do Android daqui. É um pedido explícito: entra o descanso novo
        // (a home que escurece com a ilha, espec do Paulo de 03/12/2026), o mesmo do tempo 1. Era o modo ambiente da cruz.
        // Vindo de outra tela (o Rádio), a HOME só fica "na frente" depois do onResume: espera um pouco.
        if (!br.paulo.tvlauncher.PainelRapidoActivity.chamadaRespondeu(r)) ui.postDelayed({
            if (!isDestroyed) dimmer.descansarAgora(forcar = true)
        }, 600)
    }
}
