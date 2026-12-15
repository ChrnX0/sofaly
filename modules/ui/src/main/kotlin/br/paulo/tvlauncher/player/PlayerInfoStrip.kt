package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.family.RetrospectivaAno
import br.paulo.tvlauncher.resources.R
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout

// Faixa de informação do canal (embaixo), selo de gravação, o "Continuar" da HOME e os avisos do meio da tela,
// tirados de PlayerActivity.kt (fase 5 da refatoração G). O estado continua na Activity.

/** Mostra o selo fixo só no ao vivo do canal que está gravando (no vídeo do passado ou noutro canal, some). */
internal fun PlayerActivity.atualizarSelo() {
    val g = Gravacoes.atual?.takeIf { arquivo == null && it.canalId == atual?.id && !it.parar.get() }
    seloGravando.text = g?.let { "● " + getString(R.string.grv_selo, TimeText.clock(it.fim)) }.orEmpty()
    seloGravando.visibility = if (g != null) View.VISIBLE else View.GONE
}

internal fun PlayerActivity.mostrarInfo() {
    // Com a lista ou a grade aberta (ex.: voltou de Filmes e o canal retomou), a faixa do canal ficaria por cima delas.
    if (lista.aberta || grade.aberta) return
    atualizarInfo()
    info.visibility = View.VISIBLE
    atual?.let { LiveAnnounce.say(info, getString(R.string.anuncio_canal, it.numero, it.nome)) }
    tela.removeCallbacks(esconderInfo)
    tela.postDelayed(esconderInfo, PlayerActivity.ESCONDER_INFO_MS)
}

internal fun PlayerActivity.contarCanal(novo: Canal?) {
    val agora = android.os.SystemClock.elapsedRealtime()
    val antes = vendoCanal
    if (antes != null && antes.id != novo?.id) {
        val min = (agora - vendoDesde) / 60_000
        if (min > 0 && PlayerFiltro.podeIrParaHome(antes, filtro.ocultas, parental)) {
            val app = applicationContext; val nome = antes.nome
            gravar { RetrospectivaAno.somarCanal(app, nome, min) }
        }
    }
    if (novo == null || antes?.id != novo.id) { vendoCanal = novo; vendoDesde = agora }
}

internal fun PlayerActivity.gravarUltimo(c: Canal) {
    // O "Continuar" da HOME não mostra canal bloqueado nem de categoria oculta (antes só olhava o bloqueado, e um
    // canal adulto aberto com o PIN ia parar na HOME com nome e programa).
    if (!PlayerFiltro.podeIrParaHome(c, filtro.ocultas, parental)) return
    val programas = c.guiaId.takeIf { it.isNotEmpty() }?.let { guia.proximos(it, System.currentTimeMillis(), 4) }.orEmpty()
    val marca = "${c.id}|${programas.firstOrNull()?.inicio}|${programas.size}"
    if (marca == gravado) return
    gravado = marca
    gravar { PlayerArmazem.definirUltimoCanal(this, c, programas) }
}

internal fun PlayerActivity.posicionarAviso() {
    val lp = aviso.layoutParams as? FrameLayout.LayoutParams ?: return
    val naLista = lista.aberta
    val gravidade = if (naLista) Gravity.BOTTOM or Gravity.END else Gravity.CENTER
    if (lp.gravity == gravidade) return
    lp.gravity = gravidade
    lp.width = if (naLista) dp(290) else FrameLayout.LayoutParams.WRAP_CONTENT
    if (naLista) lp.setMargins(0, 0, dp(Estilo.MARGEM_LATERAL), dp(40)) else lp.setMargins(0, 0, 0, 0)
    aviso.layoutParams = lp
}

internal fun PlayerActivity.mostrarAviso(t: String) { tela.removeCallbacks(esconderAvisoDepois); aviso.text = t; aviso.visibility = View.VISIBLE; LiveAnnounce.say(aviso, t) }
internal fun PlayerActivity.esconderAviso() { tela.removeCallbacks(avisoCarregando); tela.removeCallbacks(esconderAvisoDepois); aviso.visibility = View.GONE; LiveAnnounce.forget(aviso) }
internal fun PlayerActivity.mostrarAvisoBreve(t: String, ms: Long = 2_500) { mostrarAviso(t); tela.postDelayed(esconderAvisoDepois, ms) }
