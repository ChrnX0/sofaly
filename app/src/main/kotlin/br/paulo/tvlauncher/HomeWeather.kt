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
                ultimoCodigo = r.codigo
                ultimoChovendo = r.chovendo
                climaEstado.ultimoChuvaAgora = r.chuvaAgora
                climaEstado.ultimoEDia = r.eDia
                climaEstado.iconeClima = r.icone
                climaEstado.ceuCoberto = r.codigo > 2 || r.chovendo
                // Item Clima da cruz copia a temperatura na montagem: refaz quando ela muda (teste 100%, 23/11/2026: 28° × 33°).
                val mudou = txtTemp.text.toString() != "${r.temp}°"
                txtTemp.text = "${r.temp}°"
                ultimaTemp = r.temp
                ilha.uv = r.uvAviso?.let { it to System.currentTimeMillis() }
                if (mudou) atualizarCruz()
                // Guarda o que o topo mostra: a previsão aberta por voz ("Boletim do Tempo") e o protetor de tela
                // (ProtetorTela.kt, sem rede própria) não passam por aqui e leem isto.
                br.paulo.tvlauncher.weather.SavedWeather.save(this, r, idiomaAtual())
                // Depois de salvar: "Com o tempo" lê a cena do clima salvo (StripBackground.savedInput), a entrada
                // única da HOME, do descanso, do vidro e do painel; antes de salvar ele veria o clima anterior.
                atualizarFundo()
                txtMax.text = "↑ ${r.max}°"
                txtMin.text = "↓ ${r.min}°"
                txtChuva.text = r.linha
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
 * a rede. Dia/noite é recalculado para agora. A busca de verdade vem depois, pela tarefaClima.
 */
internal fun MainActivity.mostrarClimaSalvo() {
    if (ultimaTemp != null) return   // a tela já mostra um clima desta Activity
    val c = br.paulo.tvlauncher.weather.SavedWeather.recent(this, idiomaAtual(), 3 * 3600_000L) ?: return
    val eDia = Astronomia.eDia(System.currentTimeMillis(), c.lat, c.lon, c.eDia)
    ultimoCodigo = c.codigo
    ultimoChovendo = c.chovendo
    climaEstado.ultimoChuvaAgora = c.chuvaAgora
    climaEstado.ultimoEDia = eDia
    climaEstado.ceuCoberto = c.codigo > 2 || c.chovendo
    climaEstado.iconeClima = ClimaFontes.iconeDoClima(c.codigo, eDia, c.chovendo || climaEstado.ultimoChuvaAgora, c.lat)
    txtTemp.text = "${c.temp}°"
    ultimaTemp = c.temp
    txtMax.text = "↑ ${c.max}°"
    txtMin.text = "↓ ${c.min}°"
    // Linha salva em outro idioma (a pessoa trocou): não mostra texto no idioma errado; a busca já vem.
    txtChuva.text = c.linha ?: ""
    mostrarChance(if (txtChuva.text.isNullOrBlank()) -1 else c.chance)
    atualizarEclipse()
}

/**
 * Linha do clima com chuva prevista: guarda-chuva + a chance ("61%", ou a palavra, conforme RainChance) no lugar da
 * frase. [pct] <= 0 (sem chuva anunciada, ou chovendo agora): volta a frase (condição do céu ou "Chovendo agora").
 */
internal fun MainActivity.mostrarChance(pct: Int) {
    ultimaChance = pct
    val curta = pct > 0
    txtChance.text = if (curta) br.paulo.tvlauncher.weather.RainChance.texto(this, pct) else ""
    txtChance.visibility = if (curta) View.VISIBLE else View.GONE
    iconeChance.visibility = txtChance.visibility
    txtChuva.visibility = if (curta || chuvaSoCurta) View.GONE else View.VISIBLE
    if (chuvaSoCurta) linhaChuva.visibility = txtChance.visibility
}

/** Idioma em que as strings desta Activity saem (o do app, ou o do sistema). */
internal fun MainActivity.idiomaAtual(): String = resources.configuration.locales[0].toLanguageTag()

internal fun MainActivity.recalcularDiaNoite() {
    if (ultimoCodigo < 0) return
    val p = climaEstado.pontoAtual
    val (lat, lon) = if (p != null) p.lat to p.lon else br.paulo.tvlauncher.weather.SavedWeather.place(this)
    val eDia = Astronomia.eDia(System.currentTimeMillis(), lat, lon, climaEstado.ultimoEDia ?: true)
    if (eDia == climaEstado.ultimoEDia) {
        // Mesma hora do dia, mas a chave "Fase da lua" pode ter mudado (ou a fase virou à meia-noite): o ícone da noite
        // acompanha no próximo tique, sem esperar a próxima busca do clima (caça 03/12/2026). O atualizarEclipse aplica.
        if (!eDia) climaEstado.iconeClima = ClimaFontes.iconeDoClima(ultimoCodigo, eDia, ultimoChovendo || climaEstado.ultimoChuvaAgora, lat)
        return
    }
    climaEstado.ultimoEDia = eDia
    climaEstado.iconeClima = ClimaFontes.iconeDoClima(ultimoCodigo, eDia, ultimoChovendo || climaEstado.ultimoChuvaAgora, lat)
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
        iconeEclipse.definir(e.luaX, e.luaY, e.raioLua)
        mostrarIcone(ICONE_ECLIPSE)
    } else {
        climaEstado.iconeClima?.let { mostrarIcone(it) }
    }
}

/** Troca o icone do clima: o eclipse e desenhado em codigo; os outros sao emojis. */
internal fun MainActivity.mostrarIcone(icone: String) {
    if (icone == ICONE_ECLIPSE) {
        iconeEclipse.visibility = View.VISIBLE
        txtIcone.visibility = View.GONE
        imgIcone.visibility = View.GONE
    } else if (IconesClima.ehIcone(icone) && IconesClima.bitmap(this, icone) != null) {
        imgIcone.setImageBitmap(IconesClima.bitmap(this, icone))
        imgIcone.visibility = View.VISIBLE
        txtIcone.visibility = View.GONE
        iconeEclipse.visibility = View.GONE
    } else {
        imgIcone.visibility = View.GONE
        txtIcone.text = icone
        txtIcone.visibility = View.VISIBLE
        iconeEclipse.visibility = View.GONE
    }
}
