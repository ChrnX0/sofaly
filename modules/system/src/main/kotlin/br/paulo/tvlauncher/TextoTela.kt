package br.paulo.tvlauncher

/**
 * O texto que está na tela, pela árvore de acessibilidade (ideia grande 3, "o que é isso?", 10/11/2026). Serve para o
 * Claude entender a tela mesmo quando a FOTO sai preta: apps com DRM (Netflix etc.) escondem o vídeo da captura, mas o
 * título, o episódio e a sinopse do menu são texto comum.
 *
 * Exige android:canRetrieveWindowContent="true" no XML do serviço (ligado nesta mesma mudança). Só é lido quando alguém
 * chama a ferramenta ver_tela do MCP com a chave VER_TELA ligada; nada fica guardado.
 *
 * Não verificado: se os apps com DRM desta TV expõem esse texto para a acessibilidade.
 */
object TextoTela {
    const val MAX_CARACTERES = 4000
    private const val MAX_NOS = 600

    /** Junta os textos na ordem da tela: sem vazios, sem repetidos seguidos, até [max] caracteres. Pura. */
    fun juntar(textos: List<String>, max: Int = MAX_CARACTERES): List<String> {
        val saida = ArrayList<String>(); var total = 0
        for (t0 in textos) {
            val t = t0.replace(Regex("\\s+"), " ").trim()
            if (t.isEmpty() || saida.lastOrNull() == t) continue
            if (total + t.length > max) break
            saida += t; total += t.length
        }
        return saida
    }

    /** Os textos da janela ativa. Vazio se a acessibilidade estiver desligada ou sem permissão de ler a tela. */
    fun ler(): List<String> {
        // Lida agora, sem o cache do serviço (TvAccessibility.freshRoot: o cache ficava velho por segundos).
        val raiz = TvAccessibility.freshRoot() ?: return emptyList()
        val brutos = ArrayList<String>()
        // Abaixo da API 33 cada nó é relido no app, com teto de tempo; nó que sumiu fica de fora (TvAccessibility.Walk).
        TvAccessibility.walkFresh(raiz, MAX_NOS) { n ->
            if (n.isPassword) return@walkFresh false   // campo de senha: nunca
            n.text?.let { brutos += it.toString() }
            n.contentDescription?.let { brutos += it.toString() }
            true
        }
        return juntar(brutos)
    }
}
