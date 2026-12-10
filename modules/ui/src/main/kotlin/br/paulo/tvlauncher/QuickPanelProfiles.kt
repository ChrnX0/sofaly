package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.family.LocalProfileMenu
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilAvatar
import br.paulo.tvlauncher.family.PerfilCriancaTv

/*
 * Linha de perfis do painel rápido que saiu da PainelRapidoActivity (Refatoração G, fase 5, 08/12/2026): as bolinhas
 * dos perfis com o "+", "Perfil de criança" e "Editar perfil", e a foto do perfil no botão redondo do cabeçalho.
 * As views e o estado (alvoCrianca, txtCrianca, txtEditar) continuam na activity.
 */


/**
 * Os perfis da TV como bolinhas (OK troca o perfil ativo) e o "+". Desde 01/12/2026 são as contas Google e depois os
 * perfis locais (Perfil.perfis): com a lista só das contas, o ativa() derrubaria um perfil local ativo para a primeira
 * conta Google. O "+" pergunta "Adicionar pessoa" ou "Adicionar conta Google" (LocalProfileMenu); um perfil local se
 * edita (renomear, apagar) pelo OK longo na bolinha ou pela linha "Editar perfil" embaixo, que fica à vista porque o
 * controle do Chromecast não tem tecla Menu.
 */
/**
 * A foto do perfil vem do disco (procura o arquivo e decodifica na 1ª vez): fora da thread da tela, como na HOME
 * (atualizarFotoPerfil). DiscoNasTelasTest, 04/12/2026. [semConta] = boneco genérico (modo visita).
 */
internal fun PainelRapidoActivity.avatarNoFundo(v: ImageView, lado: Int, conta: String?, semConta: Boolean = false, todas: List<String>? = null) {
    Fundo.rodar("painel-avatar") {
        val foto = runCatching {
            if (semConta || conta == null) PerfilAvatar.avatar(this, lado, conta = null)
            else PerfilAvatar.avatar(this, lado, conta, todas)
        }.getOrNull() ?: return@rodar
        runOnUiThread { if (!isDestroyed) v.setImageBitmap(foto) }
    }
}

internal fun PainelRapidoActivity.perfis(): View {
    val contas = Perfil.perfis(this)
    val ativa = Perfil.ativa(this, contas)
    val legenda = Estilo.texto(this, Estilo.Papel.LEGENDA, ativa?.let { Perfil.nome(this, it) } ?: getString(R.string.pp_sem_conta))
    val bolinhas = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
    for (conta in contas) {
        val eAtiva = conta == ativa
        val foto = ImageView(this).apply {
            avatarNoFundo(this, dp(48), conta, todas = contas)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = circulo()
        }
        val b = bolinhaPerfil(foto, eAtiva) {
            // Ideia 11: a troca leva favoritos, "continuar" e ordem dos apps do perfil; sair de um perfil de criança
            // pede o PIN dos pais (sem PIN certo, fica onde está). A HOME redesenha a bolinha no onResume.
            if (eAtiva) finish() else PerfilCriancaTv.trocar(this, ativa, conta) { trocou -> if (trocou) finish() }
        }
        b.tag = conta
        b.contentDescription = Perfil.nome(this, conta)
        if (Perfil.ehLocal(conta)) b.setOnLongClickListener { LocalProfileMenu.editar(this, conta) { refazerPerfis(it) }; true }
        b.setOnFocusChangeListener { v, foco ->
            v.background = anelPerfil(foco, eAtiva)
            v.animate().scaleX(if (foco) 1.1f else 1f).scaleY(if (foco) 1.1f else 1f).setDuration(Estilo.FOCO_MS).start()
            if (foco) {
                legenda.text = Perfil.nome(this, conta) + if (eAtiva) getString(R.string.pp_ativo) else ""
                alvoCrianca = conta; mostrarCrianca()
            }
        }
        bolinhas.addView(b, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(Estilo.E1) })
    }
    val mais = Estilo.texto(this, Estilo.Papel.TITULO, "+").apply {
        gravity = Gravity.CENTER
        typeface = Estilo.fonte(200)
        includeFontPadding = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO   // a bolinha diz "Adicionar", não "mais"
    }
    val b = bolinhaPerfil(mais, false) {
        LocalProfileMenu.mais(this, contaGoogle = { abrirEFechar(Intent(Settings.ACTION_SETTINGS)) }) { novo -> refazerPerfis(novo) }
    }
    b.tag = PainelRapidoActivity.TAG_MAIS
    b.contentDescription = getString(R.string.pp_adicionar)
    b.setOnFocusChangeListener { v, foco ->
        v.background = anelPerfil(foco, false)
        v.animate().scaleX(if (foco) 1.1f else 1f).scaleY(if (foco) 1.1f else 1f).setDuration(Estilo.FOCO_MS).start()
        if (foco) legenda.text = getString(R.string.pp_adicionar)
    }
    bolinhas.addView(b, LinearLayout.LayoutParams(dp(56), dp(56)))
    val rolagem = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        setPaddingRelative(dp(4), dp(4), dp(4), dp(4))
        addView(bolinhas)
    }
    // "Perfil de criança" (ideia 11): vale para a última bolinha com foco (de início, a ativa). Mudar pede o PIN dos pais.
    alvoCrianca = ativa
    txtCrianca = linhaPerfilCaixa().apply {
        setOnClickListener {
            val conta = alvoCrianca ?: return@setOnClickListener
            PerfilCriancaTv.alternarMarca(this@perfis, conta, ativa) { mostrarCrianca() }
        }
        visibility = if (contas.isEmpty()) View.GONE else View.VISIBLE   // contas = perfis(): um perfil local também marca
    }
    // "Editar perfil · Ana" (01/12/2026): só para um perfil local (uma conta Google se edita no Android). Fica à vista
    // porque o controle do Chromecast não tem tecla Menu; o OK longo na bolinha faz o mesmo.
    txtEditar = linhaPerfilCaixa().apply {
        setOnClickListener {
            val conta = alvoCrianca ?: return@setOnClickListener
            LocalProfileMenu.editar(this@perfis, conta) { refazerPerfis(it) }
        }
    }
    mostrarCrianca()
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        addView(rolagem)
        addView(legenda, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(txtCrianca, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E1) })
        addView(txtEditar, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E1) })
    }
}

/** Uma linha-botão da caixa de perfis ("Perfil de criança", "Editar perfil"): a mesma caixa e o mesmo foco. */
private fun PainelRapidoActivity.linhaPerfilCaixa() = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply {
    isFocusable = true
    isClickable = true
    Estilo.comoBotao(this)
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    typeface = Estilo.fonte(500)
    setPaddingRelative(dp(Estilo.E2 - 4), dp(7), dp(Estilo.E2 - 4), dp(7))
    minimumHeight = dp(48); gravity = android.view.Gravity.CENTER_VERTICAL   // alvo mínimo de 48 dp (10/12/2026): tinha 35 dp
    background = Estilo.caixa(this@linhaPerfilCaixa)
    setOnFocusChangeListener { v, foco ->
        // Foco do padrão único (26/11/2026): o jeito escolhido (Anel por padrão), não um branco próprio.
        v.background = if (foco) Estilo.fundoFocado(this@linhaPerfilCaixa, Estilo.RAIO, Estilo.caixa(this@linhaPerfilCaixa)) else Estilo.caixa(this@linhaPerfilCaixa)
        (v as TextView).setTextColor(when { !foco -> Estilo.TEXTO_2; Estilo.focoEscurece(this@linhaPerfilCaixa) -> Estilo.TEXTO_NO_FOCO; else -> Estilo.TEXTO })
    }
}

/**
 * Refaz a linha de perfis depois de criar, renomear ou apagar um perfil local, no mesmo lugar e aberta, com o foco
 * na bolinha de [focar] (null = na do perfil ativo; sem nenhuma, no "+"). A bolinha do topo também (o ativo pode
 * ter mudado ao apagar).
 */
private fun PainelRapidoActivity.refazerPerfis(focar: String?) {
    if (isFinishing) return
    val pai = linhaPerfis.parent as? ViewGroup ?: return
    val i = pai.indexOfChild(linhaPerfis)
    val lp = linhaPerfis.layoutParams
    pai.removeView(linhaPerfis)
    linhaPerfis = perfis()
    pai.addView(linhaPerfis, i, lp)
    val ativa = Perfil.ativa(this)
    avatarNoFundo(fotoPerfil, dp(PainelRapidoActivity.BOTAO_DP), if (visita) null else ativa, visita)
    val alvo = linhaPerfis.findViewWithTag<View>(focar ?: ativa) ?: linhaPerfis.findViewWithTag<View>(PainelRapidoActivity.TAG_MAIS)
    alvo?.requestFocus()
}

/** "Perfil de criança · ana: sim/não" para a conta [alvoCrianca] (e "Editar perfil · ana" se ela é um perfil local). */
private fun PainelRapidoActivity.mostrarCrianca() {
    val conta = alvoCrianca
    txtEditar?.let { e ->
        val local = conta != null && Perfil.ehLocal(conta)
        e.visibility = if (local && !visita) View.VISIBLE else View.GONE
        if (local) e.text = getString(R.string.pp_editar_linha, Perfil.nome(this, conta!!))
    }
    val t = txtCrianca ?: return
    conta ?: return
    t.text = getString(R.string.perfil_crianca_linha, Perfil.nome(this, conta),
        getString(if (PerfilCriancaTv.eCrianca(this, conta)) R.string.pr_ligado else R.string.perfil_crianca_nao))
}

private fun PainelRapidoActivity.bolinhaPerfil(dentro: View, eAtiva: Boolean, aoClicar: () -> Unit) = FrameLayout(this).apply {
    isFocusable = true
    isClickable = true
    Estilo.comoBotao(this)
    setPaddingRelative(dp(4), dp(4), dp(4), dp(4))
    background = anelPerfil(false, eAtiva)
    addView(dentro, FrameLayout.LayoutParams(-1, -1))
    setOnClickListener { aoClicar() }
}

private fun PainelRapidoActivity.anelPerfil(foco: Boolean, eAtiva: Boolean) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(Color.TRANSPARENT)
    // foco = a borda creme do sistema; o perfil ativo, o laranja; os outros, sem contorno (26/11/2026)
    when { foco -> setStroke(dp(Estilo.ANEL_DP), Estilo.TEXTO); eAtiva -> setStroke(dp(Estilo.ANEL_DP), Estilo.ACENTO) }
}
