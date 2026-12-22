package br.paulo.tvlauncher.settings

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateUtils
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R

/*
 * Passos comuns das ações que antes só existiam no painel web (21/12/2026; Paulo: "nada o que eu faça no celular pode
 * faltar na TV"). Porquê: cada uma pede PIN, confirma, grava fora da tela e avisa; repetir isso em cada arquivo é onde um
 * PIN se esquece. Como: as mesmas gravações do painel e o mesmo Registro, com "tv" no lugar do IP.
 */

/** Quem fez, no Registro do painel. */
internal const val REGISTRO_TV = "tv"

/** O que abre acesso ou mostra dado da casa pede o PIN do painel, como lá. Sem PIN definido, segue direto. */
internal fun Activity.comPinNaTv(titulo: String = getString(R.string.cl_pin_painel), acao: () -> Unit) {
    if (!PainelArmazem.temPin(this)) { acao(); return }
    PinTv.pedir(this, titulo) { certo ->
        if (certo) acao() else AvisoTv.rapido(this, titulo, getString(R.string.trava_home_errado))
    }
}

/** Pergunta antes do que não tem volta. Cancelar ou VOLTAR chama [aoVoltar]. */
internal fun Activity.confirmarNaTv(titulo: String, texto: String?, botao: String, aoVoltar: () -> Unit = {}, acao: () -> Unit) {
    val c = CaixaTv(this).setTitle(titulo)
    if (texto != null) c.setMessage(texto)
    c.setPositiveButton(botao) { _, _ -> acao() }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> aoVoltar() }
        .setOnCancelListener { aoVoltar() }.show()
}

/**
 * Grava fora da thread da tela (disco, rede, Keystore) e avisa. [gravar] devolve null quando deu certo, ou a frase do
 * erro; se lançar, a TV diz que não gravou. [depois] roda na tela, com ou sem erro (reabre a lista com o valor novo).
 */
internal fun Activity.gravarNaTv(titulo: String, depois: () -> Unit = {}, gravar: (Context) -> String?) {
    val app = applicationContext
    foraDaTela({ gravar(app) ?: "" }) { erro ->
        AvisoTv.rapido(this, titulo, when {
            erro == null -> getString(R.string.tvp_nao_gravou)
            erro.isEmpty() -> getString(R.string.tvc_salvo)
            else -> erro
        })
        depois()
    }
}

/** Um QR (e, se couber, um texto embaixo) numa caixa com OK. */
internal fun Activity.mostrarQrNaTv(titulo: String, qr: Bitmap, texto: String? = null, aoFechar: () -> Unit = {}) {
    val lado = ladoDoQr()
    val corpo = LinearLayout(this).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(ImageView(context).apply { setImageBitmap(qr); contentDescription = titulo }, LinearLayout.LayoutParams(lado, lado))
    }
    val c = CaixaTv(this).setTitle(titulo).setView(corpo)
    if (texto != null) c.setMessage(texto)
    c.setPositiveButton(getString(android.R.string.ok)) { _, _ -> aoFechar() }
        .setOnCancelListener { aoFechar() }.show()
}

/** Metade da altura da tela: lê-se do sofá e sobra lugar para o título e o botão. */
internal fun Activity.ladoDoQr(): Int = (resources.displayMetrics.heightPixels * 0.5f).toInt()

internal fun Activity.dataEHora(ms: Long): String = DateUtils.formatDateTime(this, ms,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)
