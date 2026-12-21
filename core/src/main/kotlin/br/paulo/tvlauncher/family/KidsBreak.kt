package br.paulo.tvlauncher.family

/**
 * Pausa no modo infantil (01/12/2026, Paulo; o "TV Launcher" da Nextaix tem): usar X minutos seguidos, descansar Y.
 *
 * Porquê: a cota por dia (TempoTela) sozinha deixa a criança ver 2 h seguidas; os pais pedem intervalos.
 * Para quê: depois de X minutos de uso seguido no modo infantil, a TV volta para a HOME e só os apps liberados abrem
 * por Y minutos (descanso dos olhos e do corpo); depois libera sozinha. O PIN dos pais pula a pausa.
 * Como: um relógio de 1 min (KidsBreakTv, no :ui, igual ao do TempoTelaTv) chama [tique] com o tempo que passou no
 * elapsedRealtime (não volta e não muda quando alguém mexe no relógio da TV). Uso = tela acesa, modo infantil e um app
 * que conta na frente ([TempoTela.conta]: a HOME, os essenciais e os apps liberados da hora de dormir não contam e
 * também não zeram). Tela apagada (ou a TV dormindo: um intervalo maior que [MAX_PASSO_MS] entre dois tiques) por Y
 * minutos seguidos conta como descanso e zera o uso.
 *
 * Desligada por padrão: [CHAVE_USO] = 0. Só lógica pura (sem Android): testada em KidsBreakTest.
 */
object KidsBreak {
    /** Minutos de uso seguido antes da pausa (X); 0 = desligada. Nas preferências "extras" (vão no backup). */
    const val CHAVE_USO = "kids_break_watch_min"
    /** Minutos de descanso (Y). */
    const val CHAVE_DESCANSO = "kids_break_rest_min"
    /** Onde a conta está ("fase;usoMs;paradoMs;descansoMs;marca"): sobrevive a um reinício do launcher. */
    const val CHAVE_ESTADO = "kids_break_state"

    /** Os degraus de X (0 = desligada) e de Y, na ordem em que a linha de Extras passa por eles. */
    val USOS = listOf(0, 20, 30, 45, 60)
    val DESCANSOS = listOf(5, 10, 15)
    const val PADRAO_USO = 0
    const val PADRAO_DESCANSO = 10

    /** Avisa quando faltam 2 min para a pausa. */
    const val AVISO_ANTES_MS = 2 * 60_000L
    /** Um intervalo maior que isto entre dois tiques: a TV dormiu (o relógio de 1 min para no sono profundo). */
    const val MAX_PASSO_MS = 90_000L
    /** O relógio da TV anda de 1 em 1 min ([KidsBreakTv] posta o tique com este intervalo). */
    const val PASSO_MS = 60_000L
    /**
     * Processo novo: a marca gravada com mais que isto já não é renovada pelo 1º tique a tempo (ele vem [PASSO_MS] depois
     * e o passo passaria de [MAX_PASSO_MS], virando "a TV dormiu"). Então o armar renova a marca a partir daqui (revisão
     * do #806: com 31 a 90 s de intervalo, até 2,5 min de uso viravam descanso).
     */
    const val RENOVAR_MARCA_MS = MAX_PASSO_MS - PASSO_MS

    enum class Fase { USANDO, AVISADO, DESCANSANDO }

    /** O que o tique pede para a TV fazer agora. [LIBERAR] = o descanso acabou (fase "pronto"; a conta recomeça). */
    enum class Evento { NADA, AVISAR, DESCANSAR, LIBERAR }

    /**
     * [usoMs] = uso seguido contado; [paradoMs] = tempo seguido com a tela apagada; [descansoMs] = quanto falta do
     * descanso (só na fase [Fase.DESCANSANDO]).
     */
    data class Estado(val fase: Fase = Fase.USANDO, val usoMs: Long = 0L, val paradoMs: Long = 0L, val descansoMs: Long = 0L)

    data class Passo(val estado: Estado, val evento: Evento)

    val INICIO = Estado()

    /**
     * Um tique do relógio: passaram [passoMs] desde o anterior. [acesa] = tela acesa; [usando] = acesa, no modo infantil
     * e com um app que conta na frente. [usoMin]/[descansoMin] = X e Y de agora (X = 0: desligada, volta ao início).
     */
    fun tique(e: Estado, passoMs: Long, acesa: Boolean, usando: Boolean, usoMin: Int, descansoMin: Int): Passo {
        if (usoMin <= 0) return Passo(INICIO, Evento.NADA)
        val passo = passoMs.coerceAtLeast(0L)   // negativo (não devia, com o elapsedRealtime): não conta
        val usoMax = usoMin * 60_000L
        val descansoMax = descansoMin.coerceAtLeast(1) * 60_000L
        if (e.fase == Fase.DESCANSANDO) {
            // O descanso corre no relógio que não volta, com a tela acesa ou não (a TV dormindo também descansa).
            // Y diminuiu no meio do descanso: vale o novo, se for menor.
            val falta = e.descansoMs.coerceAtMost(descansoMax) - passo
            return if (falta <= 0L) Passo(INICIO, Evento.LIBERAR) else Passo(e.copy(descansoMs = falta), Evento.NADA)
        }
        val dormiu = passo > MAX_PASSO_MS
        if (dormiu || !acesa) {
            // Tela apagada: Y minutos seguidos assim contam como descanso e zeram o uso (sem aviso: ninguém está vendo).
            val parado = e.paradoMs + passo
            return if (parado >= descansoMax) Passo(INICIO, Evento.NADA) else Passo(e.copy(paradoMs = parado), Evento.NADA)
        }
        // Tela acesa: o tempo parado deixa de ser seguido. Na HOME (ou com um app liberado) o uso só não anda.
        val uso = if (usando) e.usoMs + passo else e.usoMs
        val agora = e.copy(usoMs = uso, paradoMs = 0L)
        // A pausa só começa com um app que conta na frente (X diminuiu com a criança na HOME: começa no próximo uso).
        if (usando && uso >= usoMax) return Passo(Estado(Fase.DESCANSANDO, 0L, 0L, descansoMax), Evento.DESCANSAR)
        val pertoDoFim = usoMax - uso <= AVISO_ANTES_MS
        if (usando && e.fase == Fase.USANDO && pertoDoFim) return Passo(agora.copy(fase = Fase.AVISADO), Evento.AVISAR)
        // X aumentou depois do aviso: volta a avisar quando chegar perto do fim novo.
        if (e.fase == Fase.AVISADO && !pertoDoFim) return Passo(agora.copy(fase = Fase.USANDO), Evento.NADA)
        return Passo(agora, Evento.NADA)
    }

    /** O PIN dos pais pulou a pausa: a conta recomeça do zero. */
    fun pular(): Estado = INICIO

    fun descansando(e: Estado): Boolean = e.fase == Fase.DESCANSANDO

    /** Minutos que faltam do descanso, arredondados para cima (o aviso nunca diz "0 min"). */
    fun minutosDescanso(e: Estado): Int = if (!descansando(e)) 0 else ((e.descansoMs + 59_999) / 60_000).toInt().coerceAtLeast(1)

    /** Minutos até a próxima pausa, arredondados para cima. */
    fun minutosAtePausa(e: Estado, usoMin: Int): Int =
        if (usoMin <= 0 || descansando(e)) 0 else ((usoMin * 60_000L - e.usoMs + 59_999) / 60_000).toInt().coerceAtLeast(0)

    /**
     * Quanto passou desde a [marca] gravada (elapsedRealtime do último tique) até [agora]. [agora] menor que a marca =
     * a TV reiniciou (o elapsedRealtime recomeça do zero): sem como saber quanto tempo ficou desligada, conta 0 (o lado
     * seguro: reiniciar a TV no meio do descanso não o encerra). Sem marca (0) também conta 0.
     */
    fun passoDesde(marca: Long, agora: Long): Long = if (marca <= 0L || agora < marca) 0L else agora - marca

    /**
     * A TV reiniciou desde a [marca] (o elapsedRealtime recomeçou)? Antes do 1º tique depois disso, [depoisDeReiniciar]
     * decide o que vale da conta da véspera.
     */
    fun reiniciou(marca: Long, agora: Long): Boolean = marca > 0L && agora < marca

    /**
     * Depois de reiniciar, quanto o 1º tique conta: o tempo desde o boot (o elapsedRealtime recomeçou do zero), até
     * [MAX_PASSO_MS] para não virar "a TV dormiu". Sem isto o trecho entre o boot e o 1º tique (30 a 120 s) não caía em
     * lugar nenhum, e cada reinício no meio do descanso o alongava (revisão do #806).
     */
    fun passoDepoisDoBoot(agora: Long, armadoEm: Long = 0L): Long {
        // Do armar até agora o relógio do tique vale como sempre: mais que MAX_PASSO_MS = a TV dormiu logo depois de
        // ligar (no descanso, isso também desconta). Do boot até o armar, até MAX_PASSO_MS (revisão do 3º turno).
        val desdeArmar = if (armadoEm in 1L..agora) agora - armadoEm else 0L
        return if (desdeArmar > MAX_PASSO_MS) armadoEm.coerceIn(0L, MAX_PASSO_MS) + desdeArmar
        else agora.coerceIn(0L, MAX_PASSO_MS)
    }

    /**
     * O Android conta os boots (Settings.Global.BOOT_COUNT). Mudou desde o tique gravado = reiniciou, mesmo quando o
     * elapsedRealtime de agora já passou da marca (último tique logo depois de ligar, 1º tique depois do outro boot).
     * Sem a conta (0 = texto antigo ou o sistema não informa) vale só o [reiniciou] pela marca.
     */
    fun reiniciouPelaConta(bootAntes: Int, bootAgora: Int): Boolean = bootAntes > 0 && bootAgora > 0 && bootAntes != bootAgora

    /** 01/01/2026 00:00 UTC: o zero do versionCode (minutos desde esta hora, no build). */
    const val EPOCA_VERSAO_MS = 1_767_225_600_000L

    /**
     * A hora do sistema já é a certa? O Chromecast não tem relógio com bateria: até o NTP acertar, ele liga com uma hora
     * velha (perto da data da imagem do sistema). Uma hora antes do build deste APK ([versionCode] = minutos desde
     * [EPOCA_VERSAO_MS]) não pode ser a certa, nem uma antes da última hora certa gravada ([ultimaParede]): a imagem do
     * sistema pode ser mais nova que o APK (revisão do 3º turno). [automatica] = hora da rede ligada: com a hora manual nada vale (a criança
     * adiantava o relógio e reiniciava para "descansar").
     */
    fun relogioValido(agora: Long, versionCode: Int, automatica: Boolean, ultimaParede: Long = 0L): Boolean =
        automatica && agora >= maxOf(EPOCA_VERSAO_MS + versionCode.coerceAtLeast(0) * 60_000L, ultimaParede)

    /**
     * Quanto o reinício pendente espera a hora certa antes de desistir e decidir com 0 (TV sem internet: a hora nunca
     * acerta; esperar para sempre deixava a conta parada).
     */
    const val ESPERA_HORA_MAX_MS = 10 * 60_000L

    /**
     * Resolve um reinício da TV: o que vale da conta e se ainda falta decidir (a hora certa não chegou).
     * - [reiniciouAgora] = o elapsedRealtime recomeçou desde o último tique; [pendente] = um reinício anterior ainda espera
     *   a hora certa. Nenhum dos dois: nada muda.
     * - Hora manual: decide já, sem tempo desligada (o lado que protege a pausa).
     * - Hora automática mas ainda errada (antes do NTP): espera, sem mexer na conta (quem chama não anda o uso enquanto
     *   espera, senão a pausa da véspera vinha antes de a noite contar), até [ESPERA_HORA_MAX_MS] depois do boot. Decidir agora perdia a noite inteira
     *   da TV fora da tomada: a pausa vinha 2 min depois de ligar de manhã (revisão do #806).
     * - Reiniciou de novo antes da hora certa: decide com 0 (o tempo desde a [paredeAntes] guardada inclui a sessão de
     *   antes, que não foi descanso).
     * - Hora certa: o tempo desligada ([desligadaMs] de [paredeAntes] até a hora do boot, [bootParede]) é descanso.
     */
    fun aoReiniciar(e: Estado, reiniciouAgora: Boolean, pendente: Boolean, paredeAntes: Long, bootParede: Long,
                    automatica: Boolean, valido: Boolean, descansoMin: Int, desdeBootMs: Long = 0L,
                    espera: Espera = Espera()): Pair<Estado, Boolean> = when {
        !reiniciouAgora && !pendente -> e to false
        !automatica -> resolverEspera(e, 0L, espera, descansoMin) to false
        reiniciouAgora && pendente -> resolverEspera(e, 0L, espera, descansoMin) to false
        !valido && desdeBootMs >= ESPERA_HORA_MAX_MS ->
            resolverEspera(e, 0L, espera, descansoMin) to false
        !valido -> e to true
        else -> resolverEspera(e, desligadaMs(paredeAntes, bootParede), espera, descansoMin) to false
    }

    /**
     * O que aconteceu enquanto o reinício esperava a hora certa (revisão do #812): sem isto, reiniciar de novo a cada
     * espera de 10 min apagava o uso visto nela e a pausa nunca chegava. [usoMs] = uso desde o último descanso completo
     * dentro da espera; [paradoMs] = tela apagada seguida no fim dela; [acendeu] = a tela acendeu em algum momento
     * (corta o "parado seguido" de antes); [descansou] = houve Y min seguidos de tela apagada dentro da espera;
     * [inicioApagadaMs] = a tela apagada do começo da espera, antes de acender (emenda com o parado de antes).
     */
    data class Espera(val usoMs: Long = 0L, val paradoMs: Long = 0L, val acendeu: Boolean = false, val descansou: Boolean = false,
                      val inicioApagadaMs: Long = 0L)

    /** Um tique durante a espera: as mesmas regras do [tique] (uso, tela apagada, sono profundo), sem avisos. */
    fun tiqueEspera(w: Espera, passoMs: Long, acesa: Boolean, usando: Boolean, descansoMin: Int): Espera {
        val passo = passoMs.coerceAtLeast(0L)
        val descansoMax = descansoMin.coerceAtLeast(1) * 60_000L
        if (passo > MAX_PASSO_MS || !acesa) {
            val parado = w.paradoMs + passo
            val inicio = if (w.acendeu) w.inicioApagadaMs else w.inicioApagadaMs + passo
            return if (parado >= descansoMax) Espera(paradoMs = parado, acendeu = w.acendeu, descansou = true, inicioApagadaMs = inicio)
            else w.copy(paradoMs = parado, inicioApagadaMs = inicio)
        }
        return w.copy(usoMs = if (usando) w.usoMs + passo else w.usoMs, paradoMs = 0L, acendeu = true)
    }

    /**
     * Resolve o reinício: primeiro o tempo desligada ([depoisDeReiniciar]), depois o que a espera viu, na ordem em que
     * aconteceu. Um descanso completo dentro da espera zera tudo antes dele; a tela acesa corta o parado seguido.
     */
    fun resolverEspera(e: Estado, desligadaMs: Long, w: Espera, descansoMin: Int): Estado {
        val r = depoisDeReiniciar(e, desligadaMs, descansoMin)
        if (descansando(r)) return r
        // O apagado do começo da espera emenda com o parado de antes (desligada incluída): pode completar o descanso.
        val emendou = w.acendeu && r.paradoMs + w.inicioApagadaMs >= descansoMin.coerceAtLeast(1) * 60_000L
        val base = if (w.descansou || emendou) INICIO else r
        if (!w.acendeu && !w.descansou) {
            // A tela não acendeu na espera: o apagado dela continua o de antes.
            val parado = base.paradoMs + w.paradoMs
            return if (parado >= descansoMin.coerceAtLeast(1) * 60_000L) INICIO else base.copy(paradoMs = parado)
        }
        return base.copy(usoMs = base.usoMs + w.usoMs, paradoMs = w.paradoMs)
    }

    /** Uma TV desligada por mais que isto é um relógio errado, não um desligamento (não conta como descanso). */
    const val MAX_DESLIGADA_MS = 30L * 24 * 3_600_000L

    /**
     * Quanto a TV ficou desligada, pela hora do sistema gravada no último tique ([paredeAntes]) e a de agora. O
     * elapsedRealtime recomeça no boot e não diz isso. [paredeAgora] deve ser a hora do BOOT (hora de agora menos o
     * elapsedRealtime): o tempo ligada desde o boot não é descanso. Hora inválida (sem marca, relógio para trás antes de
     * o NTP acertar, ou mais de 30 dias): 0, o lado que protege a pausa. Quem chama passa 0 também quando a hora não é
     * automática: mudar o relógio à mão e reiniciar não pode virar descanso.
     */
    fun desligadaMs(paredeAntes: Long, paredeAgora: Long): Long {
        if (paredeAntes <= 0L || paredeAgora < paredeAntes) return 0L
        val d = paredeAgora - paredeAntes
        return if (d > MAX_DESLIGADA_MS) 0L else d
    }

    /**
     * Depois de a TV reiniciar. O tempo desligada ([desligadaMs]) é descanso, igual à tela apagada:
     * - com Y min ou mais (desligada da tomada de madrugada), o uso zera: 28 min à noite não dão pausa 2 min depois de
     *   ligar de manhã (revisão do #797);
     * - com menos (o "Reiniciar" das Configurações, que a criança alcança sem PIN), o uso continua: reiniciar aos 28 min
     *   não dá mais 30 (revisão do #801);
     * - no meio do descanso, o tempo desligada desconta do que falta, e reiniciar não o encerra antes da hora.
     */
    fun depoisDeReiniciar(e: Estado, desligadaMs: Long, descansoMin: Int): Estado {
        val desligada = desligadaMs.coerceAtLeast(0L)
        val descansoMax = descansoMin.coerceAtLeast(1) * 60_000L
        if (descansando(e)) {
            val falta = e.descansoMs.coerceAtMost(descansoMax) - desligada
            return if (falta <= 0L) INICIO else e.copy(descansoMs = falta)
        }
        val parado = e.paradoMs + desligada
        return if (parado >= descansoMax) INICIO else e.copy(paradoMs = parado)
    }

    /**
     * O maior trecho SEGUIDO de tela apagada entre [de] e [ate] (hora do sistema), pelos eventos de tela do Android
     * ([eventos]: hora e true = acendeu, false = apagou). [apagadaNoInicio] = como a tela estava em [de] (o último tique
     * gravou). Serve para o processo novo ([depoisDeParar]): a conta não andou enquanto o processo estava parado, e só
     * os eventos dizem se nesse tempo a TV dormiu ou ficou acesa.
     */
    fun maiorApagadaMs(eventos: List<Pair<Long, Boolean>>, de: Long, ate: Long, apagadaNoInicio: Boolean): Long =
        trechosApagados(eventos, de, ate, apagadaNoInicio).first

    /**
     * Como [maiorApagadaMs], e também o trecho apagado ainda aberto em [ate] (0 se a tela está acesa no fim).
     * [jaApagadaMs] = quanto a tela já estava apagada seguido antes de [de] (o paradoMs gravado): soma no 1º trecho
     * quando ele começa apagado, para o processo novo não perder o descanso que já vinha contando.
     */
    fun trechosApagados(eventos: List<Pair<Long, Boolean>>, de: Long, ate: Long, apagadaNoInicio: Boolean,
                        jaApagadaMs: Long = 0L): Pair<Long, Long> {
        val ja = if (apagadaNoInicio) jaApagadaMs.coerceAtLeast(0L) else 0L
        if (ate <= de) return (if (apagadaNoInicio) ja else 0L).let { it to it }
        var apagada = apagadaNoInicio
        var desde = de - ja
        var maior = 0L
        for ((t, acendeu) in eventos.sortedBy { it.first }) {
            if (t < de || t > ate) continue
            if (apagada && acendeu) { maior = maxOf(maior, t - desde); apagada = false }
            else if (!apagada && !acendeu) { apagada = true; desde = t }
        }
        val aberto = if (apagada) ate - desde else 0L
        return maxOf(maior, aberto) to aberto
    }

    /**
     * Processo novo depois de um tempo parado (atualização de madrugada, falta de memória, REINICIAR do launcher). O
     * tempo parado não pode virar descanso de graça (revisão do #797: com a tela acesa não foi descanso), nem sumir
     * (revisão do #801: a TV que dormiu a noite inteira com o processo parado descansou). Com [maiorApagadaMs] de Y min
     * ou mais, a conta zera; com menos, o uso continua, sem tempo parado (a tela está acesa agora ou o próximo tique conta).
     * No meio do descanso nada muda aqui: quem chama não renova a marca e o tique desconta o tempo todo.
     */
    fun depoisDeParar(e: Estado, maiorApagadaMs: Long, descansoMin: Int, apagadaAgoraMs: Long = 0L): Estado {
        if (descansando(e)) return e
        // [apagadaAgoraMs] = o trecho apagado que segue aberto agora: vira o paradoMs (o próximo tique continua dele).
        return if (maiorApagadaMs >= descansoMin.coerceAtLeast(1) * 60_000L) INICIO
        else e.copy(paradoMs = apagadaAgoraMs.coerceAtLeast(0L))
    }

    /**
     * Nossas telas que são diversão (contam na pausa, no tempo de tela e fecham na hora de dormir); o resto do launcher
     * (HOME, Extras, ajustes) não conta. KidsBreakTelasTest exige que toda Activity do manifesto esteja aqui, nos
     * sobrepostos ou na lista de isentas dele: tela nova de assistir não pode escapar calada.
     */
    val NOSSAS_QUE_CONTAM = setOf(
        "PlayerActivity", "FilmesActivity", "SeriesActivity", "VodActivity", "MidiaRedeActivity", "ElencoActivity",
        "AddonsActivity", "ServicosFilmesActivity", "ContinuarActivity", "GravacoesActivity", "RadioActivity",
        "PodcastsActivity", "PodcastPlayerActivity", "JogosActivity", "PlacarActivity", "SessaoJuntoActivity",
        // Caça 02/12/2026: a TV ao vivo oficial (lives das emissoras) e o navegador, telas novas de 02/12, não contavam.
        "LiveTvActivity", "LiveTvListActivity", "BrowserActivity",
    )
    /** A HOME do Google: trailers e vídeos tocam nela; o que importa de sistema (teclado, contas) vive em outros pacotes. */
    const val LAUNCHER_GOOGLE = "com.google.android.apps.tv.launcherx"

    /**
     * Telas do launcher do Google que NÃO contam (revisão do #801): a HOME dele (`.home.HomeActivity`, que o próprio
     * fechar da pausa abre ao mandar HOME: contar fazia um laço de HOME com a tela piscando), o painel (`.dashboard.`),
     * o seletor de perfil (`.profile.`), o Gemini (`.gemini.`), a busca (`.search.`) e a configuração da conta. O resto
     * dele (páginas de detalhe com trailer) conta. Sem a classe, não conta (o lado que não faz laço).
     */
    val LAUNCHER_GOOGLE_ISENTAS = listOf(".home.", ".dashboard.", ".profile.", ".gemini.", ".search.", ".setup.", ".account")

    /**
     * Janelas que só aparecem POR CIMA de outra tela e não mudam o que a criança está vendo (revisão do #801): o teclado,
     * a voz (katniss), o seletor de contas e os diálogos do Google, o pedido de permissão e as janelas do sistema.
     * Quando fecham, a tela de baixo não manda evento novo: sem isto a pausa ficava presa no teclado (que não conta) e a
     * criança assistia sem limite depois de uma busca.
     */
    val SOBREPOSTOS = setOf(
        "com.google.android.katniss", "com.google.android.inputmethod.latin", "com.google.android.tvkeyboard",
        "com.google.android.gms", "com.google.android.gsf", "com.google.android.permissioncontroller",
        "com.android.permissioncontroller", "android", "com.android.systemui",
        // As Configurações do Google TV abrem como painel do lado, com o app de antes visível atrás.
        "com.android.tv.settings",
    )

    /**
     * Nossas Activities que são painel ou aviso por cima de outra tela (tema translúcido): o painel rápido (BACK
     * segurado), timer, lembrete, pergunta, atalho de voz, confirmações e aviso de saúde. Ao fechar, o app de baixo não
     * manda evento: contar como "frente" soltava a conta e pulava a pausa (revisão do 2º turno do #801).
     */
    /**
     * As Configurações só são translúcidas no estilo "painel ao lado" (fora do alto contraste): no outro estilo o
     * SidePanel.janela as deixa opacas, o app de baixo para e elas viram a frente (revisão do #812).
     */
    const val CONFIG = "ConfigLauncherActivity"
    fun sobrepostos(configTranslucida: Boolean): Set<String> =
        if (configTranslucida) NOSSOS_SOBREPOSTOS else NOSSOS_SOBREPOSTOS - CONFIG

    val NOSSOS_SOBREPOSTOS = setOf(
        "PainelRapidoActivity", "TimerActivity", "LembreteActivity", "PerguntaTvActivity", "AtalhoVozActivity",
        "ConfirmarIaActivity", "ConfirmarRoteadorActivity", "SaudeAvisoActivity", "AcessibilidadeAvisoActivity", "ArquivosAvisoActivity", "NotificacaoAvisoActivity", "ListasTermosActivity",
        // Revisão do #806: as Configurações (painel ao lado, abre pelo painel rápido e pela coluna do player), cuidar da
        // tela, rotina de acordar, guardar dados, ajuste fino e posição dos widgets também são translúcidas.
        // KidsBreakSobrepostosTest confere que toda Activity translúcida do manifesto está aqui.
        "ConfigLauncherActivity", "CuidarTelaActivity", "RotinaAcordarActivity", "GuardarDadosActivity",
        "FineTuneActivity", "WidgetLayoutActivity",
    )

    /**
     * Esta janela muda o que está na frente para a pausa? Não quando é sobreposta ([SOBREPOSTOS] + [teclados], os
     * teclados instalados) nem, no nosso pacote, quando não é uma Activity (a CaixaTv de busca ou de filtros sobre o
     * player chega como `android.app.Dialog`; ao fechar, o player não manda evento). Nesses casos vale a tela de antes.
     */
    fun mudaAFrente(pacote: String?, classe: String?, nossos: Set<String>, teclados: Set<String> = emptySet(),
                    sobrepostos: Set<String> = NOSSOS_SOBREPOSTOS): Boolean {
        if (pacote == null || pacote in SOBREPOSTOS || pacote in teclados) return false
        if (pacote in nossos) return classe?.endsWith("Activity") == true && classe.substringAfterLast('.') !in sobrepostos
        if (pacote == LAUNCHER_GOOGLE) return classe?.contains(".dashboard.") != true   // o painel dele é lateral
        return true
    }

    /**
     * O app da frente conta na pausa? Regra PRÓPRIA (revisão do #797): a do tempo de tela isenta o nosso pacote inteiro
     * e a HOME do Google, e o modo infantil mora justamente no nosso player (TV ao vivo, Filmes, Séries) e nos jogos.
     * [nossos] = nossos pacotes; [classe] = a Activity da frente (nome completo ou simples); [isentos] = os essenciais da
     * hora de dormir (teclado, sistema, Configurações); [permitidos] = os liberados pelos pais na hora de dormir.
     */
    fun conta(pacote: String?, classe: String?, nossos: Set<String>, isentos: Set<String>, permitidos: Set<String>): Boolean {
        if (pacote == null) return false
        if (pacote in nossos) return classe?.substringAfterLast('.') in NOSSAS_QUE_CONTAM
        if (pacote == LAUNCHER_GOOGLE) return classe != null && LAUNCHER_GOOGLE_ISENTAS.none { classe.contains(it) }
        return pacote !in isentos && pacote !in permitidos
    }

    /** O próximo degrau de [lista] a partir de [atual] (+1 = sobe, -1 = desce, dá a volta); fora da lista, o vizinho na direção. */
    fun proximo(lista: List<Int>, atual: Int, delta: Int): Int {
        val i = lista.indexOf(atual)
        if (i >= 0) return lista[Math.floorMod(i + delta, lista.size)]
        return if (delta > 0) lista.firstOrNull { it > atual } ?: lista.first()
        else lista.lastOrNull { it < atual } ?: lista.last()
    }

    /** X válido: um dos [USOS] (valor estranho de um backup antigo ou do adb = desligada). */
    fun usoValido(min: Int): Int = if (min in USOS) min else PADRAO_USO

    /** Y válido: um dos [DESCANSOS]. */
    fun descansoValido(min: Int): Int = if (min in DESCANSOS) min else PADRAO_DESCANSO

    /**
     * O estado e a marca, mais a hora do sistema do tique ([parede], para saber quanto a TV ficou desligada) e se a tela
     * estava apagada nele ([apagada], o começo de [maiorApagadaMs]). Os campos novos vão no fim: um texto antigo
     * (5 ou 7 campos) ainda é lido. [pendente] = um reinício espera a hora certa ([aoReiniciar]).
     */
    fun escrever(e: Estado, marca: Long, parede: Long = 0L, apagada: Boolean = false, pendente: Boolean = false,
                 boot: Int = 0, melhor: Long = 0L, espera: Espera = Espera()): String =
        "${e.fase.name};${e.usoMs};${e.paradoMs};${e.descansoMs};$marca;$parede;${if (apagada) 1 else 0}" +
            (if (pendente || boot > 0 || melhor > 0L) ";${if (pendente) 1 else 0};$boot;${maxOf(melhor, parede)}" else "") +
            if (pendente && espera != Espera()) ";${espera.usoMs},${espera.paradoMs},${if (espera.acendeu) 1 else 0},${if (espera.descansou) 1 else 0},${espera.inicioApagadaMs}" else ""

    /** O que a espera da hora certa já viu (campo 11, só com o reinício pendente; [resolverEspera]). */
    fun lerEspera(texto: String?): Espera {
        if (!reinicioPendente(texto)) return Espera()
        val c = texto.orEmpty().split(';').getOrNull(10)?.split(',') ?: return Espera()
        fun n(i: Int) = (c.getOrNull(i)?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        return Espera(n(0), n(1), c.getOrNull(2) == "1", c.getOrNull(3) == "1", n(4))
    }

    /**
     * A maior hora certa já gravada (campo 10, nunca zerado; ou a [parede] de um texto antigo): o piso do
     * [relogioValido]. A [parede] vira 0 quando a hora do tique não vale, e o piso não pode sumir junto (revisão do 3º
     * turno, 2ª passada).
     */
    fun lerMelhor(texto: String?): Long {
        val p = texto.orEmpty().split(';')
        return maxOf((p.getOrNull(9)?.toLongOrNull() ?: 0L).coerceAtLeast(0L), lerTique(texto).first)
    }

    /** A conta de boots do tique gravado ([reiniciouPelaConta]); texto antigo: 0. */
    fun lerBoot(texto: String?): Int = (texto.orEmpty().split(';').getOrNull(8)?.toIntOrNull() ?: 0).coerceAtLeast(0)

    /** Um reinício ainda espera a hora certa ([aoReiniciar])? Campo 8, só escrito quando sim (texto antigo: não). */
    fun reinicioPendente(texto: String?): Boolean = texto.orEmpty().split(';').getOrNull(7) == "1"

    /** A hora do sistema e a tela apagada do último tique gravado; texto antigo ou estragado: (0, false). */
    fun lerTique(texto: String?): Pair<Long, Boolean> {
        val p = texto.orEmpty().split(';')
        return ((p.getOrNull(5)?.toLongOrNull() ?: 0L).coerceAtLeast(0L)) to (p.getOrNull(6) == "1")
    }

    /** O estado gravado e a marca dele; texto vazio ou estragado = o início, sem marca. */
    fun ler(texto: String?): Pair<Estado, Long> {
        val p = texto.orEmpty().split(';')
        val fase = Fase.entries.firstOrNull { it.name == p.getOrNull(0) } ?: return INICIO to 0L
        fun n(i: Int) = (p.getOrNull(i)?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        return Estado(fase, n(1), n(2), n(3)) to n(4)
    }
}
