package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.settings.AltoContraste
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.SafeRecreate
import br.paulo.tvlauncher.settings.TamanhoTexto
import br.paulo.tvlauncher.recreateOnce

/*
 * Quando a HOME se refaz (refatoração G, 08/12/2026): o que, mudando, pede a volta remontada (assinaturaDoLayout) e o
 * recreate() com as travas da Sala (recriar). O estado (recriando, recriarPendente, parada) fica na MainActivity.
 */

/** O que, mudando em Configurações, faz a HOME se refazer ao voltar (cartões, cruz, alto contraste 16.3, letra). */
internal fun MainActivity.assinaturaDoLayout() = "${LayoutHome.iconesCruz(this)}|${LayoutHome.arteCruz(this)}|" +
    "${AltoContraste.ligado(this)}|${TamanhoTexto.atual(this)}|${PacoteIcones.versao(this)}|${LayoutHome.iconesTrocados(this)}|" +
    "${LayoutHome.corIcones(this).ordinal}|" +   // "Cor única" dos ícones: a HOME nova (e o cache da cruz dela) nasce com a cor nova
    "${br.paulo.tvlauncher.settings.FontChoice.currentId(this)}|${br.paulo.tvlauncher.settings.ClockStyle.format(this)}|${br.paulo.tvlauncher.settings.ClockStyle.color(this)}|" +
    "${br.paulo.tvlauncher.settings.CardStyle.assinatura(this)}|${br.paulo.tvlauncher.settings.BackgroundStyle.assinatura(this)}|" +
    "${br.paulo.tvlauncher.home.AppChannels.mode(this)}|" +   // sem o ritmo da cruz: a barra única não o usa (03/12/2026)
    "${br.paulo.tvlauncher.home.AllAppsLayout.mode(this)}|${br.paulo.tvlauncher.home.ContinueOption.on(this)}|" +
    "${br.paulo.tvlauncher.home.WorldOptions.signature(this)}|" +
    br.paulo.tvlauncher.home.StripHome.options(this).signature() + "|" + br.paulo.tvlauncher.home.StripBackground.choice(this)   // ajuste fino (21/11/2026); Continuar e só ícone (23/11)

internal fun MainActivity.recriar(motivo: String) {
    if (recriando || isFinishing || isDestroyed) return
    val acesa = runCatching { getSystemService(android.os.PowerManager::class.java)?.isInteractive }.getOrNull() != false
    if (!SafeRecreate.homeAgora(parada, acesa)) {
        if (recriarPendente == null) android.util.Log.i("TvLauncher.Home", "recriar adiado ($motivo): HOME parada ou tela apagada")
        recriarPendente = motivo
        return
    }
    recriando = true
    android.util.Log.i("TvLauncher.Home", "recriar: $motivo")
    br.paulo.tvlauncher.observer.ScreenTrail.marcar("recriar_$motivo", "MainActivity")
    ui.post { if (!isFinishing && !isDestroyed) recreateOnce() }
}
