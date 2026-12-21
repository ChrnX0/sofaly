package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Build
import android.util.Log
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Erros que um catch genérico tratou (caça de exceções engolidas, 04/12/2026). O `Fundo.rodar` (toda tarefa de fundo) e o
 * painel web pegam qualquer Exception para não derrubar a HOME; antes o erro virava só uma linha no logcat, que ninguém
 * lê na TV: uma tarefa que falhava sempre (ex.: o card que nunca aparece) não deixava rastro no `erros_recentes`.
 *
 * Agora cada um fica aqui, agrupado por origem + tipo + primeiro frame, com quantas vezes aconteceu. Mesmo filtro do
 * [ErrosFiltrados]: só o que descreve o CÓDIGO (nome da classe do erro e frames "at Classe.metodo(Arquivo:linha)"), nunca a
 * mensagem (pode ter IP, nome de rede, título). Na origem, pedaços com número (ids de conta, de canal) viram "#".
 * Falta de rede (IOException) não entra: é esperada e já tem mensagem própria na tela.
 *
 * Fica em filesDir/erros-tratados.json, no máximo [MAXIMO] grupos (o mais antigo sai). Sai pelo MCP (erros_recentes,
 * campo "tratados"). Chamar só fora da thread da tela (grava em disco): Fundo e painel já rodam fora.
 */
object ErrosTratados {
    private const val TAG = "TvLauncher.Tratados"
    const val MAXIMO = 30
    const val MAX_FRAMES = 12
    private const val ARQUIVO = "erros-tratados.json"
    /** Mesmo grupo de novo: regrava no máximo a cada minuto (um erro em laço não vira gravação em laço). */
    private const val REGRAVAR_MS = 60_000L

    data class Entrada(val origem: String, val tipo: String, val pilha: List<String>, val vezes: Int, val ultimo: Long, val versao: Long) {
        val chave get() = "$origem|$tipo|${pilha.firstOrNull().orEmpty()}"
    }

    /** O que entra. Rede caída e cancelamento são normais; o resto é defeito nosso. Pura. */
    fun deveAnotar(e: Throwable): Boolean =
        e !is java.io.IOException && e !is InterruptedException && e !is kotlinx.coroutines.CancellationException

    /** "live-status-8f3a2" -> "live-status-#"; só letras, números e - _ . / e espaço; até 60. Pura. */
    fun origem(nome: String): String = nome.split(Regex("(?<=[-/ ])|(?=[-/ ])")).joinToString("") { p ->
        when { p.any { it.isDigit() } -> "#"; p.length > 24 -> "…"; else -> p.filter { it.isLetterOrDigit() || it in "-_./ " } }
    }.take(60).ifBlank { "?" }

    /** Os frames, sem mensagem, e as causas só pelo nome do tipo. Pura. */
    fun pilha(e: Throwable): List<String> {
        val r = ArrayList<String>()
        var t: Throwable? = e
        var primeiro = true
        val vistos = HashSet<Throwable>()
        while (t != null && vistos.add(t) && r.size < MAX_FRAMES) {
            if (!primeiro) r += "Caused by: ${t.javaClass.simpleName}"
            for (f in t.stackTrace) {
                if (r.size >= MAX_FRAMES) break
                r += "at ${f.className}.${f.methodName}(${f.fileName ?: "Unknown Source"}${if (f.lineNumber >= 0) ":${f.lineNumber}" else ""})"
            }
            primeiro = false
            t = t.cause
        }
        return r
    }

    /** Junta [nova] à lista: mesmo grupo soma as vezes; mais novo primeiro; corta em [MAXIMO]. Pura. */
    fun juntar(lista: List<Entrada>, nova: Entrada): List<Entrada> {
        val velho = lista.firstOrNull { it.chave == nova.chave }
        val atual = if (velho == null) nova else nova.copy(vezes = velho.vezes + nova.vezes)
        return (listOf(atual) + lista.filter { it.chave != nova.chave }).take(MAXIMO)
    }

    fun paraJson(l: List<Entrada>): String = JSONArray().apply {
        l.forEach { e -> put(JSONObject().put("origem", e.origem).put("tipo", e.tipo).put("pilha", JSONArray(e.pilha))
            .put("vezes", e.vezes).put("ultimo", e.ultimo).put("versao", e.versao)) }
    }.toString()

    fun deJson(t: String?): List<Entrada> = try {
        val a = JSONArray(t ?: "[]")
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
            val p = o.optJSONArray("pilha") ?: JSONArray()
            Entrada(o.optText("origem"), o.optText("tipo"), (0 until p.length()).map { p.optText(it) },
                o.optInt("vezes", 1), o.optLong("ultimo"), o.optLong("versao"))
        } }
    } catch (_: Exception) { emptyList() }

    /** Para o MCP: dia em vez da hora exata, como o [ErrosFiltrados]. */
    fun json(e: Entrada): JSONObject = JSONObject().put("origem", e.origem).put("tipo", e.tipo).put("vezes", e.vezes)
        .put("dia", SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(e.ultimo))).put("versao", e.versao).put("pilha", JSONArray(e.pilha))

    // ------------------------------------------------------------------------------------------------ na TV
    private var lista: List<Entrada>? = null
    private val gravadoEm = HashMap<String, Long>()
    private var versaoApp = -1L

    private fun arquivo(ctx: Context) = File(ctx.filesDir, ARQUIVO)

    private fun versao(ctx: Context): Long {
        if (versaoApp < 0) versaoApp = try {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        } catch (_: Exception) { 0L }
        return versaoApp
    }

    /** Anota o erro que [origem] tratou. Nunca lança: quem chama está dentro de um catch. */
    fun anotar(origem: String, e: Throwable, agora: Long = System.currentTimeMillis()) {
        if (!deveAnotar(e)) return
        try {
            val ctx = AppContext.app
            synchronized(this) {
                val antes = lista ?: deJson(arquivo(ctx).takeIf { it.exists() }?.readText())
                val nova = Entrada(origem(origem), e.javaClass.simpleName, pilha(e), 1, agora, versao(ctx))
                val depois = juntar(antes, nova)
                lista = depois
                val ultima = gravadoEm[nova.chave]
                if (ultima != null && ClockAge.of(ultima, agora) < REGRAVAR_MS) return   // relógio que voltou: grava de novo
                gravadoEm[nova.chave] = agora
                val tmp = File(ctx.filesDir, "$ARQUIVO.tmp")
                tmp.writeText(paraJson(depois))
                if (!tmp.renameTo(arquivo(ctx))) { arquivo(ctx).writeText(paraJson(depois)); tmp.delete() }
            }
        } catch (t: Throwable) { Log.w(TAG, "não anotou: ${t.javaClass.simpleName}") }
    }

    /** O que está guardado (a memória, se já leu; senão o arquivo). */
    fun listar(ctx: Context): List<Entrada> = synchronized(this) { lista ?: deJson(arquivo(ctx).takeIf { it.exists() }?.readText()) }

    /** Apaga tudo (Configurações > Sistema > erros, testes). */
    fun apagar(ctx: Context) = synchronized(this) { lista = null; gravadoEm.clear(); arquivo(ctx).delete() }
}
