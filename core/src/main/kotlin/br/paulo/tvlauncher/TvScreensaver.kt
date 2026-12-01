package br.paulo.tvlauncher

/**
 * O nosso protetor de tela (ProtetorTela, um DreamService no :app) visto de fora do app (refatoração G, 01/12/2026). O
 * LauncherApp liga o [screensaver] na partida (CoreHooks). Sem ele (testes JVM): é como se o protetor estivesse fechado.
 */
object TvScreensaver {
    interface Screensaver {
        fun isOpen(): Boolean
        fun closeIfOpen()
        fun packageName(): String?
    }

    @Volatile var screensaver: Screensaver? = null

    /** O protetor está na tela agora? */
    fun isOpen(): Boolean = screensaver?.isOpen() ?: false

    /** Fecha o protetor (e segura a TV acordada um pouco) para uma tela que vai abrir não ficar por baixo dele. */
    fun closeIfOpen() { screensaver?.closeIfOpen() }

    /** O pacote do protetor aberto (o nosso), ou null se não há protetor. */
    fun packageName(): String? = screensaver?.packageName()

    /** Nome da classe do serviço, para conferir na lista de serviços rodando. */
    val CLASS_NAME: String get() = AppIdentity.className("ProtetorTela")
}
