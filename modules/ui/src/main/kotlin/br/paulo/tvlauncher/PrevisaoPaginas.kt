package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import br.paulo.tvlauncher.home.Grade
import br.paulo.tvlauncher.observer.SofyDrawable
import br.paulo.tvlauncher.observer.SofyPolicy
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.weather.ArcoSol
import br.paulo.tvlauncher.weather.BarraAqi
import br.paulo.tvlauncher.weather.Forecast
import br.paulo.tvlauncher.weather.ForecastData
import br.paulo.tvlauncher.weather.ForecastText
import br.paulo.tvlauncher.weather.IconesClima
import br.paulo.tvlauncher.weather.Lua
import br.paulo.tvlauncher.weather.OpenModelsSource
import br.paulo.tvlauncher.weather.RainChance
import br.paulo.tvlauncher.weather.WeatherApiSource
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/*
 * As três telas do carrossel da previsão (refatoração G, fase 5, 09/12/2026): o que era o corpo de
 * PrevisaoActivity.montar, sem mudar nada do que aparece. A tela fica com o carrossel, a voz e o estado vazio.
 */

/** As contas comuns às três telas, feitas uma vez a partir da previsão. */
internal class PrevisaoQuadro(val d: ForecastData, tempTopo: Int?) {
    val agoraMin = Forecast.minutos(d.agoraTexto)
    val tempAgora = tempTopo ?: Math.round(d.temp).toInt()
    val i0 = max(0, d.hTempo.indexOfFirst { it >= d.agoraTexto.substring(0, 13) + ":00" })
    fun eDiaNaHora(i: Int): Boolean { val di = min(i / 24, d.dNascer.size - 1); return d.hTempo[i] >= d.dNascer[di] && d.hTempo[i] < d.dPoente[di] }
    val maxHoje = max(Math.round(d.dMax[0]).toInt(), tempAgora)
    val minHoje = min(Math.round(d.dMin[0]).toInt(), tempAgora)
    // O modelo erra a temperatura de agora (hoje: modelo 25°, aeroporto 20°). Corrige a sensação pela mesma diferença,
    // para "20°, sensação 28° mais quente" não aparecer.
    val sensacao = Math.round(d.sensacao + (tempAgora - d.temp)).toInt()
    val fim = min(d.hTempo.size, i0 + 24)
}

internal class PaginaAgora(val pagina: LinearLayout, val primeiraDica: View, val sofy: SofyDrawable, val iconeAgora: String)
internal class PaginaHoras(val pagina: LinearLayout, val primeiraHora: View?, val dias: View)
internal class PaginaDetalhes(val pagina: LinearLayout, val detalhes: View, val primeiroDeBaixo: View, val titulo: String)

internal fun PrevisaoActivity.paginaAgora(q: PrevisaoQuadro, chovendo: Boolean, lugar: String): PaginaAgora {
    val d = q.d; val i0 = q.i0; val fim = q.fim; val tempAgora = q.tempAgora; val maxHoje = q.maxHoje; val minHoje = q.minHoje
    val sensacao = q.sensacao
    fun eDiaNaHora(i: Int) = q.eDiaNaHora(i)
    // ================================================================ tela 1: agora, a frase do dia e as dicas
    val hojeData = d.agoraTexto.substring(0, 10)
    val entrada = DicasClima.Entrada(chovendo,
        (i0 until fim).map { i -> DicasClima.Hora(d.hTempo[i].substring(11, 13).toInt(), if (i == i0) tempAgora.toDouble() else d.hTemp[i],
            d.hChuva[i], d.hUv.getOrElse(i) { 0.0 }, if (i == i0) d.eDia else eDiaNaHora(i), d.hTempo[i].startsWith(hojeData)) },
        maxHoje, d.dChuva.getOrNull(1), fahrenheit = br.paulo.tvlauncher.weather.WeatherConfig.USAR_FAHRENHEIT)
    val frase = DicasClima.frase(entrada)
    // Chuva provável agora troca o ícone de agora (Paulo, 25/11/2026, A+C): o ícone e a frase dizem a mesma coisa.
    val iconeAgora = IconesClima.comFaseDaLua(IconesClima.chave(d.codigo, d.eDia, chovendo || frase.tipo == DicasClima.TipoFrase.CHUVA_AGORA), d.ponto.lat)
    val p1 = pagina(28)
    // De onde é a previsão, para não haver dúvida: o lugar do painel (LocalClima.kt) ou a cidade do ponto. Na linha do relógio.
    p1.addView(Estilo.texto(this, Estilo.Papel.CORPO, lugar).apply {
        setTextColor(textoSuave); gravity = Gravity.CENTER_VERTICAL; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        maxWidth = dp(480)   // o relógio ocupa o canto direito desta linha
    }, LinearLayout.LayoutParams(-2, dp(48)))
    val hero = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    hero.addView(IconesClima.imagem(this, iconeAgora), LinearLayout.LayoutParams(dp(132), dp(132)))
    hero.addView(texto(104f, Estilo.TEXTO, fonteLeve).apply { text = "$tempAgora°"; includeFontPadding = false; setPaddingRelative(dp(14), 0, dp(18), 0) })
    hero.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(texto(30f, Estilo.TEXTO, fonteMedia).apply { text = IconesClima.texto(d.codigo, chovendo); maxLines = 1 })
        addView(texto(20f, textoSuave).apply { text = getString(R.string.pv_max_min, maxHoje, minHoje, sensacao); setPaddingRelative(0, dp(4), 0, 0) })
    }, LinearLayout.LayoutParams(0, -2, 1f))
    // A Sofy reage ao tempo (como o sapo do Google Weather): preocupada com chuva, feliz com dia bom, dormindo de noite.
    val sofy = SofyDrawable(this, when {
        chovendo || frase.tipo in setOf(DicasClima.TipoFrase.CHUVA_AS, DicasClima.TipoFrase.CHUVA_AGORA) -> SofyPolicy.Expression.WORRIED
        frase.tipo == DicasClima.TipoFrase.CALOR || frase.tipo == DicasClima.TipoFrase.FRIO -> SofyPolicy.Expression.SURPRISED
        !d.eDia -> SofyPolicy.Expression.SLEEPING
        else -> SofyPolicy.Expression.HAPPY
    })
    hero.addView(android.widget.ImageView(this).apply { setImageDrawable(sofy); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
        LinearLayout.LayoutParams(dp(150), dp(140)))
    p1.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    p1.addView(texto(30f, Estilo.TEXTO, fonteMedia).apply { text = textoFrase(frase); maxLines = 2; setLineSpacing(0f, 1.1f) },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); marginEnd = dp(40) })
    val linhaDicas = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
    val dicas = listOf(
        dicaTile("cloud_with_rain", getString(R.string.cl_d_guarda), textoDica(DicasClima.guardaChuva(entrada))),
        dicaTile("wind_face", getString(R.string.cl_d_varal), textoDica(DicasClima.varal(entrada))),
        dicaTile("sun", getString(R.string.cl_d_sair), textoDica(DicasClima.sair(entrada))),
    )
    dicas.forEachIndexed { i, t ->
        linhaDicas.addView(t, LinearLayout.LayoutParams(0, -1, 1f).apply {
            if (i > 0) marginStart = dp(Grade.VAO / 2); if (i < dicas.size - 1) marginEnd = dp(Grade.VAO / 2) })
    }
    p1.addView(linhaDicas, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22); marginEnd = dp(28) })
    return PaginaAgora(p1, dicas[0], sofy, iconeAgora)
}

internal fun PrevisaoActivity.paginaHoras(q: PrevisaoQuadro, iconeAgora: String): PaginaHoras {
    val d = q.d; val i0 = q.i0; val fim = q.fim; val tempAgora = q.tempAgora; val maxHoje = q.maxHoje; val minHoje = q.minHoje
    fun eDiaNaHora(i: Int) = q.eDiaNaHora(i)
    // ================================================================ tela 2: hora a hora e os próximos dias
    val p2 = pagina(84)
    // Chance como número, palavra ou os dois (RainChance); com palavra a célula da hora alarga para caber "Média 45%".
    val modoChance = RainChance.modo(this)
    val larguraHora = if (modoChance == RainChance.Modo.NUMERO) 78 else if (modoChance == RainChance.Modo.PALAVRA) 90 else 126
    val horas = cartao(getString(R.string.pv_24h), focavel = false)
    val faixa = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val entradaData = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val nomeDia = SimpleDateFormat("EEE", Locale.getDefault())
    fun nomeDoDia(data: String) = nomeDia.format(entradaData.parse(data)!!).trimEnd('.').replaceFirstChar { it.uppercase() }
    for (i in i0 until fim) {
        val h = d.hTempo[i].substring(11, 13).toInt()
        // A virada do dia fica escrita na própria hora ("Qui 0h", caça 03/12/2026): às 14h a faixa cabia até 23h na TV
        // e parecia acabar ali, sem nada dizendo que as horas seguiam pelo dia seguinte.
        val virada = i != i0 && h == 0
        val hora = when {
            i == i0 -> getString(R.string.pv_agora)
            virada -> nomeDoDia(d.hTempo[i].substring(0, 10)) + " " + getString(R.string.cl_hora, h)
            else -> getString(R.string.cl_hora, h)
        }
        val tempH = if (i == i0) tempAgora else Math.round(d.hTemp[i]).toInt()
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPaddingRelative(dp(4), dp(6), dp(4), dp(6))
            isFocusable = true
            background = itemFoco(false)
            contentDescription = "$hora, $tempH°, ${getString(R.string.cl_chuva)} ${RainChance.texto(this@paginaHoras, d.hChuva[i], modoChance)}"   // "23%" sozinho não dizia o que era (Revisão, TalkBack, 02/12/2026)
            setOnFocusChangeListener { v, f -> v.background = itemFoco(f); Estilo.tingirNoFoco(v, f) }
        }
        // Sem a altura de linha da fonte de reserva CJK (caça 02/12/2026: em japonês "12時"/"今日" alongavam as linhas e
        // a chance de chuva dos dias ficava espremida no pé do cartão); o desenho do kanji cabe na linha do Roboto.
        val rotuloHora = texto(18f, if (virada) Estilo.TEXTO else textoSuave, if (virada) fonteMedia else null).apply {
            text = hora; gravity = Gravity.CENTER; maxLines = 1; isFallbackLineSpacing = false }
        item.addView(rotuloHora)
        item.addView(IconesClima.imagem(this, if (i == i0) iconeAgora else IconesClima.chave(d.hCodigo[i], eDiaNaHora(i), false)),
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { topMargin = dp(2); bottomMargin = dp(2) })
        item.addView(texto(22f, Estilo.TEXTO, fonteMedia).apply { text = "$tempH°"; gravity = Gravity.CENTER })
        item.addView(texto(18f, azulChuva).apply { text = RainChance.texto(this@paginaHoras, d.hChuva[i], modoChance); gravity = Gravity.CENTER; maxLines = 1
            IconesClima.gotaAntes(this, dp(16), dp(3)) })
        // A célula alarga para o rótulo inteiro (caça 02/12/2026: o "Agora" em francês, "Maintenant", saía "Mainten").
        val larguraRotulo = Math.ceil(rotuloHora.paint.measureText(hora).toDouble()).toInt() + dp(8) + dp(2)
        faixa.addView(item, LinearLayout.LayoutParams(maxOf(dp(larguraHora), larguraRotulo), ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    // A borda que esmaece mostra que a faixa continua além da TV (as 24 horas não cabem numa tela só).
    horas.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(56)); addView(faixa) })
    p2.addView(horas, LinearLayout.LayoutParams(-1, -2))

    val dias = cartao(getString(R.string.pv_7d))
    val linhaDias = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val descricao = StringBuilder()
    val letraGrande = resources.configuration.fontScale > 1.1f
    for (i in d.dData.indices) {
        val nome = if (i == 0) getString(R.string.pv_hoje)
            else nomeDoDia(d.dData[i])
        val mx = if (i == 0) maxHoje else Math.round(d.dMax[i]).toInt()
        val mn = if (i == 0) minHoje else Math.round(d.dMin[i]).toInt()
        descricao.append("$nome $mx° $mn° ${RainChance.texto(this, d.dChuva[i], modoChance)}. ")
        linhaDias.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(texto(18f, if (i == 0) Estilo.TEXTO else textoSuave, fonteMedia).apply { text = nome; maxLines = 1; gravity = Gravity.CENTER
                isFallbackLineSpacing = false })
            addView(IconesClima.imagem(this@paginaHoras, IconesClima.chave(d.dCodigo[i], true, false)),
                LinearLayout.LayoutParams(dp(40), dp(40)).apply { topMargin = dp(2) })
            if (letraGrande) {
                // Letra do sistema grande (130%, auditoria 02/12/2026): máxima e mínima numa linha só ("31° 19°", a mínima
                // menor e suave). Em duas linhas a chance de chuva saía espremida a 4 dp no pé do cartão.
                val linha = android.text.SpannableString("$mx° $mn°").apply {
                    val ini = "$mx° ".length
                    setSpan(android.text.style.RelativeSizeSpan(18f / 22f), ini, length, 0)
                    setSpan(android.text.style.ForegroundColorSpan(textoSuave), ini, length, 0)
                }
                addView(texto(22f, Estilo.TEXTO, fonteMedia).apply { text = linha; gravity = Gravity.CENTER; maxLines = 1 })
            } else {
                addView(texto(22f, Estilo.TEXTO, fonteMedia).apply { text = "$mx°"; gravity = Gravity.CENTER })
                addView(texto(18f, textoSuave).apply { text = "$mn°"; gravity = Gravity.CENTER })
            }
            addView(texto(18f, azulChuva).apply { text = RainChance.texto(this@paginaHoras, d.dChuva[i], modoChance); gravity = Gravity.CENTER; maxLines = 1
                IconesClima.gotaAntes(this, dp(16), dp(3)) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    dias.contentDescription = getString(R.string.pv_7d) + ". " + descricao
    dias.addView(linhaDias, LinearLayout.LayoutParams(-1, -2))   // sem folga extra: a linha da chance cabia cortada (21/11)
    p2.addView(dias, lpCartao())
    // Crédito da fonte: plano Free da WeatherAPI (Pro, 19/11/2026) e CC BY 4.0 do ECMWF (Básico, 24/11/2026). Fica na
    // linha do título dos dias, ao lado das chances de chuva que ele credita: no fim da tela 3 ele caía abaixo da borda
    // e não aparecia (Sala, 24/11/2026).
    val credito = when (d.fonte) {
        WeatherApiSource.FONTE -> R.string.pv_powered_weatherapi
        OpenModelsSource.FONTE -> R.string.pv_powered_open_models
        else -> 0
    }
    if (credito != 0) comCredito(dias, getString(credito))
    return PaginaHoras(p2, faixa.getChildAt(0), dias)
}

internal fun PrevisaoActivity.paginaDetalhes(q: PrevisaoQuadro): PaginaDetalhes {
    val d = q.d; val i0 = q.i0; val tempAgora = q.tempAgora; val sensacao = q.sensacao; val agoraMin = q.agoraMin
    // ================================================================ tela 3: detalhes, ar, sol e lua
    val p3 = pagina(84)
    val uv = d.hUv.getOrElse(i0) { 0.0 }
    val sensTexto = when { sensacao > tempAgora + 1 -> getString(R.string.pv_mais_quente); sensacao < tempAgora - 1 -> getString(R.string.pv_mais_frio); else -> getString(R.string.pv_igual) }
    val vis = d.hVisib.getOrElse(i0) { 10000.0 } / 1000
    val rosa = resources.getStringArray(R.array.rosa_ventos)[((d.ventoDir + 22.5) / 45).toInt() % 8]
    val detalhes = cartao(getString(R.string.pv_detalhes))
    val linhas = listOf(
        listOf(
            Triple(getString(R.string.pv_sensacao), "$sensacao°", "thermometer" to sensTexto),
            Triple(getString(R.string.pt_umidade), "${d.umidade}%", "droplet" to ""),
            Triple(getString(R.string.pv_vento), "${Math.round(d.vento).toInt()} km/h", "wind_face" to rosa),
            Triple(getString(R.string.pv_uv), "${Math.round(uv).toInt()}", "sun" to rotuloUv(uv)),
        ),
        listOf(
            Triple(getString(R.string.pv_visib), if (vis >= 10) "10+ km" else "${"%.1f".format(Locale.getDefault(), vis)} km", "eye" to ""),
            Triple(getString(R.string.pv_orvalho), "${Math.round(d.orvalho()).toInt()}°", "droplet" to ""),
            Triple(getString(R.string.pv_pressao), "${Math.round(d.pressao).toInt()} hPa", "cloud" to ""),
            Triple(getString(R.string.pv_chuva_hoje), "${"%.1f".format(Locale.getDefault(), d.dChuvaMm)} mm", "cloud_with_rain" to ""),
        ),
    )
    val descDetalhes = StringBuilder(getString(R.string.pv_detalhes)).append(". ")
    linhas.forEach { l ->
        detalhes.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPaddingRelative(0, dp(8), 0, dp(2))
            l.forEach { (rot, valor, extra) ->
                descDetalhes.append("$rot $valor ${extra.second}. ")
                addView(tile(rot, valor, extra.first, extra.second), LinearLayout.LayoutParams(0, -2, 1f))
            }
        })
    }
    detalhes.contentDescription = descDetalhes
    p3.addView(detalhes, LinearLayout.LayoutParams(-1, -2))

    val trio = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
    val ar = cartao(getString(R.string.pv_ar))
    val aqi = d.aqi   // cópia local: ForecastData mora no módulo :weather (sem smart cast entre módulos)
    if (aqi != null) {
        val (rot, cor) = rotuloAqi(aqi)
        ar.contentDescription = "${getString(R.string.pv_ar)}: $aqi, $rot"
        ar.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(0, dp(6), 0, dp(6))
            addView(texto(44f, cor, fonteLeve).apply { text = "$aqi"; includeFontPadding = false })
            addView(texto(20f, Estilo.TEXTO, fonteMedia).apply { text = rot; setPaddingRelative(dp(12), 0, 0, 0) })
        })
        ar.addView(BarraAqi(this, aqi), LinearLayout.LayoutParams(-1, dp(8)))
    } else {
        ar.contentDescription = "${getString(R.string.pv_ar)}: ${getString(R.string.pv_sem_dados)}"
        ar.addView(texto(18f, textoSuave).apply { text = getString(R.string.pv_sem_dados); setPaddingRelative(0, dp(10), 0, 0) })
    }

    val sol = cartao(getString(R.string.pt_sol))
    val nascerMin = minutos(d.dNascer[0]); val poenteMin = minutos(d.dPoente[0])
    sol.contentDescription = "${getString(R.string.pt_sol)}: ↑ ${d.dNascer[0].substring(11)}, ↓ ${d.dPoente[0].substring(11)}"
    sol.addView(ArcoSol(this, ((agoraMin - nascerMin).toFloat() / (poenteMin - nascerMin)).coerceIn(-0.05f, 1.05f)).apply { minimumHeight = dp(64) },
        // O arco fica com o que sobra: com altura fixa ele espremia a linha dos horários embaixo (letras saíam da
        // caixa, 24/11/2026, checagem de corte vertical).
        LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(4) })
    sol.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(texto(18f, textoSuave).apply { text = "↑ ${d.dNascer[0].substring(11)}" }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(texto(18f, textoSuave).apply { text = "↓ ${d.dPoente[0].substring(11)}"; gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
    })

    val lua = cartao(getString(R.string.pt_lua))
    val agoraMs = System.currentTimeMillis()
    val partes = Lua.resumo(agoraMs, d.ponto.lat).split("  ·  ")
    lua.contentDescription = "${getString(R.string.pt_lua)}: ${partes.joinToString(", ") { it.trim() }}"
    lua.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(0, dp(6), 0, 0)
        addView(IconesClima.imagem(this@paginaDetalhes, Lua.chaveIcone(agoraMs, d.ponto.lat)), LinearLayout.LayoutParams(dp(60), dp(60)))
        addView(LinearLayout(this@paginaDetalhes).apply {
            orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(10), 0, 0, 0)
            addView(texto(19f, Estilo.TEXTO, fonteMedia).apply { text = partes[0].substringAfter("  ").trim() })
            addView(texto(18f, textoSuave).apply { text = "${partes.getOrElse(1) { "" }} · ${partes.getOrElse(2) { "" }}" })
        })
    })
    // Sem índice do ar (MET Norway e WeatherAPI no Básico não mandam), o cartão some em vez de ficar "Sem dados agora"
    // ocupando um terço da linha (teste 100%, Sala, 23/11/2026; é o que o comentário do WeatherApiSource já prometia).
    val comAr = aqi != null
    val comLua = Extras.ligado(this, Extras.Chave.CARTAO_LUA)   // chave CARTAO_LUA (HomeCards, 18/11/2026)
    if (comAr) trio.addView(ar, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(Grade.VAO / 2) })
    trio.addView(sol, LinearLayout.LayoutParams(0, -1, 1.15f).apply { if (comAr) marginStart = dp(Grade.VAO / 2); marginEnd = dp(Grade.VAO / 2) })
    if (comLua) trio.addView(lua, LinearLayout.LayoutParams(0, -1, 1.15f).apply { marginStart = dp(Grade.VAO / 2) })
    p3.addView(trio, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
    // A seta e o leitor de tela dizem só o que a 3ª tela tem (sem ar, nada de "ar" no nome).
    // A seta e o leitor de tela dizem só o que a 3ª tela tem (sem ar, nada de "ar" no nome).
    return PaginaDetalhes(p3, detalhes, trio.getChildAt(0), ForecastText.detailsPageTitle(comAr, comLua))
}
