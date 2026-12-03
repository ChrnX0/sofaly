package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Xtream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checklist de TV ao vivo/IPTV (03/12/2026), os endereços que o Xtream monta e as datas do painel. Sem rede, sem TV.
 *  - usuário e senha com &, #, espaço ou % entram codificados: nunca viram parâmetro novo nem cortam o endereço;
 *  - o endereço que montamos volta igual pelo `contaDaLista` (ida e volta);
 *  - data do painel: segundos, milissegundos e "validade infinita" (o caso do "venceu há 20 mil dias").
 */
class XtreamEnderecosTest {
    private val estranha = Xtream.Conta("http://p.invalid:8080", "bia&co", "s#n ha%=1")

    @Test fun credenciaisEstranhasNaoViramParametroNovo() {
        val u = Xtream.urlApi(estranha, "get_live_streams")
        assertEquals("http://p.invalid:8080/player_api.php?username=bia%26co&password=s%23n+ha%25%3D1&action=get_live_streams", u)
        assertEquals("só 3 parâmetros", 3, u.substringAfter('?').split('&').size)
        assertFalse(u.contains('#') || u.contains(' '))
    }

    @Test fun loginSemAcaoNaoTemAction() {
        assertFalse(Xtream.urlApi(estranha).contains("action="))
    }

    @Test fun guiaCurtoLevaOCanalEOLimite() {
        val u = Xtream.urlGuiaCurto(estranha, "12 3", 6)
        assertTrue(u, u.endsWith("&action=get_short_epg&stream_id=12+3&limit=6"))
    }

    @Test fun guiaXmltvEOCanalCodificam() {
        assertEquals("http://p.invalid:8080/xmltv.php?username=bia%26co&password=s%23n+ha%25%3D1", Xtream.urlGuiaXmltv(estranha))
        assertEquals("http://p.invalid:8080/live/bia%26co/s%23n+ha%25%3D1/77.ts", Xtream.urlCanal(estranha, "77"))
        assertTrue("só m3u8 vira HLS; qualquer outro valor cai no ts", Xtream.urlCanal(estranha, "77", "m3u8").endsWith("/77.m3u8"))
        assertTrue(Xtream.urlCanal(estranha, "77", "mkv").endsWith("/77.ts"))
    }

    @Test fun oEnderecoDoPainelVoltaIgualPeloContaDaLista() {
        val link = "${estranha.servidor}/get.php?username=bia%26co&password=s%23n+ha%25%3D1&type=m3u_plus"
        assertEquals(estranha, Xtream.contaDaLista(link))
        assertNull("sem /get.php não é painel", Xtream.contaDaLista("http://p.invalid/lista.m3u?username=a&password=b"))
    }

    @Test fun dataDoPainelEmSegundosMilissegundosEInfinita() {
        assertNull(Xtream.segundosDeData(0))
        assertNull(Xtream.segundosDeData(-5))
        assertEquals(1_735_689_600L, Xtream.segundosDeData(1_735_689_600L))
        assertEquals("milissegundos viram segundos", 1_735_689_600L, Xtream.segundosDeData(1_735_689_600_000L))
        assertNull("validade infinita (número gigante, acima do ano 5000)", Xtream.segundosDeData(99_999_999_999_999L))
        assertNull(Xtream.segundosDeData(Long.MAX_VALUE))
    }
}
