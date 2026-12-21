package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.optTextOrNull
import org.json.JSONObject

/**
 * As lições da caça de defeitos (Paulo, 02/12/2026: "ensina isso tudo pra Sofy"). Cada defeito que uma pessoa achou e
 * consertou vira uma LIÇÃO: a TV reconhece sozinha se ele voltar e guarda a contagem, a última vez e um detalhe curto
 * sem dado pessoal.
 *
 * Por quê: o conserto do código vale para o defeito que já se conhecia. Se o mesmo tipo de falha voltar por outro
 * caminho (outra versão, outra TV), quem perceberia de novo seria uma pessoa. Para quê: a Sofy perceber primeiro e
 * contar no relatório, no Diário e na rede de Sofys (só contagens).
 *
 * Com que cuidado: tudo começa em SOMBRA, como as receitas ([SofyRecipes]). Uma lição pode ter um conserto aposto
 * ([Lesson.cure], uma ferramenta da caixa fechada [SofyRepair.Tool]); a Sofy NÃO aplica. Ela só confere depois se a
 * aposta teria acertado ([judgeInstallCure]) e guarda o placar. Usar de verdade é um passo à parte, com o Paulo.
 * As lições emitem "sofy.lesson_*" no barramento, que de propósito não abre caso no [SofyRepair] (ver SOFY_DEFECTS).
 * Pura: SofyLessonsTest. A parte Android é SofyLessonsTv.
 */
object SofyLessons {
    enum class Lesson(val cure: SofyRepair.Tool?) {
        /**
         * Sala, 01/12/2026: a atualização falhou com INSTALL_PARSE_FAILED_NOT_APK e o APK estava íntegro. No logcat,
         * "system_server: Failed to mmap file 'resources.arsc'": o system_server de 32 bits não achou memória contínua
         * para o arquivo de ~10 MB. Reiniciar a TV resolveu. Aposta em sombra: reiniciar (de madrugada, TV parada).
         */
        INSTALL_SYSTEM_MEMORY(SofyRepair.Tool.REBOOT),
        /** Falta espaço: o Observer já acusa disco baixo (LOW_DISK); aqui fica a prova de que travou a atualização. */
        INSTALL_NO_STORAGE(null),
        /** Assinatura diferente da instalada: nunca se resolve sozinho (e nunca desinstalar para "consertar"). */
        INSTALL_SIGNATURE(null),
        /** Qualquer outra recusa do instalador: fica o código do erro, para a próxima caça. */
        INSTALL_OTHER(null),
        /**
         * Sala, 01/12/2026 01:48: ANR "Input dispatching timed out (Application does not have a focused window)". Uma
         * tecla chegou quando a tela do launcher ainda não tinha janela com foco. Um caso só; sem conserto conhecido.
         */
        ANR_NO_FOCUS(null),
        /** Travou por outro motivo. */
        ANR_OTHER(null),
        /** Sala, 01/12/2026: o :player ficou 10 s sem subir e morreu com "start timeout" (FilmesActivity preta 40 s). */
        PROCESS_START_TIMEOUT(null),
        /** Um processo nosso auxiliar (:player, :browser...) fechado pelo sistema por falta de memória. */
        AUX_KILLED_LOW_MEMORY(null),
        /**
         * Defeito #936 (02/12/2026): o :browser regravava o contador do PIN dos pais com a cópia dele, o bloqueio
         * zerava e dava para tentar sem fim. Aqui: um erro novo com número menor ou igual ao anterior, sem acerto no
         * meio ([pinWentBack], pelo rastro do [br.paulo.tvlauncher.family.PinTrail]).
         */
        PIN_COUNTER_WENT_BACK(null),
        /**
         * Texto da HOME cortado, sumido ou por cima de outro (a hora da ilha sobre "Rede", 01/12/2026). A conferência das
         * telas de madrugada não lia a HOME; agora lê, e o que achar fica aqui, em sombra: sem caso de conserto e sem
         * issue (a HOME muda com os dados da casa e ainda não se sabe quanto disso é falso alarme).
         */
        HOME_SCREEN_DEFECT(null),
        /**
         * Uma rota do painel que já pediu o PIN (403 precisaPin) depois deu certo para uma sessão SEM o PIN (defeito do
         * #931: "descongelar" mudava o sistema sem pedir o PIN). Em sombra; o conserto é no código.
         */
        PANEL_CHANGE_WITHOUT_PIN(null),
        /**
         * HOME lenta (#714): o custo FIXO de cada quadro na RenderThread ("issue draw commands", ~7 ms na Sala) subiu em
         * relação às rodadas anteriores desta TV. A caça mostrou que o peso é esse custo, não a quantidade de quadros
         * nem a área: é ele que a Sofy acompanha. Em sombra; o conserto é no desenho.
         */
        HOME_DRAW_COST_UP(null),
        /**
         * Modo infantil do navegador: um site fora da lista terminou de carregar sem o navegador ter parado (#935: o envio
         * de formulário, POST, não passava pelo filtro). Vem do processo :browser pelo barramento, sem o endereço.
         */
        KIDS_SITE_LOADED(null),
        /**
         * VPN da casa: o mesmo app recusou o "sempre ativa" duas vezes seguidas (#933: a escolha voltava e o OK caía no
         * mesmo app, sem chegar aos outros nem a "nenhuma"). Em sombra.
         */
        VPN_SAME_REFUSAL(null),
        /** Algarismos latinos e árabes no mesmo texto de uma tela (#967). O detalhe é o nome da tela. */
        SCREEN_DIGITS_MIXED(null),
        /** Hora escrita fora do 12/24 h da TV numa tela (#968, #973). O detalhe é o nome da tela. */
        SCREEN_CLOCK_FORMAT(null),
        /**
         * HOME engasgando: a parte de quadros lentos de uma rodada dobrou em relação às anteriores desta TV (#926: a
         * troca de mundo nova levou de 3% a 24% de quadros lentos na Sala). Em sombra.
         */
        HOME_JANK_UP(null),
        /**
         * Uma lista guardada pulou itens ao ler (#974/#975: antes um item estragado zerava a lista e a gravação seguinte
         * salvava vazia). O detalhe é o nome da lista e quantos itens. Em sombra.
         */
        STORE_ITEM_SKIPPED(null),
        /** Em 12 h, uma tela com duas horas ou mais sem AM/PM (#968). O detalhe é o nome da tela. Em sombra. */
        SCREEN_CLOCK_NO_AMPM(null),
        /**
         * A troca de mundo da barra engasgou: a parte de quadros lentos DURANTE as trocas dobrou em relação às rodadas
         * anteriores desta TV (#926/#966: de 3-4% a 19-23% na Sala; #982/#986 voltaram). Em sombra.
         */
        WORLD_SWITCH_JANK_UP(null),
        /** Uma tela com frase de buraco, onde um valor veio vazio ("Começou agora, em .", #984). Detalhe = a tela. Em sombra. */
        SCREEN_EMPTY_SLOT(null),
        /**
         * Quadros pedidos sem desenhar (#996: animação das Configurações presa pedia quadro a cada vsync depois de uma troca
         * de aba). O detalhe são os números da janela medida. Em sombra.
         */
        FRAMES_WITHOUT_DRAWING(null),
        /** Um site falhou 5 vezes seguidas com a internet viva (#1003). Detalhe: domínio curto ou "lan". Em sombra. */
        NETWORK_HOST_FAILING(null),
        /** O navegador passou de [BROWSER_PSS_MB] MB (#993: só a aba ativa deveria estar viva). Em sombra. */
        BROWSER_MEMORY_HIGH(null),
        /** Abriu uma segunda tela do navegador por cima da primeira, e as abas pareceram sumir (#1005). Em sombra. */
        BROWSER_SECOND_SCREEN(null),
        /**
         * O renderizador de uma página do navegador morreu (página pesada estourou a memória, ou o sistema o matou) e a tela
         * trocou o WebView em vez de cair o :browser inteiro (revisão 02/12/2026, achado F2). Vem pelo barramento. Em sombra.
         */
        BROWSER_RENDERER_GONE(null),
        /** Uma tela foi recriada por mudança de configuração (#992: o controle desconectou). Detalhe: a tela. Em sombra. */
        SCREEN_RECREATED(null),
        /**
         * Bitmaps vivos do processo acima de [IMAGE_LIVE_MB] MB no livro de imagens (#1023: agora com os ícones do sistema;
         * a HOME de 32 bits perde para o low memory killer). Detalhe: total e a origem (área/arquivo) que mais pesa. Em sombra.
         */
        IMAGE_MEMORY_HIGH(null),
        /**
         * Uma tela com focáveis sem nome para o TalkBack (#1035, auditoria de acessibilidade da Design 2): sem texto, descrição
         * nem filho com texto. Detalhe: o nome da tela (código) e quantos. Em sombra; o conserto é a contentDescription.
         */
        SCREEN_FOCUS_UNNAMED(null),
        /**
         * O processo da HOME passou de [SLEEP_PSS_MB] MB com o protetor de tela aberto (#1053: a Sala media 245 a 279 MB; o
         * descanso devia soltar o fundo de baixo e decodificar a foto em 1920x1080). Detalhe: o valor e o teto. Em sombra.
         */
        SLEEP_MEMORY_HIGH(null),
        /**
         * Um tipo de evento do barramento que só falhou, [ALWAYS_FAILS_MIN] vezes ou mais em 24 h, sem um único sucesso (#1061:
         * `device.audio_route` falhou 31 de 31 vezes na Sala porque "não medido" era marcado como erro). Quase sempre é a
         * marcação do evento que está errada, não a TV. Detalhe: o tipo (código) e a contagem. Em sombra.
         */
        EVENT_ALWAYS_FAILS(null),

        /**
         * #1069: o painel envia vídeos para o descanso e a ordem do palco põe um vídeo primeiro, então todo descanso que
         * monta o palco com vídeo devia tocar pelo menos um. Vários descansos com vídeo na lista e nenhum tocado = vídeo
         * enviado e nunca visto (formato que o decodificador recusa, arquivo ilegível, palco que pula vídeo). Em sombra.
         */
        SLEEP_VIDEO_NEVER_PLAYED(null),

        /**
         * #1084: três telas (player, host de widgets, SomNoFone) ficavam presas na memória depois de fechadas; numa TV que
         * roda por semanas isso enche o processo. Tela destruída há mais de 10 min e ainda alcançável (WeakReference não
         * limpou) em 2 ou mais cópias da mesma classe = vazamento. Detalhe: classe e contagem. Em sombra.
         */
        SCREEN_LEAKED(null),

        /**
         * #1092, Sala 02/12/2026: o espaço interno caiu 243 MB em ~1 h (downloads de 45 MB repetidos sem espaço) e chegou a
         * ~222 MB. A tendência por dia (DiskTrend) só avisa em dias; esta pega a queda de horas. Detalhe: quanto caiu, em
         * quanto tempo e o que sobrou. Em sombra (a causa conhecida, o Atualizador, tem conserto próprio).
         */
        DISK_FALLING_FAST(null),
        /**
         * Proposta 5 (03/12/2026): na conferência das telas de madrugada, OK no item com foco e nada mudou (nem janela,
         * nem foco, nem texto; [SofyContentCheck.botaoMudo]). Só em telas onde o OK apenas navega. Detalhe: a tela.
         */
        SCREEN_MUTE_BUTTON(null),
    }

    /** Queda (MB) dentro da janela e livre (MB) abaixo do qual a queda vira a lição DISK_FALLING_FAST. */
    const val DISK_DROP_MB = 150
    const val DISK_LOW_MB = 1024
    const val DISK_WINDOW_MS = 12 * 3_600_000L

    /** Intervalo mínimo entre duas medidas guardadas do espaço livre. */
    const val DISK_SAMPLE_GAP_MS = 30 * 60_000L

    /**
     * Guarda uma medida do espaço livre ([at], [mb]) na lista própria ([samples], mais antiga primeiro): no máximo uma a cada
     * [DISK_SAMPLE_GAP_MS], só as da janela de [DISK_WINDOW_MS]. Antes eram eventos `disk_free` no barramento: 48 linhas por
     * dia (336 na semana) num registro de 500 linhas empurravam para fora o `tv_ligou`, o PIN e os alarmes (caça 02/12/2026).
     */
    fun diskSample(samples: List<Pair<Long, Long>>, at: Long, mb: Long): List<Pair<Long, Long>> {
        val last = samples.lastOrNull()
        val base = if (last != null && at >= last.first && at - last.first < DISK_SAMPLE_GAP_MS) samples else samples + (at to mb)
        return base.filter { at - it.first in 0..DISK_WINDOW_MS }
    }

    /** "at:mb,at:mb". Itens estragados são pulados. */
    fun diskSamplesToString(samples: List<Pair<Long, Long>>): String = samples.joinToString(",") { "${it.first}:${it.second}" }
    fun diskSamplesOf(s: String?): List<Pair<Long, Long>> = s.orEmpty().split(',').mapNotNull { p ->
        val a = p.substringBefore(':', "").toLongOrNull(); val b = p.substringAfter(':', "").toLongOrNull()
        if (a == null || b == null) null else a to b
    }.sortedBy { it.first }

    /**
     * Detalhe da lição DISK_FALLING_FAST, ou null. As medidas são as de [diskSample] (MB livres, uma a cada 30 min). Conta a
     * queda do maior valor da janela até a última medida; com bastante espaço livre não é urgente.
     */
    fun diskFalling(samples: List<Pair<Long, Long>>, now: Long): String? {
        val m = samples.filter { now - it.first in 0..DISK_WINDOW_MS }.sortedBy { it.first }
        if (m.size < 2) return null
        val (lastAt, last) = m.last()
        val peak = m.dropLast(1).maxByOrNull { it.second } ?: return null
        val drop = peak.second - last
        if (drop < DISK_DROP_MB || last >= DISK_LOW_MB) return null
        val min = ((lastAt - peak.first) / 60_000L).coerceAtLeast(1)
        return "$drop MB em ${if (min >= 90) "${min / 60} h" else "$min min"} (livre $last MB)"
    }

    /** Cópias da mesma tela destruída e ainda na memória para virar a lição SCREEN_LEAKED (1 pode ser só o GC atrasado). */
    const val SCREEN_LEAK_MIN = 2

    /** As telas que contam como vazamento (todas, para [noteState] saber qual é nova). */
    fun screenLeakKeys(stuck: Map<String, Int>): Set<String> = stuck.filter { it.value >= SCREEN_LEAK_MIN }.keys

    /** Detalhe da lição SCREEN_LEAKED, ou null. Só as 3 piores classes. */
    fun screenLeak(stuck: Map<String, Int>): String? {
        val worst = stuck.filter { it.value >= SCREEN_LEAK_MIN }.entries.sortedByDescending { it.value }.take(3)
        return if (worst.isEmpty()) null else worst.joinToString(", ") { "${it.key} x${it.value}" }
    }

    /** Descansos com vídeo na lista, sem nenhum vídeo tocado, para virar a lição SLEEP_VIDEO_NEVER_PLAYED. */
    const val VIDEO_STAGES_MIN = 3

    /**
     * Detalhe da lição SLEEP_VIDEO_NEVER_PLAYED, ou null. O descanso emite HOUSE `sleep_stage` (detalhe "videos=M", M = vídeos
     * na lista) ao montar o palco e HOUSE `sleep_video` uma vez por descanso, quando o 1º quadro de um vídeo APARECEU na tela
     * (antes o evento saía ao criar a camada, pelo nome do arquivo, e um vídeo que o decodificador recusava contava como
     * tocado; caça 02/12/2026). Só o ok conta como tocado.
     */
    fun videoNeverPlayed(events: List<SofyBus.Event>, since: Long): String? {
        val mine = events.filter { it.at >= since && it.source == SofyBus.Source.HOUSE }
        val stages = mine.count { it.kind == "sleep_stage" && (it.detail.removePrefix("videos=").toIntOrNull() ?: 0) > 0 }
        val played = mine.count { it.kind == "sleep_video" && it.ok }
        return if (stages < VIDEO_STAGES_MIN || played > 0) null else "$stages descansos com vídeo, 0 tocados"
    }

    /** Quantas falhas, todas sem sucesso, para um tipo de evento virar a lição EVENT_ALWAYS_FAILS. */
    const val ALWAYS_FAILS_MIN = 10

    /** Fontes que só falham por natureza: as lições da própria Sofy, as quedas e a rede (que tem NETWORK_HOST_FAILING). */
    val ALWAYS_FAILS_SKIP_SOURCES = setOf(SofyBus.Source.SOFY, SofyBus.Source.CRASH, SofyBus.Source.NETWORK)

    /**
     * Tipos de evento que existem só para contar uma falha (não há o "ok" deles): dez seguidos é a casa avisando, não a
     * marcação errada. Sem esta lista, dez PINs errados no painel num dia viravam "o evento está marcado errado" e o sinal
     * de alguém tentando adivinhar o PIN sumia (caça 02/12/2026). SofyLessonsTest confere que todo `emit(..., ok = false)`
     * com tipo fixo fora das fontes acima está aqui.
     */
    val FAILURE_ONLY_KINDS = setOf("house.panel_pin_wrong", "device.key_stuck", "device.battery_low", "device.remote_stuck",
        "update.google_broke", "plugin.disabled")

    /**
     * Detalhe da lição EVENT_ALWAYS_FAILS, ou null. Fora da conta o que falha por natureza ([ALWAYS_FAILS_SKIP_SOURCES] e
     * [FAILURE_ONLY_KINDS]). Só os 3 piores, para o texto não crescer.
     */
    fun alwaysFailing(events: List<SofyBus.Event>, since: Long): String? {
        val worst = alwaysFailingKinds(events, since).take(3)
        return if (worst.isEmpty()) null else worst.joinToString(", ") { "${it.first} x${it.second}" }
    }

    /** Todos os tipos que só falharam desde [since], o pior primeiro (para [noteState] saber qual é novo). */
    fun alwaysFailingKinds(events: List<SofyBus.Event>, since: Long): List<Pair<String, Int>> =
        events.filter { it.at >= since && it.source !in ALWAYS_FAILS_SKIP_SOURCES && it.key !in FAILURE_ONLY_KINDS }.groupBy { it.key }
            .filter { (_, v) -> v.size >= ALWAYS_FAILS_MIN && v.none { it.ok } }
            .map { (k, v) -> k to v.size }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })

    /** Teto do processo com o protetor aberto (meta do #1053, medida na Sala com `EXTRAS --es o leveza`). */
    const val SLEEP_PSS_MB = 200

    /** Detalhe da lição SLEEP_MEMORY_HIGH, ou null se não há protetor aberto ou a memória cabe no teto. */
    fun sleepMemory(pssMb: Int, sleeping: Boolean): String? =
        if (!sleeping || pssMb < SLEEP_PSS_MB) null else "$pssMb MB no descanso (teto $SLEEP_PSS_MB)"

    /** Detalhe da lição SCREEN_FOCUS_UNNAMED, ou null se todos os focáveis da tela têm nome. */
    fun unnamedFocus(screen: String, count: Int): String? = if (count <= 0) null else "$screen: $count sem nome"

    /** Teto dos bitmaps vivos no livro de imagens (chute inicial, a calibrar com `EXTRAS --es o leveza` na Sala). */
    const val IMAGE_LIVE_MB = 150

    /** Detalhe da lição IMAGE_MEMORY_HIGH, ou null se o total vivo cabe no teto. Só origens (código), nunca nomes de apps. */
    fun imageMemory(lines: List<br.paulo.tvlauncher.image.ImageTally.Line>): String? {
        val total = lines.sumOf { it.bytes }
        if (total < IMAGE_LIVE_MB * 1_048_576L) return null
        val top = lines.maxByOrNull { it.bytes } ?: return null
        return "${total / 1_048_576} MB vivos; maior ${top.origin} ${top.bytes / 1_048_576} MB"
    }

    /** Teto da memória do processo do navegador: uma página viva custa 170 a 290 MB na TV de 32 bits (#993). */
    const val BROWSER_PSS_MB = 450

    /** Códigos do PackageInstaller (copiados para esta parte ser pura; os valores são da API pública e não mudam). */
    const val STATUS_SUCCESS = 0
    const val STATUS_FAILURE_CONFLICT = 5
    const val STATUS_FAILURE_STORAGE = 6

    /** Motivos do ApplicationExitInfo (idem). */
    const val REASON_LOW_MEMORY = 3
    const val REASON_ANR = 6
    const val REASON_INITIALIZATION_FAILURE = 7

    private val INSTALL_CODE = Regex("INSTALL_[A-Z_]+")

    /** Só o código do erro (ex.: INSTALL_PARSE_FAILED_NOT_APK): a mensagem inteira traz caminhos de arquivo. */
    fun installCode(msg: String?): String = msg?.let { INSTALL_CODE.find(it)?.value } ?: ""

    /** A causa de uma instalação recusada. Null = deu certo (ou ainda espera alguém confirmar). */
    fun installCause(status: Int, msg: String?): Lesson? {
        if (status == STATUS_SUCCESS || status < 0) return null
        val m = msg.orEmpty()
        val code = installCode(m)
        return when {
            // O APK está certo (o Atualizador confere o SHA-256 antes de instalar): "não é APK" e "mmap" são o
            // system_server sem memória para abrir o arquivo, não o arquivo.
            code == "INSTALL_PARSE_FAILED_NOT_APK" || m.contains("mmap", ignoreCase = true) -> Lesson.INSTALL_SYSTEM_MEMORY
            status == STATUS_FAILURE_STORAGE || code == "INSTALL_FAILED_INSUFFICIENT_STORAGE" -> Lesson.INSTALL_NO_STORAGE
            status == STATUS_FAILURE_CONFLICT || code == "INSTALL_FAILED_UPDATE_INCOMPATIBLE" ||
                code == "INSTALL_PARSE_FAILED_NO_CERTIFICATES" || code == "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES" -> Lesson.INSTALL_SIGNATURE
            else -> Lesson.INSTALL_OTHER
        }
    }

    /**
     * Uma saída de processo NOSSO (ApplicationExitInfo) que é uma lição. [process] = nome do processo ("pacote" ou
     * "pacote:player"). Quedas comuns (crash) já vão às Vitais e ao barramento: aqui só o que a caça ensinou.
     */
    fun exitCause(reason: Int, description: String?, process: String, ourPackage: String): Lesson? {
        val d = description.orEmpty()
        val aux = process.startsWith("$ourPackage:")
        return when {
            d.contains("start timeout", ignoreCase = true) -> Lesson.PROCESS_START_TIMEOUT
            reason == REASON_ANR -> if (d.contains("focused window", ignoreCase = true)) Lesson.ANR_NO_FOCUS else Lesson.ANR_OTHER
            reason == REASON_INITIALIZATION_FAILURE && aux -> Lesson.PROCESS_START_TIMEOUT
            reason == REASON_LOW_MEMORY && aux -> Lesson.AUX_KILLED_LOW_MEMORY
            else -> null
        }
    }

    /** O detalhe guardado: o que ajuda a próxima caça e nada pessoal (nada de caminho, conta ou endereço). */
    fun exitDetail(process: String, ourPackage: String): String =
        if (process.startsWith("$ourPackage:")) process.substringAfter(':').take(30) else "main"

    // ---------------------------------------------------------------- o contador do PIN

    /** Erros mais velhos que isto o contador esquece sozinho (TentativasPin.ESQUECER_MS): voltar a 1 aí é normal. */
    const val PIN_FORGET_MS = 24 * 60 * 60_000L

    data class PinBack(val at: Long, val area: String, val before: Int, val now: Int)

    /**
     * O contador do PIN voltou para trás? Lê o rastro ("sofy.pin_wrong" com "área:erros" e "sofy.pin_ok" com a área) na
     * ordem do tempo. Erro novo com número menor ou igual ao do erro anterior da mesma área, sem acerto no meio e antes do
     * contador esquecer sozinho = alguém regravou o contador por cima. Não pega quem zera o contador para 0 sem errar
     * de novo (isso parece um acerto).
     */
    fun pinWentBack(events: List<SofyBus.Event>): List<PinBack> {
        val last = HashMap<String, Pair<Int, Long>>()
        val out = ArrayList<PinBack>()
        for (e in events.filter { it.source == SofyBus.Source.SOFY }.sortedBy { it.at }) {
            when (e.kind) {
                "pin_ok" -> last.remove(e.detail)
                "pin_wrong" -> {
                    val area = e.detail.substringBeforeLast(':', "")
                    val n = e.detail.substringAfterLast(':').toIntOrNull() ?: continue
                    if (area.isEmpty()) continue
                    val prev = last[area]
                    if (prev != null && n <= prev.first && e.at - prev.second < PIN_FORGET_MS) out += PinBack(e.at, area, prev.first, n)
                    last[area] = n to e.at
                }
            }
        }
        return out
    }

    /** O resumo da HOME para o detalhe: só os tipos de defeito e quantos (o texto da HOME tem nomes da casa). */
    fun screenDetail(defects: List<String>): String =
        defects.groupingBy { it }.eachCount().entries.sortedBy { it.key }.joinToString(", ") { "${it.key.lowercase()} ${it.value}" }

    // ---------------------------------------------------------------- avisos simples do barramento

    /** Eventos do barramento que já são a lição (vêm de outro processo, que não pode gravar o livro). */
    val BUS_LESSONS = mapOf("kids_site_loaded" to Lesson.KIDS_SITE_LOADED, "browser_memory_high" to Lesson.BROWSER_MEMORY_HIGH,
        "browser_second_screen" to Lesson.BROWSER_SECOND_SCREEN, "browser_renderer_gone" to Lesson.BROWSER_RENDERER_GONE)

    fun busLessons(events: List<SofyBus.Event>): List<Pair<Long, Lesson>> =
        events.filter { it.source == SofyBus.Source.SOFY }.mapNotNull { e -> BUS_LESSONS[e.kind]?.let { e.at to it } }

    /** O detalhe das listas que pularam itens: "sofy_rules 2, sofy_norms 1" (ordem alfabética). */
    fun skipsDetail(skips: Map<String, Int>): String = skips.filterValues { it > 0 }.entries.sortedBy { it.key }.joinToString(", ") { "${it.key} ${it.value}" }

    // ---------------------------------------------------------------- VPN: o mesmo app recusando de novo (#933)

    const val VPN_REPEAT_MS = 10 * 60_000L

    /** A tentativa nova repete a última recusa (mesmo app, recusou, dentro de 10 min)? */
    fun vpnStuck(lastRefused: String, lastAt: Long, pkg: String, pinned: Boolean, now: Long): Boolean =
        !pinned && pkg.isNotEmpty() && pkg == lastRefused && now - lastAt in 0 until VPN_REPEAT_MS

    // ---------------------------------------------------------------- painel: mudança sem PIN (#931)

    /**
     * Rotas que respondem "precisaPin" conforme o CORPO ou o estado (a mesma rota pode pedir ou não): ficam de fora para
     * não acusar à toa. As ideias e os Extras pedem o PIN só para algumas chaves; a cena e o recado têm token próprio.
     */
    private val PANEL_BODY_DEPENDENT = listOf("/api/ideias", "/api/extras", "/cena/", "/recado/")
    const val PANEL_LEARNED_MAX = 300

    /** A chave da rota que a Sofy aprende (só na memória da TV), ou null para as que ficam de fora. */
    fun panelRoute(method: String, path: String): String? =
        if (!path.startsWith("/api/") || PANEL_BODY_DEPENDENT.any { path.startsWith(it) }) null else "$method ${path.take(120)}"

    /** O detalhe que se guarda: método e as duas primeiras partes do caminho (o resto pode ter nome de arquivo). */
    fun panelFamily(route: String): String {
        val (m, p) = route.split(' ', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return "$m /" + p.trim('/').split('/').take(2).joinToString("/")
    }

    /**
     * Uma resposta do painel. Recusa com precisaPin ensina que a rota é sensível; 2xx numa rota já aprendida, para sessão
     * sem PIN e sem PIN no corpo (as rotas que conferem o PIN no próprio pedido), é a lição. Devolve o conjunto novo e se
     * acusou.
     */
    fun panelSaw(learned: Set<String>, route: String, code: Int, pinRefused: Boolean, elevated: Boolean, bodyHasPin: Boolean): Pair<Set<String>, Boolean> = when {
        pinRefused -> (if (route in learned || learned.size >= PANEL_LEARNED_MAX) learned else learned + route) to false
        code in 200..299 && !elevated && !bodyHasPin && route in learned -> learned to true
        else -> learned to false
    }

    // ---------------------------------------------------------------- HOME: custo fixo por quadro (#714)

    /** Rodadas guardadas (cada uma = mediana do issue draw de ~600 quadros da HOME) e o mínimo para comparar. */
    const val DRAW_HISTORY = 12
    const val DRAW_MIN_HISTORY = 5

    /** A rodada nova (microssegundos) subiu: 30% acima da mediana das anteriores E pelo menos 2 ms a mais. */
    fun drawCostRose(history: List<Int>, nowUs: Int): Boolean {
        if (history.size < DRAW_MIN_HISTORY) return false
        val base = history.sorted()[history.size / 2]
        return nowUs > base * 13 / 10 && nowUs - base >= 2_000
    }

    /** Guarda a rodada e diz se subiu (com o detalhe pronto, em ms com uma casa). */
    fun drawRound(b: Book, nowUs: Int): Pair<Book, String?> {
        val rose = drawCostRose(b.drawHistory, nowUs)
        val base = if (b.drawHistory.isEmpty()) 0 else b.drawHistory.sorted()[b.drawHistory.size / 2]
        val nb = b.copy(drawHistory = (b.drawHistory + nowUs).takeLast(DRAW_HISTORY))
        return nb to if (rose) "issue ${ms1(nowUs)} ms (base ${ms1(base)})" else null
    }

    /** Quadros lentos: a rodada nova (porcentagem) é o dobro da mediana das anteriores e pelo menos 10 pontos acima. */
    fun jankRose(history: List<Int>, nowPct: Int): Boolean {
        if (history.size < DRAW_MIN_HISTORY) return false
        val base = history.sorted()[history.size / 2]
        return nowPct >= 2 * base && nowPct - base >= 10
    }

    fun jankRound(b: Book, nowPct: Int): Pair<Book, String?> {
        val rose = jankRose(b.jankHistory, nowPct)
        val base = if (b.jankHistory.isEmpty()) 0 else b.jankHistory.sorted()[b.jankHistory.size / 2]
        val nb = b.copy(jankHistory = (b.jankHistory + nowPct.coerceIn(0, 100)).takeLast(DRAW_HISTORY))
        return nb to if (rose) "lentos $nowPct% (base $base%)" else null
    }

    /**
     * A rodada de quadros vale para as lições de lentidão (02/12/2026)? Logo depois de instalar, antes da nossa compilação AOT,
     * o código roda interpretado: na Sala, HOME_JANK_UP 78% e WORLD_SWITCH_JANK_UP 72% vieram todos com aot "not_yet" e
     * sumiram depois da compilação. Essas rodadas medem a versão ainda crua, não a HOME, e sujariam a base. Depois de 24 h
     * valem de qualquer jeito (TV sem shell nunca compila do nosso jeito; o Android compila na manutenção dele).
     */
    fun roundCounts(aot: String, sinceUpdateMs: Long, sinceTvOnMs: Long = Long.MAX_VALUE): Boolean =
        sinceTvOnMs >= TV_WAKE_QUIET_MS && (aot == "running" || aot == "unknown" || sinceUpdateMs >= FRESH_INSTALL_MS)

    /**
     * A TV que acabou de ligar está com a memória e o disco frios: a HOME desenha lenta nos primeiros minutos mesmo sem defeito
     * (Sala 02/12: 24% e 32% de quadros lentos 42 s e 78 s depois do `tv_ligou`, e as trocas de mundo 9 min depois; 3 lições
     * falsas com o AOT já rodando). As rodadas desse começo não entram nas lições de lentidão.
     */
    const val TV_WAKE_QUIET_MS = 15 * 60_000L

    /** Há quanto tempo a TV ligou, pelo último `tv_ligou` do barramento; sem registro, Long.MAX_VALUE (conta). */
    fun sinceTvOn(events: List<SofyBus.Event>, now: Long): Long =
        events.filter { it.source == SofyBus.Source.HOUSE && it.kind == "tv_ligou" && it.at <= now }
            .minOfOrNull { now - it.at } ?: Long.MAX_VALUE

    const val FRESH_INSTALL_MS = 24 * 3_600_000L

    /** Rodada de trocas de mundo: mesma regra dos quadros lentos ([jankRose]), com o histórico próprio das trocas. */
    fun switchRound(b: Book, nowPct: Int): Pair<Book, String?> {
        val rose = jankRose(b.switchHistory, nowPct)
        val base = if (b.switchHistory.isEmpty()) 0 else b.switchHistory.sorted()[b.switchHistory.size / 2]
        val nb = b.copy(switchHistory = (b.switchHistory + nowPct.coerceIn(0, 100)).takeLast(DRAW_HISTORY))
        return nb to if (rose) "troca lentos $nowPct% (base $base%)" else null
    }

    /**
     * Janela de [windowMs] com [vsyncs] batidas do vsync no fio principal e [draws] desenhos da tela da frente: 30 ou mais
     * batidas por segundo com no máximo 3 desenhos = alguém pede quadro sem mudar nada. Devolve o detalhe, ou null.
     */
    fun frameSpin(vsyncs: Int, draws: Int, windowMs: Long): String? {
        if (windowMs <= 0) return null
        val porSegundo = (vsyncs * 1000L / windowMs).toInt()
        return if (porSegundo >= 30 && draws <= 3) "vsync $porSegundo/s, desenhos $draws" else null
    }

    private fun ms1(us: Int) = "${us / 1000}.${(us % 1000) / 100}"

    // ---------------------------------------------------------------- a aposta em sombra da instalação

    enum class Verdict { HIT, MISS }

    /**
     * A aposta "reiniciar resolve a instalação" ([Lesson.INSTALL_SYSTEM_MEMORY]) confere quando uma versão nova enfim
     * entra ([successAt]). Acertou se a TV reiniciou entre a falha e o sucesso; errou se entrou sem reiniciar (então
     * não era a memória do sistema, ou ela voltou sozinha). Sucesso antes da falha não conta.
     */
    fun judgeInstallCure(failAt: Long, bootAt: Long, successAt: Long): Verdict? {
        if (failAt <= 0 || successAt <= failAt) return null
        return if (bootAt in (failAt + 1) until successAt) Verdict.HIT else Verdict.MISS
    }

    // ---------------------------------------------------------------- o que fica guardado

    data class Count(val n: Int = 0, val first: Long = 0L, val last: Long = 0L, val detail: String = "")
    data class Score(val hit: Int = 0, val miss: Int = 0)
    data class Book(
        val counts: Map<Lesson, Count> = emptyMap(),
        val cures: Map<Lesson, Score> = emptyMap(),
        /** A falha de instalação que espera a próxima versão para conferir a aposta (0 = nenhuma). */
        val pendingInstallAt: Long = 0L,
        /** Até onde as saídas de processo já foram lidas (não contar a mesma duas vezes). */
        val exitsSeenUntil: Long = 0L,
        /** Até onde o barramento já foi lido (rastro do PIN). */
        val busSeenUntil: Long = 0L,
        /** As últimas rodadas da HOME: mediana do issue draw em microssegundos (mais antiga primeiro). */
        val drawHistory: List<Int> = emptyList(),
        /** As últimas rodadas da HOME: porcentagem de quadros lentos (mais antiga primeiro). */
        val jankHistory: List<Int> = emptyList(),
        /** As últimas rodadas de trocas de mundo: porcentagem de quadros lentos durante as trocas. */
        val switchHistory: List<Int> = emptyList(),
        /** As lições de ESTADO que estão valendo agora e o que já foi anotado em cada uma ([noteState]). */
        val active: Map<Lesson, Set<String>> = emptyMap(),
    )

    const val MAX_DETAIL = 60

    fun note(b: Book, l: Lesson, at: Long, detail: String = ""): Book {
        val c = b.counts[l] ?: Count(first = at)
        val novo = c.copy(n = c.n + 1, first = if (c.first == 0L) at else minOf(c.first, at), last = maxOf(c.last, at),
            detail = detail.take(MAX_DETAIL).ifEmpty { c.detail })
        val pend = if (l == Lesson.INSTALL_SYSTEM_MEMORY && b.pendingInstallAt == 0L) at else b.pendingInstallAt
        return b.copy(counts = b.counts + (l to novo), pendingInstallAt = pend)
    }

    /**
     * Lições que olham um ESTADO ou uma janela que anda (memória de imagens, evento que só falha em 24 h, vídeo nunca tocado
     * em 7 dias, disco caindo em 12 h, tela presa, descanso pesado). O autoexame confere a cada 6 h e a cada início do
     * processo; anotar a cada conferência fazia de UMA condição várias "vezes" no relatório e, pelo barramento, um pico de
     * "sofy.lesson_*" nos padrões da casa (caça 02/12/2026). Aqui anota só quando a condição COMEÇA, ou quando entra uma
     * chave nova nela ([keys]: o tipo de evento, a tela; um estado simples usa setOf("")). [keys] vazio/null = a condição
     * acabou: a próxima vez que valer conta de novo. Devolve o livro e se anotou.
     */
    fun noteState(b: Book, l: Lesson, keys: Set<String>?, at: Long, detail: String = ""): Pair<Book, Boolean> {
        if (keys.isNullOrEmpty()) return (if (l in b.active) b.copy(active = b.active - l) else b) to false
        val now = keys.map { it.take(MAX_DETAIL) }.sorted().take(20).toSet()
        val fresh = now - b.active[l].orEmpty()
        val nb = b.copy(active = b.active + (l to now))
        return if (fresh.isEmpty()) nb to false else note(nb, l, at, detail) to true
    }

    /** Uma versão nova entrou: confere a aposta pendente e limpa. */
    fun installed(b: Book, bootAt: Long, now: Long): Pair<Book, Verdict?> {
        val v = judgeInstallCure(b.pendingInstallAt, bootAt, now) ?: return b to null
        val s = b.cures[Lesson.INSTALL_SYSTEM_MEMORY] ?: Score()
        val ns = if (v == Verdict.HIT) s.copy(hit = s.hit + 1) else s.copy(miss = s.miss + 1)
        return b.copy(cures = b.cures + (Lesson.INSTALL_SYSTEM_MEMORY to ns), pendingInstallAt = 0L) to v
    }

    fun toJson(b: Book): JSONObject = JSONObject()
        .put("counts", JSONObject().apply { b.counts.forEach { (l, c) ->
            put(l.name, JSONObject().put("n", c.n).put("first", c.first).put("last", c.last).put("detail", c.detail)) } })
        .put("cures", JSONObject().apply { b.cures.forEach { (l, s) -> put(l.name, JSONObject().put("hit", s.hit).put("miss", s.miss)) } })
        .put("pending_install_at", b.pendingInstallAt).put("exits_seen_until", b.exitsSeenUntil).put("bus_seen_until", b.busSeenUntil)
        .put("draw_history", org.json.JSONArray(b.drawHistory))
        .put("jank_history", org.json.JSONArray(b.jankHistory))
        .put("switch_history", org.json.JSONArray(b.switchHistory))
        .put("active", JSONObject().apply { b.active.forEach { (l, k) -> put(l.name, org.json.JSONArray(k.toList())) } })

    fun fromJson(o: JSONObject?): Book {
        if (o == null) return Book()
        fun <T> map(key: String, f: (JSONObject) -> T): Map<Lesson, T> {
            val m = o.optJSONObject(key) ?: return emptyMap()
            return m.keys().asSequence().mapNotNull { k ->
                val l = Lesson.entries.firstOrNull { it.name == k } ?: return@mapNotNull null
                val v = m.optJSONObject(k) ?: return@mapNotNull null
                l to f(v)
            }.toMap()
        }
        return Book(
            counts = map("counts") { Count(it.optInt("n"), it.optLong("first"), it.optLong("last"), it.optText("detail").take(MAX_DETAIL)) },
            cures = map("cures") { Score(it.optInt("hit"), it.optInt("miss")) },
            pendingInstallAt = o.optLong("pending_install_at"), exitsSeenUntil = o.optLong("exits_seen_until"),
            busSeenUntil = o.optLong("bus_seen_until"),
            drawHistory = o.optJSONArray("draw_history")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty().takeLast(DRAW_HISTORY),
            jankHistory = o.optJSONArray("jank_history")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty().takeLast(DRAW_HISTORY),
            switchHistory = o.optJSONArray("switch_history")?.let { a -> (0 until a.length()).map { a.optInt(it) } }.orEmpty().takeLast(DRAW_HISTORY),
            active = o.optJSONObject("active")?.let { m -> m.keys().asSequence().mapNotNull { k ->
                val l = Lesson.entries.firstOrNull { it.name == k } ?: return@mapNotNull null
                val a = m.optJSONArray(k) ?: return@mapNotNull null
                l to (0 until a.length()).mapNotNull { a.optTextOrNull(it) }.toSet()
            }.toMap() }.orEmpty(),
        )
    }

    /** Uma linha por lição vista, para o relatório do adb. */
    fun report(b: Book): String = if (b.counts.isEmpty()) "nenhuma lição disparou" else
        b.counts.entries.sortedByDescending { it.value.last }.joinToString("\n") { (l, c) ->
            val aposta = l.cure?.let { t -> b.cures[l].let { s -> "; aposta em sombra ${t.name.lowercase()} (acertos ${s?.hit ?: 0}, erros ${s?.miss ?: 0})" } } ?: ""
            "${l.name.lowercase()}: ${c.n} vez(es), última ${c.last}${if (c.detail.isNotEmpty()) " (${c.detail})" else ""}$aposta"
        }
}
