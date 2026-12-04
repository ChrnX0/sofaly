package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.PerfilAvatar
import br.paulo.tvlauncher.family.ModoHospede

private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/*
 * A bolinha do perfil no topo da HOME (refatoração G, frente A passo 4, 02/12/2026: saiu da MainActivity só mudando de
 * arquivo): a foto da conta ativa com o anel de foco, o painel rápido que ela abre e a pergunta para sair do modo
 * visita. Extensões da MainActivity no mesmo pacote.
 */

/** A bolinha do perfil, no canto superior direito: mostra a foto/inicial da conta ativa e abre o popup (OK). */
internal fun MainActivity.botaoPerfil(): View {
    fotoPerfil = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)   // recorte redondo
            }
        }
    }
    atualizarFotoPerfil()   // a foto chega pela filaApps (disco e decodificação fora da thread da tela)
    return FrameLayout(this).apply {
        contentDescription = getString(R.string.home_perfil)
        isFocusable = true
        isClickable = true
        setPaddingRelative(dp(3), dp(3), dp(3), dp(3))
        background = anel(false)
        addView(fotoPerfil, FrameLayout.LayoutParams(MATCH, MATCH))   // ocupa a bolinha toda (40 dp no topo Palco)
        setOnClickListener { abrirPopup() }
        setOnFocusChangeListener { v, temFoco ->
            v.background = anel(temFoco)
            val escala = if (temFoco) 1.12f else 1f
            v.animate().scaleX(escala).scaleY(escala).setDuration(br.paulo.tvlauncher.DesignTokens.MS_QUICK).start()
        }
    }
}

/**
 * Redesenha a bolinha: a conta ativa mudou, ou chegou uma foto nova. 03/12/2026: o avatar (contas, procura da foto no
 * disco e, sem cache, decodificar e recortar) sai na filaApps, como no onResume desde 13/11/2026; a tela só recebe o
 * Bitmap pronto. A fila é uma thread só: o último pedido é o último a chegar na bolinha.
 */
internal fun MainActivity.atualizarFotoPerfil() {
    try {
        filaApps.execute {
            val foto = runCatching { avatarDaBolinha() }.getOrNull() ?: return@execute
            ui.post { if (!isDestroyed) fotoPerfil.setImageBitmap(foto) }
        }
    } catch (_: java.util.concurrent.RejectedExecutionException) { /* a HOME já fechou */ }
}

/** A foto da conta ativa; no modo visita, o boneco genérico (conta = null), para não mostrar quem é o dono. */
internal fun MainActivity.avatarDaBolinha() =
    if (ModoVisita.ativo(this)) PerfilAvatar.avatar(this, dp(44), conta = null) else PerfilAvatar.avatar(this, dp(44))

/** Abre o painel rápido (perfis, Wi-Fi, timer, notificações...): ver PainelRapidoActivity.kt. */
internal fun MainActivity.abrirPopup() {
    // No modo visita o painel (perfis, Configurações, Wi-Fi) não abre: só a pergunta para sair do modo.
    if (ModoVisita.ativo(this)) { perguntarSairDaVisita(); return }
    voltarAoPerfil = true
    PainelRapidoActivity.abrir(this)
}

/** Modo visita: o OK na bolinha pergunta se é para sair. O foco começa em "Continuar", para não sair sem querer. */
internal fun MainActivity.perguntarSairDaVisita() {
    val dialogo = CaixaTv(this)
        .setTitle(getString(R.string.home_visita_titulo))
        .setMessage(getString(R.string.home_visita_msg))
        .setNegativeButton(getString(R.string.home_continuar), null)
        .setPositiveButton(getString(R.string.home_sair)) { _, _ ->
            val voltar = { atualizarFotoPerfil(); reorganizar() }   // os apps já estão carregados: só refaz a linha
            // Modo hóspede (degrau 2): sair pede o PIN do painel.
            if (ModoHospede.ativo(this)) ModoHospede.desligarComPin(this) { voltar() }
            else { ModoVisita.definir(this, false); voltar() }
        }
        .show()
    dialogo.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
    menuAberto = dialogo
}

/** Anel ao redor da foto: quase invisível normalmente, branco quando o botão está focado. */
internal fun MainActivity.anel(focado: Boolean): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    // Foco do sistema (26/11/2026): borda creme cheia de ANEL_DP. A branca a 85% quase sumia sobre a foto (Sala 30/11).
    setColor(Color.TRANSPARENT)
    if (focado) setStroke(dp(Estilo.ANEL_DP), Estilo.TEXTO) else setStroke(dp(3), 0x33FFFFFF)
}
