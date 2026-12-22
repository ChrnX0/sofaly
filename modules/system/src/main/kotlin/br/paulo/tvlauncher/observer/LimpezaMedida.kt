package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.TvShell
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.AntesDepois
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.privilege.JanelaNaFrente

/**
 * Antes e depois da limpeza (elevação 14.3, onda 0, 17/11/2026), a parte que mede na TV. As regras e a frase moram em
 * AntesDepois.kt (testadas).
 *
 * O que mede, sempre a pedido da pessoa (linha "Medir antes e depois" na limpeza de apps de fábrica):
 *  - memória livre do Android (ActivityManager.MemoryInfo.availMem), antes de abrir qualquer app;
 *  - tempo de abrir os 3 apps mais usados nos últimos 14 dias, "a frio": `am force-stop` e `am start -W` pelo shell
 *    próprio (o TotalTime que o Android mede, o mesmo do `adb shell am start -W`). Cada app aparece na tela por uns
 *    segundos; no fim as Configurações voltam para a frente. Sem o shell próprio, só a memória.
 * Nada disso roda sozinho de madrugada: abrir apps na tela de alguém só com a pessoa na frente e pedindo.
 */
object LimpezaMedida {
    private const val TAG = "TvLauncher.Limpeza"
    private const val ANTES = "limpeza_antes"
    private const val FRASE = MedidasTv.FRASE_LIMPEZA
    private const val QUATORZE_DIAS = 14L * 24 * 3600 * 1000

    fun antes(ctx: Context): AntesDepois.Medida? = AntesDepois.ler(MedidasTv.lerTexto(ctx, ANTES))
    fun ultimaFrase(ctx: Context): String? = MedidasTv.lerTexto(ctx, FRASE)?.takeIf { it.isNotBlank() }

    /** Os [n] apps com mais tempo na tela em 14 dias, que abrem pela HOME (sem nós e sem o sistema). */
    fun maisUsados(ctx: Context, n: Int = 3): List<String> = try {
        val um = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val agora = System.currentTimeMillis()
        um.queryAndAggregateUsageStats(agora - QUATORZE_DIAS, agora).values
            .filter { it.totalTimeInForeground > 0 && it.packageName != ctx.packageName && it.packageName !in Debloat.NUNCA }
            .sortedByDescending { it.totalTimeInForeground }
            .map { it.packageName }
            .filter { componente(ctx, it) != null }
            .take(n)
    } catch (e: Exception) { Log.w(TAG, "uso: ${e.safeSummary()}"); emptyList() }

    private fun componente(ctx: Context, p: String): String? {
        val pm = ctx.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(p) ?: pm.getLaunchIntentForPackage(p) ?: return null
        return i.component?.flattenToShortString()
    }

    fun memoriaLivreMb(ctx: Context): Long {
        val am = ctx.getSystemService(ActivityManager::class.java)
        return ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem / 1_048_576
    }

    /** Espera entre voltar às Configurações e conferir a frente (o teste troca por nada). */
    @Volatile var esperar: (Long) -> Unit = { Thread.sleep(it) }

    /** Mede agora (bloqueia por até ~50 s: chamar fora da thread da tela). [apps]: os mais usados, a não ser no teste. */
    fun medirAgora(ctx: Context, apps: List<String> = maisUsados(ctx.applicationContext)): AntesDepois.Medida {
        val app = ctx.applicationContext
        val livre = memoriaLivreMb(app)
        val tempos = LinkedHashMap<String, Long>()
        val abertos = ArrayList<String>()
        for (p in apps) {
            val comp = componente(app, p) ?: continue
            // force-stop: o tempo "a frio" é o que a limpeza muda (app quente abre da memória, igual antes e depois).
            abertos += p
            val saida = TvShell.run(app, "am force-stop $p; am start -W -n $comp", 15_000)
            AntesDepois.tempoDoAmStart(saida)?.let { tempos[p] = it }
            if (saida == null) break   // sem shell ou o app não avisou que abriu: não adianta tentar os outros
        }
        // Devolve a tela a quem pediu (as Configurações), por cima do último app aberto. Antes só voltava quando algum
        // tempo foi medido: na Sala (27/11/2026) o PS Remote Play abriu, o "am start -W" passou dos 15 s sem resposta e a
        // TV ficou parada no app. Agora volta sempre que algum app foi aberto, e sem shell abre a tela pelo próprio app.
        if (abertos.isNotEmpty()) {
            // Sala 04/12/2026 (checklist 236): a volta rodou, mas o PS Remote Play abriu outra tela DEPOIS (o "am start -W"
            // responde quando a 1ª tela do app desenha; a abertura dele seguia). Os apps medidos param de novo (estavam
            // parados antes, para a medida "a frio") e a volta confere quem ficou na frente e se repete.
            TvShell.run(app, abertos.joinToString("; ") { "am force-stop $it" }, 5_000)
            if (!voltarEConferir(app.packageName, { voltarParaConfig(app) }, { pacoteNaFrente(app) }, esperar))
                Log.w(TAG, "as Configurações não ficaram na frente depois de medir")
        }
        return AntesDepois.Medida(livre, tempos, System.currentTimeMillis())
    }

    /**
     * Volta às Configurações e confere, depois de [esperaMs], que o nosso app ficou na frente; senão volta de novo, até
     * [tentativas] vezes. Sem como saber quem está na frente (null), confia na volta.
     */
    fun voltarEConferir(
        nossoPacote: String, voltar: () -> Unit, naFrente: () -> String?, esperar: (Long) -> Unit,
        tentativas: Int = 3, esperaMs: Long = 2_500,
    ): Boolean {
        repeat(tentativas) { i ->
            voltar()
            esperar(esperaMs)
            val p = naFrente() ?: return true
            if (p == nossoPacote) return true
            Log.i(TAG, "volta ${i + 1} de $tentativas: na frente ainda está $p")
        }
        return false
    }

    /** O pacote da tela da frente: pelo shell (topResumedActivity) ou, sem ele, pelo serviço de acessibilidade. */
    private fun pacoteNaFrente(app: Context): String? =
        pacoteDoTopo(TvShell.run(app, "dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'", 5_000))
            ?: JanelaNaFrente.pacote

    /** "topResumedActivity=ActivityRecord{3c1b2e5 u0 com.app/.Tela t12}" -> "com.app"; null se não achar. */
    fun pacoteDoTopo(saida: String?): String? =
        saida?.let { Regex("""\bu\d+\s+([A-Za-z0-9_.]+)/""").find(it)?.groupValues?.get(1) }

    private fun voltarParaConfig(app: Context) {
        val comp = "${app.packageName}/${TvScreens.className(TvScreens.CONFIG)}"
        if (TvShell.run(app, "am start -f 0x20000 -n $comp", 5_000) != null) return
        try {
            app.startActivity(TvScreens.intent(app, TvScreens.CONFIG)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (e: Exception) { Log.w(TAG, "não voltou para as Configurações: ${e.safeSummary()}") }
    }

    fun medirAntes(ctx: Context): AntesDepois.Medida =
        medirAgora(ctx).also { MedidasTv.gravarTexto(ctx, ANTES, AntesDepois.texto(it)); MedidasTv.gravarTexto(ctx, FRASE, "") }

    /** Mede o "depois", compara com o "antes" guardado e devolve a frase (null se não houver "antes"). */
    fun medirDepois(ctx: Context): String? {
        val a = antes(ctx) ?: return null
        val d = medirAgora(ctx)
        val dif = AntesDepois.comparar(a, d)
        val pm = ctx.packageManager
        val nomes = (a.abrirMs.keys + d.abrirMs.keys).associateWith { p ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }
        val frase = AntesDepois.frase(dif, nomes,
            ctx.getString(R.string.elv_lp_mais_livre), ctx.getString(R.string.elv_lp_menos_livre),
            ctx.getString(R.string.elv_lp_mais_rapido), ctx.getString(R.string.elv_lp_mais_lento),
            ctx.getString(R.string.elv_lp_igual)) { Placar.tempoTexto(it, Placar.decimal()) }
        MedidasTv.gravarTexto(ctx, FRASE, frase)
        MedidasTv.anotarAgora(ctx, Placar.Chave.LIMPEZA, dif.memoriaMb)
        Log.i(TAG, "antes/depois: $frase")
        return frase
    }
}
