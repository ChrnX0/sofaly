package br.paulo.tvlauncher.panel

/**
 * Ideia 43 (14/11/2026): páginas do painel web que só se configuram por lá ganham uma linha nas Configurações da TV
 * com o QR que entra no painel JÁ na página certa. O QR é o mesmo de "Entrar pelo celular" (código de uso único,
 * [CodigoEntrada]); só o fim do endereço muda: `#qr=<código>&ir=<aba>[.<id do cartão>]`. O app.js entra, abre a aba e
 * rola até o cartão. Objeto puro, testado na JVM.
 */
enum class DestinoPainel(val aba: String, val cartao: String = "") {
    // Painel v3 (16/11/2026): as páginas do painel seguem as abas das Configurações da TV.
    CASA("casa", "cartaoCasa"),
    CENAS("casa", "cartaoCenas"),
    TIME("casa", "cartaoTime"),
    MURAL("energia", "cartaoMural"),
    ANIVERSARIOS("familia", "cartaoAniversarios"),   // 21/12/2026: a TV edita as mesmas listas (ConfigOnTvLists.kt)
    CARTOES_HOME("familia", "cartaoCartoesHome"),
    CUIDAR("familia", "cartaoCuidar"),   // Cuidar de longe (15/11/2026): lembretes e quem recebe
    CASAS("familia", "cartaoCasas"),   // Outras casas (14/12/2026): código, ligar, lista e remover
    FOTOS("energia", "cartaoFotosDoProtetorDeTela"),
    ROTEADOR("avancado", "cartaoRoteadorUniFi"),
    // Vieses fase 2, proposta Forte (11/12/2026): telas de muitas escolhas viram "Ajustar no celular" (QR até o cartão).
    BACKUP("sistema", "cartaoBackupNoturnoCifrado"),
    PLUGINS("telainicial", "cartaoPlugins"),
    ADDONS("tvfilmes", "cartaoAddons"),
    SERVICOS("tvfilmes", "cartaoServicos"),
    SOFY_MEMORY("sofy", "cartaoMemoriaSofy"),   // O que a Sofy sabe (14/12/2026): as 5 memórias, Esquecer e Esquecer tudo
    AJUDAR_CASAS("sistema", "cartaoObservador"),
    // 14/12/2026 (Paulo): o painel faz estas telas por inteiro, mas a TV também (o celular é só facilitador).
    FAMILIA_CONECTADA("familia", "cartaoFamiliaConectada"),
    STORAGE("sistema", "cartaoStorage"),
    // As listas de apps (ocultos, visita, hóspede) vão ao cartão;
    // o modo se escolhe nos chips do cartão (o QR leva só aba.cartão).
    APPS_ESCOLHA("apps", "cartaoAppsEscolha"),
    AGENDA_FAMILIA("familia", "cartaoAgendaFamilia"),
    ROTINAS("casa", "cartaoRotinas"),
    // As 4 telas parciais (14/12/2026): o painel faz a função inteira, então saem da TV como as de cima.
    DNS("avancado", "cartaoDns"),
    ADGUARD("avancado", "cartaoAdGuard"),   // 21/12/2026: a mesma conta, também configurada na TV (AdGuardOnTv.kt)
    // Vai direto à lista (um <details>, que o painel abre ao chegar); o "Ver mais" cobre categorias de mais de 300 canais.
    BLOQUEIO_CANAIS("familia", "detBloqueio"),
    // Automações = rotinas, botões do controle, eventos e "só se": os cartões ficam juntos na aba Casa, a partir das Rotinas.
    AUTOMACOES("casa", "cartaoRotinas");

    /** O pedaço `ir=` do endereço: "extras.cartaoCasa" ou só "fotos". */
    val ir: String get() = if (cartao.isEmpty()) aba else "$aba.$cartao"

    companion object {
        /** Só letras e números (e o ponto entre aba e cartão): o valor vai para o endereço sem escapar nada. */
        private val SEGURO = Regex("^[a-zA-Z0-9]+(\\.[a-zA-Z0-9]+)?$")

        /** O fim do endereço do QR: `#qr=<código>`, com `&ir=` quando há [destino]. */
        fun fragmento(codigo: String, destino: DestinoPainel?): String =
            "#qr=$codigo" + (destino?.ir?.takeIf { SEGURO.matches(it) }?.let { "&ir=$it" } ?: "")

        fun porNome(nome: String?): DestinoPainel? = values().firstOrNull { it.name == nome }
    }
}
