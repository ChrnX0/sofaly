package br.paulo.tvlauncher.weather

import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** O nome da 3ª tela da Previsão segue os cartões que ela tem (caça 03/12/2026: "ar" no nome sem o cartão do ar). */
class ForecastPageTitleTest {
    @Test fun nomePeloQueATelaMostra() {
        assertEquals(R.string.cl_pg_detalhes, ForecastText.detailsPageTitle(hasAir = true, hasMoon = true))
        assertEquals(R.string.cl_pg_detalhes_ar_sol, ForecastText.detailsPageTitle(hasAir = true, hasMoon = false))
        assertEquals(R.string.cl_pg_detalhes_sol_lua, ForecastText.detailsPageTitle(hasAir = false, hasMoon = true))
        assertEquals(R.string.cl_pg_detalhes_sol, ForecastText.detailsPageTitle(hasAir = false, hasMoon = false))
    }
}
