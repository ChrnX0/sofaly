package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.safeSummary
import android.accessibilityservice.AccessibilityService
import br.paulo.tvlauncher.TvAccessibility
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.TvScreensaver
import br.paulo.tvlauncher.alarm.NaoPerturbe
import java.util.Calendar

/**
 * A TV confere as próprias telas de madrugada (parte C, 25/11/2026). Abre [POR_NOITE] telas nossas por noite, lê a árvore de
 * acessibilidade, passa pela régua pura ([SofyScreenCheck]) e volta para a home. Um defeito vira caso SCREEN_BROKEN:
 * a caixa de ferramentas não conserta código, então ele segue para o relatório (e para a issue da tarefa diária).
 *
 * Freios (a TV é da casa, não bancada): só com a tela APAGADA ou o nosso protetor na frente, só na madrugada da casa,
 * só com a acessibilidade de pé (é ela que lê), uma rodada por noite, e volta para a home no fim. Com a tela apagada a
 * árvore vem vazia, então ela acende a tela (e a TV pelo HDMI) por uns 15 s, com um véu preto por cima, e apaga de
 * novo (Paulo, 26/11/2026).
 * Durante a rodada segura a tela acesa (sem protetor por cima e sem o "desligar sem uso"). Se alguém apertar uma
 * tecla no meio, para na hora e deixa a TV acesa.
 */
object SofyScreenCheckTv {
    internal const val TAG = "TvLauncher.SofyTelas"
    private const val PREFS = "sofy_repair"
    /**
     * As telas, na ordem: uma por noite, em uma semana e meia passa por todas e começa de novo. São telas que só leem
     * (abrir não muda nada na casa): nada que grave, toque som ou mexa em outro app. Cada uma pelo nome da classe (o
     * mesmo que a janela da frente informa); as que ainda moram no :app (despertador, jogos, podcasts) vêm do TvScreens.
     */
    private val TELAS: List<Pair<String, String>> = listOf(
        "previsao" to br.paulo.tvlauncher.PrevisaoActivity::class.java.name,
        "agenda" to br.paulo.tvlauncher.CalendarioActivity::class.java.name,
        "despertador" to TvScreens.className(TvScreens.ALARMS),
        "config" to br.paulo.tvlauncher.ConfigLauncherActivity::class.java.name,
        "jogos" to TvScreens.className(TvScreens.GAMES),
        "podcasts" to TvScreens.className(TvScreens.PODCASTS),
        "filmes" to br.paulo.tvlauncher.FilmesActivity::class.java.name,
        "series" to br.paulo.tvlauncher.SeriesActivity::class.java.name,
        "diagnostico" to br.paulo.tvlauncher.DiagnosticoActivity::class.java.name,
        "armazenamento" to br.paulo.tvlauncher.StorageActivity::class.java.name,
        "ajuda" to br.paulo.tvlauncher.AjudaActivity::class.java.name,
        "sobre" to br.paulo.tvlauncher.AboutActivity::class.java.name,
    )
    /**
     * A HOME entra em TODA rodada, antes das outras (lição da caça, 02/12/2026: a hora da ilha por cima de "Rede" só foi
     * vista por uma pessoa). O que achar nela fica em sombra ([SofyLessons.Lesson.HOME_SCREEN_DEFECT]), sem caso nem issue.
     */
    internal val HOME: Pair<String, String> = "home" to TvScreens.className(TvScreens.MAIN)   // a HOME fica no :app
    /**
     * Proposta 5 (03/12/2026): telas em que o OK no item com foco só navega (troca a página da previsão, abre um dia ou um
     * tópico). Nada que grave, toque som ou mexa em outra coisa: só nelas a conferência aperta OK para achar botão mudo.
     */
    private val OK_SEGURO = setOf("previsao", "agenda", "ajuda")
    private const val ESPERA_MS = 2_500L
    /** Quanto esperar uma tela aberta (ou a nossa HOME) aparecer na frente. */
    private const val FRENTE_MS = 6_000L
    /** Quanto esperar o VOLTAR trazer a nossa HOME antes de apertar o HOME do sistema. */
    private const val VOLTAR_MS = 2_500L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Quantas telas por madrugada. Acender a TV (e a LG pelo HDMI) custa: várias de uma vez, rodando a lista em 4 noites.
     * A IA olha cada tela lida (revisão + segunda opinião), então o número também segura o gasto da chave do dono.
     */
    private const val POR_NOITE = 3
    /** Quanto esperar a tela acender depois do pedido. */
    private const val ACENDER_MS = 10_000L

    /** Chamado pela batida da Sofy. Devolve true se começou uma rodada agora. */
    fun talvez(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val s = TvAccessibility.service ?: return false
        if (!paradaDeVerdade(app)) return false
        val cal = Calendar.getInstance()
        if (!NaoPerturbe.madrugada(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))) return false
        val p = prefs(app)
        val hoje = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
        if (p.getString("telas_dia", "") == hoje) return false
        p.edit().putString("telas_dia", hoje).apply()
        val i = p.getInt("telas_i", 0)
        val lista = listOf(HOME) + (0 until POR_NOITE).map { TELAS[(i + it) % TELAS.size] }
        p.edit().putInt("telas_i", i + POR_NOITE).apply()
        Fundo.rodar("sofy-telas") { rodada(app, s, lista) }
        return true
    }

    /**
     * Pelo adb, para teste (Paulo, 26/11/2026: "testar todos os modelos com força"): confere AGORA as telas pedidas
     * (nomes de [TELAS]; vazio = todas), com a revisão da IA e a segunda opinião em cada uma. Mesmos freios da noite,
     * menos a hora: só com a TV parada; dormindo, acende a tela como de madrugada.
     */
    fun agora(ctx: Context, nomes: List<String>, capture: Boolean = false): String {
        val app = ctx.applicationContext
        val s = TvAccessibility.service ?: return "sem acessibilidade"
        if (!paradaDeVerdade(app)) return "a TV está em uso: só com a tela apagada ou o protetor"
        val lista = (listOf(HOME) + TELAS).filter { nomes.isEmpty() || it.first in nomes }
        if (lista.isEmpty()) return "telas: " + (listOf(HOME) + TELAS).joinToString(",") { it.first }
        Fundo.rodar("sofy-telas-agora") { rodada(app, s, lista, capture) }
        return "conferindo ${lista.size} telas: " + lista.joinToString(",") { it.first }
    }

    /**
     * Uma rodada: com a TV dormindo, acende a tela (Paulo, 26/11/2026: dormindo a árvore da acessibilidade vem vazia e a
     * conferência não lia nada, em silêncio), lê as telas, volta para a home e apaga de novo. A IA só olha DEPOIS, com a
     * TV já apagada: a tela fica acesa o mínimo. Se alguém apertar uma tecla no meio, para e deixa a TV acesa para a pessoa.
     */
    /** Uma rodada por vez: a da noite e a do adb não podem abrir telas ao mesmo tempo. */
    private val emRodada = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Há uma conferência de telas rodando agora (CompilarAot não reinicia o processo no meio dela). */
    fun ocupado() = emRodada.get()

    private fun rodada(app: Context, s: AccessibilityService, lista: List<Pair<String, String>>, capture: Boolean = false) {
        if (!emRodada.compareAndSet(false, true)) { Log.w(TAG, "outra conferência já está rodando: pulei"); return }
        try { rodada0(app, s, lista, capture) } finally { emRodada.set(false) }
    }

    private fun rodada0(app: Context, s: AccessibilityService, lista: List<Pair<String, String>>, capture: Boolean) {
        val pm = app.getSystemService(android.os.PowerManager::class.java)
        val acendi = pm?.isInteractive == false
        val inicio = android.os.SystemClock.elapsedRealtime()
        // Véu preto por cima de tudo (Paulo, 26/11/2026): de madrugada a sala não vê as telas passando. É uma janela da
        // acessibilidade sem foco: a tela de baixo continua ativa e a árvore dela é lida normalmente.
        val veu = cobrir(s)
        if (acendi && !acender(app, pm)) { descobrir(veu); Log.w(TAG, "não consegui acender a tela: telas não conferidas"); return }
        // Com o protetor na frente, a tela aberta nasce POR BAIXO dele e a leitura pegava a janela do protetor (Sala,
        // 28/11/2026 03:05Z: o protetor abriu 13 s antes da rodada e "podcasts" deu SEM_FOCO lendo "FrameLayout Relógio").
        // Fecha antes de abrir a primeira tela.
        if (!tirarProtetor()) Log.w(TAG, "o protetor não fechou: sigo, e a tela coberta fica como não lida")
        // Só tecla do controle conta como "alguém chegou": abrir a nossa tela por cima do protetor já o fecha.
        fun mexeram() = br.paulo.tvlauncher.Rotinas.teclaEm() > inicio
        // Segura a TV acesa até o fim (Paulo, 26/11/2026): nem o protetor por cima, nem o "desligar sem uso" no meio.
        @Suppress("DEPRECATION")
        val acesa = runCatching { pm?.newWakeLock(android.os.PowerManager.SCREEN_DIM_WAKE_LOCK, "tvlauncher:sofy-telas") }.getOrNull()
        val prazo = lista.size * (2 * ESPERA_MS + 2 * FRENTE_MS + VOLTAR_MS + 4_000L) + 60_000L
        runCatching { acesa?.acquire(prazo) }
        br.paulo.tvlauncher.alarm.AutoDesligar.segurar(prazo)
        val lidas = ArrayList<SofyScreenCheck.Tela>()
        val mudos = ArrayList<String>()     // telas com botão mudo (proposta 5)
        val motivos = ArrayList<String>()   // por que cada tela não foi lida (#621)
        val ocupadas = ArrayList<String>()  // não lidas porque a TV estava ocupada: não são defeito (#2361)
        var parei = false
        try {
            for ((nome, classe) in lista) {
                if (mexeram()) { parei = true; break }
                val t = runCatching { ler(app, s, nome, classe, motivos, ocupadas) }
                    .onFailure { Log.w(TAG, "$nome: ${it.safeSummary()}"); motivos += "$nome: erro ${it.javaClass.simpleName}" }
                    .getOrNull()
                if (t != null) {
                    lidas += t
                    if (nome in OK_SEGURO && !mexeram()) runCatching { okMudo(app, s, classe, t) }
                        .onFailure { Log.w(TAG, "$nome: OK: ${it.safeSummary()}") }.getOrNull()?.let { if (it) mudos += nome }
                }
                voltar(s)
            }
        } finally {
            voltar(s)
            parei = parei || mexeram()
            br.paulo.tvlauncher.alarm.AutoDesligar.segurar(0)
            if (acendi && !parei) Thread.sleep(1_500)   // a home atrás do véu antes de apagar (não pisca a cruz)
            descobrir(veu)
            runCatching { if (acesa?.isHeld == true) acesa.release() }
            if (acendi && !parei) br.paulo.tvlauncher.Rotinas.desligar(app)
        }
        Log.i(TAG, "li ${lidas.size} de ${lista.size} telas" + (if (acendi) " (acendi a tela)" else "") + (if (parei) "; alguém mexeu: parei" else ""))
        if (!parei) {
            // Só o que é defeito nosso vira self_defect (a tarefa diária abre issue dele); o resto fica registrado como não conferido.
            if (motivos.isNotEmpty()) ObserverStore.logShadow(app, "self_defect", SofyScreenCheck.placar(lidas.size, lista.size, motivos))
            if (ocupadas.isNotEmpty()) ObserverStore.logShadow(app, "screen_check_skipped", "não conferido: " + ocupadas.joinToString("; "))
        }
        // Banco de prova (SofyBench): só guarda os textos para todos os modelos lerem a mesma tela; não analisa nem grava regra.
        if (capture) { for (t in lidas) SofyBenchTv.capture(t.nome, t.caixas.map { it.texto }); return }
        for (t in lidas) runCatching { analisar(app, t) }.onFailure { Log.w(TAG, "${t.nome}: ${it.safeSummary()}") }
        for (nome in mudos) {
            Log.w(TAG, "$nome: botão mudo")
            SofyLessonsTv.note(app, SofyLessons.Lesson.SCREEN_MUTE_BUTTON, nome)
            ObserverStore.logShadow(app, "self_defect", "botão mudo em $nome: OK no item com foco e nada mudou")
        }
    }

    /**
     * Proposta 5: aperta OK no item com foco e confere se algo mudou ([SofyContentCheck.botaoMudo]). true = botão mudo;
     * false = mudou; null = não testou (sem foco, item que não se clica ou que liga/desliga algo). Se abriu outra janela,
     * volta para a tela com um VOLTAR (o [voltar] do laço leva para a HOME depois).
     */
    private fun okMudo(app: Context, s: AccessibilityService, classe: String, antes: SofyScreenCheck.Tela): Boolean? {
        val foco = focoAgora(app, s) ?: return null
        if (!foco.isClickable || foco.isCheckable) return null
        val rotuloAntes = rotulo(foco)
        if (!foco.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return null
        Thread.sleep(ESPERA_MS)
        if (frente() != classe) {
            runCatching { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
            esperarFrente(VOLTAR_MS) { it == classe }
            return false
        }
        val depois = lerAgora(app, s, antes.nome, classe, ArrayList(), ArrayList()) ?: return null
        val rotuloDepois = focoAgora(app, s)?.let(::rotulo)
        return SofyContentCheck.botaoMudo(antes.caixas.map { it.texto }, depois.caixas.map { it.texto }, rotuloAntes, rotuloDepois, false)
    }

    /** O item com foco da tela de app da frente, relido. */
    private fun focoAgora(app: Context, s: AccessibilityService): AccessibilityNodeInfo? {
        val raiz = raizDoApp(s, app.packageName) ?: return null
        val walk = TvAccessibility.Walk()
        val viva = TvAccessibility.fresh(raiz, walk) ?: return null
        return runCatching { viva.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.let { TvAccessibility.fresh(it, walk) }
    }

    /** Um rótulo do item: texto, descrição ou, sem os dois, a classe com a posição na tela. */
    private fun rotulo(n: AccessibilityNodeInfo): String =
        (n.text ?: n.contentDescription)?.toString()?.takeIf { it.isNotBlank() }
            ?: (n.className?.toString().orEmpty() + Rect().also { n.getBoundsInScreen(it) }.toShortString())

    private val principal = android.os.Handler(android.os.Looper.getMainLooper())

    /** Põe o véu preto e espera ele estar na tela (até 2 s). null = não deu (segue sem véu). */
    private fun cobrir(s: AccessibilityService): android.view.View? {
        val pronto = java.util.concurrent.CountDownLatch(1)
        var v: android.view.View? = null
        principal.post {
            runCatching {
                val p = android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    android.graphics.PixelFormat.OPAQUE)
                val preto = android.view.View(s).apply { setBackgroundColor(android.graphics.Color.BLACK); importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                s.getSystemService(android.view.WindowManager::class.java).addView(preto, p)
                v = preto
            }.onFailure { Log.w(TAG, "véu: ${it.safeSummary()}") }
            pronto.countDown()
        }
        pronto.await(2, java.util.concurrent.TimeUnit.SECONDS)
        return v
    }

    private fun descobrir(v: android.view.View?) {
        v ?: return
        principal.post { runCatching { v.context.getSystemService(android.view.WindowManager::class.java).removeView(v) } }
    }

    /** Acende a tela pela tela invisível das rotinas (o mesmo caminho do despertador) e espera ela acender. */
    private fun acender(app: Context, pm: android.os.PowerManager?): Boolean {
        runCatching { app.startActivity(TvScreens.intent(app, TvScreens.WAKE_ROUTINE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }.onFailure { return false }
        val limite = android.os.SystemClock.elapsedRealtime() + ACENDER_MS
        while (android.os.SystemClock.elapsedRealtime() < limite) {
            if (pm?.isInteractive == true) { Thread.sleep(2_000); return true }   // a home da rotina abre 1,5 s depois
            Thread.sleep(250)
        }
        return pm?.isInteractive == true
    }

    /** Fecha o nosso protetor, se aberto, e espera ele sair (até 5 s). true = não há protetor na frente. */
    private fun tirarProtetor(): Boolean {
        if (!TvScreensaver.isOpen()) return true
        TvScreensaver.closeIfOpen()
        val fim = android.os.SystemClock.elapsedRealtime() + 5_000L
        while (android.os.SystemClock.elapsedRealtime() < fim) {
            if (!TvScreensaver.isOpen()) { Thread.sleep(1_000); return true }   // a janela dele some logo depois do sinal
            Thread.sleep(200)
        }
        return !TvScreensaver.isOpen()
    }

    /** Tela apagada ou o nosso protetor na frente: ninguém está vendo. */
    private fun paradaDeVerdade(app: Context): Boolean {
        val pm = app.getSystemService(android.os.PowerManager::class.java)
        return pm?.isInteractive == false || TvScreensaver.isOpen()
    }

    /**
     * Abre a tela e lê o que ela mostra. null = não deu para ler (outra janela na frente).
     * Confere a CLASSE da tela da frente, não só o pacote (#518, 26/11/2026): a HOME também é nossa, e quando a tela pedida
     * demorava a abrir a leitura pegava a barra da HOME (relógio, clima e "Assistir, TV…" lidos como texto encavalado).
     * Lê duas vezes e só fica o defeito que aparece nas duas: tela ainda carregando não é defeito.
     */
    private fun ler(app: Context, s: AccessibilityService, nome: String, classe: String,
                    motivos: MutableList<String>, ocupadas: MutableList<String>): SofyScreenCheck.Tela? {
        // Espera a tela pedida ficar NA FRENTE antes de contar o tempo de carregar (27/11/2026: a 1ª rodada real leu 2
        // e a 2ª 3 de 10, porque o HOME do Google, que tem prioridade, vinha por cima e a nossa HOME voltava atrás dele).
        if (!abrirEsperando(app, classe)) {
            val naFrente = frente()
            Log.w(TAG, "$nome: a tela não ficou na frente (na frente $naFrente)")
            val ocupada = porQueOcupada(app, s)
            if (ocupada != null) ocupadas += "$nome: $ocupada" else motivos += "$nome: não ficou na frente (${curto(naFrente)})"
            return null
        }
        Thread.sleep(ESPERA_MS)
        val primeira = lerAgora(app, s, nome, classe, motivos, ocupadas) ?: return null
        val achados = SofyScreenCheck.conferir(primeira)
        if (achados.isEmpty()) return primeira
        Thread.sleep(ESPERA_MS)
        val segunda = lerAgora(app, s, nome, classe, motivos, ocupadas) ?: return null
        val ficam = SofyScreenCheck.confirmados(achados, SofyScreenCheck.conferir(segunda))
        if (ficam.size < achados.size) Log.i(TAG, "$nome: ${achados.size - ficam.size} achado(s) sumiram na segunda leitura (tela carregando)")
        return segunda.copy(confirmados = ficam)
    }

    private fun lerAgora(app: Context, s: AccessibilityService, nome: String, classe: String,
                         motivos: MutableList<String>, ocupadas: MutableList<String>): SofyScreenCheck.Tela? {
        // O protetor por cima (abriu no meio da rodada): a árvore seria a dele, não a da tela. Não é defeito da tela.
        if (TvScreensaver.isOpen()) {
            Log.w(TAG, "$nome: o protetor está por cima")
            ocupadas += "$nome: protetor por cima"
            tirarProtetor()
            return null
        }
        // Outra janela pode estar por cima só por um instante (aviso do sistema, volume da TV): espera ela sair.
        if (frente() != classe) esperarFrente(FRENTE_MS) { it == classe }
        val naFrente = frente()
        val raiz = raizDoApp(s, app.packageName)
        if (raiz == null || raiz.packageName?.toString() != app.packageName || naFrente != classe) {
            Log.w(TAG, "$nome: não deu para ler (janela ${raiz?.packageName ?: "nenhuma"}, na frente $naFrente)")
            val ocupada = porQueOcupada(app, s)
            if (ocupada != null) ocupadas += "$nome: $ocupada"
            else motivos += "$nome: janela ${raiz?.packageName ?: "nenhuma"}, na frente ${curto(naFrente)}"
            return null
        }
        // Abaixo da API 33 não há clearCache: cada nó é relido no app (com teto de tempo) antes de ser lido.
        val walk = TvAccessibility.Walk()
        val viva = TvAccessibility.fresh(raiz, walk)
        if (viva == null) {
            Log.w(TAG, "$nome: a janela sumiu durante a leitura")
            motivos += "$nome: janela sumiu"
            return null
        }
        return ler(viva, nome, walk)
    }

    /**
     * A árvore da tela de app que está mais em cima. A "janela ativa" não serve sozinha (27/11/2026, Sala): depois de acender
     * a tela com o véu por cima ela vinha nula ("janela nenhuma") mesmo com a nossa tela na frente; a lista de janelas
     * (flagRetrieveInteractiveWindows) tem a janela do app. Fica a ativa se ela já for nossa.
     */
    private fun raizDoApp(s: AccessibilityService, pacote: String): AccessibilityNodeInfo? {
        // A tela como está agora, não a do cache do serviço (ver TvAccessibility.freshRoot; API 33+). Abaixo da 33 quem
        // relê é o TvAccessibility.Walk do ler: um TYPE_WINDOW_STATE_CHANGED só apaga o cache quando a janela muda, e a
        // tela pode mudar de conteúdo sem isso.
        TvAccessibility.forgetCache(s)
        runCatching { s.rootInActiveWindow }.getOrNull()?.let { if (it.packageName?.toString() == pacote) return it }
        val janelas = runCatching { s.windows }.getOrNull() ?: return null
        val app = janelas.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION } ?: return null
        return runCatching { app.root }.getOrNull()
    }

    // O que cada tela lida quer dizer (lição, caso, revisor, conteúdo): SofyScreenVerdict.kt. A leitura da árvore: SofyScreenTree.kt.

    /**
     * Abre a tela e espera ela ser a da frente (até [FRENTE_MS]); se outra janela tomou a frente, abre de novo uma vez.
     * Esperar o sinal da frente, e não um tempo fixo, é o que separa "a tela abriu" de "a HOME ainda estava voltando".
     */
    private fun abrirEsperando(app: Context, classe: String): Boolean {
        repeat(2) {
            app.startActivity(Intent().setClassName(app, classe).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (esperarFrente(FRENTE_MS) { it == classe }) {
                // Fica na frente por meio segundo? (a nossa HOME voltando atrasada ainda pode passar por cima)
                Thread.sleep(500)
                if (frente() == classe) return true
            }
        }
        return false
    }

    /** Espera até [ms] a tela da frente cumprir [ok] (olha a cada 200 ms). */
    private fun esperarFrente(ms: Long, ok: (String?) -> Boolean): Boolean {
        val fim = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fim) {
            if (ok(frente())) return true
            Thread.sleep(200)
        }
        return ok(frente())
    }

    /**
     * Fecha a tela lida com VOLTAR (volta para a nossa HOME que está atrás) em vez do HOME do sistema: o HOME chamava o
     * HOME do Google (prioridade 2) e a nossa só voltava segundos depois, por cima da próxima tela aberta. HOME do
     * sistema só se o VOLTAR não bastou.
     */
    private fun voltar(s: AccessibilityService) {
        val home = TvScreens.className(TvScreens.MAIN)
        runCatching { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
        if (esperarFrente(VOLTAR_MS) { it == home }) return
        runCatching { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
        esperarFrente(FRENTE_MS) { it == home }
    }

    /** O motivo, se a tela não pôde ser lida por causa do momento ([SofyScreenCheck.naoConferida]); null = defeito nosso. */
    private fun porQueOcupada(app: Context, s: AccessibilityService): String? = SofyScreenCheck.naoConferida(
        telaApagada = app.getSystemService(android.os.PowerManager::class.java)?.isInteractive == false,
        outroApp = raizDoApp(s, app.packageName)?.packageName?.toString()?.takeIf { it != app.packageName },
        emFoco = ScreenTrail.emFoco(), retomada = ScreenTrail.retomadaClasse())

    /** A tela na frente: a nossa com foco, se houver; senão o último evento de janela (telas do :player e outros apps). */
    private fun frente(): String? = ScreenTrail.emFoco() ?: br.paulo.tvlauncher.privilege.JanelaNaFrente.classe

    /** O nome curto de uma classe (sem o pacote), para o diário. */
    internal fun curto(classe: String?) = classe?.substringAfterLast('.') ?: "nada"
}
