package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.safeSummary
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import br.paulo.tvlauncher.CrossProcessPrefs
import br.paulo.tvlauncher.Fundo

/**
 * As saídas anormais do processo ":player" que o Android guardou (ApplicationExitInfo, Android 11+) viram entradas do
 * registro de erros (caça 02/12/2026: "Gravar 1 hora" fechava o player sem nada no Diagnóstico, e a causa ficou num
 * palpite). Queda nativa, lmkd e travada não passam pelo tratador do RegistroErros; daqui saem com o motivo, a
 * descrição do Android, a hora e a memória (pss/rss). Aparecem onde os erros já aparecem: `ERROS` (adb), Diagnóstico,
 * MCP erros_recentes. Regras e texto: PlayerExitRules (:core, teste JVM).
 *
 * Lido quando o processo principal ou o ":player" abre, fora da thread da tela, só as saídas novas (marca do horário
 * da última vista nas preferências; no :player elas passam pelo dono, CrossProcessPrefs). Os dois processos podem ler
 * ao mesmo tempo: o nome do arquivo vem do horário da saída, então a mesma saída gravada duas vezes só sobrescreve.
 */
object PlayerExits {
    private const val TAG = "TvLauncher.PlayerExits"
    private const val PREFS = "player_exits"
    private const val CHAVE = "ultima_vista"

    /** Na abertura de um processo: no principal e no :player; nos outros (navegador, Dhizuku...) não faz nada. */
    fun aoIniciar(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val nome = runCatching { android.app.Application.getProcessName() }.getOrNull() ?: return
        if (nome != ctx.packageName && !PlayerExitRules.doPlayer(nome)) return
        val app = ctx.applicationContext ?: ctx
        // Processo principal: espera o 1º quadro da HOME (ColdOpenDefer; a leitura das saídas é binder + CPU na abertura a frio).
        if (nome == ctx.packageName) ColdOpenDefer.later(3_000L) { Fundo.rodar("player-exits") { registrar(app) } }
        else Fundo.rodar("player-exits") { registrar(app) }
    }

    private fun registrar(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val lidas = try {
            am.getHistoricalProcessExitReasons(ctx.packageName, 0, PlayerExitRules.MAX_LIDAS)
        } catch (e: Exception) { Log.w(TAG, "sem saídas: ${e.safeSummary()}"); return }
        val saidas = lidas.map {
            PlayerExitRules.Saida(it.timestamp, it.processName.orEmpty(), it.reason, it.importance, it.status,
                it.description, it.pss, it.rss)
        }
        val prefs = CrossProcessPrefs.wrap(ctx).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ultima = prefs.getLong(CHAVE, 0L)
        val gravados = RegistroErros.pasta(ctx).listFiles()?.map { it.lastModified() }.orEmpty()
        val novas = PlayerExitRules.novas(saidas, ultima, System.currentTimeMillis(), gravados)
        if (novas.isNotEmpty()) {
            val aparelho = "Android ${Build.VERSION.RELEASE} · ${Build.MODEL}"
            val (versao, atualizadoEm) = versao(ctx)
            for (s in novas) {
                // Saída de antes da atualização não é desta versão: não conta como queda dela (CompatibilidadeTv, Relatar).
                val v = if (s.quando >= atualizadoEm) versao else "anterior (?)"
                runCatching { RegistroErros.gravarTexto(ctx, s.quando, PlayerExitRules.texto(s, v, aparelho)) }
                    .onFailure { Log.w(TAG, "não gravei: ${it.safeSummary()}") }
                Log.w(TAG, "${s.processo} saiu: ${PlayerExitRules.nomeDoMotivo(s.motivo)} ${s.descricao ?: ""}")
            }
        }
        val marca = PlayerExitRules.marca(saidas, ultima)
        if (marca != ultima) prefs.edit().putLong(CHAVE, marca).apply()
    }

    /** "1.0 (483661)" (o formato do RegistroErros) e quando esta versão foi instalada. */
    private fun versao(ctx: Context): Pair<String, Long> = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        "${pi.versionName} (${pi.longVersionCode})" to pi.lastUpdateTime
    } catch (_: Exception) { "?" to Long.MAX_VALUE }
}
