package br.paulo.tvlauncher.settings

import android.app.Activity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.network.AcordarPc
import br.paulo.tvlauncher.network.UnifiArmazem
import br.paulo.tvlauncher.network.UnifiCliente
import br.paulo.tvlauncher.resources.R

/**
 * O computador da casa, guardado na própria TV (21/12/2026). Porquê: "Acordar o computador" e "Jogar no PC" mandavam a pessoa
 * ao painel web para digitar o MAC. Para quê: configurar e usar no mesmo lugar. Como: com o roteador UniFi ligado, basta
 * escolher o PC na lista (MAC e IP entram juntos, sem digitar); sem ele, dois campos. Grava onde o painel grava.
 */
internal fun Activity.pcNaTv(aoMudar: () -> Unit = {}) {
    val app = applicationContext
    val titulo = getString(R.string.extras_acordar_pc)
    val mac = AcordarPc.macGuardado(this)
    val ip = JogosTv.ipPc(this)
    val denovo = { aoMudar(); pcNaTv(aoMudar) }
    fun avisar(texto: Int) = TvNotice.quick(this, titulo, getString(texto))

    fun digitarIp() = textoNaTv(getString(R.string.tvr_ip), "192.168.1.10", ip, max = 15, endereco = true) { t ->
        if (!JogosTv.guardarIpPc(this, t)) avisar(R.string.tvr_ip_invalido)
        denovo()
    }
    val opcoes = ArrayList<OpcaoTv>()
    if (mac.isNotEmpty()) opcoes += OpcaoTv(getString(R.string.tvr_acordar)) {
        Fundo.rodar("acordar-pc") {
            val ok = AcordarPc.acordar(app)
            runOnUiThread { if (!isDestroyed) avisar(if (ok) R.string.extras_acordar_ok else R.string.extras_acordar_falhou) }
        }
    }
    if (UnifiArmazem.ligado(this)) opcoes += OpcaoTv(getString(R.string.tvr_pc_roteador)) {
        lendoNaTv(titulo, { UnifiCliente.ler(app).aparelhos.filter { it.mac != null }.sortedBy { it.nome.lowercase() } }) { lidos ->
            val aparelhos = lidos.orEmpty()
            if (aparelhos.isEmpty()) { TvNotice.quick(this, titulo, getString(R.string.tvr_sem_resposta, "UniFi"), 8); denovo(); return@lendoNaTv }
            Estilo.lista(this, getString(R.string.tvr_pc_roteador), aparelhos.map { Estilo.comInfo(it.nome, it.ip.orEmpty()) }, aoVoltar = denovo) { i ->
                AcordarPc.guardarMac(this, aparelhos[i].mac.orEmpty())
                JogosTv.guardarIpPc(this, aparelhos[i].ip.orEmpty())   // sem IP na lista: limpa o do PC de antes
                denovo()
            }
        }
    }
    opcoes += OpcaoTv(getString(R.string.tvr_mac), mac.ifEmpty { null }) {
        textoNaTv(getString(R.string.tvr_mac), "AA:BB:CC:DD:EE:FF", mac.ifEmpty { null }, max = 17, endereco = true) { t ->
            if (!AcordarPc.guardarMac(this, t)) avisar(R.string.tvr_mac_invalido)
            denovo()
        }
    }
    opcoes += OpcaoTv(getString(R.string.tvr_ip), ip.ifEmpty { null }) { digitarIp() }
    if (ip.isNotEmpty()) opcoes += OpcaoTv(getString(R.string.tvr_tirar) + " · " + ip) { JogosTv.guardarIpPc(this, ""); denovo() }
    listaNaTv(titulo, opcoes, mensagem = getString(R.string.jogos_pc_sem_mac))
}
