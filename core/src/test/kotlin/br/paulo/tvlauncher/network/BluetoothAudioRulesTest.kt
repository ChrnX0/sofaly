package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.network.BluetoothAudioRules.Item
import br.paulo.tvlauncher.network.BluetoothAudioRules.Kind
import br.paulo.tvlauncher.network.BluetoothAudioRules.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothAudioRulesTest {
    @Test fun soFoneECaixaEntramNuncaOControle() {
        assertTrue(BluetoothAudioRules.eAudio(0x0400, a2dpSink = false, deviceClass = 0x0418))   // fone pela classe exata
        assertTrue(BluetoothAudioRules.eAudio(0x0400, a2dpSink = false, deviceClass = 0x0414))   // caixa pela classe exata
        assertFalse(BluetoothAudioRules.eAudio(0x0400, a2dpSink = false, deviceClass = 0x0410))  // microfone: A2DP recusa
        assertFalse(BluetoothAudioRules.eAudio(0x0400, a2dpSink = false))                         // AUDIO_VIDEO sem classe nem UUID
        assertTrue(BluetoothAudioRules.eAudio(null, a2dpSink = true))      // classe desconhecida, mas anuncia saída de áudio
        assertFalse(BluetoothAudioRules.eAudio(0x0500, a2dpSink = false))  // controle da TV (periférico), mesmo com microfone
        assertFalse(BluetoothAudioRules.eAudio(0x0200, a2dpSink = false))  // celular: manda som, não recebe
        assertFalse(BluetoothAudioRules.eAudio(0x0100, a2dpSink = false))  // computador
        assertFalse(BluetoothAudioRules.eAudio(null, a2dpSink = false))    // na dúvida, fora
        // UUIDs conhecidos sem saída de áudio: fone mono / kit de carro só HFP, o A2DP recusa sempre (revisão do #791)
        assertFalse(BluetoothAudioRules.eAudio(0x0400, a2dpSink = false, deviceClass = 0x0404, uuidsConhecidos = true))
        assertFalse(BluetoothAudioRules.eAudio(0x0400, a2dpSink = false, deviceClass = 0x0420, uuidsConhecidos = true))
        assertTrue(BluetoothAudioRules.eAudio(0x0400, a2dpSink = true, deviceClass = 0x0404, uuidsConhecidos = true))
    }

    @Test fun tipoPelaClasse() {
        assertEquals(Kind.HEADPHONES, BluetoothAudioRules.kind(0x0418))
        assertEquals(Kind.SPEAKER, BluetoothAudioRules.kind(0x0414))
        assertEquals(Kind.AUDIO, BluetoothAudioRules.kind(null))
    }

    @Test fun conectadosPrimeiroDepoisPeloNome() {
        val l = listOf(Item("1", "Zeta", Kind.AUDIO, State.DISCONNECTED), Item("2", "alfa", Kind.AUDIO, State.DISCONNECTED),
            Item("3", "Meio", Kind.AUDIO, State.CONNECTED))
        assertEquals(listOf("3", "2", "1"), BluetoothAudioRules.ordenar(l).map { it.address })
    }

    @Test fun okPedeOContrarioENadaEnquantoEspera() {
        assertEquals(false, BluetoothAudioRules.pedido(State.CONNECTED))
        assertEquals(true, BluetoothAudioRules.pedido(State.DISCONNECTED))
        assertEquals(null, BluetoothAudioRules.pedido(State.CONNECTING))
        assertEquals(State.CONNECTED, BluetoothAudioRules.deEstado(2))
        assertEquals(State.DISCONNECTED, BluetoothAudioRules.deEstado(0))
    }
}
