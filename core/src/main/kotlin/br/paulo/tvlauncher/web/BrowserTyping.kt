package br.paulo.tvlauncher.web

/**
 * Digitar nos campos das páginas (revisão 02/12/2026, achado F5). Porquê: o WebView do navegador não pega foco (o foco fica
 * na barra e o cursor "toca" a página), então o teclado nunca abria num campo de login, busca ou comentário do site. Para
 * quê: OK num campo de texto abre o teclado e as teclas vão para a página; VOLTAR (ou subir/descer) devolve o controle ao
 * cursor. Como: depois de cada toque a tela pergunta à página, com [SCRIPT], se o elemento em foco aceita texto; se sim,
 * entra no modo digitar ([route] diz o que cada tecla faz em cada modo). Lógica pura, testada em BrowserTypingTest.
 */
object BrowserTyping {
    /**
     * Devolve true se o elemento em foco da página aceita texto (input de texto, textarea ou contentEditable, sem
     * readOnly/disabled). Desce em shadow DOM. Um iframe de outro site é opaco (não dá para ver dentro): false.
     */
    const val SCRIPT = "(function(){try{var e=document.activeElement;" +
        "while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;" +
        "if(!e||e.disabled||e.readOnly)return false;if(e.isContentEditable)return true;var t=(e.tagName||'').toUpperCase();" +
        "if(t==='TEXTAREA')return true;if(t!=='INPUT')return false;" +
        "var y=(e.getAttribute('type')||'text').toLowerCase();" +
        "return ['text','search','email','url','tel','password','number'].indexOf(y)>=0}catch(x){return false}})()"

    /** Tira o foco do campo ao sair do modo digitar (o teclado do site não fica "preso" no campo). */
    const val BLUR = "(function(){try{var e=document.activeElement;if(e&&e.blur)e.blur()}catch(x){}})()"

    /** O que o evaluateJavascript devolveu para [SCRIPT]: só o texto "true" liga o modo digitar. */
    fun isEditable(jsResult: String?): Boolean = jsResult?.trim() == "true"

    /** OK = o botão central do controle; ENTER = o Enter de um teclado (no campo, envia o formulário). */
    enum class Key { UP, DOWN, LEFT, RIGHT, OK, ENTER, BACK, OTHER }

    enum class Route {
        /** As setas andam com o cursor (ou rolam a página na borda). */
        MOVE_CURSOR,
        /** OK vira um toque no ponto do cursor. */
        TAP,
        /** A tecla vai para a página (WebView em foco): esquerda/direita andam no texto, letras de teclado físico entram. */
        TO_PAGE,
        /** Sai do modo digitar e a seta anda com o cursor (ninguém fica preso num campo). */
        LEAVE_AND_MOVE,
        /** VOLTAR no modo digitar: só sai dele (a página não volta junto). */
        LEAVE,
        /** Tecla que a tela não trata: segue o caminho normal do Android (VOLTAR, mídia...). */
        DEFAULT,
    }

    /**
     * Fora do modo digitar o direcional é do cursor; dentro, esquerda/direita e o resto vão para a página. OK é sempre um
     * toque (no campo de novo, reabre o teclado; fora dele, a página tira o foco e a tela sai do modo digitar).
     */
    fun route(key: Key, typing: Boolean): Route = when (key) {
        Key.OK -> Route.TAP
        Key.ENTER -> if (typing) Route.TO_PAGE else Route.TAP
        Key.BACK -> if (typing) Route.LEAVE else Route.DEFAULT
        Key.UP, Key.DOWN -> if (typing) Route.LEAVE_AND_MOVE else Route.MOVE_CURSOR
        Key.LEFT, Key.RIGHT -> if (typing) Route.TO_PAGE else Route.MOVE_CURSOR
        Key.OTHER -> if (typing) Route.TO_PAGE else Route.DEFAULT
    }
}
