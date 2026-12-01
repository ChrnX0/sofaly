package br.paulo.tvlauncher

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.settings.Extras

/**
 * Modo simples (12/11/2026, ideia 10), para quem tem dificuldade com o controle: no lugar da HOME, até [MAX] cards
 * grandes (a TV ao vivo e os apps escolhidos), o nome do card em foco é falado, e um card "Pedir ajuda" manda um aviso
 * para o celular da família (Avisos, tipo AJUDA).
 *
 * Feito para o Quarto, mas DESLIGADO (chave [Extras.Chave.MODO_SIMPLES]) até o dono avisar. Ligar é livre; desligar
 * pede o PIN (na TV e no painel), senão quem está usando sai sem querer.
 * Os apps vêm da lista escolhida no painel ([CHAVE_APPS]); sem lista, os mais usados nos últimos 14 dias.
 */
object ModoSimples {
    const val CHAVE_APPS = "simples_apps"
    const val MAX = 6

    /**
     * Regra pura (ModoSimplesTest): os escolhidos que estão instalados, na ordem, completados com os mais usados, sem
     * repetir, até [max]. [vagas] = quantos cards sobram para apps (a TV ao vivo ocupa um quando há conta).
     */
    fun escolher(escolhidos: List<String>, instalados: Set<String>, maisUsados: List<String>, vagas: Int = MAX,
                 ocultos: Set<String> = emptySet()): List<String> =
        // Os mais usados não trazem app oculto (Sala, 18/11/2026: "Teste do Shizuku", oculto na HOME, virava card
        // grande no modo simples). O que a pessoa escolheu à mão entra mesmo oculto: foi escolha dela.
        (escolhidos + maisUsados.filter { it !in ocultos }).filter { it in instalados }.distinct().take(vagas.coerceAtLeast(0))

    fun lerLista(texto: String): List<String> = texto.split(',', '\n').map { it.trim() }
        .filter { Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$").matches(it) }.distinct().take(MAX)

    fun escolhidos(ctx: Context): List<String> = lerLista(Extras.texto(ctx, CHAVE_APPS))
    fun definirEscolhidos(ctx: Context, pacotes: List<String>) = Extras.definirTexto(ctx, CHAVE_APPS, lerLista(pacotes.joinToString(",")).joinToString(","))

    fun ligado(ctx: Context) = Extras.ligado(ctx, Extras.Chave.MODO_SIMPLES)

    /** Pacotes com tela de abrir pela HOME (TV ou celular), sem o próprio launcher. */
    fun instalados(ctx: Context): Map<String, String> = try {
        val pm = ctx.packageManager
        listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { cat ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
        }.filter { it.activityInfo.packageName != ctx.packageName }
            .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
    } catch (_: Exception) { emptyMap() }

    /** Mais usados (tempo na frente) nos últimos 14 dias. */
    fun maisUsados(ctx: Context): List<String> = try {
        val agora = System.currentTimeMillis()
        ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(agora - 14 * 86_400_000L, agora)
            .filterValues { it.totalTimeInForeground > 60_000L }.entries.sortedByDescending { it.value.totalTimeInForeground }.map { it.key }
    } catch (_: Exception) { emptyList() }
}
