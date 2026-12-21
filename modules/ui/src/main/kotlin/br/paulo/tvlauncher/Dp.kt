package br.paulo.tvlauncher

import android.content.Context

/**
 * A ÚNICA conta de dp -> pixels do app (15/12/2026). Antes havia ~80 cópias privadas, com arredondamentos diferentes
 * (umas somavam 0,5, outras truncavam, outras faziam toInt direto). Agora: [dp] arredonda para o inteiro mais perto
 * (densidade vezes v, mais 0,5, truncado), como o Android faz ao ler uma dimensão do XML; [dpf] dá o valor em float
 * (traço, raio, tamanho de texto), sem arredondar. [Estilo.dp] e os `dp` locais das telas só chamam estas funções:
 * `DpTest` reprova qualquer conta de densidade fora deste arquivo.
 */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density
