package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.resources.R

/**
 * Os nomes dos jeitos de card ([StripHome.Format], na mesma ordem): Ajuste fino (no :ui) e o menu de cada mundo (na
 * HOME, no :app). Era do HomeWorldMenu; mora aqui para o Ajuste fino compilar sem o :app.
 */
fun nomesDosFormatos(ctx: Context): List<String> = listOf("16:9", "4:3",
    ctx.getString(R.string.st_quadrado), ctx.getString(R.string.st_logo_solto), ctx.getString(R.string.st_grade2),
    ctx.getString(R.string.st_redondo), ctx.getString(R.string.st_so_escolhido))
