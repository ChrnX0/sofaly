package br.paulo.tvlauncher.home

import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.weather.IconeEclipse

/**
 * As views do clima no topo da HOME (ícone, temperatura, máx/mín, linha de chuva, chance e eclipse). Saíram da
 * MainActivity (refatoração G, 07/12/2026): HomeScreenBuild monta, HomeWeather preenche, HomeIsland lê para a ilha.
 */
internal class HomeWeatherViews {
    lateinit var txtIcone: TextView   // so para o texto de reserva
    lateinit var imgIcone: ImageView   // o icone do clima (imagem de assets/clima/)
    lateinit var txtTemp: TextView
    lateinit var txtChuva: TextView   // a linha informativa embaixo da temperatura: chuva prevista ou a condicao de agora
    lateinit var linhaChuva: LinearLayout
    // Chance de chuva curta na linha do clima (Paulo, 30/11/2026: "trocar o Chuva por um ícone de guarda-chuva e a
    // porcentagem"): guarda-chuva + "61%". A frase inteira ("Chuva 61% em 3 h") segue em txtChuva, escondida, e é o que a
    // Ilha mostra com o foco no clima (detalheDoFoco) e o que as outras cópias da linha leem.
    lateinit var iconeChance: ImageView
    lateinit var txtChance: TextView
    lateinit var txtMax: TextView   // "↑ 32°" ao lado da temperatura
    lateinit var txtMin: TextView   // "↓ 18°"
    lateinit var iconeEclipse: IconeEclipse   // sol parcialmente coberto pela lua, desenhado em codigo
}
