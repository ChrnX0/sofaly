package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.AppIdentity

/**
 * As regras do menu de um app (05/11/2026), fora da MainActivity para dar para testar sem TV: quem não pode ser
 * desinstalado nem oculto ([PROTEGIDOS_FIXOS], [podeDesinstalar]) e quando ocultar pede o PIN ([ocultarPedePin]).
 * O menu em si é montado pela cruz (MainActivity.menuAppCruz), pela tela "Todos os apps" e pelo painel web.
 * 21/11/2026: a lista de ações da HOME antiga (mover, pasta Ocultos, pilhas) saiu com ela.
 */
object MenuApp {
    /** Nunca ocultar nem desinstalar (sem eles a TV quebra ou o painel some): a lista mora no ProtectedApps (:system). */
    val PROTEGIDOS_FIXOS: Set<String> = br.paulo.tvlauncher.ProtectedApps.FIXED

    /**
     * Congelar à mão qualquer pacote (Paulo, 20/11/2026: "às vezes a gente pode querer manualmente congelar"): o painel
     * deixa ocultar também app de sistema sem tela, menos os [PROTEGIDOS_FIXOS] (sem eles a TV não se conserta pela TV).
     * O freio passa a ser o PIN: só o que a ficha diz "seguro" oculta sem PIN; cuidado, essencial e sem informação pedem.
     */
    fun ocultarPedePin(risco: String) = risco != "seguro"

    /**
     * Congelar pela tela "Todos os apps": ficha que não diz "seguro" passa por [pedirPin] antes de [fazer]; "seguro" faz
     * direto. A decisão mora aqui (e não dentro do MainActivity) para o teste rodar a regra de verdade, com o PIN
     * trocado por um espião, em vez de procurar o texto no fonte.
     */
    fun congelarComPinSeArriscado(risco: String, pedirPin: (() -> Unit) -> Unit, fazer: () -> Unit) {
        if (ocultarPedePin(risco)) pedirPin(fazer) else fazer()
    }

    /** O menu do card só oferece "Congelar" quando a política deixa ([podeCongelar]) e o app não é uma entrada da TV (HDMI etc.). */
    fun oferecerCongelar(podeCongelar: Boolean, entradaDaTv: Boolean) = podeCongelar && !entradaDaTv

    /**
     * "Congelar de novo ao voltar": dos que [falharam] agora, quais ficam marcados para a próxima volta à HOME. Sem Device
     * Owner ([dono] = false) quem congela é o shell próprio, e a falha passa quando ele conecta. Com dono a recusa é do
     * Android e se repetiria igual a cada volta; app que saiu da TV também não volta para a lista.
     */
    fun aindaPorCongelar(falharam: List<String>, dono: Boolean, instalado: (String) -> Boolean): Set<String> =
        if (dono) emptySet() else falharam.filter(instalado).toSet()

    /**
     * Desinstalar só app que o usuário instalou ([sistema] = false: app de fábrica do Chromecast não sai, o Android
     * recusa; para esses fica o "Ocultar") e que não está [protegido] (ver PainelApps.protegido). O próprio launcher é
     * barrado aqui também, mesmo que alguém o tire da lista de protegidos: ele carrega a HOME, o Device Owner (perder é
     * irreversível sem reset de fábrica), o ADB embutido e o serviço de acessibilidade.
     */
    fun podeDesinstalar(pacote: String, nosso: String, sistema: Boolean, protegido: Boolean): Boolean =
        pacote != nosso && !sistema && !protegido
}
