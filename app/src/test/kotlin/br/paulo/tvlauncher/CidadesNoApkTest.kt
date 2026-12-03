package br.paulo.tvlauncher

import br.paulo.tvlauncher.weather.CidadesOffline
import br.paulo.tvlauncher.weather.LocalClima
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.ConscryptMode

/**
 * A lista de cidades lida como o app lê, dos assets JUNTADOS pelo AGP (os mesmos que vão para o APK), não do arquivo do
 * repositório. O AGP descompacta o .gz e tira a extensão: o app pedia "cidades.tsv.gz", que nunca chegou ao APK, e a lista
 * vinha vazia em todo build (Play "sem localização" com o fuso America/Sao_Paulo na Sala, 03/12/2026). O
 * CidadesOfflineTest lia o .gz direto de src/ e não via isso.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class CidadesNoApkTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun aListaDoApkNaoVemVazia() {
        val lista = CidadesOffline.lista(app)
        assertTrue("só ${lista.size} cidades", lista.size > 30_000)
        assertEquals("São Paulo", CidadesOffline.doFuso(lista, "America/Sao_Paulo")?.nome)
    }

    @Test fun oFusoSemGuardarAchaACidade() {
        assertEquals("Lisbon", CidadesOffline.doFusoSemGuardar(app, "Europe/Lisbon")?.nome)
    }

    @Test fun aCidadeDigitadaGrava() {
        val r = LocalClima.definirPorCidade(app, "Curitiba")
        assertTrue(r.exceptionOrNull()?.message.orEmpty(), r.isSuccess)
        assertTrue(LocalClima.ler(app)?.nome.orEmpty(), LocalClima.ler(app)?.nome.orEmpty().contains("Curitiba"))
        LocalClima.limpar(app)
    }
}
