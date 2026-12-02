package br.paulo.tvlauncher.web

/**
 * Modo leitura do navegador (01/12/2026). Porquê: sites cheios de menu, anúncio e letra miúda são ruins de ler a 3 m.
 * Para quê: ficar só com título e texto, em letra grande, sobre fundo grafite. Como: um script que a página recebe
 * ([SCRIPT]); acha o `article`/`main` (ou o bloco com mais parágrafos), copia o título da página, títulos, parágrafos, itens e imagens grandes (img nova só com o endereço; sem HTML da página, então nada dela executa) com
 * `textContent` e esconde o resto. Chamar de novo desfaz.
 * Devolve "on", "off" ou "empty" (sem texto suficiente). Só lógica, sem Android: BrowserReaderTest confere o contrato.
 */
object BrowserReader {
    const val ID = "__sofaly_reader"

    val SCRIPT: String = (
        "(function(){try{var id='" + ID + "';var o=document.getElementById(id);" +
        "if(o){o.remove();document.body.style.display='';window.scrollTo(0,0);return 'off'}" +
        "var c=document.querySelector('article')||document.querySelector('main')||document.querySelector('[role=main]');" +
        "if(!c){var b=null,n=0;document.querySelectorAll('div,section').forEach(function(e){var t=0;" +
        "for(var i=0;i<e.children.length;i++){if(e.children[i].tagName=='P')t+=(e.children[i].innerText||'').length}" +
        "if(t>n){n=t;b=e}});c=b||document.body}" +
        "var d=document.createElement('div');d.id=id;" +
        "d.style.cssText='position:absolute;left:0;top:0;width:100%;box-sizing:border-box;min-height:100vh;" +
        "background:#1E1E1E;color:#F2EDE6;padding:48px 12%;font:32px/1.6 sans-serif;z-index:2147483647';" +
        "var T=(document.title||'').trim();if(T){var th=document.createElement('h1');th.textContent=T;" +
        "th.style.cssText='font-size:52px;line-height:1.25;margin:0 0 40px;color:#FFFFFF';d.appendChild(th)}" +
        "var k=0;c.querySelectorAll('h1,h2,h3,p,li,img').forEach(function(e){" +
        "if(e.tagName=='IMG'){var w=e.naturalWidth||e.width||0;if(w<300||!(e.currentSrc||e.src))return;" +
        "var im=document.createElement('img');im.src=e.currentSrc||e.src;im.style.cssText='display:block;max-width:100%;height:auto;margin:0 0 24px;border-radius:12px';d.appendChild(im);return}" +
        "if(e.querySelector('li,p,h1,h2,h3'))return;var t=(e.innerText||'').trim();if(e.tagName=='H1'&&t==T)return;" +
        "var h=e.tagName.charAt(0)=='H';if(t.length<(h?3:40))return;" +
        "var x=document.createElement(h?'h2':'p');x.textContent=t;x.style.cssText=h?'font-size:40px;margin:40px 0 16px;color:#FFFFFF':'margin:0 0 24px';" +
        "d.appendChild(x);k++});" +
        "if(!k)return 'empty';" +
        "document.body.style.display='none';document.documentElement.appendChild(d);window.scrollTo(0,0);return 'on'}" +
        "catch(e){return 'empty'}})()"
        )
}
