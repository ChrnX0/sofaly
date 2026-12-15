package br.paulo.tvlauncher.screensaver

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.DicasClima
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.observer.SofyPolicy
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.SleepingHome.Linha
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.Forecast
import br.paulo.tvlauncher.weather.ForecastData
import br.paulo.tvlauncher.weather.ForecastText
import br.paulo.tvlauncher.weather.IconesClima
import br.paulo.tvlauncher.weather.RainChance
import kotlin.math.max
import kotlin.math.min

// O que o descanso lê (agenda, céu da noite, recados) e o preencher, que pinta o topo e monta as linhas da faixa,
// tirados de SleepingHome.kt sem mudar nada (refatoração G, fase 5). Os campos continuam na classe.

internal fun SleepingHome.lerCeu() = runCatching { br.paulo.tvlauncher.weather.NightSkyTv.hoje(ctx) }.getOrNull()
internal fun SleepingHome.lerRecados(): List<String> =
    runCatching { br.paulo.tvlauncher.family.Mural.visiveis(ctx).naoLidos.takeLast(3).reversed() }.getOrDefault(emptyList())

internal fun SleepingHome.lerAgenda(): List<Triple<String, String, String>> {
    val agora = System.currentTimeMillis()
    val saida = mutableListOf<Triple<String, String, String>>()
    try {
        Agenda.eventosDaTv(ctx, agora, agora + 2 * 86_400_000L).filter { it.fim > agora }.take(3).forEach { e ->
            saida += Triple("calendar", e.titulo, quando(e.inicio, e.diaInteiro))
        }
    } catch (_: Exception) {} // enfeite do descanso; sem ele a tela fica só escura
    try {
        Despertador.proximo(ctx)?.let { (a, ms) ->
            if (ms - agora < 2 * 86_400_000L) saida += Triple("alarm", a.nome.ifBlank { ctx.getString(R.string.lbl_despertador) }, quando(ms, false))
        }
    } catch (_: Exception) {} // enfeite do descanso; sem ele a tela fica só escura
    return saida.take(3)
}

internal fun SleepingHome.preencher(f: ForecastData?) {
    ultimaPrevisao = f
    val topo = Forecast.topo(ctx)
    f?.usarTopo(topo.temp, topo.umidade, topo.codigo)
    val (lat, lon) = f?.ponto?.let { it.lat to it.lon } ?: br.paulo.tvlauncher.weather.SavedWeather.place(ctx)
    val chovendo = topo.chovendo
    val tempAgora = topo.temp ?: f?.let { Math.round(it.temp).toInt() }
    val codigo = f?.codigo ?: topo.codigo
    val agoraMs = System.currentTimeMillis()
    val eDia = Astronomia.eDia(agoraMs, lat, lon, f?.eDia ?: true)
    // O fundo recebe o mesmo tempo que a HOME passa ao dela (MainActivity.atualizarFundo): sem dado, código -1.
    // A foto "Com o tempo" usa só a hora daqui: a cena sai do clima salvo (StripBackground.savedInput), a mesma
    // entrada da HOME, do vidro e do painel (revisão do #827). Com a HOME pausada ninguém renova esse clima: quando o
    // topo já passou dos 90 min e o céu daqui é o do modelo, o descanso grava a leitura da previsão que buscou, e a
    // entrada única fica com a mais nova (senão a Serra de uma chuva de manhã ficava até o pôr do sol).
    if (f != null && topo.codigo == null)
        br.paulo.tvlauncher.home.StripBackground.saveForecastReading(ctx, f.codigoModelo, false, f.buscadaEm)
    br.paulo.tvlauncher.home.EstadoCeu(agoraMs, lat, lon, codigo ?: -1, chovendo).let { e ->
        (fundoVivo as? br.paulo.tvlauncher.home.FundoVivo)?.let { it.atualizar(e); ultimoCeu = e }
    }

    // ---- topo direito: ícone do céu, temperatura, máxima/mínima; e a dica do guarda-chuva embaixo da data
    topoDireita.removeAllViews(); sofy?.stop(); sofy = null; ceuMov?.stop(); ceuMov = null
    val entrada = if (f != null && tempAgora != null) f.entrada(tempAgora, chovendo) else null
    val fr = entrada?.let { DicasClima.frase(it) }
    // Embaixo da data, a dica que mais pesa no dia (Paulo: "tipo se vai chover?"): a do guarda-chuva, em creme (a paleta é grafite, creme e laranja; o azul só nos números de chuva).
    val dicaTopo = entrada?.let { "${ctx.getString(R.string.cl_d_guarda)}: ${ForecastText.dica(ctx, DicasClima.guardaChuva(it)).replaceFirstChar { c -> c.lowercase(ctx.resources.configuration.locales[0]) }}" }
    lugar.text = dicaTopo ?: ""; lugar.visibility = if (dicaTopo == null) View.GONE else View.VISIBLE
    ilha?.clima(
        if (tempAgora != null && codigo != null) IconesClima.imagem(ctx, IconesClima.comFaseDaLua(IconesClima.chave(codigo, eDia, chovendo || fr?.tipo == DicasClima.TipoFrase.CHUVA_AGORA), lat)) else null,
        tempAgora?.let { "$it°" },
        entrada?.let { SleepingIsland.chanceDeChuva(it) }?.let { RainChance.texto(ctx, it) })
    // Na ilha o resto (topo, faixa, relógio do Clássico) não vai para a tela: não monta linhas nem a Sofy e não liga a
    // roda, que animava linhas fora da janela a cada 15 s (caça r26).
    if (ilha != null) return
    if (tempAgora != null) {
        if (codigo != null) topoDireita.addView(IconesClima.imagem(ctx, IconesClima.comFaseDaLua(IconesClima.chave(codigo, eDia, chovendo || fr?.tipo == DicasClima.TipoFrase.CHUVA_AGORA), lat)),
            LinearLayout.LayoutParams(dp(44), dp(44)))
        topoDireita.addView(texto(44f, Estilo.TEXTO, leve).apply { text = "$tempAgora°"; includeFontPadding = false },
            LinearLayout.LayoutParams(-2, -2))   // sem isto a coluna vertical dá MATCH_PARENT e o texto fica da largura do ícone
        if (f != null) {
            val maxHoje = max(Math.round(f.dMax[0]).toInt(), tempAgora); val minHoje = min(Math.round(f.dMin[0]).toInt(), tempAgora)
            topoDireita.addView(texto(20f, Estilo.TEXTO, leve).apply { text = "$maxHoje°/$minHoje°" }, LinearLayout.LayoutParams(-2, -2))
        }
    }

    // ---- as linhas da faixa (só as que têm dado)
    val l = mutableListOf<Linha>()
    ui.removeCallbacks(viradaDoCeu)
    var ceuAgora: String? = null
    ceu?.let { e ->
        if (br.paulo.tvlauncher.weather.NightSky.noDescanso(e, agoraMs)) {
            val (titulo, nota) = br.paulo.tvlauncher.weather.NightSkyTv.celula(ctx, e)
            ceuAgora = titulo
            l += Linha(titulo, linhaBase().apply {
                // O ícone do evento à esquerda, no lugar da Sofy das outras linhas (arte de 24/11/2026).
                // O que vai acontecer, em movimento (estudo de 24/11/2026); sem animações no sistema, o ícone parado.
                val mov = if (semMovimento()) null else NightSkyMotion(e.kind, Estilo.TEXTO, Estilo.FUNDO, e.pass?.alturaMax ?: 60)
                addView(ImageView(ctx).apply {
                    setImageDrawable(mov ?: br.paulo.tvlauncher.home.NightSkyGlyph(e.kind, Estilo.TEXTO)); alpha = 0.85f
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(if (mov != null) 96 else 40), dp(if (mov != null) 48 else 40)).apply { marginEnd = dp(16) })
                ceuMov?.stop(); ceuMov = mov?.also { it.start() }
                addView(celula(ctx.getString(R.string.ns_titulo), titulo, nota), LinearLayout.LayoutParams(0, -2, 1f))
            })
            ui.postDelayed(viradaDoCeu, (e.end - agoraMs).coerceAtLeast(1_000L))
        } else if (e.end > agoraMs) {
            ui.postDelayed(viradaDoCeu, (e.start - br.paulo.tvlauncher.weather.NightSky.DESCANSO_ANTES_MS - agoraMs).coerceAtLeast(1_000L))
        }
    }
    if (recados.isNotEmpty()) l += Linha(ctx.getString(R.string.mur_descanso), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.RECADO, linhaItens(recados.map { r ->
        br.paulo.tvlauncher.family.Mural.partes(r).let { (quem, texto) -> Triple("", quem, texto) }
    })))
    if (fr != null) l += Linha("resumo", linhaResumo(ForecastText.frase(ctx, fr), when {
        chovendo || fr.tipo in setOf(DicasClima.TipoFrase.CHUVA_AS, DicasClima.TipoFrase.CHUVA_AGORA) -> SofyPolicy.Expression.WORRIED
        fr.tipo == DicasClima.TipoFrase.CALOR || fr.tipo == DicasClima.TipoFrase.FRIO -> SofyPolicy.Expression.SURPRISED
        !eDia -> SofyPolicy.Expression.SLEEPING
        else -> SofyPolicy.Expression.HAPPY
    }))
    if (f != null && tempAgora != null && entrada != null) {
        l += Linha(ctx.getString(R.string.sh_horas), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.RELOGIO, linhaHoras(f, tempAgora)))
        l += Linha(ctx.getString(R.string.sh_dias), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.CALENDARIO, linhaDias(f, tempAgora)))
        l += Linha(ctx.getString(R.string.sh_dicas), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.CHUVA, linhaDicas(entrada)))
        l += Linha(ctx.getString(R.string.pv_agora), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.SOL, linhaAgora(f, tempAgora)))
        l += Linha(ctx.getString(R.string.sh_ar), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.FOLHA, linhaAr(f)))
    }
    linhaSol(agoraMs, lat, lon)?.let { l += Linha(ctx.getString(R.string.pt_sol), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.HORIZONTE, it)) }
    // A chave "Fase da lua" (CARTAO_LUA) vale aqui também, não só na Previsão (Brainstorm item 20).
    if (br.paulo.tvlauncher.settings.Extras.ligado(ctx, br.paulo.tvlauncher.settings.Extras.Chave.CARTAO_LUA))
        l += Linha(ctx.getString(R.string.pt_lua), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.LUA, linhaLua(agoraMs, lat)))
    if (agenda.isNotEmpty()) l += Linha(ctx.getString(R.string.lbl_agenda), comSelo(br.paulo.tvlauncher.home.IconeLinha.Tipo.CALENDARIO, linhaItens(agenda)))
    for ((titulo, a, b) in resumos) l += Linha(titulo, linhaBase().apply { addView(celula(titulo, a, b.ifEmpty { null }), LinearLayout.LayoutParams(0, -2, 1f)) })
    val nomeAntes = linhas.getOrNull(atual)?.nome
    linhas = l
    // O céu acabou de entrar: a faixa vai para ele (é o que vale olhar agora); depois segue a roda normal.
    atual = if (ceuAgora != null && nomeAntes != ceuAgora) 0 else l.indexOfFirst { it.nome == nomeAntes }.takeIf { it >= 0 } ?: 0
    janela.removeAllViews()
    l.forEachIndexed { i, x -> janela.addView(x.view, FrameLayout.LayoutParams(-1, -1)); x.view.visibility = if (i == atual) View.VISIBLE else View.INVISIBLE }
    pintarPontos()
    relogio?.let { h ->
        val por = (Astronomia.nascerEPor(agoraMs, lat, lon)?.second?.takeIf { it > agoraMs }
            ?: Astronomia.nascerEPor(agoraMs + 86_400_000L, lat, lon)?.second)
        val desp = runCatching { Despertador.proximo(ctx) }.getOrNull()?.takeIf { it.second - agoraMs < 2 * 86_400_000L }?.let { quando(it.second, false) }
        h.atualizar(f, tempAgora, desp, fr?.let { ForecastText.frase(ctx, it) }, por)
    }
    reiniciarRoda()
}

/** Um pontinho por linha no cartão vivo; o aceso é o da linha na tela. */
internal fun SleepingHome.pintarPontos() {
    if (SleepingLook.card(ctx) != SleepingLook.Card.CARD) return
    pontos.removeAllViews()
    if (linhas.size < 2) return
    linhas.indices.forEach { i ->
        pontos.addView(View(ctx).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (i == atual) Estilo.TEXTO else 0x59FFF3E6) }
        }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { marginStart = dp(6) })
    }
}

