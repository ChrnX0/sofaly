package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PanelHost
import br.paulo.tvlauncher.resources.R
import org.json.JSONObject

/*
 * Quem usa o acesso avançado e o controle de dono emprestados, app por app, na TV (21/12/2026). Porquê: dava para ligar o
 * empréstimo aqui, mas tirar um app só pelo painel. Como: as mesmas funções do painel ([PanelHost]). Dar pede o PIN toda
 * vez; tirar não pede, para ser fácil fechar uma porta.
 */

private fun apps(j: JSONObject?): List<JSONObject> =
    j?.optJSONArray("apps")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) } } ?: emptyList()

/** Acesso avançado (Shizuku): OK libera ou tira. */
internal fun ConfigLauncherActivity.appsDoShellNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_shizuku)
    foraDaTela({ PanelHost.shellLending(app) }) { j ->
        val lista = apps(j)
        if (lista.isEmpty()) { aviso(getString(R.string.tvp_shizuku_nenhum)); return@foraDaTela }
        Estilo.lista(this, titulo, lista.map { it.optText("nome") },
            valores = lista.map { getString(if (it.optBoolean("permitido")) R.string.cl_liberado else R.string.emp_modo_desligado) }) { i ->
            val pacote = lista[i].optText("pacote")
            val liberar = !lista[i].optBoolean("permitido")
            val gravar = {
                gravarNaTv(titulo, depois = { appsDoShellNaTv() }) { c ->
                    val motivo = PanelHost.setShellLending(c, pacote, liberar)
                    PainelArmazem.registrar(c, REGISTRO_TV, "Shizuku ${if (liberar) "permitir" else "revogar"} $pacote", motivo ?: "ok")
                    if (motivo == null) null else getString(R.string.tvp_nao_gravou)
                }
            }
            if (liberar) pedirPinSempre(getString(R.string.cl_pin_liberar), gravar) else gravar()
        }
    }
}

/** Controle de dono (Dhizuku): OK oferece o poder total (com PIN), voltar ao normal ou tirar. */
internal fun ConfigLauncherActivity.appsDoDonoNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_dhizuku)
    foraDaTela({ PanelHost.ownerLending(app) }) { j ->
        val lista = apps(j)
        if (lista.isEmpty()) { aviso(getString(R.string.cl_nenhum_ainda)); return@foraDaTela }
        Estilo.lista(this, titulo, lista.map { it.optText("nome") },
            valores = lista.map { getString(if (it.optBoolean("total")) R.string.emd_total else R.string.cl_liberado) }) { i ->
            val pacote = lista[i].optText("pacote")
            fun gravar(acao: String) = gravarNaTv(titulo, depois = { appsDoDonoNaTv() }) { c ->
                val motivo = PanelHost.setOwnerLending(c, pacote, acao)
                PainelArmazem.registrar(c, REGISTRO_TV, "Dono emprestado $acao $pacote", motivo ?: "ok")
                if (motivo == null) null else getString(R.string.tvp_nao_gravou)
            }
            listaNaTv(lista[i].optText("nome"), listOf(
                if (lista[i].optBoolean("total")) OpcaoTv(getString(R.string.tvp_dono_normal)) { gravar("normal") }
                else OpcaoTv(getString(R.string.tvp_dono_total)) { pedirPinSempre(getString(R.string.cl_pin_liberar)) { gravar("total") } },
                OpcaoTv(getString(R.string.tvf_revogar)) { gravar("revogar") },
            ))
        }
    }
}
