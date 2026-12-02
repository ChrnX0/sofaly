package br.paulo.tvlauncher.network

/**
 * Nome de cena válido (refatoração G, 01/12/2026: era a regra do Cenas.nomeValido; desceu para os gatilhos, no
 * :system, conferirem os nomes sem depender do :app). 1 a 40 letras, números, espaço, _ e -.
 */
object SceneNames {
    private val NOME = Regex("^[\\p{L}\\p{M}\\p{N} _-]{1,40}$")   // p{M}: sinais de vogal do hindi (degrau 3)

    fun valid(n: String): Boolean = NOME.matches(n.trim())
}
