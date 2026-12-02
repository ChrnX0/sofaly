package br.paulo.tvlauncher.web

/**
 * "Limpar página" do navegador (01/12/2026). Porquê: a Revisão viu na Sala banners de cookie e pop-ups tapando o
 * Dailymotion e o Twitch, e com o cursor de TV não dá para achar o "x" pequeno. Para quê: um botão que some com o que
 * cobre a página. Como: um script que a página recebe ([SCRIPT]); esconde (display:none, não apaga) cada elemento
 * `fixed`/`sticky` que cobre mais de 25% da janela ou que é banner/diálogo de consentimento conhecido, solta o
 * bloqueio de rolagem do `body` e devolve quantos escondeu ("0" = nada a limpar). Nunca mexe no modo leitura
 * ([BrowserReader.ID]). Só lógica, sem Android: BrowserCleanerTest confere o contrato.
 */
object BrowserCleaner {
    val SCRIPT: String = (
        "(function(){try{var n=0,W=innerWidth,H=innerHeight,skip='" + BrowserReader.ID + "';" +
        "function hide(e){if(e.id==skip||e.style.display=='none')return;e.style.setProperty('display','none','important');n++}" +
        "document.querySelectorAll('body *').forEach(function(e){var s=getComputedStyle(e);" +
        "if(s.position!='fixed'&&s.position!='sticky')return;if(s.display=='none'||s.visibility=='hidden')return;" +
        "var r=e.getBoundingClientRect();if(r.width*r.height>=W*H*0.25)hide(e)});" +
        "document.querySelectorAll('[id*=cookie i],[class*=cookie i],[id*=consent i],[class*=consent i],[role=dialog],[aria-modal=true]')" +
        ".forEach(function(e){var s=getComputedStyle(e);if(s.position=='fixed'||s.position=='sticky'||s.position=='absolute')hide(e)});" +
        "if(n){document.body.style.setProperty('overflow','auto','important');document.documentElement.style.setProperty('overflow','auto','important')}" +
        "return String(n)}catch(e){return '0'}})()"
        )
}
