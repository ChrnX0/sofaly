package br.paulo.tvlauncher.home

/**
 * Sem internet na HOME: o observador da rede, desde quando ela caiu e se a cruz já diz "Precisa de internet".
 * Refatoração G (04/12/2026): estes campos estavam soltos na MainActivity só para um arquivo alcançar; agora ficam
 * juntos aqui e a MainActivity guarda um só ([br.paulo.tvlauncher.MainActivity.semRede]). Mesmos tipos e valores
 * iniciais. A pílula "Sem internet" do topo (ideia 88, SemInternet.kt) e o texto dela vieram junto em 08/12/2026.
 */
internal class HomeOfflineState {
    /**
     * Portão de rede: no boot, a TV demora a conectar e o primeiro buscarClima() falha calado -> o widget ficaria até
     * 5 min mostrando nada/velho. Este observador dispara uma busca ASSIM QUE a rede sobe, se o clima estiver velho.
     */
    var vigiaRede: android.net.ConnectivityManager.NetworkCallback? = null
    var semInternetDesde = 0L
    /**
     * Uma fila só para as chamadas de rede ao sistema (registrar, soltar e conferir as redes), fora da thread da tela:
     * na ordem em que a HOME pediu (atrace da Sala, 09/12/2026).
     */
    val fila = br.paulo.tvlauncher.Fundo.Fila("home-rede")
    /** Conta as avaliações da internet: só a resposta da mais nova mexe na pílula. */
    @Volatile var vez = 0
    /** Sem internet confirmada (a pílula está à vista): na cruz, o que depende dela diz "Precisa de internet". */
    var semInternetCruz = false
    /** A pílula do topo que diz em uma linha o que continua funcionando sem internet (montada em HomeAlertPills). */
    lateinit var pilula: android.widget.LinearLayout
    val pronta get() = ::pilula.isInitialized
    lateinit var txt: android.widget.TextView
}
