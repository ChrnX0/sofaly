package br.paulo.tvlauncher.weather

import br.paulo.tvlauncher.ClockAge

/**
 * Cena do tempo para a foto de fundo (plano "Clima", PR 1, 01/12/2026). Só os grupos que mudam a foto: com 3 fotos
 * (Vale, Serra, Noite), mais cenas não mudariam nada na tela. Lógica pura (sem R, sem Views), para que a HOME, o
 * descanso, o vidro das outras telas e o painel deem sempre a mesma resposta.
 */
enum class WeatherScene {
    UNKNOWN, CLEAR_DAY, OVERCAST_DAY, NIGHT;

    /** Limites das regras de cena e de troca de foto do fundo "Com o tempo". */
    companion object {
        /** Tempo mínimo com a mesma cena: o clima chega a cada 5 min (`CLIMA_A_CADA_MIN`) e a foto não pode piscar. */
        const val SEGURA_MS = 15 * 60_000L

        /** Índices das fotos, na mesma ordem de `StripBackground.Choice` (VALE, SERRA, NOITE), que `:weather` não enxerga. */
        const val FOTO_VALE = 0
        const val FOTO_SERRA = 1
        const val FOTO_NOITE = 2
    }
}

/**
 * Qual cena mostrar agora.
 * Por quê: decidir a foto num lugar só, testável. Para quê: o fundo "Com o tempo" seguir o céu lá fora.
 * Como: código < 0 (sem dado) dá UNKNOWN; fora do dia de [Astronomia.eDia] dá NIGHT, qualquer que seja o tempo. É a
 * MESMA regra de dia e noite do ícone do clima na HOME e da Previsão (nascer até o pôr + a margem do crepúsculo), para
 * a foto nunca dizer "noite" com o ícone ainda de sol; [isDayDaApi] só vale perto dos polos, onde não há nascer e pôr;
 * de dia, 0/1/2 sem [chovendo] dão CLEAR_DAY e todo o resto (nublado, neblina, garoa, chuva, neve, tempestade,
 * ou qualquer código com [chovendo]) dá OVERCAST_DAY. A chuva provável (`chuvaAgora`) não entra de propósito:
 * o fundo segue a chuva de verdade (`MainActivity`).
 */
fun sceneOf(codigo: Int, chovendo: Boolean, agoraMs: Long, lat: Double, lon: Double, isDayDaApi: Boolean = true): WeatherScene {
    if (codigo < 0) return WeatherScene.UNKNOWN
    if (!Astronomia.eDia(agoraMs, lat, lon, isDayDaApi)) return WeatherScene.NIGHT
    return if (!chovendo && codigo in 0..2) WeatherScene.CLEAR_DAY else WeatherScene.OVERCAST_DAY
}

/**
 * Se a foto deve trocar de [atual] para [nova], com [atual] na tela desde [desdeMs].
 * Por quê: o clima oscila entre leituras e cada troca decodifica uma foto grande. Para quê: no máximo uma troca a
 * cada [WeatherScene.SEGURA_MS]. Como: mesma cena não troca; ir para UNKNOWN nunca troca (fica a última foto); sair de UNKNOWN
 * troca na hora; senão troca depois de [WeatherScene.SEGURA_MS]. [desdeMs] e [agoraMs] vêm de um relógio monotônico
 * (`SystemClock.elapsedRealtime()`), não da hora do sistema: um ajuste do NTP para trás não pode furar os 15 min, e um
 * relógio monotônico nunca volta, então a foto também não fica presa. (`sceneOf` segue com a hora do sistema, para o sol.)
 */
fun shouldSwitch(atual: WeatherScene, nova: WeatherScene, desdeMs: Long, agoraMs: Long): Boolean = when {
    nova == atual -> false
    nova == WeatherScene.UNKNOWN -> false
    atual == WeatherScene.UNKNOWN -> true
    else -> ClockAge.elapsed(desdeMs, agoraMs) >= WeatherScene.SEGURA_MS
}

/**
 * Índice da foto (0..2, ordem de `StripBackground.Choice`) de cada cena.
 * Por quê: `:weather` não vê `:app`, então devolve o índice e o app resolve o `Choice`. Para quê: uma tabela só.
 * Como: CLEAR_DAY e UNKNOWN dão Vale, OVERCAST_DAY dá Serra, NIGHT dá Noite.
 */
fun photoOf(scene: WeatherScene): Int = when (scene) {
    WeatherScene.UNKNOWN, WeatherScene.CLEAR_DAY -> WeatherScene.FOTO_VALE
    WeatherScene.OVERCAST_DAY -> WeatherScene.FOTO_SERRA
    WeatherScene.NIGHT -> WeatherScene.FOTO_NOITE
}
