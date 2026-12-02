package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import br.paulo.tvlauncher.DicasClima
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.Forecast
import br.paulo.tvlauncher.weather.ForecastData
import br.paulo.tvlauncher.weather.ForecastText
import br.paulo.tvlauncher.weather.IconesClima
import kotlin.math.max
import kotlin.math.min

/** Creme da dica do guarda-chuva no topo do descanso (era azul de chuva; varredura 01/12/2026: fora da paleta). Público: o SleepingHome usa a mesma. */
const val COR_DICA_DESCANSO: Int = 0xD9FFF3E6.toInt()

/**
 * O relógio do esmaecer (Paulo, 28/11/2026, versão "D2" de https://claude.ai/artifact/MkDmUhRpwp5pT7ZCaknZnW, com o clima
 * do jeito da foto que ele mandou): a hora grande e fina (a do C) e, embaixo, uma linha só separada por fios finos:
 * data | ícone, temperatura de agora em destaque · máxima/mínima | a dica do guarda-chuva em creme. Mesmos dados e a mesma
 * dica do topo do descanso (SleepingHome.preencher); relê a previsão a cada 15 min enquanto está na tela.
 */
class DimClock(private val ctx: Context) : LinearLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d + 0.5f).toInt()
    private val fina: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val leve: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val ui = Handler(Looper.getMainLooper())

    private fun linha(papel: Estilo.Papel = Estilo.Papel.CORPO) = Estilo.texto(ctx, papel).apply {
        typeface = leve; setTextColor(Estilo.TEXTO); maxLines = 1; includeFontPadding = false
        setShadowLayer(10 * d, 0f, d, SOMBRA)
    }
    private fun fio() = View(ctx).apply { setBackgroundColor(FIO) }

    private val hora = TextClock(ctx).apply {
        // 12 ou 24 h pela escolha em Aparência (caça 02/12/2026: era sempre 24 h), sem segundos nem AM/PM na hora grande.
        val f = if (br.paulo.tvlauncher.settings.ClockStyle.uses24(ctx)) "HH:mm" else "h:mm"
        format12Hour = f; format24Hour = f
        Estilo.aplicar(this, Estilo.Papel.DISPLAY)
        textSize = Estilo.Papel.DISPLAY.sp * ESCALA_HORA   // a hora do C: a do DISPLAY, maior, lida do sofá
        typeface = fina; setTextColor(Estilo.TEXTO); includeFontPadding = false; letterSpacing = -0.03f
        setShadowLayer(14 * d, 0f, d, SOMBRA)
    }
    private val data = TextClock(ctx).apply {
        format12Hour = ctx.getString(R.string.fmt_data_longa); format24Hour = ctx.getString(R.string.fmt_data_longa)
        Estilo.aplicar(this, Estilo.Papel.CORPO); typeface = leve; setTextColor(Estilo.TEXTO); maxLines = 1
        setShadowLayer(10 * d, 0f, d, SOMBRA)
    }
    private val fioTempo = fio()
    private val tempo = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val fioDica = fio()
    private val dica = linha().apply { setTextColor(COR_DICA_DESCANSO) }

    init {
        orientation = VERTICAL
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(hora, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(LinearLayout(ctx).apply {
            orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            val lpFio = { LayoutParams(dp(1), dp(24)).apply { marginStart = dp(18); marginEnd = dp(18) } }
            addView(data, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(fioTempo, lpFio()); addView(tempo, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(fioDica, lpFio()); addView(dica, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        preencher(Forecast.recente())
    }

    private val atualizar = object : Runnable {
        override fun run() {
            Fundo.rodar("esmaecer-previsao") {
                val f = Forecast.recenteOuBusca(ctx)
                ui.post { if (isAttachedToWindow) preencher(f) }
            }
            ui.postDelayed(this, 15 * 60_000L)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); ui.removeCallbacks(atualizar); ui.post(atualizar) }
    override fun onDetachedFromWindow() { ui.removeCallbacks(atualizar); super.onDetachedFromWindow() }

    private fun preencher(f: ForecastData?) {
        val topo = Forecast.topo(ctx)
        f?.usarTopo(topo.temp, topo.umidade, topo.codigo)
        val clima = ctx.getSharedPreferences(Prefs.CLIMA, Context.MODE_PRIVATE)
        val lat = f?.ponto?.lat ?: clima.getFloat("lat", br.paulo.tvlauncher.Config.LATITUDE.toFloat()).toDouble()
        val lon = f?.ponto?.lon ?: clima.getFloat("lon", br.paulo.tvlauncher.Config.LONGITUDE.toFloat()).toDouble()
        val chovendo = topo.chovendo
        val agora = topo.temp ?: f?.let { Math.round(it.temp).toInt() }
        val codigo = f?.codigo ?: topo.codigo
        val eDia = Astronomia.eDia(System.currentTimeMillis(), lat, lon, f?.eDia ?: true)
        val entrada = if (f != null && agora != null) f.entrada(agora, chovendo) else null
        val fr = entrada?.let { DicasClima.frase(it) }

        tempo.removeAllViews()
        if (agora != null) {
            if (codigo != null) tempo.addView(IconesClima.imagem(ctx, IconesClima.comFaseDaLua(
                IconesClima.chave(codigo, eDia, chovendo || fr?.tipo == DicasClima.TipoFrase.CHUVA_AGORA), lat)),
                LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) })
            // "29° · 30°/21°": a de agora em destaque (como na foto do Paulo), a máxima/mínima leve
            val t = SpannableStringBuilder("$agora°")
            t.setSpan(TypefaceSpan(Typeface.create("sans-serif", Typeface.NORMAL)), 0, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (f != null) {
                val maxHoje = max(Math.round(f.dMax[0]).toInt(), agora); val minHoje = min(Math.round(f.dMin[0]).toInt(), agora)
                t.append(" · $maxHoje°/$minHoje°")
            }
            tempo.addView(linha().apply { text = t }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        fioTempo.visibility = if (agora != null) View.VISIBLE else View.GONE
        tempo.visibility = fioTempo.visibility
        val textoDica = entrada?.let {
            "${ctx.getString(R.string.cl_d_guarda)}: ${ForecastText.dica(ctx, DicasClima.guardaChuva(it)).replaceFirstChar { c -> c.lowercase(ctx.resources.configuration.locales[0]) }}"
        }
        dica.text = textoDica ?: ""
        dica.visibility = if (textoDica == null) View.GONE else View.VISIBLE
        fioDica.visibility = dica.visibility
    }

    private companion object {
        const val ESCALA_HORA = 2.2f            // 56 sp × 2,2 ≈ 123 sp
        const val SOMBRA = 0x59000000
        const val FIO = 0x73FFFFFF
    }
}
