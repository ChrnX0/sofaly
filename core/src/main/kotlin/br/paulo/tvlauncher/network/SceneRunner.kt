package br.paulo.tvlauncher.network

import android.content.Context

/**
 * Rodar uma cena pelo nome de dentro de um módulo (refatoração G, 02/12/2026). As cenas (Cenas.rodar: o catálogo
 * fechado e as Confirmações) moram no :app; os gatilhos e as rotinas, no :system, chamam por aqui. Ligado no
 * CoreHooks. Devolve o texto do resultado (vai para o log de quem chamou).
 */
object SceneRunner {
    @Volatile var run: (ctx: Context, nome: String, origem: String) -> String = { _, _, _ -> "sem cenas" }
}
