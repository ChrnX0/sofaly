package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.resources.R

/**
 * Os gêneros das rádios com texto na língua da TV (issue #1599: o catálogo manda tags cruas em inglês, "News", "Forro").
 * A busca continua com a tag original; só o rótulo muda. Tag que não conhecemos não aparece na linha (não lemos inglês no
 * meio da frase em português).
 */
object RadioGeneros {
    private fun id(chave: String): Int? = when (chave) {
        "sertanejo" -> R.string.rg_sertanejo; "mpb" -> R.string.rg_mpb; "gospel" -> R.string.rg_gospel
        "news" -> R.string.rg_news; "talk" -> R.string.rg_talk; "pop" -> R.string.rg_pop; "rock" -> R.string.rg_rock
        "jazz" -> R.string.rg_jazz; "classical" -> R.string.rg_classical; "samba" -> R.string.rg_samba
        "pagode" -> R.string.rg_pagode; "forro" -> R.string.rg_forro; "funk" -> R.string.rg_funk
        "electronic" -> R.string.rg_electronic; "80s" -> R.string.rg_80s; "oldies" -> R.string.rg_oldies
        "country" -> R.string.rg_country; "latin" -> R.string.rg_latin; "reggae" -> R.string.rg_reggae
        "sports" -> R.string.rg_sports; "kids" -> R.string.rg_kids; "entertainment" -> R.string.rg_entertainment
        "journalism" -> R.string.rg_journalism; "relax" -> R.string.rg_relax; "dance" -> R.string.rg_dance
        "hits" -> R.string.rg_hits; "hiphop" -> R.string.rg_hiphop
        else -> null
    }

    /** O rótulo da tag na língua da TV, ou null se ela não tem texto traduzido. */
    fun rotulo(c: Context, tag: String): String? = Radios.chaveGenero(tag)?.let { id(it) }?.let { c.getString(it) }

    /** A linha de gêneros da rádio: até 3 rótulos conhecidos, sem repetir; null se nenhum é conhecido. */
    fun linha(c: Context, r: Radios.Radio): String? =
        Radios.tagsDe(r).mapNotNull { rotulo(c, it) }.distinct().take(3).joinToString(", ").ifEmpty { null }
}
