package br.paulo.tvlauncher.settings

import android.app.Activity
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.LoginGoogle
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.HomeLan
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.resources.R

/*
 * Acesso de fora de casa, na TV (21/12/2026): a chave e os atalhos do Tailscale, o login pela conta Google, os domínios de
 * IA, o link do recado e as digitais. Porquê: só o painel tinha, então sem celular a TV não se ligava ao Claude nem tirava
 * uma digital perdida. Como: as mesmas gravações e o mesmo Registro do painel. Quem abre pede o PIN antes; chave e segredo
 * se digitam em bolinhas e nunca voltam à tela.
 */

private const val TAILSCALE = "Tailscale"   // nome próprio: não se traduz

internal fun ConfigLauncherActivity.tailscaleNaTv(foco: Int = 0) {
    val app = applicationContext
    foraDaTela({ TunelTailscale.temChave(app) to TunelTailscale.atalhos(app) }) { r ->
        val (temChave, atalhos) = r ?: return@foraDaTela
        listaNaTv(TAILSCALE, listOf(
            OpcaoTv(getString(R.string.tvp_ts_chave), getString(if (temChave) R.string.cl_definido else R.string.cl_nao_definido)) {
                textoNaTv(TAILSCALE, getString(R.string.tvp_ts_colar), max = 200, senha = true) { chave ->
                    gravarNaTv(TAILSCALE, depois = { tailscaleNaTv(0) }) { c ->
                        if (!TunelTailscale.chaveValida(chave)) return@gravarNaTv getString(R.string.tvp_ts_invalida)
                        if (!TunelTailscale.definirChave(c, chave)) return@gravarNaTv getString(R.string.tvp_nao_gravou)
                        PainelArmazem.registrar(c, REGISTRO_TV, "mcp: chave do Tailscale", "ok")
                        TunelTailscale.ajustar(c)
                        null
                    }
                }
            },
            OpcaoTv(getString(R.string.tvp_ts_atalhos), atalhos.ifEmpty { getString(R.string.cl_nao_definido) }) {
                textoNaTv(getString(R.string.tvp_ts_atalhos), "tv:8096, nas:32400", atalhos, max = 300, endereco = true, vazio = true) { t ->
                    gravarNaTv(TAILSCALE, depois = { tailscaleNaTv(1) }) { c ->
                        if (!TunelTailscale.definirAtalhos(c, t)) return@gravarNaTv getString(R.string.tvp_ts_atalho_invalido)
                        PainelArmazem.registrar(c, REGISTRO_TV, "mcp: atalhos", "ok")
                        TunelTailscale.ajustar(c)
                        null
                    }
                }
            },
            OpcaoTv(getString(R.string.tvp_ts_esquecer)) {
                confirmarNaTv(getString(R.string.tvp_ts_esquecer_p), getString(R.string.tvp_ts_esquecer_det), getString(R.string.tvp_esquecer), { tailscaleNaTv(2) }) {
                    gravarNaTv(TAILSCALE, depois = { recarregarAba() }) { c ->
                        TunelTailscale.esquecer(c)
                        PainelArmazem.registrar(c, REGISTRO_TV, "mcp: esquecer Tailscale", "ok")
                        TunelTailscale.ajustar(c)
                        null
                    }
                }
            },
        ), foco = foco)
    }
}

/** O cliente OAuth do Google da casa: serve ao login do Claude, à foto do perfil e ao Google Drive. */
internal fun Activity.loginGoogleNaTv(depois: () -> Unit) {
    val titulo = getString(R.string.tvp_google)
    val app = applicationContext
    fun digitar() = textoNaTv(titulo, getString(R.string.tvp_google_id), LoginGoogle.clienteId(app), max = 200, endereco = true) { id ->
        if (!LoginGoogle.idValido(id)) { AvisoTv.rapido(this, titulo, getString(R.string.tvp_google_id_invalido)); return@textoNaTv }
        textoNaTv(titulo, getString(R.string.tvp_google_segredo), max = 100, senha = true) { segredo ->
            if (!LoginGoogle.segredoValido(segredo)) { AvisoTv.rapido(this, titulo, getString(R.string.tvp_google_segredo_invalido)); return@textoNaTv }
            gravarNaTv(titulo, depois) { c -> trocarLoginGoogle(c, id, segredo) }
        }
    }
    foraDaTela({ LoginGoogle.configurado(app) }) { ligado ->
        if (ligado != true) { digitar(); return@foraDaTela }
        listaNaTv(titulo, listOf(
            OpcaoTv(getString(R.string.tvp_google_id), getString(R.string.cl_definido)) { digitar() },
            OpcaoTv(getString(R.string.tvp_esquecer)) {
                confirmarNaTv(titulo, null, getString(R.string.tvp_esquecer)) { gravarNaTv(titulo, depois) { c -> trocarLoginGoogle(c, null, null) } }
            },
        ), mensagem = getString(R.string.tvp_google_det))
    }
}

/** Como no painel: mudou quem pode entrar, os logins de antes caem. */
private fun trocarLoginGoogle(c: android.content.Context, id: String?, segredo: String?): String? {
    LoginGoogle.definir(c, id, segredo)
    McpServidor.revogar(c)
    PainelArmazem.registrar(c, REGISTRO_TV, if (id == null) "mcp: login Google desligado" else "mcp: login Google ligado", "ok")
    return null
}

/** Domínios de apps de IA (além do Claude) que podem pedir login a esta TV. OK num deles tira. */
internal fun ConfigLauncherActivity.appsDeIaNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_ia_apps)
    foraDaTela({ McpServidor.hostsExtras(app).sorted() }) { lidos ->
        val hosts = lidos ?: return@foraDaTela
        fun gravar(novos: List<String>) = gravarNaTv(titulo, depois = { appsDeIaNaTv() }) { c ->
            if (!McpServidor.definirHostsExtras(c, novos)) return@gravarNaTv getString(R.string.tvp_nao_gravou)
            PainelArmazem.registrar(c, REGISTRO_TV, "IA: domínios liberados", novos.joinToString(", ").take(200).ifEmpty { "nenhum" })
            null
        }
        listaNaTv(titulo, listOf(OpcaoTv(getString(R.string.tvm_adicionar)) {
            textoNaTv(titulo, getString(R.string.tvp_ia_dominio), max = 100, endereco = true) { gravar(hosts + it) }
        }) + hosts.map { h ->
            OpcaoTv(h, getString(R.string.cl_liberado)) {
                confirmarNaTv(h, null, getString(R.string.tvr_tirar), { appsDeIaNaTv() }) { gravar(hosts - h) }
            }
        }, mensagem = getString(R.string.tvp_ia_sem_dominio).takeIf { hosts.isEmpty() })
    }
}

/** Link para mandar recado à TV sem PIN. Criar um novo derruba o anterior; o endereço só aparece agora, no QR. */
internal fun ConfigLauncherActivity.linkDoRecadoNaTv() {
    val titulo = getString(R.string.tvp_recado)
    val app = applicationContext
    if (!PainelArmazem.podeLigar(this) || !PainelWeb.ligado()) { aviso(getString(R.string.cl_ligue_painel)); return }
    confirmarNaTv(titulo, getString(R.string.tvp_recado_novo), getString(android.R.string.ok)) {
        val lado = ladoDoQr()
        foraDaTela({
            // O endereço primeiro: sem rede não se troca um link que ninguém veria.
            HomeLan.panelUrl()?.let { base ->
                val link = base + "recado/" + PainelExtras.novoLinkRecado(app)
                Extras.definir(app, Extras.Chave.RECADO_LINK, true)
                PainelArmazem.registrar(app, REGISTRO_TV, "recado por link: link novo", "ok")   // nunca o link
                QrCodigo.bitmap(link, lado)
            }
        }) { qr ->
            if (qr == null) aviso(getString(R.string.tvp_nao_gravou)) else mostrarQrNaTv(titulo, qr) { recarregarAba() }
        }
    }
}

/** As digitais que entram no painel sem o PIN: tirar a de um celular perdido. Cadastrar é do próprio celular. */
internal fun ConfigLauncherActivity.digitaisNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_digital)
    foraDaTela({ PainelArmazem.chaves(app) }) { lidas ->
        val chaves = lidas ?: return@foraDaTela
        if (chaves.isEmpty()) { aviso(getString(R.string.cl_nenhum_ainda)); return@foraDaTela }
        Estilo.lista(this, titulo, chaves.map { Estilo.comInfo(it.nome, dataEHora(if (it.usadaEm > 0) it.usadaEm else it.criada)) }) { i ->
            val k = chaves[i]
            confirmarNaTv(getString(R.string.tvp_digital_apagar), k.nome, getString(R.string.cl_apagar), { digitaisNaTv() }) {
                gravarNaTv(titulo) { c ->
                    PainelArmazem.gravarChaves(c, PainelArmazem.chaves(c).filter { it.id != k.id })
                    PainelArmazem.registrar(c, REGISTRO_TV, "apagar digital \"${k.nome}\"", "ok")
                    null
                }
            }
        }
    }
}
