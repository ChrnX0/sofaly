package br.paulo.tvlauncher.family

/**
 * Pausa no modo infantil (01/12/2026, Paulo; o "TV Launcher" da Nextaix tem): usar X minutos seguidos, descansar Y.
 *
 * Porquê: a cota por dia (TempoTela) sozinha deixa a criança ver 2 h seguidas; os pais pedem intervalos.
 * Para quê: depois de X minutos de uso seguido no modo infantil, a TV volta para a HOME e só os apps liberados abrem
 * por Y minutos (descanso dos olhos e do corpo); depois libera sozinha. O PIN dos pais pula a pausa.
 * Como: um relógio de 1 min (KidsBreakTv, no :app, igual ao do TempoTelaTv) chama [tique] com o tempo que passou no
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
     * Depois de a TV reiniciar (desligada da tomada, de madrugada): o uso de antes NÃO é carregado para o dia seguinte
     * (28 min à noite davam pausa 2 min depois de ligar de manhã; revisão do #797). A pausa em curso continua: reiniciar
     * no meio do descanso não pode encerrá-lo.
     */
    fun depoisDeReiniciar(e: Estado): Estado = if (descansando(e)) e else INICIO

    /** Nossas telas que são diversão (contam na pausa); o resto do launcher (HOME, Extras, ajustes) não conta. */
    val NOSSAS_QUE_CONTAM = setOf(
        "PlayerActivity", "FilmesActivity", "SeriesActivity", "VodActivity", "MidiaRedeActivity", "ElencoActivity",
        "AddonsActivity", "ServicosFilmesActivity", "ContinuarActivity", "GravacoesActivity", "RadioActivity",
        "PodcastsActivity", "PodcastPlayerActivity", "JogosActivity", "PlacarActivity", "SessaoJuntoActivity",
    )
    /** A HOME do Google: trailers e vídeos tocam nela; o que importa de sistema (teclado, contas) vive em outros pacotes. */
    const val LAUNCHER_GOOGLE = "com.google.android.apps.tv.launcherx"

    /**
     * O app da frente conta na pausa? Regra PRÓPRIA (revisão do #797): a do tempo de tela isenta o nosso pacote inteiro
     * e a HOME do Google, e o modo infantil mora justamente no nosso player (TV ao vivo, Filmes, Séries) e nos jogos.
     * [nossos] = nossos pacotes; [classe] = a Activity da frente (nome completo ou simples); [isentos] = os essenciais da
     * hora de dormir (teclado, sistema, Configurações); [permitidos] = os liberados pelos pais na hora de dormir.
     */
    fun conta(pacote: String?, classe: String?, nossos: Set<String>, isentos: Set<String>, permitidos: Set<String>): Boolean {
        if (pacote == null) return false
        if (pacote in nossos) return classe?.substringAfterLast('.') in NOSSAS_QUE_CONTAM
        if (pacote == LAUNCHER_GOOGLE) return true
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

    fun escrever(e: Estado, marca: Long): String = "${e.fase.name};${e.usoMs};${e.paradoMs};${e.descansoMs};$marca"

    /** O estado gravado e a marca dele; texto vazio ou estragado = o início, sem marca. */
    fun ler(texto: String?): Pair<Estado, Long> {
        val p = texto.orEmpty().split(';')
        val fase = Fase.entries.firstOrNull { it.name == p.getOrNull(0) } ?: return INICIO to 0L
        fun n(i: Int) = (p.getOrNull(i)?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        return Estado(fase, n(1), n(2), n(3)) to n(4)
    }
}
