package br.paulo.tvlauncher.settings

import android.text.format.DateUtils
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.network.HomeLan
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.PapeisPainel
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.panel.apagarConvite
import br.paulo.tvlauncher.panel.celularesComAcesso
import br.paulo.tvlauncher.panel.novoConvite
import br.paulo.tvlauncher.panel.revogarAcesso
import br.paulo.tvlauncher.resources.R

/*
 * Quem entra no painel desta TV, na própria TV (21/12/2026): os celulares com acesso e os convites da família e de um dia.
 * Porquê: perdeu o celular do dono, não havia como tirar o acesso dele sem outro celular. Como: as mesmas gravações e o
 * mesmo Registro do painel (PanelDevices, PanelLive). Quem abre pede o PIN antes, como lá.
 */

private const val ORIGEM = "tv"   // no Registro do painel, no lugar do IP

/** O menu: celulares, os dois convites e, embaixo, os convites que ainda valem (OK revoga). */
internal fun ConfigLauncherActivity.acessosNaTv() {
    val app = applicationContext
    foraDaTela({ PainelWeb.app = app; PainelWeb.celularesComAcesso().length() to PainelWeb.convites() }) { r ->
        val (celulares, convites) = r ?: return@foraDaTela
        fun nome(p: PapeisPainel.Papel) = getString(if (p == PapeisPainel.Papel.FAMILIA) R.string.tvf_familia else R.string.tvf_visita)
        val linhas = listOf<CharSequence>(getString(R.string.tvf_celulares), getString(R.string.tvf_convite_familia), getString(R.string.tvf_convite_dia)) +
            convites.map { c ->
                Estilo.comInfo(nome(c.papel), c.vence?.let { getString(R.string.tvf_vence, quando(it)) } ?: getString(R.string.tvf_criado, quando(c.criado)))
            }
        Estilo.lista(this, getString(R.string.tvf_acessos), linhas, valores = listOf("$celulares")) { i ->
            when (i) {
                0 -> celularesNaTv()
                1 -> criarConviteNaTv(PapeisPainel.Papel.FAMILIA)
                2 -> criarConviteNaTv(PapeisPainel.Papel.CONVIDADO)
                else -> confirmarRevogar(R.string.tvf_revogar_convite, R.string.tvf_revogar_convite_det, { acessosNaTv() }) {
                    foraDaTela({ PainelWeb.apagarConvite(convites[i - 3].id, ORIGEM) }) { acessosNaTv() }
                }
            }
        }
    }
}

private fun ConfigLauncherActivity.quando(ms: Long): String = DateUtils.formatDateTime(this, ms,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

private fun ConfigLauncherActivity.confirmarRevogar(titulo: Int, texto: Int, aoVoltar: () -> Unit, revogar: () -> Unit) {
    CaixaTv(this).setTitle(getString(titulo)).setMessage(getString(texto))
        .setPositiveButton(getString(R.string.tvf_revogar)) { _, _ -> revogar() }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> aoVoltar() }
        .setOnCancelListener { aoVoltar() }.show()
}

private fun ConfigLauncherActivity.celularesNaTv() {
    foraDaTela({ PainelWeb.celularesComAcesso() }) { lista ->
        val l = lista ?: return@foraDaTela
        if (l.length() == 0) { aviso(getString(R.string.tvf_sem_celular)); acessosNaTv(); return@foraDaTela }
        val celulares = (0 until l.length()).map { l.getJSONObject(it) }
        Estilo.lista(this, getString(R.string.tvf_celulares), celulares.map { c ->
            val uso = c.optLong("uso").takeIf { it > 0 }?.let { getString(R.string.tvf_uso) + ": " + quando(it) }
            Estilo.comInfo(c.optText("nome"), listOfNotNull(uso, getString(R.string.tvf_de_fora).takeIf { c.optBoolean("fora") }).joinToString(" · "))
        }, aoVoltar = { acessosNaTv() }) { i ->
            confirmarRevogar(R.string.tvf_revogar_celular, R.string.tvf_revogar_celular_det, { celularesNaTv() }) {
                foraDaTela({ PainelWeb.revogarAcesso(celulares[i].getString("id"), ORIGEM) }) { celularesNaTv() }
            }
        }
    }
}

/** Diz o que o convite libera e só cria no OK; depois mostra o QR (o código não fica guardado, só aparece agora). */
private fun ConfigLauncherActivity.criarConviteNaTv(papel: PapeisPainel.Papel) {
    val familia = papel == PapeisPainel.Papel.FAMILIA
    if (!PainelArmazem.podeLigar(this) || !PainelWeb.ligado()) { aviso(getString(R.string.cl_ligue_painel)); return }
    CaixaTv(this).setTitle(getString(R.string.tvf_criar)).setMessage(getString(if (familia) R.string.tvf_familia_det else R.string.tvf_visita_det))
        .setPositiveButton(getString(android.R.string.ok)) { _, _ ->
            val lado = (resources.displayMetrics.heightPixels * 0.5f).toInt()
            foraDaTela({
                // O endereço primeiro: sem rede não se cria um convite que ninguém veria.
                HomeLan.panelUrl()?.let { QrCodigo.bitmap(it + "#convite=" + PainelWeb.novoConvite(papel, ORIGEM), lado) }
            }) { qr ->
                if (qr == null) { aviso(getString(R.string.dp_erro)); acessosNaTv(); return@foraDaTela }
                val corpo = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ImageView(context).apply { setImageBitmap(qr) }, LinearLayout.LayoutParams(lado, lado))
                }
                CaixaTv(this).setTitle(getString(if (familia) R.string.tvf_convite_familia else R.string.tvf_convite_dia)).setView(corpo)
                    .setPositiveButton(getString(android.R.string.ok)) { _, _ -> acessosNaTv() }
                    .setOnCancelListener { acessosNaTv() }.show()
            }
        }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> acessosNaTv() }
        .setOnCancelListener { acessosNaTv() }.show()
}
