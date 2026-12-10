package br.paulo.tvlauncher

import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.IconesClima

/** O cabeçalho do painel rápido (hora, botões, data e clima), saído de PainelRapidoActivity.kt (Refatoração G, fase 5). */

internal fun PainelRapidoActivity.cabecalho(): View {
    // Hora num peso só (o desenho forte/fino da HOME fica estranho pequeno). TextClock: atualiza sozinho.
    txtHora = android.widget.TextClock(this).apply {
        // O mesmo formato da hora da barra (Aparência > ClockStyle; caça 02/12/2026: era sempre 24 h).
        val f = br.paulo.tvlauncher.settings.ClockStyle.pattern(this@cabecalho)
        format12Hour = f; format24Hour = f
        textSize = PainelRapidoActivity.HORA_SP
        typeface = Estilo.fonte(600)
        setTextColor(Estilo.TEXTO)
        fontFeatureSettings = "tnum"
        letterSpacing = -0.01f
        includeFontPadding = false
    }
    // Data e clima numa linha, embaixo da hora (dono, 13/11: "hora acima da data", para os 3 botões caberem).
    txtData = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { maxLines = 1; typeface = Estilo.fonte(500) }
    // O "·" e o ícone do tempo são só visuais: o leitor de tela lê a data e o tempo, não "ponto" (Revisão, 02/12/2026).
    sepClima = Estilo.texto(this, Estilo.Papel.LEGENDA, QuickPanelSpeech.DOT).apply {
        typeface = Estilo.fonte(500); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    imgClima = ImageView(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    txtClima = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; typeface = Estilo.fonte(500) }
    val linhaInfo = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(6), dp(4), dp(6), 0)
        addView(txtData)
        addView(sepClima)
        addView(imgClima, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(4) })
        addView(txtClima, LinearLayout.LayoutParams(0, -2, 1f))
    }
    // Dois botões de configurações ao lado do perfil (12/11/2026, dono): o ícone do launcher abre as nossas
    // Configurações; a engrenagem abre as do Android (o app de Configurações fica fora da linha de apps).
    val configLauncher = botaoRedondo(IconeCard(this, "launcher"), getString(R.string.pr_configuracoes), PainelRapidoActivity.FOLGA_ANEL_DP) {
        abrirEFechar(TvScreens.intent(this, TvScreens.CONFIG))
    }
    val configTv = botaoRedondo(IconeCard(this, "sistema"), getString(R.string.pr_config_tv), PainelRapidoActivity.FOLGA_ANEL_DP) {
        abrirEFechar(Intent(Settings.ACTION_SETTINGS))
    }
    fotoPerfil = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = circulo()
        avatarNoFundo(this, dp(PainelRapidoActivity.BOTAO_DP), if (visita) null else Perfil.ativa(this@cabecalho), visita)
    }
    val perfil = botaoRedondo(fotoPerfil, getString(R.string.pr_perfis), PainelRapidoActivity.FOLGA_ANEL_DP) {
        linhaPerfis.visibility = if (linhaPerfis.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }
    val topo = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        setPaddingRelative(dp(6), 0, dp(4), 0)
        addView(txtHora, LinearLayout.LayoutParams(0, -2, 1f))
        // Modo visita: nada de Configurações nem de trocar perfil.
        if (!visita) {
            // Área de 48 dp com o círculo de 34 dp no meio: a folga de 7 dp de cada lado entra na conta do espaço entre eles.
            val alvo = dp(PainelRapidoActivity.ALVO_DP)
            val folga = dp(PainelRapidoActivity.FOLGA_ANEL_DP)
            addView(configLauncher, LinearLayout.LayoutParams(alvo, alvo).apply { marginEnd = dp(Estilo.E1) - 2 * folga })
            addView(configTv, LinearLayout.LayoutParams(alvo, alvo).apply { marginEnd = dp(Estilo.E1) - 2 * folga })
            addView(perfil, LinearLayout.LayoutParams(alvo, alvo).apply { marginEnd = -folga })
        }
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        addView(topo)
        addView(linhaInfo, LinearLayout.LayoutParams(-1, -2))
    }
}

/** O clima que a HOME guardou (prefs "clima"): ícone, temperatura e condição. Velho (> 3 h) some. */
internal fun PainelRapidoActivity.mostrarClima() {
    val c = br.paulo.tvlauncher.weather.SavedWeather.now(this)
    val codigo = c?.codigo ?: -1
    if (c == null || codigo < 0 || ClockAge.of(c.em) > 3 * 3600_000L) {
        sepClima.visibility = View.GONE; imgClima.visibility = View.GONE; txtClima.visibility = View.GONE; return
    }
    val chovendo = c.chovendo
    val (lat, lon) = br.paulo.tvlauncher.weather.SavedWeather.place(this)
    val eDia = Astronomia.eDia(System.currentTimeMillis(), lat, lon, c.eDia)
    val chave = IconesClima.comFaseDaLua(IconesClima.chave(codigo, eDia, chovendo || c.chuvaAgora), lat)   // A+C, 25/11/2026; lua de hoje (item 20)
    val bmp = IconesClima.bitmap(this, chave)
    imgClima.visibility = if (bmp != null) View.VISIBLE else View.GONE
    if (bmp != null) imgClima.setImageBitmap(bmp)
    val temp = "${c.temp ?: 0}°"
    txtClima.text = "$temp ${IconesClima.texto(codigo, chovendo)}"
    txtClima.visibility = View.VISIBLE
    // Sem "25° Pou...": se a condição não cabe inteira ao lado da data, fica só a temperatura (o ícone já diz o tempo).
    txtClima.post { if ((txtClima.layout?.getEllipsisCount(0) ?: 0) > 0) txtClima.text = temp }
    sepClima.visibility = View.VISIBLE
}
