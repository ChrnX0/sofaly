package br.paulo.tvlauncher

import android.app.Activity
import android.util.Log
import android.view.View
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.ClimaFontes
import br.paulo.tvlauncher.weather.Eclipse
import br.paulo.tvlauncher.weather.IconesClima

/*
 * O clima da HOME (buscar, mostrar o salvo, chance de chuva, dia/noite, eclipse, ícone) que saiu da MainActivity
 * (Refatoração G, frente A, passo 2, 02/12/2026). As views e o estado continuam na activity.
 */

internal fun MainActivity.buscarClima() {
    // Uma busca só por volta à HOME (auditoria 10/11/2026, home-2): o onResume e o onAvailable imediato da rede
    // pediam duas buscas completas seguidas.
    val agora = System.currentTimeMillis()
    if (ClockAge.of(ultimaBuscaClimaMs, agora) < 2 * 60_000L) return
    ultimaBuscaClimaMs = agora
    rede.execute {
        try {
            // A conta toda mora em ClimaFontes.kt. Sem resposta (o MET Norway offline devolve null em vez de lançar):
            // libera a trava como no catch, senão o onAvailable da rede que volta ficava barrado (caça r26, home_split-3).
            val r = ClimaFontes.buscar(this) ?: run { ui.post { ultimaBuscaClimaMs = 0L }; return@execute }
            ui.post {
                if (isDestroyed) return@post   // busca que terminou depois de um recriar(): a Activity nova busca a sua
                climaEstado.pontoAtual = r.ponto
                climaEstado.ultimoCodigo = r.codigo
                climaEstado.ultimoChovendo = r.chovendo
                climaEstado.ultimoChuvaAgora = r.chuvaAgora
                climaEstado.ultimoEDia = r.eDia
                climaEstado.iconeClima = r.icone
                climaEstado.ceuCoberto = r.codigo > 2 || r.chovendo
                // Item Clima da cruz copia a temperatura na montagem: refaz quando ela muda (teste 100%, 23/11/2026: 28° × 33°).
                val mudou = climaViews.txtTemp.text.toString() != "${r.temp}°"
                climaViews.txtTemp.text = "${r.temp}°"
                climaEstado.ultimaTemp = r.temp
                ilha.uv = r.uvAviso?.let { it to System.currentTimeMillis() }
                if (mudou) atualizarCruz()
                // Guarda o que o topo mostra: a previsão aberta por voz ("Boletim do Tempo") e o protetor de tela
                // (ProtetorTela.kt, sem rede própria) não passam por aqui e leem isto.
                br.paulo.tvlauncher.weather.SavedWeather.save(this, r, idiomaAtual())
                // Depois de salvar: "Com o tempo" lê a cena do clima salvo (StripBackground.savedInput), a entrada
                // única da HOME, do descanso, do vidro e do painel; antes de salvar ele veria o clima anterior.
                atualizarFundo()
                climaViews.txtMax.text = "↑ ${r.max}°"
                climaViews.txtMin.text = "↓ ${r.min}°"
                climaViews.txtChuva.text = r.linha
                mostrarChance(if (r.chovendo) -1 else r.picoChuva)
                atualizarEclipse()   // escolhe o icone: o do clima ou, num eclipse real, o sol coberto
            }
        } catch (e: Exception) {
            // Sem internet ou API fora do ar: mantem o ultimo valor mostrado. Libera a próxima tentativa (o onAvailable
            // da rede, quando ela voltar, não pode ficar barrado pela trava de 2 min).
            ui.post { ultimaBuscaClimaMs = 0L }
        }
    }
}

/**
 * Clima instantâneo (auditoria 10/11/2026): ao abrir a HOME, mostra na hora o último clima salvo (até 3 h), sem esperar
 * a rede. Dia/noite é recalculado para agora. A busca de verdade vem depois, pelo ciclo do clima (HomeWeatherTasks.clima).
 */
internal fun MainActivity.mostrarClimaSalvo() {
    if (climaEstado.ultimaTemp != null) return   // a tela já mostra um clima desta Activity
    val c = br.paulo.tvlauncher.weather.SavedWeather.recent(this, idiomaAtual(), 3 * 3600_000L) ?: return
    val eDia = Astronomia.eDia(System.currentTimeMillis(), c.lat, c.lon, c.eDia)
    climaEstado.ultimoCodigo = c.codigo
    climaEstado.ultimoChovendo = c.chovendo
    climaEstado.ultimoChuvaAgora = c.chuvaAgora
    climaEstado.ultimoEDia = eDia
    climaEstado.ceuCoberto = c.codigo > 2 || c.chovendo
    climaEstado.iconeClima = ClimaFontes.iconeDoClima(c.codigo, eDia, c.chovendo || climaEstado.ultimoChuvaAgora, c.lat)
    climaViews.txtTemp.text = "${c.temp}°"
    climaEstado.ultimaTemp = c.temp
    climaViews.txtMax.text = "↑ ${c.max}°"
    climaViews.txtMin.text = "↓ ${c.min}°"
    // Linha salva em outro idioma (a pessoa trocou): não mostra texto no idioma errado; a busca já vem.
    climaViews.txtChuva.text = c.linha ?: ""
    mostrarChance(if (climaViews.txtChuva.text.isNullOrBlank()) -1 else c.chance)
    atualizarEclipse()
}

/**
 * Linha do clima com chuva prevista: guarda-chuva + a chance ("61%", ou a palavra, conforme RainChance) no lugar da
 * frase. [pct] <= 0 (sem chuva anunciada, ou chovendo agora): volta a frase (condição do céu ou "Chovendo agora").
 */
internal fun MainActivity.mostrarChance(pct: Int) {
    climaEstado.ultimaChance = pct
    val curta = pct > 0
    climaViews.txtChance.text = if (curta) br.paulo.tvlauncher.weather.RainChance.texto(this, pct) else ""
    climaViews.txtChance.visibility = if (curta) View.VISIBLE else View.GONE
    climaViews.iconeChance.visibility = climaViews.txtChance.visibility
    climaViews.txtChuva.visibility = if (curta || climaEstado.chuvaSoCurta) View.GONE else View.VISIBLE
    if (climaEstado.chuvaSoCurta) climaViews.linhaChuva.visibility = climaViews.txtChance.visibility
}

/** Idioma em que as strings desta Activity saem (o do app, ou o do sistema). */
internal fun MainActivity.idiomaAtual(): String = resources.configuration.locales[0].toLanguageTag()

internal fun MainActivity.recalcularDiaNoite() {
    if (climaEstado.ultimoCodigo < 0) return
    val p = climaEstado.pontoAtual
    val (lat, lon) = if (p != null) p.lat to p.lon else br.paulo.tvlauncher.weather.SavedWeather.place(this)
    val eDia = Astronomia.eDia(System.currentTimeMillis(), lat, lon, climaEstado.ultimoEDia ?: true)
    if (eDia == climaEstado.ultimoEDia) {
        // Mesma hora do dia, mas a chave "Fase da lua" pode ter mudado (ou a fase virou à meia-noite): o ícone da noite
        // acompanha no próximo tique, sem esperar a próxima busca do clima (caça 03/12/2026). O atualizarEclipse aplica.
        if (!eDia) climaEstado.iconeClima = ClimaFontes.iconeDoClima(climaEstado.ultimoCodigo, eDia, climaEstado.ultimoChovendo || climaEstado.ultimoChuvaAgora, lat)
        return
    }
    climaEstado.ultimoEDia = eDia
    climaEstado.iconeClima = ClimaFontes.iconeDoClima(climaEstado.ultimoCodigo, eDia, climaEstado.ultimoChovendo || climaEstado.ultimoChuvaAgora, lat)
    br.paulo.tvlauncher.weather.SavedWeather.rememberDay(this, eDia)   // o protetor e a previsão leem daqui
}

/**
 * Durante um eclipse solar REAL (tabela do Config.kt) e com o ceu visivel, o icone do clima vira o sol coberto
 * pela lua, na cobertura do minuto. Com nuvem ou chuva fica o icone do clima (o eclipse nao seria visto).
 * Fora do eclipse, volta para o ultimo icone do clima.
 */
internal fun MainActivity.atualizarEclipse() {
    val e = Eclipse.estado(System.currentTimeMillis())
    climaEstado.eclipseAgora = e
    if (e != null) Log.i("TvLauncher.Eclipse", "lua x=${e.luaX} y=${e.luaY} coberto=${"%.1f".format(e.coberto * 100)}% climaEstado.ceuCoberto=$climaEstado.ceuCoberto")
    if (e != null && !climaEstado.ceuCoberto) {
        climaViews.iconeEclipse.definir(e.luaX, e.luaY, e.raioLua)
        mostrarIcone(ICONE_ECLIPSE)
    } else {
        climaEstado.iconeClima?.let { mostrarIcone(it) }
    }
}

/**
 * Troca o icone do clima: o eclipse e desenhado em codigo; os outros sao emojis. Na abertura a frio espera o 1º quadro
 * da HOME (teto ADIAR_MS): o 1º envio do bitmap do ícone à GPU custava ~34 ms dentro do 1º quadro (trace da Sala,
 * 09/12/2026). Depois do 1º quadro troca na hora; pedidos enfileirados antes dele rodam na ordem, vale o último.
 */
internal fun MainActivity.mostrarIcone(icone: String) =
    br.paulo.tvlauncher.observer.AfterFirstFrame.run(LauncherApp.ADIAR_MS) { if (!isDestroyed) mostrarIconeJa(icone) }

private fun MainActivity.mostrarIconeJa(icone: String) {
    if (icone == ICONE_ECLIPSE) {
        climaViews.iconeEclipse.visibility = View.VISIBLE
        climaViews.txtIcone.visibility = View.GONE
        climaViews.imgIcone.visibility = View.GONE
    } else if (IconesClima.ehIcone(icone) && IconesClima.bitmap(this, icone) != null) {
        climaViews.imgIcone.setImageBitmap(IconesClima.bitmap(this, icone))
        climaViews.imgIcone.visibility = View.VISIBLE
        climaViews.txtIcone.visibility = View.GONE
        climaViews.iconeEclipse.visibility = View.GONE
    } else {
        climaViews.imgIcone.visibility = View.GONE
        climaViews.txtIcone.text = icone
        climaViews.txtIcone.visibility = View.VISIBLE
        climaViews.iconeEclipse.visibility = View.GONE
    }
}
