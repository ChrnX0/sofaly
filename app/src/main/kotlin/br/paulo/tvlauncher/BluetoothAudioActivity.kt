package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import br.paulo.tvlauncher.network.BluetoothAudioRules
import br.paulo.tvlauncher.network.BluetoothAudioRules.Item
import br.paulo.tvlauncher.network.BluetoothAudioRules.Kind
import br.paulo.tvlauncher.network.BluetoothAudioRules.State
import br.paulo.tvlauncher.network.BluetoothAudioTv

/**
 * Fones e caixas Bluetooth em um clique (porquês em [BluetoothAudioRules], ideia do cleanyourtv, 01/12/2026).
 * Aberta pelo tile Bluetooth do painel rápido (antes ele levava direto à busca de acessórios do Android).
 *
 * Molde das telas de ajuste (ColumnsScreen, uma seção): cada fone ou caixa numa linha com o estado embaixo do nome e a
 * ação à direita (Conectar / Desconectar / Conectando…); OK faz a ação. Por último, "Parear um aparelho novo".
 * Referências (Mobbin, 01/12/2026): Amazon Alexa "Paired Devices" (lista dos pareados com a ação na linha),
 * Alexa "Pair a bluetooth device" (o "conectando" dentro da própria linha), Meta Quest "Controllers" e My BMW "Device
 * Connection" (estado escrito embaixo do nome), Spotify "Connecting to a device" (o que toca no alto).
 * Nada aqui esquece/desempareia um aparelho, e o controle da TV nunca aparece (só aparelhos de áudio).
 */
class BluetoothAudioActivity : Activity() {
    companion object {
        private const val PEDIDO_PERMISSAO = 71
        private const val PEDIDO_LIGAR = 72
        /** Prefs "extras": a pessoa já negou o Bluetooth uma vez (o Android mostrou a explicação). */
        private const val JA_NEGOU = "bta_ja_negou"
        /** Teste de tela (TelasComDadosTest): aparelhos de mentira no lugar do Bluetooth. */
        @JvmStatic var testItems: List<Item>? = null
    }

    private val ui = Handler(Looper.getMainLooper())
    private var bt: BluetoothAudioTv? = null
    /** Pedidos em andamento: endereço -> (conectar?, quando). */
    private val pendentes = HashMap<String, Pair<Boolean, Long>>()
    /** Aparelhos cujo último pedido não deu certo (aviso na linha até o próximo OK). */
    private val falhou = HashSet<String>()
    private val linhas = mutableListOf<View>()
    private var listaChegou = false
    /** A chave de cada linha (endereço do aparelho, ou "parear"/"permissao"/"ligar"), na ordem de [linhas]. */
    private val chaves = mutableListOf<String>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        if (testItems == null) {
            garantirPermissao()
            bt = BluetoothAudioTv(this) { ui.post { if (!isFinishing) montar() } }
        }
        montar()
    }

    override fun onStart() { super.onStart(); bt?.abrir() }
    override fun onStop() { bt?.fechar(); ui.removeCallbacksAndMessages(null); super.onStop() }

    /**
     * O Device Owner concede em silêncio; sem dono, a pergunta do Android. [doBotao] = a pessoa apertou "Permitir".
     * Negada de vez (o Android não pergunta mais), o "Permitir" abre a página do app nas Configurações. "De vez" só vale
     * quando a pessoa JÁ negou antes (o Android mostrou a explicação uma vez, [JA_NEGOU]) e agora a explicação sumiu:
     * fechar a 1ª pergunta com VOLTAR também deixa a explicação em false, e isso não é negar (revisão do #791,
     * 01/12/2026). Nunca a partir do onCreate: só de abrir a tela a pessoa não pode cair nas Configurações.
     */
    private fun garantirPermissao(doBotao: Boolean = false) {
        if (BluetoothAudioTv.permitido(this)) return
        val p = android.Manifest.permission.BLUETOOTH_CONNECT
        br.paulo.tvlauncher.privilege.PrivilegioDO.conceder(this, packageName, p)
        if (BluetoothAudioTv.permitido(this)) return
        val explicacao = shouldShowRequestPermissionRationale(p)
        if (explicacao) lembrarQueNegou()
        if (doBotao && !explicacao && jaNegouNestaInstalacao()) {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
            }.onFailure { abrirConfig() }
            return
        }
        requestPermissions(arrayOf(p), PEDIDO_PERMISSAO)
    }

    private fun prefs() = getSharedPreferences("extras", MODE_PRIVATE)
    /**
     * Guarda QUANDO este app foi instalado, não um "sim": as prefs "extras" vão no backup completo e na migração de
     * pacote, e numa TV restaurada a pessoa nunca negou nada a ESTA instalação (revisão do #794). Outra instalação =
     * outro número = não vale.
     */
    private fun lembrarQueNegou() { prefs().edit().putLong(JA_NEGOU, instalado()).apply() }
    private fun jaNegouNestaInstalacao(): Boolean =
        runCatching { prefs().getLong(JA_NEGOU, 0L) }.getOrDefault(0L).let { it != 0L && it == instalado() }
    private fun instalado(): Long = runCatching { packageManager.getPackageInfo(packageName, 0).firstInstallTime }.getOrDefault(-1L)

    @Deprecated("Activity simples, sem AndroidX")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PEDIDO_PERMISSAO) return
        // Negou agora com a explicação disponível: da próxima vez que ela sumir, é "negada de vez".
        if (!BluetoothAudioTv.permitido(this) && shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)) lembrarQueNegou()
        bt?.abrir(); montar()
    }

    @Deprecated("Activity simples, sem AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PEDIDO_LIGAR) { bt?.abrir(); montar() }
    }

    private fun itens(): List<Item>? = testItems ?: bt?.itens()

    /** Refaz a tela com o estado de agora, mantendo o foco no mesmo aparelho. */
    private fun montar() {
        // O foco fica na linha onde a pessoa ESTÁ (a tela se refaz a cada aviso do Bluetooth; revisão de 01/12/2026).
        val emFoco = window?.decorView?.findFocus()
        var chaveFoco = linhas.indexOfFirst { emFoco != null && (it === emFoco || isDescendant(it, emFoco)) }
            .takeIf { it >= 0 }?.let { chaves.getOrNull(it) }
        val t = ColumnsScreen(this, getString(R.string.bta_titulo), getString(R.string.bta_sub))
        val lista = t.section(getString(R.string.bta_titulo))
        linhas.clear(); chaves.clear()
        val itens = itens()
        val ligado = testItems != null || bt?.ligado() == true
        // Na 1ª vez que a lista chega (o perfil A2DP vem depois do onCreate), o foco vai ao 1º aparelho: senão ficava em
        // "Parear um aparelho novo" e o primeiro OK abria a busca em vez de conectar (revisão do #784, 01/12/2026).
        if (!listaChegou && itens != null) { listaChegou = true; itens.firstOrNull()?.let { chaveFoco = it.address } }
        when {
            testItems == null && !BluetoothAudioTv.permitido(this) ->
                linha(t, lista, "permissao", getString(R.string.bta_sem_permissao), getString(R.string.bta_permitir), null,
                    getString(R.string.bta_sem_permissao_det)) { garantirPermissao(doBotao = true) }
            !ligado ->
                linha(t, lista, "ligar", getString(R.string.bta_desligado), getString(R.string.bta_ligar), null,
                    getString(R.string.bta_desligado_det)) { ligarBluetooth() }
            itens == null -> Unit   // o perfil de áudio chega num instante e refaz a tela
            else -> for (item in itens) {
                val estado = estadoMostrado(item)
                val acao = when (estado) {
                    State.CONNECTED -> getString(R.string.bta_desconectar)
                    State.DISCONNECTED -> getString(R.string.bta_conectar)
                    State.CONNECTING -> getString(R.string.bta_conectando)
                    State.DISCONNECTING -> getString(R.string.bta_desconectando)
                }
                if (estado == State.CONNECTED) falhou -= item.address   // conectou depois do prazo: o aviso sai
                val sob = when {
                    estado == State.CONNECTED -> getString(R.string.bta_conectado)
                    item.address in falhou -> getString(R.string.bta_falhou)
                    else -> getString(R.string.bta_nao_conectado)
                }
                val det = getString(when (item.kind) { Kind.HEADPHONES -> R.string.bta_tipo_fone; Kind.SPEAKER -> R.string.bta_tipo_caixa; Kind.AUDIO -> R.string.bta_tipo_audio }) +
                    "\n\n" + getString(if (estado == State.CONNECTED) R.string.bta_det_conectado else R.string.bta_det_desconectado)
                linha(t, lista, item.address, item.name, acao, sob, det) { alternar(item.address, estado) }
            }
        }
        // Nenhum fone ou caixa pareado ainda: a linha de parear diz isso na coluna da direita.
        val nenhum = ligado && itens != null && itens.isEmpty()
        linha(t, lista, "parear", getString(R.string.bta_parear), null, if (nenhum) getString(R.string.bta_vazio) else null,
            getString(R.string.bta_parear_det)) { abrirParear() }
        setContentView(t.root)
        t.start(chaveFoco?.let { k -> linhas.getOrNull(chaves.indexOf(k)) } ?: linhas.firstOrNull())
    }

    /** O estado da linha: o pedido em andamento manda até o Android confirmar ou o tempo acabar. */
    private fun estadoMostrado(item: Item): State {
        val (conectar, desde) = pendentes[item.address] ?: return item.state
        val chegou = if (conectar) item.state == State.CONNECTED else item.state == State.DISCONNECTED
        if (chegou) { pendentes.remove(item.address); return item.state }
        if (SystemClock.elapsedRealtime() - desde > BluetoothAudioRules.TIMEOUT_MS) {
            pendentes.remove(item.address); falhou += item.address; return item.state
        }
        return if (conectar) State.CONNECTING else State.DISCONNECTING
    }

    private fun alternar(endereco: String, estado: State) {
        val conectar = BluetoothAudioRules.pedido(estado) ?: return
        falhou -= endereco
        pendentes[endereco] = conectar to SystemClock.elapsedRealtime()
        montar()
        val b = bt
        if (b == null) {   // teste de tela: a resposta "chega" logo
            testItems = testItems?.map { if (it.address == endereco) it.copy(state = if (conectar) State.CONNECTED else State.DISCONNECTED) else it }
            ui.postDelayed({ montar() }, 300); return
        }
        Fundo.rodar("bt-audio") {
            val aceito = b.pedir(endereco, conectar)
            ui.post {
                if (isFinishing) return@post
                if (!aceito) {
                    pendentes.remove(endereco); falhou += endereco
                    AvisoTv.rapido(applicationContext, getString(R.string.bta_titulo), getString(R.string.bta_recusou))
                }
                montar()
            }
        }
        // Sem resposta do aparelho (caixa desligada): a linha vira aviso no fim do prazo.
        ui.postDelayed({ if (!isFinishing) montar() }, BluetoothAudioRules.TIMEOUT_MS + 500)
    }

    /** Bluetooth desligado: o Android pergunta (app não liga o rádio sozinho no Android 13+). */
    private fun ligarBluetooth() {
        try { startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), PEDIDO_LIGAR) }
        catch (_: Exception) { abrirConfig() }
    }

    /** A busca de acessórios do Android (a mesma do tile antigo; exige BLUETOOTH_CONNECT de quem abre). */
    private fun abrirParear() {
        try {
            startActivity(Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.accessories.AddAccessoryActivity"))
        } catch (_: Exception) { abrirConfig() }
    }

    private fun abrirConfig() {
        try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) {}
    }

    /** Uma linha: [titulo], [sob] embaixo (estado), [acao] à direita, [explica] na coluna da direita. */
    private fun isDescendant(pai: View, v: View): Boolean {
        var p = v.parent
        while (p is View) { if (p === pai) return true; p = p.parent }
        return false
    }

    private fun linha(t: ColumnsScreen, lista: LinearLayout, chave: String, titulo: String, acao: String?, sob: String?, explica: String,
                      aoClicar: () -> Unit): View {
        val l = Estilo.linhaOpcao(this, titulo, sob, acao?.let { Estilo.valor(this, it, seta = false) }).apply { setOnClickListener { aoClicar() } }
        t.describe(l) { ColumnsScreen.Info(null, titulo, explica) }
        lista.addView(l, t.lpRow())
        linhas += l; chaves += chave
        return l
    }
}
