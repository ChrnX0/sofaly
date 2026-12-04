package br.paulo.tvlauncher.home

/**
 * Quais capas da HOME ficam guardadas com a imagem (04/12/2026, memória da HOME). Cada capa é o banner do app em até
 * 640x360 (CapaFoco.bitmapReduzido, ~0,2-0,5 MB); guardar a de todos os apps somava 2,8 MB na Sala com 14 apps e cresce
 * com cada app instalado. Ficam as dos últimos apps em foco, as dos mais usados e a do jogo do card Jogos. A capa que
 * sai volta a ser lida quando o app ganha foco (mostrarCapaDoApp já faz isso fora da tela). Pura, testada em CoverKeepTest.
 */
object CoverKeep {
    /** Quantas capas com imagem ficam na memória. */
    const val MAX = 6

    /**
     * Os pacotes que ficam: os focados por último ([recent], o mais novo no fim), depois os mais usados ([byUse], o mais
     * usado primeiro), até [max]; o [pinned] (jogo do card Jogos) fica sempre, além do limite.
     */
    fun keep(recent: List<String>, byUse: List<String>, pinned: String?, max: Int = MAX): Set<String> {
        val out = LinkedHashSet<String>()
        for (p in recent.asReversed()) { if (out.size >= max) break; out += p }
        for (p in byUse) { if (out.size >= max) break; out += p }
        if (pinned != null) out += pinned
        return out
    }

    /** Guarda [p] como o último focado em [recent], sem repetir e com no máximo [max] nomes. */
    fun touch(recent: MutableList<String>, p: String, max: Int = MAX) {
        recent.remove(p); recent += p
        while (recent.size > max) recent.removeAt(0)
    }
}
