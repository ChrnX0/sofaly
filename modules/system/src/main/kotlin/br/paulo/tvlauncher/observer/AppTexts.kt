package br.paulo.tvlauncher.observer

import android.content.Context
import br.paulo.tvlauncher.resources.R

/**
 * Todos os textos do próprio app, na língua da TV, lidos da tabela de recursos (28/12/2026).
 *
 * Por quê: a lista vinha dos campos de `R.string` por reflexão. No APK publicado o R8 troca cada campo pelo número dele e
 * apaga os campos, então a lista saía VAZIA só na TV (nos testes, sem R8, vinha cheia): o [SofyPrivacy] mascarava até os
 * textos do app, e a IA acusava telas certas ("316 ▢ 24 h", #2382 e #2427). Como: o aapt2 numera os textos em sequência
 * dentro do tipo; o número de um deles dá o tipo, e a leitura anda de um em um até acabar. Nada depende de nome de campo.
 */
object AppTexts {
    /** Buracos seguidos na numeração que ainda não são o fim (o aapt2 de hoje não deixa nenhum). */
    private const val GAP_MAX = 32

    fun all(ctx: Context): List<String> {
        val res = ctx.resources
        val first = R.string.ief_tudo_ok and 0xFFFF0000.toInt()
        val out = ArrayList<String>()
        var gap = 0
        var i = 0
        while (i <= 0xFFFF && gap < GAP_MAX) {
            val t = runCatching { res.getString(first + i) }.getOrNull()
            if (t == null) gap++ else { gap = 0; out += t }
            i++
        }
        return out
    }
}
