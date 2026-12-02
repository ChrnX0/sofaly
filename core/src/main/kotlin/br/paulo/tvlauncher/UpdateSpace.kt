package br.paulo.tvlauncher

/**
 * Quanto espaço a atualização precisa antes de baixar (caça 02/12/2026, Sala: com ~222 MB livres a instalação falhava com
 * INSUFFICIENT_STORAGE e o Atualizador baixava de novo os 45 MB a cada 30 min). Regra pura, teste JVM em UpdateSpaceTest.
 *
 * O interno precisa de: a cópia que a sessão do PackageInstaller grava (1x o APK) + o que o Android extrai e compila ao
 * instalar (cerca de 1x) + o próprio download quando ele não vai para o pen drive (1x). [livre] é o que o Android aceita
 * alocar para instalar (StorageManager.getAllocatableBytes já desconta a reserva de "pouco espaço" do sistema).
 */
object UpdateSpace {
    /** Folga além das cópias do APK (arquivos de outros apps mudam enquanto baixa). */
    const val MARGIN = 32L * 1024 * 1024

    /** Bytes livres no interno para baixar (se [onPen] = false) e instalar um APK de [apkBytes]. */
    fun needed(apkBytes: Long, onPen: Boolean): Long = apkBytes * (if (onPen) 2 else 3) + MARGIN

    fun fits(apkBytes: Long, onPen: Boolean, free: Long): Boolean = apkBytes <= 0 || free >= needed(apkBytes, onPen)

    /** Falta de espaço numa exceção (ENOSPC do kernel, em qualquer nível da causa). */
    fun isNoSpace(e: Throwable?): Boolean {
        var t = e
        var depth = 0
        while (t != null && depth < 8) {
            val m = t.message.orEmpty()
            if ("ENOSPC" in m || "No space left" in m) return true
            t = t.cause; depth++
        }
        return false
    }
}
