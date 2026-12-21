package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.web.BrowserKids
import br.paulo.tvlauncher.web.BrowserRules

/**
 * Modo infantil do navegador (BrowserKids), saído de BrowserActivity.kt (Refatoração G, fase 5). Os campos (infantil,
 * sitesLiberados, a cópia do disco e o vigia da pasta) continuam na Activity: extensão não guarda estado.
 */

internal fun BrowserActivity.bloqueadoParaCrianca(url: String): Boolean = infantil && !BrowserKids.allows(sitesLiberados, url)

/**
 * Relê o modo infantil e a lista de sites (achado F1). Acabou de ligar: o WebView é trocado por um novo (nada do histórico
 * de voltar dos pais fica para trás), as abas guardadas perdem o histórico e só abre [destino] (a navegação que pedia
 * agora) ou a página atual se estiver na lista. Já estava ligado: a página atual que saiu da lista é parada na hora
 * (com [destino], quem chamou confere o destino). Devolve true quando acabou de ligar (o WebView já é outro).
 */
internal fun BrowserActivity.atualizarModoInfantil(destino: String? = null): Boolean {
    if (!webPronto() || isDestroyed) return false
    val antes = infantil
    infantil = infantilNoArquivo()
    sitesLiberados = sitesDisco
    val mudou = BrowserKids.change(antes, infantil)
    if (mudou == BrowserKids.Change.OFF) return false
    val atual = web.url.orEmpty()
    if (mudou == BrowserKids.Change.JUST_ON) {
        estadosDasAbas.clear()
        trocarWebView()
        val alvo = destino?.takeIf { BrowserRules.allowed(it) } ?: atual
        val site = BrowserRules.allowed(alvo)
        if (site && !bloqueadoParaCrianca(alvo)) irPara(alvo)
        else { web.loadUrl("about:blank"); if (site) { paradoEm = alvo; avisarSiteNaoLiberado(alvo) } }
        return true
    }
    if (destino == null && BrowserRules.allowed(atual) && atual != paradoEm && bloqueadoParaCrianca(atual)) {
        paradoEm = atual
        web.stopLoading(); web.loadUrl("about:blank")
        avisarSiteNaoLiberado(atual)
    }
    return false
}

/** Lê o arquivo (disco): fora da thread da tela, salvo a leitura do onCreate. */
internal fun BrowserActivity.lerModoInfantilDoDisco() {
    infantilDisco = runCatching { PlayerArmazem.parental(this).infantil }.getOrDefault(infantilDisco)
    sitesDisco = runCatching { PlayerArmazem.kidsSites(this) }.getOrDefault(sitesDisco)
}

/** Relê no fundo e aplica na tela ([atualizarModoInfantil]) quando volta. */
internal fun BrowserActivity.releModoInfantil(destino: String? = null) {
    Fundo.rodar("navegador-infantil") {
        lerModoInfantilDoDisco()
        runOnUiThread { atualizarModoInfantil(destino) }
    }
}

internal fun BrowserActivity.infantilNoArquivo(): Boolean = infantilDisco

/**
 * Nos retornos de navegação do WebView (revisão 02/12/2026, achado F1): o modo infantil ligou e a tela ainda não viu?
 * A troca do WebView não pode acontecer dentro do retorno dele: fica para logo depois, já com o [destino], e quem chamou
 * cancela esta navegação.
 */
internal fun BrowserActivity.ligouSemATelaVer(destino: String): Boolean {
    if (infantil) return false
    if (!infantilNoArquivo()) {
        // A cópia diz desligado: confere o disco no fundo. Ligou e o vigia não avisou? A página que passou é parada já
        // (atualizarModoInfantil troca o WebView e só abre o destino se estiver liberado).
        Fundo.rodar("navegador-infantil") {
            lerModoInfantilDoDisco()
            if (infantilDisco) runOnUiThread { if (!infantil) atualizarModoInfantil(destino) }
        }
        return false
    }
    raiz.post { atualizarModoInfantil(destino) }
    return true
}

internal fun BrowserActivity.vigiarModoInfantil() {
    val pasta = runCatching { PlayerArmazem.pasta(this) }.getOrNull() ?: return
    val mascara = android.os.FileObserver.CLOSE_WRITE or android.os.FileObserver.MOVED_TO or android.os.FileObserver.DELETE
    vigiaParental = object : android.os.FileObserver(pasta, mascara) {
        override fun onEvent(event: Int, path: String?) {
            if (!BrowserKids.isRulesFile(path)) return
            lerModoInfantilDoDisco()   // já numa linha própria do vigia, fora da tela
            runOnUiThread { atualizarModoInfantil() }
        }
    }.also { runCatching { it.startWatching() } }
}

internal fun BrowserActivity.avisarSiteNaoLiberado(url: String) {
    val site = BrowserKids.host(url) ?: BrowserRules.siteName(url)
    val d = CaixaTv(this).setTitle(getString(R.string.browser_kids_title))
        .setMessage(getString(R.string.browser_kids_msg, site))
        .setPositiveButton(getString(R.string.browser_kids_allow)) { _, _ ->
            PinNaTela.pedir(this, getString(R.string.browser_kids_pin)) {
                // Parte do disco, não da cópia desta tela: um site tirado nas Configurações não volta junto.
                sitesLiberados = BrowserKids.add(PlayerArmazem.kidsSites(this), url)
                PlayerArmazem.setKidsSites(this, sitesLiberados)
                sitesDisco = sitesLiberados
                irPara(url)
            }
        }
        .setNegativeButton(android.R.string.cancel, null).create()
    d.show()
}
