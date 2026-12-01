package br.paulo.tvlauncher.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import br.paulo.tvlauncher.network.BluetoothAudioRules.Item
import br.paulo.tvlauncher.network.BluetoothAudioRules.State

/**
 * O lado Android de [BluetoothAudioRules]: o perfil de áudio (A2DP) aberto enquanto a tela está aberta.
 * [abrir] pede o perfil ao Android (chega num instante, em [aoMudar]); [itens] lê os pareados de áudio; [pedir] chama o
 * connect/disconnect escondido por reflexão (@UnsupportedAppUsage sem maxTargetSdk no AOSP 12-14: lista cinza, visível com
 * targetSdk 34; conferido nos fontes em 01/12/2026. FORA da thread da tela: no Android 13+ ele espera a resposta do serviço).
 * [fechar] devolve o perfil e solta o aviso de mudança. Sem permissão ou sem Bluetooth, [itens] = null.
 */
@SuppressLint("MissingPermission")   // quem abre confere a permissão antes ([permitido])
class BluetoothAudioTv(ctx: Context, private val aoMudar: () -> Unit) {
    private val app = ctx.applicationContext
    private val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter
    @Volatile private var a2dp: BluetoothA2dp? = null
    private var ouvindo = false
    /** Pedido de perfil feito e ainda sem resposta (não pede outro). */
    @Volatile private var pedindo = false
    /** A tela já fechou: o perfil que chegar atrasado é devolvido na hora (senão prendia a tela fechada na memória). */
    @Volatile private var fechado = false

    private val ouvinte = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(perfil: Int, proxy: BluetoothProfile) {
            pedindo = false
            if (fechado) { runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy) }; return }
            a2dp = proxy as? BluetoothA2dp; aoMudar()
        }
        override fun onServiceDisconnected(perfil: Int) { a2dp = null; if (!fechado) aoMudar() }
    }
    private val mudou = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = aoMudar() }

    fun ligado(): Boolean = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
    fun pronto(): Boolean = a2dp != null

    fun abrir() {
        fechado = false
        val ad = adapter
        if (!permitido(app) || ad == null) return
        if (!ouvindo) {
            val f = IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED).apply { addAction(BluetoothAdapter.ACTION_STATE_CHANGED) }
            runCatching { if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(mudou, f, Context.RECEIVER_EXPORTED) else app.registerReceiver(mudou, f) }
                .onSuccess { ouvindo = true }
        }
        if (a2dp == null && !pedindo) runCatching { pedindo = ad.getProfileProxy(app, ouvinte, BluetoothProfile.A2DP) }
            .onFailure { pedindo = false; Log.w(TAG, "perfil A2DP: ${it.javaClass.simpleName}") }
    }

    fun fechar() {
        fechado = true
        if (ouvindo) { runCatching { app.unregisterReceiver(mudou) }; ouvindo = false }
        a2dp?.let { p -> runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, p) } }
        a2dp = null
    }

    /** Fones e caixas pareados, com o estado de agora. null = sem permissão, sem Bluetooth ou o perfil ainda não chegou. */
    fun itens(): List<Item>? {
        val p = a2dp ?: return null
        if (!ligado()) return null
        return runCatching {
            adapter!!.bondedDevices.orEmpty().filter { d ->
                val c = d.bluetoothClass
                BluetoothAudioRules.eAudio(c?.majorDeviceClass, temSaidaDeAudio(d), c?.deviceClass, temUuids(d))
            }.map { d ->
                Item(d.address, nome(d), BluetoothAudioRules.kind(d.bluetoothClass?.deviceClass),
                    BluetoothAudioRules.deEstado(p.getConnectionState(d)))
            }
        }.onFailure { Log.w(TAG, "itens: ${it.javaClass.simpleName}") }.getOrNull()?.let(BluetoothAudioRules::ordenar)
    }

    /**
     * Pede ao Android para conectar ([conectar] = true) ou desconectar o aparelho [endereco]. true = pedido aceito (o
     * estado real chega depois, em [aoMudar]). false = recusado (firmware, política do perfil): quem chama oferece as
     * Configurações. BLOQUEIA: chamar por Fundo.rodar.
     */
    fun pedir(endereco: String, conectar: Boolean): Boolean {
        val p = a2dp ?: return false
        val d = runCatching { adapter!!.bondedDevices.firstOrNull { it.address == endereco } }.getOrNull() ?: return false
        // Só aparelho de áudio: o connect do A2DP já recusa o resto, mas a lista é a única porta (o controle nunca passa).
        val c = d.bluetoothClass
        if (!BluetoothAudioRules.eAudio(c?.majorDeviceClass, temSaidaDeAudio(d), c?.deviceClass, temUuids(d))) return false
        return try {
            BluetoothA2dp::class.java.getMethod(if (conectar) "connect" else "disconnect", BluetoothDevice::class.java)
                .invoke(p, d) as? Boolean == true
        } catch (t: Throwable) {
            Log.w(TAG, "${if (conectar) "connect" else "disconnect"} recusado: ${t.javaClass.simpleName}")
            false
        }
    }

    /** O nome que a pessoa deu (apelido, Android 11+) ou o de fábrica. */
    private fun nome(d: BluetoothDevice): String =
        (if (Build.VERSION.SDK_INT >= 30) runCatching { d.alias }.getOrNull() else null) ?: d.name ?: d.address

    /** O Android tem a lista de UUIDs do aparelho? (Vazia ou null = ainda não buscou; aí vale a classe.) */
    private fun temUuids(d: BluetoothDevice): Boolean =
        runCatching { !d.uuids.isNullOrEmpty() }.getOrDefault(false)

    private fun temSaidaDeAudio(d: BluetoothDevice): Boolean =
        runCatching { d.uuids.orEmpty().any { it == A2DP_SINK } }.getOrDefault(false)

    companion object {
        private const val TAG = "TvLauncher.BtAudio"
        private val A2DP_SINK = ParcelUuid.fromString("0000110B-0000-1000-8000-00805F9B34FB")

        fun permitido(ctx: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
