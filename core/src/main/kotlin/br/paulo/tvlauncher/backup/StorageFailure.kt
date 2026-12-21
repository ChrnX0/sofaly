package br.paulo.tvlauncher.backup

/**
 * Traduz o motivo CRU que o backend de armazenamento devolve (texto do `sm`/`pm`, "invalid", "sem ler: ...", "dd")
 * em uma categoria que a tela sabe escrever em todas as línguas.
 * Porquê (Paulo 14/12): a tela mostrava "Não deu certo: dd" e "Failure [MOVE_FAILED_...]"; motivo cru não diz nada a quem usa.
 * O texto cru nunca vai para a tela: quem chama registra no log e mostra só a categoria.
 */
object StorageFailure {
    enum class Tipo { SEM_SHELL, SEM_PENDRIVE, SEM_ESPACO, ILEGIVEL, MEDIR, GENERICO }

    /** Sentinelas que o backend usa de propósito (não são texto do Android). */
    const val MEDIR = "medir"

    fun classificar(cru: String?): Tipo {
        val t = cru?.trim().orEmpty()
        return when {
            t == "shell" -> Tipo.SEM_SHELL
            t == "sem_adotado" -> Tipo.SEM_PENDRIVE
            t == MEDIR -> Tipo.MEDIR
            t.startsWith("sem ler") -> Tipo.ILEGIVEL
            t.contains("INSUFFICIENT_STORAGE", ignoreCase = true) ||
                t.contains("No space", ignoreCase = true) || t.contains("ENOSPC") -> Tipo.SEM_ESPACO
            // "<nome do app>: <motivo>" (trazerTudoDeVolta): o que importa é o motivo depois do último ": "
            ": " in t -> classificar(t.substringAfterLast(": "))
            else -> Tipo.GENERICO
        }
    }
}
