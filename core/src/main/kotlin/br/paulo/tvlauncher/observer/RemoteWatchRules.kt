package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.ClockAge

/**
 * Vigia do controle Bluetooth travado, em MODO SOMBRA (01/12/2026, ideia do cleanyourtv, notas do Chromecast HD).
 *
 * Porquê: no Chromecast HD a comunidade viu o controle (Bluetooth LE) parar de reconectar depois de dormir, por 26 h e
 * por 3 dias, até alguém reiniciar o Bluetooth. Nesse tempo, `dumpsys bluetooth_manager` mostrava
 * `le_connectability_state` preso em DISARMED (depois DISARMING) em vez de pronto para aceitar o controle de volta.
 * Quem passa por isso acha que o controle morreu e coloca o controle em pareamento, o que apaga a chave dele.
 * Para quê: primeiro SABER se isso acontece nas nossas TVs, sem mexer em nada; a cura (desligar e ligar o Bluetooth
 * pelo shell, sem parear de novo) só entra depois que o modo sombra mostrar casos reais e falsos alarmes zero.
 * Como: a cada [INTERVALO_MS] o RemoteWatch (:system) lê o estado pelo shell próprio; [avaliar] conta há quanto tempo o
 * estado está travado e manda registrar quando passa de [LIMITE_MS]. Na Sala (Chromecast 4K, 01/12/2026) o campo nem
 * aparece: lá a leitura dá null e a vigia não faz nada.
 * Liga com: o barramento da Sofy (SofyBus, fonte DEVICE, como a pilha do controle em [ControllerBattery]), o Observador
 * (que lê o barramento) e o FindRemote (achar o controle perdido).
 */
object RemoteWatchRules {
    /** Só as linhas que interessam, para não trafegar o dumpsys inteiro. */
    const val COMANDO = "dumpsys bluetooth_manager | grep -i 'le_connectability'"
    const val INTERVALO_MS = 15 * 60_000L
    const val LIMITE_MS = 60 * 60_000L
    /** Estados de "não aceita o controle de volta" vistos pela comunidade. */
    val TRAVADOS = setOf("DISARMED", "DISARMING")

    private val CAMPO = Regex("""le_connectability_state\s*[:=]\s*([A-Za-z_]+)""", RegexOption.IGNORE_CASE)

    /** O estado lido (em maiúsculas), ou null quando a TV não mostra o campo ou a leitura falhou. */
    fun parse(saida: String?): String? = saida?.let { CAMPO.find(it)?.groupValues?.get(1)?.uppercase() }

    /**
     * Resultado de uma leitura: [desde] = desde quando está travado (null = não está), [registrar] = passou do limite
     * agora e ainda não foi registrado neste episódio.
     */
    data class Passo(val desde: Long?, val registrar: Boolean, val jaRegistrado: Boolean)

    /** [estado] lido agora; [desde]/[jaRegistrado] vêm do passo anterior. Leitura null não muda nada (sem dado). */
    fun avaliar(agora: Long, estado: String?, desde: Long?, jaRegistrado: Boolean): Passo {
        if (estado == null) return Passo(desde, false, jaRegistrado)
        if (estado !in TRAVADOS) return Passo(null, false, false)
        val inicio = desde ?: agora
        val passou = ClockAge.of(inicio, agora) >= LIMITE_MS
        return Passo(inicio, passou && !jaRegistrado, jaRegistrado || passou)
    }
}
