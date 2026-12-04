package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.PlayPolicy

/**
 * Ajuda e manual (14/11/2026, pedido do dono): os assuntos da aba "Ajuda" das Configurações, na ordem de quem está
 * aprendendo (primeiro o controle e a tela inicial, por último o que é de manutenção). Objeto puro, testado na JVM
 * (ManualTest): cada assunto precisa de aj_<id>_titulo, aj_<id>_resumo e aj_<id>_texto em values/ e values-pt/.
 *
 * O texto mora nos recursos (título e resumo em res/values(-pt)/strings_ajuda.xml; o corpo em assets/help/, ver HelpText), não aqui, para seguir o idioma da TV como o resto do app.
 * Regra do conteúdo: só o que existe na main. Mudou um caminho de menu ou uma tecla, mude o texto junto.
 */
object Manual {
    val TOPICOS = listOf(
        "controle", "inicio", "painel", "voz", "clima", "protetor", "relogio", "tv", "filmes", "servicos", "jogos",
        "familia", "casa", "lg", "celular", "unidade", "claude", "backup", "sistema",
    )

    /**
     * Assuntos que não existem na versão da Play: "tv" é a TV ao vivo das contas de IPTV (Xtream, lista M3U), que lá
     * não existem (PlayPolicy.Power.LIVE_TV_LISTS).
     */
    val PLAY_HIDDEN = setOf("tv")

    /**
     * Os assuntos desta versão, na ordem: na Play, sem [PLAY_HIDDEN]; fora dela, [TOPICOS] como sempre. É a lista de
     * todas as telas (aba Ajuda, busca, AjudaActivity e o QR de cada aba): o índice que vai na Intent é o desta lista.
     */
    fun topicos(play: Boolean): List<String> =
        if (PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, play)) TOPICOS else TOPICOS - PLAY_HIDDEN

    /** As três partes de cada assunto, como sufixo do nome do recurso. */
    enum class Parte(val sufixo: String) { TITULO("titulo"), RESUMO("resumo"), TEXTO("texto") }

    /** Nome do recurso de [id] e [parte]: "aj_<id>_<parte>". */
    fun recurso(id: String, parte: Parte): String = "aj_${id}_${parte.sufixo}"

    /**
     * Assuntos com texto próprio na versão da Play (03/12/2026): lá não há atualização pelo próprio launcher nem
     * instalação de APK (PlayPolicy.INSTALL_APK); a ajuda não pode prometer isso. "filmes": sem a conta de IPTV nem a
     * tela de Filmes (PlayPolicy.LIVE_TV_LISTS). "servicos" e "familia": sem canais nem listas de catálogo. "voz": sem pedir canal por frase. "claude": sem as
     * ferramentas de tela e shell (PlayPolicy.PLAY_REMOVED_MCP_TOOLS). O texto mora em "aj_<id>_texto_play".
     */
    val PLAY_TEXT = setOf("sistema", "celular", "filmes", "servicos", "familia", "claude", "voz")

    /** O recurso a mostrar: na Play ([play]), a variante "_play" quando o assunto tem uma; senão, o de sempre. */
    fun recurso(id: String, parte: Parte, play: Boolean): String =
        if (play && parte == Parte.TEXTO && id in PLAY_TEXT) recurso(id, parte) + "_play" else recurso(id, parte)

    /** O assunto vizinho de [i] ([delta] -1 = anterior, +1 = próximo) numa lista de [n] assuntos, dando a volta nas pontas. */
    fun vizinho(i: Int, delta: Int, n: Int = TOPICOS.size): Int {
        return (((i + delta) % n) + n) % n
    }
}
