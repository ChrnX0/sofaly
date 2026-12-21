package br.paulo.tvlauncher.screensaver

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.DicasClima
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.observer.SofyDrawable
import br.paulo.tvlauncher.observer.SofyPolicy
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.weather.ArcoSol
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.ForecastData
import br.paulo.tvlauncher.weather.ForecastText
import br.paulo.tvlauncher.weather.IconesClima
import br.paulo.tvlauncher.weather.Lua
import br.paulo.tvlauncher.weather.RainChance
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

// As linhas da faixa do descanso (previsão por hora e por dia, agora, ar, sol, lua, dicas e o selo do tema), tiradas de
// SleepingHome.kt sem mudar nada (refatoração G, fase 5). A linha da agenda (linhaItens) fica lá: o teste a chama.

internal fun SleepingHome.linhaBase() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

/**
 * O selo do tema no começo de cada linha da faixa (Paulo, 28/11/2026: o tema vale também no descanso, "de um jeito
 * que se perceba"). É o mesmo azulejo dos ícones das Configurações ([Estilo.azulejoDoIcone]): vidro com desenho
 * creme no Vidro, vidro com o desenho na cor do ícone no Vidro colorido, caixa quente com desenho colorido no
 * Aconchego e azulejo cheio na cor do ícone, desenho escuro, nos Azulejos.
 */
@androidx.annotation.VisibleForTesting
internal fun SleepingHome.comSelo(tipo: br.paulo.tvlauncher.home.IconeLinha.Tipo, conteudo: View): View = linhaBase().apply {
    val (placa, traco) = Estilo.azulejoDoIcone(tipo.name)
    val tema = br.paulo.tvlauncher.settings.SystemLook.atual
    addView(ImageView(ctx).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = if (tema.vidro) Estilo.fundo(ctx, placa, 12, br.paulo.tvlauncher.home.CardSkin.VIDRO_FIO)
            else Estilo.fundo(ctx, placa, 12)
        setImageDrawable(br.paulo.tvlauncher.home.IconeLinha(tipo, corDada = traco))
        val m = dp(9); setPaddingRelative(m, m, m, m)
    }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(18) })
    addView(conteudo, LinearLayout.LayoutParams(0, -2, 1f))
}

/** Uma célula de 3 andares: rótulo pequeno, valor grande, nota pequena (a nota pode ter cor de alerta/chuva). */
internal fun SleepingHome.celula(rot: String, valor: String, nota: String?, corNota: Int = suave, centro: Boolean = false, gota: Boolean = false) = LinearLayout(ctx).apply {
    orientation = LinearLayout.VERTICAL; gravity = if (centro) Gravity.CENTER_HORIZONTAL else Gravity.START
    addView(texto(18f, suave, Estilo.fonte(400)).apply { text = rot; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
    addView(texto(24f, Estilo.TEXTO, Estilo.fonte(400)).apply { text = valor; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
    if (nota != null) addView(texto(18f, corNota, Estilo.fonte(400)).apply {
        text = nota; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        // A nota das horas e dos dias é a chance de chuva: a gota diz isso (sem ela o "72%" podia ser umidade).
        if (gota) IconesClima.gotaAntes(this, dp(16), dp(3))
    })
}

/** O resumo do dia: a Sofy pequena, reagindo ao tempo, e a frase (a mesma da 1ª tela do Clima). */
internal fun SleepingHome.linhaResumo(fraseDia: String, cara: SofyPolicy.Expression): View = linhaBase().apply {
    val s = SofyDrawable(ctx, cara)
    addView(ImageView(ctx).apply { setImageDrawable(s); alpha = 0.85f; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
        LinearLayout.LayoutParams(dp(40), dp(37)).apply { marginEnd = dp(16) })
    addView(texto(23f, Estilo.TEXTO, Estilo.fonte(500)).apply { text = fraseDia; maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
        LinearLayout.LayoutParams(0, -2, 1f))
    if (!semMovimento()) s.start()
    sofy = s
}

/** Cartão vivo e pilha têm ~60% da largura: cada linha mostra menos células para nada sair cortado
 *  (Sala, 25/11/2026: "Nascer …", "Duração…" com 5 células num cartão de 64%). */
internal fun SleepingHome.compacto() = SleepingLook.card(ctx) != SleepingLook.Card.LINE

internal fun SleepingHome.linhaHoras(f: ForecastData, tempAgora: Int): View = linhaBase().apply {
    val i0 = f.i0
    for (k in 0 until if (compacto()) 5 else 8) {
        val i = i0 + k; if (i >= f.hTempo.size) break
        val rot = if (k == 0) ctx.getString(R.string.pv_agora) else ForecastText.hora(ctx, f.hTempo[i].substring(11, 13).toInt())
        val t = if (k == 0) tempAgora else Math.round(f.hTemp[i]).toInt()
        addView(celula(rot, "$t°", RainChance.texto(ctx, f.hChuva[i]), azulChuva, centro = true, gota = true), LinearLayout.LayoutParams(0, -2, 1f))
    }
}

internal fun SleepingHome.linhaDias(f: ForecastData, tempAgora: Int): View = linhaBase().apply {
    val fmt = SimpleDateFormat("EEE", Locale.getDefault()); val ler = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    for (i in 0 until min(if (compacto()) 4 else 7, f.dData.size)) {
        val nome = if (i == 0) ctx.getString(R.string.pv_hoje)
            else fmt.format(ler.parse(f.dData[i]) ?: Date()).trimEnd('.').replaceFirstChar { it.titlecase(Locale.getDefault()) }
        // Hoje: a máxima/mínima contam a temperatura de agora, como no topo e na tela do Clima (Sala, 25/11/2026: "30°"
        // agora e "Hoje 27° 22°" na faixa dos dias; o modelo diário ficou abaixo do que já fez).
        val mx = Math.round(f.dMax[i]).toInt().let { if (i == 0) max(it, tempAgora) else it }
        val mn = Math.round(f.dMin[i]).toInt().let { if (i == 0) min(it, tempAgora) else it }
        addView(celula(nome, "$mx° $mn°", RainChance.texto(ctx, f.dChuva[i]), azulChuva, centro = true, gota = true),
            LinearLayout.LayoutParams(0, -2, 1f))
    }
}

internal fun SleepingHome.item(icone: String?, titulo: String, nota: String) = LinearLayout(ctx).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    // O alpha é do ícone e só existe com ícone: a linha da agenda (linhaItens) passa null, e o getChildAt(0) fora do
    // if dava NPE que derrubava o launcher inteiro ao abrir o descanso (6 vezes na Sala entre 22 e 23/11/2026).
    if (icone != null) addView(IconesClima.imagem(ctx, IconesClima.PREFIXO + "3d/" + icone).apply { alpha = 0.9f },
        LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
    addView(LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(texto(21f, Estilo.TEXTO, Estilo.fonte(500)).apply { text = titulo; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        addView(texto(18f, suave).apply { text = nota; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
    }, LinearLayout.LayoutParams(0, -2, 1f))
}

internal fun SleepingHome.linhaDicas(e: DicasClima.Entrada): View = linhaBase().apply {
    listOf(
        // Sem o guarda-chuva: ele já fica sempre embaixo da data (dicaTopo), e aqui repetia a mesma frase (02/12/2026).
        Triple("wind_face", R.string.cl_d_varal, DicasClima.varal(e)),
        Triple("sun", R.string.cl_d_sair, DicasClima.sair(e)),
    ).forEach { (ic, rot, dica) -> addView(item(ic, ctx.getString(rot), ForecastText.dica(ctx, dica)), LinearLayout.LayoutParams(0, -2, 1f)) }
}

internal fun SleepingHome.linhaAgora(f: ForecastData, tempAgora: Int): View = linhaBase().apply {
    val i0 = f.i0
    val sens = Math.round(f.sensacao + (tempAgora - f.temp)).toInt()
    val sensTexto = ctx.getString(when { sens > tempAgora + 1 -> R.string.pv_mais_quente; sens < tempAgora - 1 -> R.string.pv_mais_frio; else -> R.string.pv_igual })
    val uv = f.hUv.getOrElse(i0) { 0.0 }
    val lp = { LinearLayout.LayoutParams(0, -2, 1f) }
    addView(celula(ctx.getString(R.string.pv_chuva_hoje), "${f.dChuva[0]}%", "${"%.1f".format(Locale.getDefault(), f.dChuvaMm)} mm", azulChuva), lp())
    addView(celula(ctx.getString(R.string.pv_sensacao), "$sens°", sensTexto), lp())
    if (compacto()) return@apply   // chuva e sensação; o resto fica para a faixa inteira
    addView(celula(ctx.getString(R.string.pt_umidade), "${f.umidade}%",
        ctx.getString(R.string.sh_orvalho, Math.round(f.orvalho()).toInt())), lp())
    addView(celula(ctx.getString(R.string.pv_vento), "${Math.round(f.vento).toInt()} km/h", ForecastText.rosa(ctx, f.ventoDir)), lp())
    addView(celula(ctx.getString(R.string.pv_uv), "${Math.round(uv).toInt()}", ForecastText.uv(ctx, uv),
        if (ForecastText.uvAlto(uv)) DesignTokens.ORANGE else suave), lp())
}

internal fun SleepingHome.linhaAr(f: ForecastData): View = linhaBase().apply {
    // Topo, não centro: só "Qualidade do ar" tem a 3ª linha (a nota), e centrada ela empurrava Pressão e Visibilidade
    // meia linha para baixo (rótulos fora da mesma altura; varredura de design 02/12/2026, foto descanso-en-7).
    gravity = Gravity.TOP
    val lp = { LinearLayout.LayoutParams(0, -2, 1f) }
    f.aqi?.let { a -> val (rot, cor) = ForecastText.aqi(ctx, a); addView(celula(ctx.getString(R.string.pv_ar), "$a", rot, cor), lp()) }
    addView(celula(ctx.getString(R.string.pv_pressao), "${Math.round(f.pressao).toInt()} hPa", null), lp())
    val vis = f.hVisib.getOrElse(f.i0) { 10000.0 } / 1000
    addView(celula(ctx.getString(R.string.pv_visib), if (vis >= 10) "10+ km" else "${"%.1f".format(Locale.getDefault(), vis)} km", null), lp())
    if (f.nuvens >= 0 && !compacto()) addView(celula(ctx.getString(R.string.sh_nuvens), "${f.nuvens}%", null), lp())
}

internal fun SleepingHome.linhaSol(agoraMs: Long, lat: Double, lon: Double): View? {
    val (nasce, poe) = Astronomia.nascerEPor(agoraMs, lat, lon) ?: return null
    val hf = android.text.format.DateFormat.getTimeFormat(ctx)
    val durMin = ((poe - nasce) / 60_000L).toInt()
    val fracao = ((agoraMs - nasce).toFloat() / (poe - nasce)).coerceIn(-0.05f, 1.05f)
    return linhaBase().apply {
        addView(celula(ctx.getString(R.string.sh_nascer), hf.format(Date(nasce)), null), LinearLayout.LayoutParams(0, -2, 1f))
        addView(ArcoSol(ctx, fracao), LinearLayout.LayoutParams(dp(150), dp(56)).apply { marginEnd = dp(24) })
        addView(celula(ctx.getString(R.string.sh_por), hf.format(Date(poe)), null), LinearLayout.LayoutParams(0, -2, 1f))
        if (compacto()) return@apply   // nascer, arco e pôr; duração e hora dourada só na faixa inteira
        addView(celula(ctx.getString(R.string.sh_duracao), ctx.getString(R.string.sh_horas_min, durMin / 60, durMin % 60), null), LinearLayout.LayoutParams(0, -2, 1f))
        // Hora dourada: a última hora antes do pôr do sol (luz baixa e quente; regra usual de fotografia).
        addView(celula(ctx.getString(R.string.sh_dourada), hf.format(Date(poe - 60 * 60_000L)), null), LinearLayout.LayoutParams(0, -2, 1f))
    }
}

internal fun SleepingHome.linhaLua(agoraMs: Long, lat: Double): View = linhaBase().apply {
    // resumo = "🌔  Crescente gibosa  ·  63%  ·  cheia em 5 d"
    val p = Lua.resumo(agoraMs, lat).split("  ·  ")
    addView(IconesClima.imagem(ctx, Lua.chaveIcone(agoraMs, lat)), LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(16) })
    addView(celula(ctx.getString(R.string.sh_fase), p[0].substringAfter("  ").trim(), ctx.getString(R.string.sh_iluminada, p.getOrElse(1) { "" })),
        LinearLayout.LayoutParams(0, -2, 1.4f))
    // Instante verdadeiro do evento (Lua.proxima, Meeus): o ciclo médio pôs a lua nova de 8/12/2026 em 9/12 (Sala, 25/11).
    fun evento(rot: Int, cheia: Boolean): View {
        val quando = Lua.proxima(agoraMs, cheia)
        return celula(ctx.getString(rot), diaMes(quando),
            ctx.getString(R.string.sh_em_dias, Lua.diasNoCalendario(agoraMs, (quando - agoraMs) / 86_400_000.0)))
    }
    addView(evento(R.string.sh_cheia, true), LinearLayout.LayoutParams(0, -2, 1f))
    if (!compacto()) addView(evento(R.string.sh_nova, false), LinearLayout.LayoutParams(0, -2, 1f))
}

/** "26/11" no formato da língua (dia e mês, sem o ano). */
internal fun SleepingHome.diaMes(ms: Long): String =
    SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dM"), Locale.getDefault()).format(Date(ms))
