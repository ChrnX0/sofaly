package br.paulo.tvlauncher

import br.paulo.tvlauncher.weather.CidadesOffline
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A lista de cidades de todo build (src/main/assets/cidades.tsv.gz, GeoNames): lê, acha por nome, por CEP e por fuso. */
class CidadesOfflineTest {
    private val lista by lazy {
        val f = listOf(File("src/main/assets/cidades.tsv.gz"), File("app/src/main/assets/cidades.tsv.gz")).first { it.exists() }
        f.inputStream().use { CidadesOffline.ler(it) }
    }

    @Test fun leATabelaInteira() {
        assertTrue("dezenas de milhares de cidades", lista.size > 30_000)
        assertTrue("da mais populosa para a menos", lista[0].populacao >= lista[100].populacao)
    }

    @Test fun achaSemAcentoEComFiltro() {
        assertEquals("BR", CidadesOffline.buscar(lista, "sao paulo")?.pais)
        assertEquals("Ontario", CidadesOffline.buscar(lista, "London, Canada", Locale.ENGLISH)?.estado)
        assertEquals("GB", CidadesOffline.buscar(lista, "London")?.pais)   // a mais populosa vence
        assertEquals("PT", CidadesOffline.buscar(lista, "Lisboa")?.pais)   // apelido em português
        assertNull(CidadesOffline.buscar(lista, "xq"))
    }

    @Test fun cepViraCidadePequena() {
        val c = CidadesOffline.noBrasil(lista, "Brasília", "DF")
        assertNotNull(c); assertEquals(-15.8, c!!.lat, 0.3)
        assertNotNull("cidade com menos de 15 mil (lista do Brasil vai até mil)", CidadesOffline.noBrasil(lista, "Ritapolis", "MG"))
    }

    /** Caça 02/12/2026: a reserva do céu acha a cidade do fuso lendo só o começo do arquivo, igual à lista inteira. */
    @Test fun fusoSemCarregarAListaDaOMesmo() {
        val f = listOf(File("src/main/assets/cidades.tsv.gz"), File("app/src/main/assets/cidades.tsv.gz")).first { it.exists() }
        for (fuso in listOf("America/Sao_Paulo", "Europe/Lisbon", "Asia/Tokyo", "America/Manaus")) {
            val a = CidadesOffline.doFuso(lista, fuso); val b = f.inputStream().use { CidadesOffline.doFusoEm(it, fuso) }
            assertEquals(fuso, a?.nome, b?.nome); assertEquals(fuso, a?.lat, b?.lat)
        }
        assertNull(f.inputStream().use { CidadesOffline.doFusoEm(it, "Nada/Nada") })
    }

    /** Caça 02/12/2026: sem pessoal.properties (build publicado) a reserva não fica em 0/0 quando o fuso já deu um ponto. */
    @Test fun reservaDoCeuNaoFicaNoGolfoDaGuine() {
        var pediu = 0
        val build = 0.0 to 0.0
        assertEquals(build, br.paulo.tvlauncher.weather.WeatherConfig.escolher(build, null) { pediu++ })
        assertEquals(1, pediu)
        assertEquals(-23.5 to -46.6, br.paulo.tvlauncher.weather.WeatherConfig.escolher(build, -23.5 to -46.6) { pediu++ })
        assertEquals(10.0 to 20.0, br.paulo.tvlauncher.weather.WeatherConfig.escolher(10.0 to 20.0, -23.5 to -46.6) { pediu++ })
        assertEquals(1, pediu)
    }

    /** 03/12/2026 (vindo do #1189): o APK traz o arquivo DESCOMPRIMIDO (o AGP tira o .gz); texto puro dá a mesma lista. */
    @Test fun textoPuroComoNoApkDaOMesmo() {
        val f = listOf(File("src/main/assets/cidades.tsv.gz"), File("app/src/main/assets/cidades.tsv.gz")).first { it.exists() }
        val puro = java.util.zip.GZIPInputStream(f.inputStream()).use { it.readBytes() }
        val doPuro = CidadesOffline.ler(puro.inputStream())
        assertEquals(lista.size, doPuro.size)
        assertEquals(lista[0].nome, doPuro[0].nome)
        assertEquals("São Paulo", puro.inputStream().use { CidadesOffline.doFusoEm(it, "America/Sao_Paulo") }?.nome)
    }

    @Test fun fusoDaMaiorCidade() {
        assertEquals("São Paulo", CidadesOffline.doFuso(lista, "America/Sao_Paulo")?.nome)
        assertNull(CidadesOffline.doFuso(lista, "Nada/Nada"))
    }

    @Test fun normaliza() {
        assertEquals("ribeirao pires", CidadesOffline.normalizar("  Ribeirão-Pires "))
    }
}
