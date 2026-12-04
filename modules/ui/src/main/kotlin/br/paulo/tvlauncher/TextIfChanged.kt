package br.paulo.tvlauncher

import android.widget.TextView

/**
 * Troca o texto só quando ele mudou (03/12/2026).
 *
 * Por quê: o TextView do Android não confere se o texto novo é igual ao antigo. Todo `text = ...` pede um novo layout e
 * um novo quadro, mesmo com a mesma string. Um relógio que reescreve "23:10 / 46:00" a cada 500 ms com o player
 * pausado fazia a TV redesenhar a tela 2 vezes por segundo sem nada mudar (TextIfChangedTest mostra isso).
 *
 * Só para texto simples: a comparação é pelo toString, então mudar só a cor de um trecho (span) não conta como mudança.
 */
fun TextView.setTextIfChanged(t: CharSequence) {
    if (text?.toString() != t.toString()) text = t
}
