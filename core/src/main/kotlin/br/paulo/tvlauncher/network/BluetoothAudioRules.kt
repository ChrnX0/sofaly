package br.paulo.tvlauncher.network

/**
 * Fones e caixas Bluetooth em um clique (01/12/2026, ideia do cleanyourtv, add-on bluetooth-connect).
 *
 * Porquê: no Google TV, trocar de fone ou ligar a caixa da sala passa por Configurações > Controles remotos e acessórios
 * > aparelho > Conectar, cinco telas para uma coisa que se faz todo dia. Quem não acha o caminho fica sem som no fone.
 * Para quê: uma lista só com os fones e caixas já pareados; OK conecta ou desconecta, e o som muda na hora.
 * Como: o perfil de áudio do Android (A2DP) tem connect/disconnect escondidos que um app com BLUETOOTH_CONNECT pode chamar
 * (conferido no AOSP 12 e 14: o serviço não pede permissão de sistema). O controle da TV NUNCA entra: o connect do A2DP
 * exige um aparelho de áudio, e a lista filtra por [eAudio] (o controle é HID/BLE). Nada aqui desempareia
 * (BluetoothAudioGateTest recusa removeBond/setConnectionPolicy no código).
 * Liga com: o tile Bluetooth do painel rápido (abre esta lista), o HeadphonesGuard (fone caiu = pausa) e a "Saída de
 * áudio" do painel rápido (mostra por onde o som sai).
 */
object BluetoothAudioRules {
    enum class Kind { HEADPHONES, SPEAKER, AUDIO }
    enum class State { CONNECTED, DISCONNECTED, CONNECTING, DISCONNECTING }

    data class Item(val address: String, val name: String, val kind: Kind, val state: State)

    /** Sem resposta do aparelho em tanto tempo (caixa desligada, longe), o "Conectando…" vira aviso. */
    const val TIMEOUT_MS = 15_000L

    // BluetoothClass.Device.Major.AUDIO_VIDEO e as classes de aparelho (valores públicos e fixos do Android).
    private const val MAJOR_AUDIO_VIDEO = 0x0400
    private val FONES = setOf(0x0404 /* wearable headset */, 0x0408 /* handsfree */, 0x0418 /* headphones */)
    private val CAIXAS = setOf(0x0414 /* loudspeaker */, 0x0428 /* hifi */, 0x0420 /* car audio */, 0x041C /* portable audio */)

    /**
     * É fone/caixa? [majorClass] de BluetoothClass (null = desconhecida), [a2dpSink] = o aparelho anuncia o UUID de saída
     * de áudio, [uuidsConhecidos] = o Android tem a lista de UUIDs do aparelho (não vazia). Só isso: o bit de "serviço de
     * áudio" da classe também vem ligado em celulares e computadores (que mandam som, não recebem; revisão de 01/12/2026),
     * e no controle com microfone. Classe desconhecida sem UUID fica de fora: na dúvida, o controle nunca aparece.
     */
    fun eAudio(majorClass: Int?, a2dpSink: Boolean, deviceClass: Int? = null, uuidsConhecidos: Boolean = false): Boolean =
        when {
            a2dpSink -> true
            // Com a lista de UUIDs em mãos e sem saída de áudio, o A2DP recusa sempre: fone mono, kit de carro só de
            // chamada (HFP) ficavam na lista dando "recusou" a cada OK (revisão do #791, 01/12/2026).
            uuidsConhecidos -> false
            // Sem UUIDs (às vezes não estão no cache), só fone/caixa pela classe EXATA. Aparelho auditivo, microfone ou fone
            // só LE Audio têm major AUDIO_VIDEO mas o A2DP recusa sempre (revisão do #784, 01/12/2026): ficam fora.
            else -> majorClass == MAJOR_AUDIO_VIDEO && (deviceClass in FONES || deviceClass in CAIXAS)
        }

    fun kind(deviceClass: Int?): Kind = when (deviceClass) {
        in FONES -> Kind.HEADPHONES
        in CAIXAS -> Kind.SPEAKER
        else -> Kind.AUDIO
    }

    /** Conectados primeiro (o que está tocando fica no alto), depois pelo nome. */
    fun ordenar(itens: List<Item>): List<Item> =
        itens.sortedWith(compareBy<Item>({ it.state != State.CONNECTED }, { it.name.lowercase() }))

    /** O que o OK pede: true = conectar. Linha esperando resposta não pede nada (dois OKs seguidos não se atropelam). */
    fun pedido(state: State): Boolean? = when (state) {
        State.CONNECTED -> false
        State.DISCONNECTED -> true
        else -> null
    }

    /** BluetoothProfile.STATE_* -> [State]. */
    fun deEstado(perfil: Int): State = when (perfil) {
        2 -> State.CONNECTED
        1 -> State.CONNECTING
        3 -> State.DISCONNECTING
        else -> State.DISCONNECTED
    }
}
