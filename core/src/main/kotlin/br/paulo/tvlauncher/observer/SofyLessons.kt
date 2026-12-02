package br.paulo.tvlauncher.observer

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
    }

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
    )

    const val MAX_DETAIL = 60

    fun note(b: Book, l: Lesson, at: Long, detail: String = ""): Book {
        val c = b.counts[l] ?: Count(first = at)
        val novo = c.copy(n = c.n + 1, first = if (c.first == 0L) at else minOf(c.first, at), last = maxOf(c.last, at),
            detail = detail.take(MAX_DETAIL).ifEmpty { c.detail })
        val pend = if (l == Lesson.INSTALL_SYSTEM_MEMORY && b.pendingInstallAt == 0L) at else b.pendingInstallAt
        return b.copy(counts = b.counts + (l to novo), pendingInstallAt = pend)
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
        .put("pending_install_at", b.pendingInstallAt).put("exits_seen_until", b.exitsSeenUntil)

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
            counts = map("counts") { Count(it.optInt("n"), it.optLong("first"), it.optLong("last"), it.optString("detail").take(MAX_DETAIL)) },
            cures = map("cures") { Score(it.optInt("hit"), it.optInt("miss")) },
            pendingInstallAt = o.optLong("pending_install_at"), exitsSeenUntil = o.optLong("exits_seen_until"),
        )
    }

    /** Uma linha por lição vista, para o relatório do adb. */
    fun report(b: Book): String = if (b.counts.isEmpty()) "nenhuma lição disparou" else
        b.counts.entries.sortedByDescending { it.value.last }.joinToString("\n") { (l, c) ->
            val aposta = l.cure?.let { t -> b.cures[l].let { s -> "; aposta em sombra ${t.name.lowercase()} (acertos ${s?.hit ?: 0}, erros ${s?.miss ?: 0})" } } ?: ""
            "${l.name.lowercase()}: ${c.n} vez(es), última ${c.last}${if (c.detail.isNotEmpty()) " (${c.detail})" else ""}$aposta"
        }
}
