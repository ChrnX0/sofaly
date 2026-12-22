package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.redactSecrets
import android.content.Context
import android.media.tv.TvContract
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Continuar assistindo" dos outros apps pelo Watch Next do Android (degrau 1 contra o Projectivy, 15/11/2026).
 *
 * Estado: SÓ o leitor e o diagnóstico (EXTRAS --es o watchnext). A fileira na HOME (desligada de fábrica, decisão do
 * Paulo) espera um aparelho mostrar dados: na Sala (Google TV) a tabela vem vazia, porque no Google TV os apps
 * publicam pelo Engage SDK, que só o launcher do Google lê (medido em 10/11/2026). Em Android TV puro (Shield, Mi
 * Stick) a tabela deve ter dados; se o Android só devolver as linhas do próprio app (sem ACCESS_ALL_EPG_DATA, que é
 * de sistema), a fileira não tem como existir e o item sai do plano. Medir antes de desenhar.
 */
object WatchNextTv {
    class Programa(val pacote: String, val titulo: String, val tipo: Int, val posicaoMs: Long, val duracaoMs: Long, val imagem: String?)

    fun ler(ctx: Context, max: Int = 20): Result<List<Programa>> = runCatching {
        ctx.contentResolver.query(TvContract.WatchNextPrograms.CONTENT_URI, null, null, null, null)?.use { deCursor(it, max) } ?: emptyList()
    }

    /** Lê as linhas do Watch Next de um cursor (separado de [ler] para o teste dar linhas falsas, sem TV). */
    fun deCursor(c: android.database.Cursor, max: Int = 20): List<Programa> {
        val l = ArrayList<Programa>()
        fun s(col: String) = c.getColumnIndex(col).takeIf { it >= 0 }?.let { c.getString(it) }
        fun n(col: String) = c.getColumnIndex(col).takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L
        while (c.moveToNext() && l.size < max) {
            l += Programa(s(TvContract.WatchNextPrograms.COLUMN_PACKAGE_NAME) ?: "?", s(TvContract.WatchNextPrograms.COLUMN_TITLE) ?: "",
                n(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE).toInt(),
                n(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS), n(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS),
                s(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI))
        }
        return l
    }

    /** Um cartão da fileira "Continuar nos outros apps": o programa e quanto já foi visto (0..100, -1 sem duração). */
    class Cartao(val programa: Programa, val progresso: Int)

    /**
     * Porquê: AT4K 1.4 e o "Continue Watching" do LTvLauncher juntam o que se está vendo em vários apps num lugar só.
     * Para quê: ver tudo que continua sem abrir app por app. Como: só tipo CONTINUE (0, "parou no meio"), nunca o nosso
     * pacote (o Sofaly já tem o próprio "Continuar"), sem repetir o mesmo título do mesmo app, no máximo [porApp] por app
     * (um app com 12 séries não toma a fileira) e [max] no total, na ordem em que o Android devolveu.
     */
    fun cartoesContinuar(todos: List<Programa>, nossoPacote: String, max: Int = 12, porApp: Int = 4): List<Cartao> {
        val vistos = HashSet<Pair<String, String>>()
        val contagem = HashMap<String, Int>()
        val r = ArrayList<Cartao>()
        for (p in todos) {
            if (r.size >= max) break
            if (p.tipo != TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE) continue
            if (p.pacote == nossoPacote || p.pacote == "?" || p.titulo.isBlank()) continue
            if (!vistos.add(p.pacote to p.titulo.trim().lowercase())) continue
            if ((contagem[p.pacote] ?: 0) >= porApp) continue
            contagem[p.pacote] = (contagem[p.pacote] ?: 0) + 1
            val prog = if (p.duracaoMs > 0) (p.posicaoMs * 100 / p.duracaoMs).toInt().coerceIn(0, 100) else -1
            r += Cartao(p, prog)
        }
        return r
    }

    /** Canais de prévia (as fileiras que cada app publica): pacote e nome. Mesma regra de permissão do Watch Next. */
    fun canais(ctx: Context, max: Int = 50): Result<List<Pair<String, String>>> = runCatching {
        val l = ArrayList<Pair<String, String>>()
        ctx.contentResolver.query(TvContract.Channels.CONTENT_URI, arrayOf(TvContract.Channels.COLUMN_PACKAGE_NAME,
            TvContract.Channels.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext() && l.size < max) l += (c.getString(0) ?: "?") to (c.getString(1) ?: "")
        }
        l
    }

    /** Programas dos canais de prévia (os cartões de cada fileira): pacote, título e se tem imagem. Só para medir. */
    fun programas(ctx: Context, max: Int = 200): Result<List<Triple<String, String, Boolean>>> = runCatching {
        val l = ArrayList<Triple<String, String, Boolean>>()
        ctx.contentResolver.query(TvContract.PreviewPrograms.CONTENT_URI, arrayOf(TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME,
            TvContract.PreviewPrograms.COLUMN_TITLE, TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI), null, null, null)?.use { c ->
            while (c.moveToNext() && l.size < max) l += Triple(c.getString(0) ?: "?", c.getString(1) ?: "", !c.getString(2).isNullOrEmpty())
        }
        l
    }

    /**
     * Para o adb e o relatório de compatibilidade: quantos, de quais apps, ou o erro (ex.: SecurityException).
     * 21/11/2026: também os canais e se a READ_TV_LISTINGS (Android 11+) está concedida.
     */
    fun diagnostico(ctx: Context): JSONObject = ler(ctx).fold(
        { l -> JSONObject().put("ok", true).put("quantos", l.size).put("apps", JSONArray(l.map { it.pacote }.distinct()))
            .put("titulos", JSONArray(l.take(5).map { it.titulo })) },
        { e -> JSONObject().put("ok", false).put("erro", e.javaClass.simpleName + ": " + (e.message?.redactSecrets() ?: "")) })
        .put("read_tv_listings", ctx.checkSelfPermission("android.permission.READ_TV_LISTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED)
        .put("programas", programas(ctx).fold({ p -> JSONObject().put("quantos", p.size).put("com_imagem", p.count { it.third })
            .put("por_app", JSONObject(p.groupingBy { it.first }.eachCount())).put("exemplos", JSONArray(p.take(6).map { "${it.first}: ${it.second}" })) },
            { e -> e.javaClass.simpleName + ": " + (e.message?.redactSecrets() ?: "") }))
        .put("canais", canais(ctx).fold({ c -> JSONArray(c.map { "${it.first}: ${it.second}" }) }, { e -> e.javaClass.simpleName + ": " + (e.message?.redactSecrets() ?: "") }))
}
