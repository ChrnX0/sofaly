package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O controle da TV nunca pode ser desemparelhado nem bloqueado pelo launcher (BluetoothAudioRules, 01/12/2026). No AOSP
 * 13/14, removeBond() passa só com BLUETOOTH_CONNECT, que o app tem: um app comum consegue desemparelhar qualquer coisa.
 * Este teste recusa no código as chamadas que tiram o controle (e a casa) do ar: desemparelhar, política de perfil,
 * desligar o rádio e as restrições do Device Owner sobre Bluetooth.
 */
class BluetoothAudioGateTest {
    private val proibido = Regex("""removeBond|setConnectionPolicy|cancelBondProcess|bluetooth_manager\s+disable|svc\s+bluetooth\s+disable|DISALLOW_BLUETOOTH|DISALLOW_CONFIG_BLUETOOTH|BluetoothAdapter[^\n]*\.disable\(|adapter[^\n]*\.disable\(""")

    @Test fun nadaDesemparelhaNemDesligaOBluetooth() {
        val achados = CodeSource.all().filter { it.name != "BluetoothAudioGateTest.kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                val t = l.trimStart()
                if (t.startsWith("//") || t.startsWith("*")) null
                else if (proibido.containsMatchIn(l.substringBefore(" // "))) "${f.name}:${i + 1}: ${l.trim()}" else null
            }
        }.toList()
        assertTrue("Chamada que pode desemparelhar o controle ou derrubar o Bluetooth:\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
