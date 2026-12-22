package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.observer.ErrosTratados
import android.app.Activity
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Presenca
import br.paulo.tvlauncher.network.UnifiCliente
import br.paulo.tvlauncher.resources.R

/**
 * Quais celulares contam como "alguém em casa", escolhidos na própria TV (21/12/2026; Paulo: "nada o que eu faça no celular
 * pode faltar na TV"). Porquê: a chave Presença liga na TV, mas sem nenhum celular escolhido ela não faz nada, e a escolha
 * só existia no painel. Para quê: ligar e deixar funcionando sem sair do sofá. Como: as mesmas três fontes e as mesmas
 * gravações do painel ([Presenca]); cada OK já grava e reagenda a conferência.
 */
object PresenceOnTv {
    /**
     * As linhas da lista (id, nome): primeiro os [escolhidos] que a fonte não mostra agora (celular fora de casa, roteador
     * mudo), com o próprio id como nome, para sempre dar para tirar; depois os [vistos], sem repetir. Pura.
     */
    fun linhas(escolhidos: Collection<String>, vistos: List<Pair<String, String>>): List<Pair<String, String>> {
        val ids = vistos.map { it.first }.toSet()
        return escolhidos.filter { it !in ids }.map { it to it } + vistos.distinctBy { it.first }
    }
}

/**
 * Lê uma fonte da rede fora da thread da tela com "Verificando…" na frente; VOLTAR desiste. [aoLer] recebe null se falhou.
 * SÓ PARA LEITURA: desistir esconde a caixa e joga o resultado fora, mas [ler] continua até o fim. O que grava, assina ou
 * manda para outro aparelho usa [fazendoNaTv] (22/12/2026: cancelar a mudança de TV ou o OPML não cancelava).
 */
internal fun <T : Any> Activity.lendoNaTv(titulo: String, ler: () -> T?, aoLer: (T?) -> Unit) {
    var desistiu = false
    val caixa = CaixaTv(this).setTitle(titulo).setMessage(getString(R.string.live_checking))
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> desistiu = true }
        .setOnCancelListener { desistiu = true }.show()
    Fundo.rodar("ler-na-tv") {
        val r = runCatching(ler).getOrNull()
        runOnUiThread {
            if (isDestroyed || desistiu) return@runOnUiThread
            caixa.dismiss()
            aoLer(r)
        }
    }
}

/** Grava ou manda fora da thread da tela, com a espera na frente e sem como desistir no meio. [aoFazer] recebe null se falhou. */
internal fun <T : Any> Activity.fazendoNaTv(titulo: String, fazer: () -> T?, aoFazer: (T?) -> Unit) {
    val caixa = CaixaTv(this).setTitle(titulo).setMessage(getString(R.string.extras_aguarde)).create()
    caixa.setCancelable(false)
    caixa.show()
    Fundo.rodar("fazer-na-tv") {
        val r = runCatching(fazer).onFailure { ErrosTratados.anotar("fazer-na-tv", it) }.getOrNull()
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            caixa.dismiss()
            aoFazer(r)
        }
    }
}

/** O menu das três fontes, com quantos estão escolhidos em cada uma. */
internal fun Activity.presencaNaTv(aoMudar: () -> Unit) {
    val app = applicationContext
    fun gravou() { aoMudar(); Fundo.rodar("presenca-agendar") { Presenca.agendar(app) } }
    val fontes = listOf(R.string.tvr_roteador to Presenca.escolhidos(this).size, R.string.tvr_ha to Presenca.entidades(this).size,
        R.string.tvr_ips to Presenca.ips(this).size)
    Estilo.lista(this, getString(R.string.tvr_presenca), fontes.map { getString(it.first) }, valores = fontes.map { "${it.second}" }) { i ->
        val titulo = getString(fontes[i].first)
        val voltar = { presencaNaTv(aoMudar) }
        when (i) {
            0 -> escolherPresenca(titulo, "UniFi", { Presenca.escolhidos(this) }, null,
                { UnifiCliente.ler(app).aparelhos.mapNotNull { a -> a.mac?.lowercase()?.let { it to a.nome } }.sortedBy { it.second.lowercase() } },
                voltar) { Presenca.definirEscolhidos(this, it); gravou() }
            1 -> escolherPresenca(titulo, "Home Assistant", { Presenca.entidades(this) }, Presenca.MAX_FONTE, { CasaHA.pessoas(app) },
                voltar) { Presenca.definirOutras(this, it.joinToString(","), Presenca.ips(this).joinToString(",")); gravou() }
            else -> ipsPresenca(titulo, voltar, ::gravou)
        }
    }
}

/** Lista de marcar e desmarcar. OK marca, grava e volta para a mesma linha; VOLTAR volta ao menu das fontes. */
private fun Activity.escolherPresenca(titulo: String, fonte: String, escolhidos: () -> Collection<String>, max: Int?,
                                      ler: () -> List<Pair<String, String>>, aoVoltar: () -> Unit, gravar: (List<String>) -> Unit) {
    lendoNaTv(titulo, ler) { vistos ->
        // A ordem fica a da abertura: a linha não pula de lugar quando a pessoa desmarca.
        val linhas = PresenceOnTv.linhas(escolhidos(), vistos.orEmpty())
        if (linhas.isEmpty()) {
            TvNotice.quick(this, titulo, getString(R.string.tvr_sem_resposta, fonte), 8)
            aoVoltar(); return@lendoNaTv
        }
        fun abrir(foco: Int, primeira: Boolean) {
            val marcados = escolhidos()
            Estilo.lista(this, titulo, linhas.map { it.second }, linhas.indices.filter { linhas[it].first in marcados }, focoNaMarcada = false,
                focoInicial = foco, entrar = primeira, aoVoltar = aoVoltar) { i ->
                val id = linhas[i].first
                when {
                    id in marcados -> gravar(marcados - id)
                    max != null && marcados.size >= max -> TvNotice.quick(this, titulo, getString(R.string.tvm_cheia))
                    else -> gravar(marcados + id)
                }
                abrir(i, false)
            }
        }
        abrir(0, true)
    }
}

/** Os IPs fixos dos celulares: OK num deles oferece apagar; no fim, somar outro. */
private fun Activity.ipsPresenca(titulo: String, aoVoltar: () -> Unit, gravou: () -> Unit) {
    val ips = Presenca.ips(this)
    val denovo = { ipsPresenca(titulo, aoVoltar, gravou) }
    fun gravar(novos: List<String>) {
        Presenca.definirOutras(this, Presenca.entidades(this).joinToString(","), novos.joinToString(","))
        gravou(); denovo()
    }
    Estilo.lista(this, titulo, ips + getString(R.string.tvm_adicionar), aoVoltar = aoVoltar) { i ->
        if (i < ips.size) {
            Estilo.lista(this, ips[i], listOf(getString(R.string.cl_apagar)), aoVoltar = denovo) { gravar(ips - ips[i]) }
            return@lista
        }
        if (ips.size >= Presenca.MAX_FONTE) { TvNotice.quick(this, titulo, getString(R.string.tvm_cheia)); denovo(); return@lista }
        textoNaTv(titulo, "192.168.1.20", max = 15, endereco = true) { t ->
            val novo = Presenca.lerIps(t).singleOrNull()
            if (novo == null) { TvNotice.quick(this, titulo, getString(R.string.tvr_ip_invalido)); denovo() }
            else gravar((ips + novo).distinct())
        }
    }
}
