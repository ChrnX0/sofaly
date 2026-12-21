package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/**
 * A parte do Android do barramento ([SofyBus]). Um arquivo de texto em filesDir, com trava de arquivo: o player roda
 * em outro processo (":player") e o tratador de quedas escreve com o processo morrendo, então nada de memória
 * compartilhada. [emit] custa uma escrita de uma linha (bem menos de 1 ms; na thread da tela, vai para uma fila) e nunca
 * lança erro.
 *
 * Fica fora do backup (é a história DESTA TV, como o registro "observer"): o que a Sofy aprende com os eventos vai
 * para "sofy_learning", que viaja.
 */
object SofyBusTv {
    private const val TAG = "TvLauncher.SofyBus"
    private const val FILE = "sofy-events.tsv"
    /** Passou disso, a próxima escrita reescreve o arquivo só com o que [SofyBus.trim] guarda. */
    private const val TRIM_AT_BYTES = 96 * 1024L

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    private val lastByKey = HashMap<String, Long>()

    /**
     * Conta à Sofy que algo aconteceu. Qualquer processo, qualquer thread. Sem dado pessoal em [detail].
     * [minGapMs]: o mesmo "fonte.tipo" repetido antes disso (neste processo) não é gravado de novo (ex.: um app que
     * pisca tocar/pausar não enche o arquivo).
     */
    /**
     * A trava de arquivo separa os PROCESSOS (:player); dentro do mesmo processo, duas threads pedindo FileChannel.lock()
     * no mesmo arquivo dão OverlappingFileLockException (não esperam): o evento sumia e a leitura vinha vazia (revisor,
     * 25/11/2026). Esta trava faz as threads do processo esperarem a vez.
     */
    private val processLock = Any()

    /** Linhas que a thread da tela pediu e ainda não foram para o arquivo (a [fila] grava; quem lê grava antes). */
    private val pendentes = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val fila = br.paulo.tvlauncher.Fundo.Fila("sofy-bus")

    /**
     * [agora] = grava nesta thread mesmo sendo a da tela: o tratador de quedas (o processo morre logo em seguida e a fila
     * não chegaria a rodar). Fora isso, pedido na thread da tela vai para a [fila] (caça 03/12/2026: a trava entre
     * processos e a reescrita do arquivo seguravam a tela do alarme, do navegador e da atualização); de outra thread grava
     * já, como sempre. A ordem fica: as linhas da tela esperam em [pendentes] e toda escrita esvazia a fila antes.
     */
    fun emit(ctx: Context, source: SofyBus.Source, kind: String, ok: Boolean = true, detail: String = "", minGapMs: Long = 0L,
             agora: Boolean = false) {
        try {
            val now = System.currentTimeMillis()
            if (minGapMs > 0) synchronized(lastByKey) {
                val k = "${source.name}.$kind"
                val antes = lastByKey[k]
                if (antes != null && now - antes in 0 until minGapMs) return
                lastByKey[k] = now
            }
            pendentes.add(SofyBus.line(SofyBus.Event(now, source, kind, ok, detail)) + "\n")
            val app = ctx.applicationContext ?: ctx
            if (!agora && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) fila.rodar { escoar(app) }
            else escoar(app)
        } catch (t: Throwable) { Log.w(TAG, "emit $source/$kind: ${t.javaClass.simpleName}") }
    }

    /** Grava o que está em [pendentes], na ordem, numa só abertura do arquivo. */
    private fun escoar(ctx: Context) {
        try {
            synchronized(processLock) {
                if (pendentes.isEmpty()) return
                RandomAccessFile(file(ctx), "rw").use { raf ->
                    raf.channel.lock().use {
                        val linhas = StringBuilder()
                        while (true) linhas.append(pendentes.poll() ?: break)
                        if (raf.length() > TRIM_AT_BYTES) {
                            raf.seek(0)
                            val todas = ByteArray(raf.length().toInt()).also { raf.readFully(it) }.toString(Charsets.UTF_8).lines()
                            val fica = SofyBus.trim(todas.filter { it.isNotBlank() }, System.currentTimeMillis()).joinToString("\n", postfix = "\n")
                            raf.setLength(0)
                            raf.write(fica.toByteArray(Charsets.UTF_8))
                        }
                        raf.seek(raf.length())
                        raf.write(linhas.toString().toByteArray(Charsets.UTF_8))
                    }
                }
            }
        } catch (t: Throwable) { Log.w(TAG, "gravar: ${t.javaClass.simpleName}") }
    }

    /** Os eventos guardados (até 7 dias), do mais velho ao mais novo. */
    fun events(ctx: Context): List<SofyBus.Event> = try {
        escoar(ctx)   // o que a thread da tela pediu e a fila ainda não gravou
        val f = file(ctx)
        if (!f.exists()) emptyList() else synchronized(processLock) { RandomAccessFile(f, "rw").use { raf ->
            raf.channel.lock().use {
                raf.seek(0)
                ByteArray(raf.length().toInt()).also { raf.readFully(it) }.toString(Charsets.UTF_8)
            }
        } }.lineSequence().mapNotNull { SofyBus.parse(it) }.filter { ClockAge.of(it.at) <= SofyBus.KEEP_MS }.toList()
    } catch (t: Throwable) { Log.w(TAG, "ler: ${t.javaClass.simpleName}"); emptyList() }

    private fun toJson(e: SofyBus.Event): JSONObject = JSONObject().put("at", e.at).put("source", e.source.name.lowercase())
        .put("kind", e.kind).put("ok", e.ok).apply { if (e.detail.isNotEmpty()) put("detail", e.detail) }

    /** Para o MCP `observer`: os [max] mais novos, a contagem e as falhas das últimas 24 h. Só leitura. */
    fun json(ctx: Context, max: Int = 30): JSONObject {
        val ev = events(ctx)
        val desde = System.currentTimeMillis() - 86_400_000L
        val recentes = JSONArray()
        for (e in ev.takeLast(max).asReversed()) recentes.put(toJson(e))
        val falhas = JSONArray()
        for (e in SofyBus.failures(ev, desde).take(20)) falhas.put(toJson(e))
        return JSONObject().put("total", ev.size).put("counts_24h", JSONObject(SofyBus.counts(ev, desde) as Map<*, *>))
            .put("failures_24h", falhas).put("recent", recentes)
    }
}
