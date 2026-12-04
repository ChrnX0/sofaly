package br.paulo.tvlauncher.home

/**
 * Sem internet na HOME: o observador da rede, desde quando ela caiu e se a cruz já diz "Precisa de internet".
 * Refatoração G (04/12/2026): estes campos estavam soltos na MainActivity só para um arquivo alcançar; agora ficam
 * juntos aqui e a MainActivity guarda um só ([br.paulo.tvlauncher.MainActivity.semRede]). Mesmos tipos e valores
 * iniciais.
 */
internal class HomeOfflineState {
    /**
     * Portão de rede: no boot, a TV demora a conectar e o primeiro buscarClima() falha calado -> o widget ficaria até
     * 5 min mostrando nada/velho. Este observador dispara uma busca ASSIM QUE a rede sobe, se o clima estiver velho.
     */
    var vigiaRede: android.net.ConnectivityManager.NetworkCallback? = null
    var semInternetDesde = 0L
    /** Sem internet confirmada (a pílula está à vista): na cruz, o que depende dela diz "Precisa de internet". */
    var semInternetCruz = false
}
