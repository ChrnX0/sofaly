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
        assertTrue(BluetoothAudioRules.eAudio(0x0400, 0x240418, a2dpSink = false))   // fone pela classe
        assertTrue(BluetoothAudioRules.eAudio(null, null, a2dpSink = true))           // classe desconhecida, mas anuncia áudio
        // Controle da TV (periférico) com microfone: bit de áudio ligado, mas é periférico: fora.
        assertFalse(BluetoothAudioRules.eAudio(0x0500, 0x20050C, a2dpSink = false))
        assertFalse(BluetoothAudioRules.eAudio(null, null, a2dpSink = false))         // na dúvida, fora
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
