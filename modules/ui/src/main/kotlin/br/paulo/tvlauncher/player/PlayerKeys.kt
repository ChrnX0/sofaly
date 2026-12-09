package br.paulo.tvlauncher.player

import android.view.KeyEvent
import android.view.View
import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.resources.R

/**
 * As teclas do ao vivo (fase 5 da refatoração G, 09/12/2026): o corpo do onKeyDown/onKeyUp/dispatchKeyEvent do
 * [PlayerActivity], tal e qual. Devolve true quando a tecla foi usada; false deixa o Android cuidar dela (o super).
 */
internal fun PlayerActivity.teclaApertada(keyCode: Int, event: KeyEvent): Boolean {
    if (grade.aberta) return false   // a grade trata as dela; o que sobra (volume) segue
    if (keyCode == KeyEvent.KEYCODE_GUIDE || keyCode == KeyEvent.KEYCODE_TV_DATA_SERVICE) {
        // Tecla GUIA do controle (quando há): a grade da categoria escolhida, direto do vídeo.
        val onde = PlayerLista.filtrar(visiveis, categoria, favoritos, recentes).ifEmpty { visiveis }
        abrirGrade(onde, getString(R.string.player_acao_guia)); return true
    }
    if (lista.aberta) {
        if (lista.tecla(keyCode, event.repeatCount)) return true
        if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) lista.fechar()   // número digitado: some a lista e troca
        else return false
    }
    if (arquivo != null && teclaArquivo(keyCode, event)) return true
    if (arquivo == null && teclaPausa(keyCode)) return true
    when (keyCode) {
        // Elevação 5.14: troca ao SOLTAR; segurando, a faixa passa pelos canais sem trocar o vídeo (onKeyUp).
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { zapeio.apertou(+1, event.repeatCount, event.eventTime)?.let { previa(it) }; return true }
        KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { zapeio.apertou(-1, event.repeatCount, event.eventTime)?.let { previa(it) }; return true }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            // Só chega aqui com um número digitado (o resto do OK é tratado em dispatchKeyEvent).
            if (digitado.isNotEmpty()) confirmarNumero()
            return true
        }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_LAST_CHANNEL -> {
            // Segurando, a repetição trocava entre os dois canais a cada repetição (caça 02/12/2026).
            if (event.repeatCount == 0) anterior?.let { sintonizar(it) } ?: mostrarInfo()
            return true
        }
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO -> {
            // 1º ▶ mostra a faixa; com ela na tela, o 2º abre as opções (o controle do Chromecast não tem MENU)
            if (info.visibility == View.VISIBLE) opcoes() else mostrarInfo()
            return true
        }
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_REWIND -> { opcoes(); return true }
        KeyEvent.KEYCODE_BACK -> {
            when {
                digitado.isNotEmpty() -> { digitado = ""; numero.visibility = View.GONE }
                info.visibility == View.VISIBLE -> info.visibility = View.GONE
                else -> finish()
            }
            return true
        }
    }
    if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) { digitar((keyCode - KeyEvent.KEYCODE_0).toString()); return true }
    return false
}

private fun ehOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER

/** Soltou ◀ ▶ no passado depois de segurar: o vídeo pula uma vez só, para onde a faixa mostrou. */
internal fun PlayerActivity.teclaSolta(keyCode: Int, event: KeyEvent): Boolean {
    when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
            // No passado (TV de volta) o ▲▼ também troca de canal ao soltar, que volta ao vivo (caça 02/12/2026: antes
            // o soltar era ignorado aqui, a faixa mostrava outro canal e nada trocava).
            if (grade.aberta || lista.aberta) { zapeio.cancelar(); return false }
            val segurou = zapeio.segurando
            val p = zapeio.soltou()
            // O cronômetro da troca (5.1) começa na tecla DESCENDO, não ao soltar: o número do placar é o que a pessoa sente.
            val desde = android.os.SystemClock.elapsedRealtime() - (android.os.SystemClock.uptimeMillis() - event.downTime)
            if (p != null) zapear(p, if (segurou) android.os.SystemClock.elapsedRealtime() else desde)
            else if (segurou) mostrarInfo()   // voltou ao mesmo canal segurando: a faixa volta a ser a dele
            return true
        }
    }
    if (arquivo != null) when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
            val ir = avanco.soltou()
            if (ir >= 0) { player?.seekTo(ir); mostrarInfo() }
            return true
        }
    }
    return false
}

/** O OK do ao vivo (curto ou segurado). false = não é nosso: o Android entrega a tecla como sempre. */
internal fun PlayerActivity.okDoPlayer(e: KeyEvent): Boolean {
    val nosso = ehOk(e.keyCode) && !grade.aberta && digitado.isEmpty() && (!lista.aberta || lista.canaisComFoco())
    if (!nosso) {
        if (ehOk(e.keyCode) && e.action == KeyEvent.ACTION_UP && okAlvo != 0) okAlvo = 0
        return false
    }
    when (e.action) {
        KeyEvent.ACTION_DOWN -> {
            if (e.repeatCount == 0) { okSegurou = false; okAlvo = if (lista.aberta) 2 else 1 }
            else if (!okSegurou && okAlvo != 0 && e.eventTime - e.downTime >= PlayerActivity.SEGURAR_FAVORITO_MS) {
                okSegurou = true
                (if (okAlvo == 2) lista.canalEmFoco() else atual)?.let { alternarFavorito(it) }
            }
        }
        KeyEvent.ACTION_UP -> {
            val alvo = okAlvo
            okAlvo = 0
            if (!okSegurou && !e.isCanceled) when (alvo) {
                1 -> if (arquivo != null) opcoes() else if (pausa.pausado) continuarPausa() else abrirLista()
                2 -> lista.assistirEmFoco()
            }
        }
    }
    return true
}
