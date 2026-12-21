package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.family.Mural
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R

/**
 * Mural da família direto na TV (15/12/2026, Paulo: "nada o que eu faça no celular pode faltar na TV"; escolheu
 * "TV primeiro, celular dentro"). Porquê: a lista de compras e os recados fixos só se editavam no painel web; quem está
 * no sofá sem o celular perdia a função. Para quê: ver, pôr, tirar e marcar como lido com o controle. Como: as mesmas
 * operações do painel ([Mural.editar] com adicionar/remover/limparLista/marcarLido, ver PainelIdeias rota "mural"), a
 * chave [Extras.Chave.MURAL] liga o mural no descanso e na Ilha; "Ajustar no celular" continua como botão dentro.
 */
internal fun ConfigLauncherActivity.muralNaTv() {
    val titulo = getString(R.string.tvm_mural_titulo)
    trabalho.execute {
        val m = Mural.ler(applicationContext)
        val ligado = Extras.ligado(applicationContext, Extras.Chave.MURAL)
        ui.post {
            if (isDestroyed) return@post
            listaNaTv(
                titulo,
                listOf(
                    OpcaoTv(
                        getString(R.string.tvm_mostrar, getString(if (ligado) R.string.al_ligado else R.string.al_desligado)),
                        getString(R.string.tvm_mostrar_det),
                    ) {
                        Extras.definir(this, Extras.Chave.MURAL, !ligado)
                        muralNaTv()
                    },
                    OpcaoTv(getString(R.string.tvm_compras, m.compras.size), null) { muralLista(Mural.Lista.COMPRAS) },
                    OpcaoTv(getString(R.string.tvm_recados, m.recados.size), getString(R.string.tvm_recado_novo_det)) {
                        muralLista(Mural.Lista.RECADOS)
                    },
                ),
                neutro = getString(R.string.cfg_no_celular) to { abrirQrPainel(DestinoPainel.MURAL, titulo) },
            )
        }
    }
}

/** Itens de uma lista do mural: "Adicionar…" no topo, cada item abaixo, "Limpar a lista" no fim. */
private fun ConfigLauncherActivity.muralLista(l: Mural.Lista) {
    trabalho.execute {
        val m = Mural.ler(applicationContext)
        ui.post {
            if (isDestroyed) return@post
            val itens = if (l == Mural.Lista.COMPRAS) m.compras else m.recados
            val titulo = getString(if (l == Mural.Lista.COMPRAS) R.string.tvm_compras else R.string.tvm_recados, itens.size)
            val cheia = l == Mural.Lista.COMPRAS && itens.size >= Mural.MAX_COMPRAS
            val opcoes = mutableListOf<OpcaoTv>()
            opcoes += OpcaoTv(
                getString(R.string.tvm_adicionar),
                getString(if (cheia) R.string.tvm_cheia else if (l == Mural.Lista.RECADOS) R.string.tvm_recado_novo_det else R.string.tvm_texto_dica),
            ) {
                if (cheia) { aviso(getString(R.string.tvm_cheia)); muralLista(l) }
                else textoNaTv(getString(R.string.tvm_adicionar), getString(R.string.tvm_texto_dica), max = Mural.MAX_TEXTO) { t ->
                    muralMudar(l) { Mural.adicionar(it, l, t) }
                }
            }
            itens.forEach { item ->
                if (l == Mural.Lista.COMPRAS) {
                    opcoes += OpcaoTv(item, getString(R.string.tvm_item_apagar)) { muralMudar(l) { Mural.remover(it, l, item) } }
                } else {
                    val lido = m.lido(item)
                    opcoes += OpcaoTv(item, getString(if (lido) R.string.tvm_lido else R.string.tvm_nao_lido)) { muralRecado(item, lido) }
                }
            }
            if (itens.isNotEmpty()) opcoes += OpcaoTv(getString(R.string.tvm_limpar), null) {
                listaNaTv(
                    getString(R.string.tvm_limpar),
                    listOf(OpcaoTv(getString(R.string.cl_apagar), null) { muralMudar(l) { Mural.limparLista(it, l) } }),
                    mensagem = getString(R.string.tvm_limpar_pergunta),
                )
            }
            listaNaTv(titulo, opcoes)
        }
    }
}

/** Um recado fixo: marcar lido/não lido ou apagar. */
private fun ConfigLauncherActivity.muralRecado(recado: String, lido: Boolean) {
    val l = Mural.Lista.RECADOS
    listaNaTv(
        recado,
        listOf(
            OpcaoTv(getString(if (lido) R.string.tvm_marcar_nao_lido else R.string.tvm_marcar_lido), null) {
                muralMudar(l) { Mural.marcarLido(it, recado, !lido) }
            },
            OpcaoTv(getString(R.string.cl_apagar), null) { muralMudar(l) { Mural.remover(it, l, recado) } },
        ),
    )
}

/** Grava fora da tela (prefs + Ilha) e volta para a mesma lista já atualizada. */
private fun ConfigLauncherActivity.muralMudar(l: Mural.Lista, mudar: (Mural.Conteudo) -> Mural.Conteudo) {
    trabalho.execute {
        Mural.editar(applicationContext, mudar)
        ui.post {
            if (isDestroyed) return@post
            aviso(getString(R.string.tvm_salvo))
            muralLista(l)
        }
    }
}
