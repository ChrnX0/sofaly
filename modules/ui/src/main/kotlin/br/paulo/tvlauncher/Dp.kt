package br.paulo.tvlauncher

import android.content.Context

/**
 * dp → pixels arredondando para o inteiro mais perto (soma 0,5 antes de truncar).
 * Era a mesma linha privada (densidade vezes v, mais 0,5) copiada em ~30 telas (15/12/2026); agora mora só aqui. O [Estilo.dp] trunca (sem o 0,5) e
 * continua valendo onde já é usado: trocar um pelo outro muda 1 px em algumas medidas.
 */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
