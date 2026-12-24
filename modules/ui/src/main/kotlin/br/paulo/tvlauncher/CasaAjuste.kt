package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.HomeAssistantLight
import br.paulo.tvlauncher.resources.R

// Saiu de CasaActivity.kt (fase 5 da refatoração G) sem mudar comportamento: os campos e os Runnable que mandam ao
// Home Assistant continuam na classe; aqui ficam o ajuste (segurar OK: brilho, tom e temperatura) e os textos do estado.

internal fun CasaActivity.entrarNoAjuste(id: String) {
    val e = entidades.firstOrNull { it.id == id } ?: return
    val c = cartoes[id] ?: return
    val estado = estadoDe(e)
    if (estado == "unavailable" || estado == "unknown") return
    val clima = e.clima   // local: o Kotlin não faz smart cast em propriedade de outro módulo (CasaHA mora no :ui)
    ajusteClima = clima
    if (clima != null) {   // ideia 51: ◀ ▶ muda a temperatura pedida
        ajusteTemp = clima.alvo ?: clima.atual?.let { Math.round(it).toDouble() } ?: 24.0
        ajuste = c; ajusteCores = emptyList(); ajusteCor = -1; ignorarSoltarOk = true
        c.mostrarTexto(getString(R.string.casa_temp_ajuste, formatarGraus(ajusteTemp)))
        return
    }
    ajustePct = if (CasaHA.ligado(e.dominio, estado)) brilhoDe(e) ?: 100 else 0
    ajuste = c
    ajusteCores = e.cores
    ajusteCor = -1
    ignorarSoltarOk = true
    c.mostrarAjuste(ajustePct, ajusteCores.isNotEmpty())
}

internal fun CasaActivity.formatarGraus(g: Double): String =
    java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(g) + "°"   // como no clima: "23°", sem espaço

/** ▲ ▼ no ajuste de uma luz com cor: troca o tom na tela na hora e manda 350 ms depois da última tecla. */
internal fun CasaActivity.passoCor(passo: Int) {
    val c = ajuste ?: return
    if (ajusteCores.isEmpty()) return
    ajusteCor = HomeAssistantLight.nextTone(ajusteCores.size, ajusteCor, passo)
    val tom = ajusteCores[ajusteCor]
    if (ajustePct == 0) ajustePct = 100   // escolher um tom acende a luz
    c.mostrarTom(nomeTom(tom), ajustePct)
    mandarDepois(mandarCor, 350)
}

internal fun CasaActivity.nomeTom(t: HomeAssistantLight.Tone): String = getString(when (t) {
    HomeAssistantLight.Tone.QUENTE -> R.string.casa_cor_quente
    HomeAssistantLight.Tone.NEUTRA -> R.string.casa_cor_neutra
    HomeAssistantLight.Tone.FRIA -> R.string.casa_cor_fria
    HomeAssistantLight.Tone.VERMELHO -> R.string.casa_cor_vermelho
    HomeAssistantLight.Tone.LARANJA -> R.string.casa_cor_laranja
    HomeAssistantLight.Tone.AMARELO -> R.string.casa_cor_amarelo
    HomeAssistantLight.Tone.VERDE -> R.string.casa_cor_verde
    HomeAssistantLight.Tone.AZUL -> R.string.casa_cor_azul
    HomeAssistantLight.Tone.ROXO -> R.string.casa_cor_roxo
    HomeAssistantLight.Tone.ROSA -> R.string.casa_cor_rosa
})

/** Espera a última tecla antes de falar com o Home Assistant. */
private fun CasaActivity.mandarDepois(envio: Runnable, ms: Long) {
    ui.removeCallbacks(envio)
    porMandar += envio
    ui.postDelayed(envio, ms)
}

internal fun CasaActivity.sairDoAjuste() {
    val c = ajuste ?: return
    // O que a pessoa acabou de escolher e ainda esperava a última tecla vai agora: descartar deixava a luz como estava.
    porMandar.toList().forEach { ui.removeCallbacks(it); it.run() }
    ajuste = null
    ajusteClima = null
    c.ajustando = false
    entidades.firstOrNull { cartoes[it.id] === c }?.let { atualizar(c, it) }
    escreverResumo()
}

/** ◀ ▶ no ajuste: muda na tela na hora e manda ao Home Assistant 350 ms depois da última tecla. */
internal fun CasaActivity.passoBrilho(passo: Int) {
    val c = ajuste ?: return
    ajusteClima?.let { clima ->
        ajusteTemp = CasaHA.proximaTemp(ajusteTemp, passo, clima)
        c.mostrarTexto(getString(R.string.casa_temp_ajuste, formatarGraus(ajusteTemp)))
        mandarDepois(mandarTemp, 500)
        return
    }
    ajustePct = HomeAssistantLight.nextBrightness(ajustePct, passo)
    c.mostrarAjuste(ajustePct, ajusteCores.isNotEmpty())
    mandarDepois(mandarBrilho, 350)
}

internal fun CasaActivity.rotuloEstado(e: CasaHA.Entidade, estado: String, brilho: Int?): String {
    val dominio = e.dominio
    if (estado == "unavailable" || estado == "unknown") return getString(R.string.casa_indisponivel)
    return when (dominio) {   // ideia 51
        "sensor" -> e.valor ?: estado.take(20)
        CasaHA.CAMERA -> getString(R.string.casa_camera_ver)
        "binary_sensor" -> getString(when (e.classe) {
            "motion", "occupancy" -> if (estado == "on") R.string.casa_movimento else R.string.casa_sem_movimento
            "moisture" -> if (estado == "on") R.string.casa_molhado else R.string.casa_seco
            "smoke" -> if (estado == "on") R.string.casa_fumaca else R.string.casa_sem_fumaca
            else -> if (estado == "on") R.string.casa_aberta else R.string.casa_fechada
        })
        "climate" -> if (estado == "off") getString(R.string.casa_desligado) else {
            val alvo = e.clima?.alvo?.let { formatarGraus(it) }
            val ambiente = e.clima?.atual?.let { formatarGraus(it) }
            listOfNotNull(alvo, ambiente?.let { getString(R.string.casa_ambiente, it) }).joinToString(" · ").ifEmpty { getString(R.string.casa_ligado) }
        }
        else -> rotuloEstadoAntigo(dominio, estado, brilho)
    }
}

internal fun CasaActivity.rotuloEstadoAntigo(dominio: String, estado: String, brilho: Int?): String = when {
    dominio == "scene" || dominio == "script" -> ""
    dominio == "cover" -> getString(if (estado == "closed" || estado == "closing") R.string.casa_fechada else R.string.casa_aberta)
    estado == "on" && brilho != null -> getString(R.string.casa_ligado_pct, brilho)
    estado == "on" -> getString(R.string.casa_ligado)
    else -> getString(R.string.casa_desligado)
}
