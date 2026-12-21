package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.atualizarEclipse
import br.paulo.tvlauncher.buscarClima
import br.paulo.tvlauncher.idiomaAtual
import br.paulo.tvlauncher.recalcularDiaNoite
import br.paulo.tvlauncher.weather.LocalClima

/**
 * As tarefas do clima da HOME: o ouvinte do lugar, a busca forçada por lugar novo, o ciclo do clima e o do eclipse/céu.
 * Saíram da MainActivity (refatoração G, 08/12/2026) sem mudar nada: a MainActivity as liga no onResume e as solta no
 * onPause, como antes.
 */
internal class HomeWeatherTasks(private val a: MainActivity) {
    // Lugar do clima trocado no painel (LocalClima.kt; o painel roda neste mesmo processo): busca o clima na hora.
    // Campo (e não lambda solta): o SharedPreferences guarda o ouvinte por referência fraca.
    val ouvinteLocal = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, chave ->
        if (chave == LocalClima.CHAVE_LAT || chave == LocalClima.CHAVE_LON) { a.ui.removeCallbacks(buscaPorLugar); a.ui.postDelayed(buscaPorLugar, 300) }
    }
    // Busca forçada: o ciclo do clima só olha a idade do clima salvo (< 5 min = espera) e o buscarClima tem a trava de
    // 2 min, e a cidade antiga ficava na tela até 5 min (caça r26, home_split-4). Os 300 ms juntam lat e lon.
    val buscaPorLugar = Runnable { if (!a.isDestroyed) { a.ultimaBuscaClimaMs = 0L; a.buscarClima() } }

    // Tarefas que se repetem enquanto a tela está visível (e param em onPause, para não gastar rede à toa).
    val clima = object : Runnable {
        override fun run() {
            // Clima instantâneo (auditoria 10/11/2026): o salvo já está na tela (mostrarClimaSalvo, no onResume). Só busca
            // se ele tem mais de CLIMA_A_CADA_MIN; senão espera o que falta. Antes buscava a cada volta à HOME.
            val ciclo = Config.CLIMA_A_CADA_MIN * 60_000L
            val idade = System.currentTimeMillis() - br.paulo.tvlauncher.weather.SavedWeather.savedAt(a)
            // A linha salva vem pronta no idioma da busca: trocou o idioma, busca já (senão ficava no antigo até o ciclo).
            // Trocou o lugar depois do clima salvo (com a HOME pausada o ouvinteLocal não ouve): busca já, sem a trava de
            // 2 min (caça r29; a troca com a HOME na frente é o buscaPorLugar).
            val lugarNovo = LocalClima.climaDeAntes(LocalClima.alteradoEm(a),
                br.paulo.tvlauncher.weather.SavedWeather.savedAt(a))
            if (idade in 0 until ciclo && !lugarNovo && br.paulo.tvlauncher.weather.SavedWeather.language(a) == a.idiomaAtual()) { a.ui.postDelayed(this, ciclo - idade); return }
            if (lugarNovo) a.ultimaBuscaClimaMs = 0L
            a.buscarClima()
            a.ui.postDelayed(this, ciclo)
        }
    }
    val eclipse = object : Runnable {
        override fun run() {
            a.recalcularDiaNoite()
            a.atualizarEclipse()
            a.atualizarFundo()   // o céu e o mostrador andam com o relógio
            a.ui.postDelayed(this, Config.ECLIPSE_A_CADA_SEG * 1000L)
        }
    }
}
