package br.paulo.tvlauncher

/**
 * O que o leitor de tela (TalkBack) diz no painel rápido (02/12/2026, achados da Revisão na 483661): o "·" do cabeçalho
 * era lido solto, os blocos (Wi-Fi, Bluetooth...) não tinham nome próprio e o aviso "📶 Aparelho novo na rede" lia o
 * emoji. Todo rótulo falado do painel passa por aqui: o separador visual vira vírgula e símbolo solto não é lido.
 * Lógica pura (testada na JVM em QuickPanelSpeechTest).
 */
object QuickPanelSpeech {
    /** Separador só visual ("Notificações · 3"); falado vira [phrase]. */
    const val DOT = " · "

    /**
     * Junta as partes numa frase para o leitor: tira as vazias e as que não têm letra nem número ("·", "—", um emoji
     * sozinho), limpa símbolos nas pontas de cada uma ([clean]), não repete uma parte igual à anterior e junta com ", ".
     */
    fun phrase(vararg parts: CharSequence?): String {
        val out = ArrayList<String>()
        for (p in parts) {
            val c = clean(p)
            if (c.isNotEmpty() && !c.equals(out.lastOrNull(), ignoreCase = true)) out += c
        }
        return out.joinToString(", ")
    }

    /**
     * O texto sem emoji e símbolos nas pontas e sem espaços sobrando: "📶  Aparelho novo na rede" -> "Aparelho novo na
     * rede". Avisos antigos guardados no histórico da TV ainda trazem o emoji no título; o meio do texto fica como está.
     * Texto só de símbolos vira "".
     */
    fun clean(text: CharSequence?): String {
        if (text == null) return ""
        val s = text.toString()
        var ini = 0
        var fim = s.length
        while (ini < fim) {
            val cp = s.codePointAt(ini)
            if (Character.isLetterOrDigit(cp)) break
            ini += Character.charCount(cp)
        }
        while (fim > ini) {
            val cp = s.codePointBefore(fim)
            // Pontuação de fim de frase e fecha-parêntese ficam ("Sinal bom.", "(192.168.0.5)").
            if (Character.isLetterOrDigit(cp) || cp == '.'.code || cp == ')'.code || cp == '%'.code || cp == '°'.code) break
            fim -= Character.charCount(cp)
        }
        return s.substring(ini, fim).replace(ESPACOS, " ").trim()
    }

    /** Título de seção com contagem: o que se vê ("Notificações · 3") e o que se ouve ("Notificações, 3"). */
    fun counted(name: String, n: Int): Pair<String, String> = "$name$DOT$n" to phrase(name, n.toString())

    private val ESPACOS = Regex("\\s+")
}
