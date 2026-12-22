package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.HouseAlerts
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R

/*
 * Home Assistant já ligado: os sensores e o esquecer, na TV (21/12/2026). Porquê: o endereço e o token já se digitavam
 * aqui, mas a campainha, a câmera e os avisos de segurança só no painel. Como: as mesmas gravações (CasaHA), que conferem
 * o formato e devolvem o erro no idioma da TV. Quem abre já passou pelo PIN ([casaNaTv]).
 */

internal fun ConfigLauncherActivity.casaOpcoesNaTv(foco: Int = 0) {
    val app = applicationContext
    val titulo = getString(R.string.tvc_casa_titulo)
    foraDaTela({
        listOf(CasaHA.endereco(app).orEmpty(), CasaHA.texto(app, CasaHA.CHAVE_CAMPAINHA), CasaHA.texto(app, CasaHA.CHAVE_CAMERA),
            CasaHA.entidadeDoAviso(app, HouseAlerts.Tipo.PESSOA), CasaHA.entidadeDoAviso(app, HouseAlerts.Tipo.ALARME))
    }) { lido ->
        val v = lido ?: return@foraDaTela
        /** Uma entidade do Home Assistant; em branco = desliga aquele aviso. */
        fun sensor(rotulo: Int, i: Int, gravar: (String) -> String?) = getString(rotulo).let { nome ->
            OpcaoTv(nome, v[i].ifEmpty { getString(R.string.tvc_nao_definido) }) {
                textoNaTv(titulo, nome, v[i], max = 120, endereco = true, vazio = true) { t ->
                    gravarNaTv(titulo, depois = { casaOpcoesNaTv(i) }) { gravar(t) }
                }
            }
        }
        listaNaTv(titulo, listOf(
            OpcaoTv(getString(R.string.tvp_endereco), v[0]) { casaEndereco() },
            sensor(R.string.tvp_ha_campainha, 1) { CasaHA.configurarCampainha(app, it, v[2]) },
            sensor(R.string.tvp_ha_camera, 2) { CasaHA.configurarCampainha(app, v[1], it) },
            sensor(R.string.tvp_ha_pessoa, 3) { avisoDeSeguranca(HouseAlerts.Tipo.PESSOA, it) },
            sensor(R.string.tvp_ha_alarme, 4) { avisoDeSeguranca(HouseAlerts.Tipo.ALARME, it) },
            OpcaoTv(getString(R.string.tvp_esquecer)) {
                confirmarNaTv(titulo, getString(R.string.tvp_ha_esquecer), getString(R.string.tvp_esquecer), { casaOpcoesNaTv(5) }) {
                    gravarNaTv(titulo, depois = { recarregarAba() }) {
                        CasaHA.esquecer(it)
                        PainelArmazem.registrar(it, REGISTRO_TV, "casa: Home Assistant esquecido", "ok")
                        null
                    }
                }
            },
        ), foco = foco)
    }
}

private fun ConfigLauncherActivity.avisoDeSeguranca(tipo: HouseAlerts.Tipo, entidade: String): String? {
    val app = applicationContext
    CasaHA.configurarAvisos(app, mapOf(tipo to entidade))?.let { return it }
    PainelArmazem.registrar(app, REGISTRO_TV, "casa: avisos de segurança", "ok")
    return null
}
