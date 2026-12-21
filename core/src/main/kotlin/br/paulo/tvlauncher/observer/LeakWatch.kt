package br.paulo.tvlauncher.observer

import android.app.Activity
import android.os.SystemClock
import java.lang.ref.WeakReference

/**
 * Vigia de vazamento (20/11/2026, rodada de desempenho): o `dumpsys meminfo` da Sala mostrava 3 telas vivas no processo
 * principal com só 1 aberta, e o `am dumpheap` recusa o app (sem debuggable; o [retrato] contorna). Aqui cada tela fechada vira uma
 * referência fraca (não segura nada); o comando adb `EXTRAS --es o vazamentos` força a coleta de lixo e lista as que
 * continuam vivas, com há quanto tempo fecharam. Tela fechada há mais de alguns segundos e ainda viva = alguém segura
 * ela (um ouvinte, uma lista global, uma tarefa em fundo). Não roda nada sozinho: só anota no fechar e conta quando pedem.
 */
object LeakWatch {
    private class Fechada(val tela: WeakReference<Activity>, val nome: String, val quando: Long)

    private const val MAX = 60
    private val fechadas = ArrayList<Fechada>()

    fun aoDestruir(a: Activity) = synchronized(fechadas) {
        fechadas.removeAll { it.tela.get() == null }
        if (fechadas.size >= MAX) fechadas.removeAt(0)
        fechadas += Fechada(WeakReference(a), a.javaClass.simpleName, SystemClock.elapsedRealtime())
    }

    /** Força a coleta (duas voltas, com os finalizadores no meio) e conta as telas fechadas que ainda estão na memória. */
    fun relatorio(): String {
        repeat(2) { Runtime.getRuntime().gc(); System.runFinalization() }
        val agora = SystemClock.elapsedRealtime()
        val vivas = synchronized(fechadas) {
            fechadas.removeAll { it.tela.get() == null }
            fechadas.map { "${it.nome} (fechou há ${(agora - it.quando) / 1000} s)" }
        }
        return if (vivas.isEmpty()) "nenhuma tela fechada presa na memória" else vivas.joinToString("\n", "${vivas.size} presa(s):\n")
    }

    /**
     * Retrato da memória do próprio processo (04/12/2026, caça ao vazamento da HOME recriada): o [relatorio] diz QUANTAS
     * telas estão presas, o retrato diz QUEM as segura (o caminho até a raiz). O `am dumpheap` recusa app sem debuggable,
     * mas o próprio processo pode se retratar com Debug.dumpHprofData. Só pelo adb (EXTRAS no receiver protegido por
     * DUMP; recusado com o shell emprestado, RegrasEmprestimo). O retrato tem tudo o que está na memória (inclusive
     * senhas e chaves): fica comprimido na pasta do app em Android/data (que só o adb lê), vale para UM `adb pull` e
     * sai com [apagarRetrato]. Trava o processo por alguns segundos enquanto grava: só com a TV parada.
     * [nome] separa o retrato de cada processo (09/12/2026: o :player, de Filmes e Séries, tem o seu, "heap-player";
     * PlayerDiagReceiver.kt).
     */
    fun retrato(ctx: android.content.Context, nome: String = "heap"): String {
        val pasta = java.io.File(ctx.getExternalFilesDir(null) ?: return "sem armazenamento externo", PASTA_RETRATO)
        apagarRetrato(ctx)
        pasta.mkdirs()
        val cru = java.io.File(pasta, "$nome.hprof")
        val gz = java.io.File(pasta, "$nome.hprof.gz")
        val antes = SystemClock.elapsedRealtime()
        repeat(2) { Runtime.getRuntime().gc(); System.runFinalization() }
        try {
            android.os.Debug.dumpHprofData(cru.path)
            cru.inputStream().use { i -> java.util.zip.GZIPOutputStream(gz.outputStream(), 1 shl 16).use { o -> i.copyTo(o, 1 shl 16) } }
        } catch (e: Exception) {
            apagarRetrato(ctx)
            return "falhou: ${e.javaClass.simpleName}: ${e.message}"
        } finally { cru.delete() }
        val presas = synchronized(fechadas) { fechadas.count { it.tela.get() != null } }
        return "ok: ${gz.path} (${gz.length() / 1024} KB, ${SystemClock.elapsedRealtime() - antes} ms, $presas tela(s) presa(s)). " +
            "Depois do adb pull: EXTRAS --es o retrato_apagar"
    }

    /** Apaga o retrato (tem dados privados). Devolve o que fez. */
    fun apagarRetrato(ctx: android.content.Context): String {
        val pasta = java.io.File(ctx.getExternalFilesDir(null) ?: return "sem armazenamento externo", PASTA_RETRATO)
        val n = pasta.listFiles()?.count { it.delete() } ?: 0
        return "apagado(s): $n"
    }

    private const val PASTA_RETRATO = "diag"

    /** Tag do logcat em que o :player responde (PlayerDiagReceiver.kt). */
    const val TAG = "TvLauncher.LeakWatch"
}
