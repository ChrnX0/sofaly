package br.paulo.tvlauncher.settings

import android.content.Intent
import android.widget.LinearLayout
import br.paulo.tvlauncher.AppsEscolhaActivity
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.EntradasTv
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Presenca
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R

// ================================================================ chaves de Extras dentro das abas (ideia 46)
// (Refatoração G, fase 5: saiu do ConfigLauncherActivity.kt sem mudar nada.)

/**
 * As chaves de [Extras] que moram em [aba] ([ExtrasAbas]), numa seção "Mais opções" no fim dela. As que o painel
 * protege pedem o PIN aqui também (o mesmo PIN, com as mesmas tentativas, do controle parental).
 */
internal fun ConfigLauncherActivity.extrasDaAba(c: LinearLayout, aba: ExtrasAbas.Aba, comSecao: Boolean = true) {
    val porNome = Extras.Chave.values().associateBy { it.name }
    val chaves = ExtrasAbas.daAba(aba, porNome.keys).mapNotNull { porNome[it] }
        // "Entradas HDMI" num Chromecast (sem entrada) era uma chave que não faz nada (visto na Sala, 17/11/2026).
        .filter { it != Extras.Chave.ENTRADAS_TV || EntradasTv.existe(this) }
        // Avisos da casa (campainha, pessoa, alarme) só vêm de sensores do Home Assistant: sem ele configurado, eram 3 chaves
        // que não fazem nada (mapa de simplificação, 14/12/2026). O valor guardado não muda; voltam ao configurar.
        .filter { !it.avisoDaCasa || CasaHA.configurado(this) }
    if (chaves.isEmpty()) return
    if (comSecao) secao(c, getString(R.string.cfg_extras_secao))
    for (k in chaves) {
        lateinit var l: LinhaCfg
        val (tituloK, detalheK0) = Extras.titleAndDetail(Extras.label(this, k))
        // Hora de dormir e tempo de tela travam o relógio só com o Device Owner (TravaRelogio): sem ele, avisa que
        // mudar a data ou a hora da TV ainda dá a volta (revisão de 02/12/2026).
        // Janela de atualização e diário de DNS só agem com o dono (Extras.OWNER_ONLY): sem ele, a chave diz isso em
        // vez de parecer ligada e funcionando (caça 03/12/2026).
        val avisoDono = when {
            (k == Extras.Chave.HORA_DORMIR || k == Extras.Chave.TEMPO_TELA) && !TvOwner.isOwner(this) -> getString(R.string.tela_relogio_sem_dono)
            Extras.needsOwnerNote(k, TvOwner.isOwner(this)) -> getString(R.string.cl_vpn_precisa_dono)
            else -> null
        }
        val detalheK = if (avisoDono != null)
            listOf(detalheK0, avisoDono).filter { it.isNotBlank() }.joinToString("\n")   // o aviso na linha de baixo, sem ". " colado
        else detalheK0
        l = linha(tituloK, detalheK, chave = Extras.ligado(this, k)) {
            val mudar0 = { Extras.alternar(this, k); l.ligado(Extras.ligado(this, k)) }
            // Aviso de segurança por cima do filme (08/12/2026): na hora de LIGAR, explica que aparece por cima de tudo, toca
            // som e só funciona com a acessibilidade ligada. Desligar não pergunta nada.
            val mudar = if (k.avisoPorCima && !Extras.ligado(this, k)) { { avisarAvisoPorCima(mudar0) } } else mudar0
            val titulo = getString(if (k == Extras.Chave.HORA_DORMIR) R.string.dormir_pin else R.string.player_pin_titulo)
            when {
                !Extras.precisaPinNaTv(k, Extras.ligado(this, k), PainelArmazem.temPin(this)) -> mudar()
                // Chaves de família (ideia 34): o PIN das crianças também vale, como na tela Extras antes.
                k in Extras.CHAVES_FAMILIA -> PinTv.pedir(this, titulo, familia = true) { certo -> if (certo) mudar() }
                else -> pedirPinParental(titulo, mudar)
            }
        }
        l.tag = "extra:" + k.name   // a tela de grupos acha o grupo da linha pela chave (ConfigGroups.POR_CHAVE_EXTRAS)
        c.addView(l, lp())
        // Watts e tarifa logo abaixo da Retrospectiva da semana, que transforma as horas em kWh (caça 03/12/2026).
        if (k == Extras.Chave.RETROSPECTIVA) linhasEnergia(c)
        // O que cada chave usa fica logo abaixo dela (21/12/2026): antes a chave ligava aqui e a escolha só existia no painel.
        if (k == Extras.Chave.MODO_SIMPLES) c.addView(linhaCelular(getString(R.string.tvr_simples), getString(R.string.tvr_simples_sub), DestinoPainel.APPS_ESCOLHA) {
            startActivity(Intent(this, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_SIMPLES))
        }, lp())
        if (k == Extras.Chave.PRESENCA) linhaPresenca(c)
    }
}

/** Os celulares que contam para a Presença, com quantos já foram escolhidos (PresenceOnTv.kt). */
private fun ConfigLauncherActivity.linhaPresenca(c: LinearLayout) {
    fun quantos() = "${Presenca.escolhidos(this).size + Presenca.entidades(this).size + Presenca.ips(this).size}"
    lateinit var l: LinhaCfg
    l = linha(getString(R.string.tvr_presenca), "", valor = quantos()) { presencaNaTv { l.valor(quantos()) } }
    c.addView(l, lp())
}

/** As 3 chaves de [br.paulo.tvlauncher.network.HouseAlerts]: todas dependem de um sensor do Home Assistant. */
private val Extras.Chave.avisoDaCasa get() =
    this == Extras.Chave.AVISO_CAMPAINHA || this == Extras.Chave.AVISO_PESSOA || this == Extras.Chave.AVISO_ALARME

/** Pessoa desconhecida e alarme da casa: os dois que aparecem por cima do que a pessoa está vendo. */
private val Extras.Chave.avisoPorCima get() = this == Extras.Chave.AVISO_PESSOA || this == Extras.Chave.AVISO_ALARME

/** Caixa de aviso antes de ligar um alerta de segurança por cima dos apps (o texto diz que precisa da acessibilidade e de um sensor). */
private fun ConfigLauncherActivity.avisarAvisoPorCima(ligar: () -> Unit) {
    CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(R.string.casa_aviso_dlg_titulo).setMessage(R.string.casa_aviso_dlg_corpo)
        .setPositiveButton(R.string.casa_aviso_dlg_ligar) { _, _ -> ligar() }
        .setNegativeButton(R.string.cl_cancelar, null).show()
}
