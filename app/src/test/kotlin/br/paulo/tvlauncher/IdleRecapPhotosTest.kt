package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingIsland
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Caça de 03/12/2026 (descanso e home parada):
 *  - a Retrospectiva da semana e "Sua TV no ano" só eram desenhadas na faixa do Clássico; com o jeito padrão (ilha) e a
 *    home que escurece nada aparecia. Agora entram na fila da Ilha (descanso e HOME);
 *  - "Usar estas fotos" (pasta da rede) dizia que as fotos estavam em uso com a home que só escurece, que não as mostra;
 *  - os watts e a tarifa da energia da Retrospectiva só se gravavam pelo adb.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class IdleRecapPhotosTest {
    private fun fonte(nome: String) = CodeSource.file(nome).readText()
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** Os textos de [chave] em todas as línguas do app (menos o klingon): pasta -> texto. */
    private fun emTodas(chave: String): Map<String, String> =
        res.listFiles { d -> d.isDirectory && d.name.startsWith("values") && d.name != "values-b+tlh" && File(d, "strings.xml").isFile }!!
            .associate { d ->
                d.name to d.listFiles { a -> a.name.endsWith(".xml") }!!.firstNotNullOfOrNull { a ->
                    Regex("""<string name="${Regex.escape(chave)}">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(a.readText())?.groupValues?.get(1)
                }.orEmpty()
            }

    private fun semanaPronta(ctx: Context, agora: Long) {
        Extras.definir(ctx, Extras.Chave.RETROSPECTIVA, true)
        val r = Retrospectiva.Resumo(agora - 7 * 86_400_000L, agora - 3_600_000L, 600,
            listOf(Retrospectiva.App("YouTube", 300)), null, 0, 0)
        ctx.getSharedPreferences("retrospectiva", Context.MODE_PRIVATE).edit()
            .putString("ultima", Retrospectiva.paraJson(r).toString()).commit()
    }

    // ---------------------------------------------------------------- Retrospectiva na Ilha

    @Test fun retrospectivaDaSemanaEntraNaFilaDaIlhaDoDescanso() {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val agora = System.currentTimeMillis()
        semanaPronta(ctx, agora)
        val fila = BarraIlha.fila(SleepingIsland.ler(ctx, agora, comMidia = false).estado)
        val titulo = ctx.getString(br.paulo.tvlauncher.resources.R.string.rt_titulo)
        assertTrue("a retrospectiva não chegou à ilha: $fila", fila.any { it.texto.startsWith(titulo) })
    }

    @Test fun resumoEhOPenultimoDaFilaENaoTomaLugar() {
        val so = BarraIlha.fila(BarraIlha.Estado(resumo = "Sua semana · 10 h de TV"))
        assertEquals(listOf(BarraIlha.Tipo.RESUMO), so.map { it.tipo })
        assertEquals(BarraIlha.Ponto.CALMO, BarraIlha.ponto(so))
        assertEquals("Sua semana" to "10 h de TV", BarraIlha.tituloEDetalhe(so.single().texto))
        val cheia = BarraIlha.fila(BarraIlha.Estado(timer = "5:00", recado = "Recado", contagem = "Natal · 22 dias", resumo = "Sua semana · 10 h"))
        assertFalse(cheia.any { it.tipo == BarraIlha.Tipo.RESUMO })
        val comAmanha = BarraIlha.fila(BarraIlha.Estado(resumo = "Sua semana · 10 h", amanha = "Amanhã · 24°"))
        assertEquals(listOf(BarraIlha.Tipo.RESUMO, BarraIlha.Tipo.AMANHA), comAmanha.map { it.tipo })
    }

    @Test fun linhaDoResumoJuntaAsPartesSemBuracos() {
        assertEquals("Sua semana · 10 h de TV · Internet: 3 GB", BarraIlha.linhaResumo(Triple("Sua semana", "10 h de TV", "Internet: 3 GB")))
        assertEquals("Sua TV em 2026 · 900 h de TV", BarraIlha.linhaResumo(Triple("Sua TV em 2026", "900 h de TV", " ")))
        assertNull(BarraIlha.linhaResumo(null))
        assertNull(BarraIlha.linhaResumo(Triple(" ", "", "")))
    }

    @Test fun ilhaDaHomeLeOResumoForaDaTelaEOPoeNaFila() {
        val f = fonte("HomeIsland.kt")
        val ler = f.substringAfter("internal fun MainActivity.lerFontesIlha()").substringBefore("\n}")
        assertTrue("a HOME lê o resumo fora da thread da tela", ler.contains("ilhaResumo = ") && ler.contains("SleepingIsland.resumo(this"))
        val atualizar = f.substringAfter("internal fun MainActivity.atualizarIlha()").substringBefore("\n}")
        assertTrue(atualizar.contains("resumo = ilhaResumo"))
        assertTrue(fonte("SleepingIsland.kt").contains("resumo = runCatching { resumo(ctx, agora) }"))
    }

    // ---------------------------------------------------------------- fotos da rede com a home que escurece

    @Test fun usarEstasFotosComAHomeQueEscureceOfereceTrocar() {
        val f = fonte("MidiaRedeActivity.kt")
        val corpo = f.substringAfter("private fun alternarFotos(").substringBefore("\n    }\n")
        assertTrue("pergunta quando a home só escurece", corpo.contains("SettingsHost.homeDims(this)"))
        val pergunta = f.substringAfter("private fun perguntarModoDasFotos(").substringBefore("\n    }\n")
        assertTrue(pergunta.contains("SettingsHost.setHomeDims(this, false)"))
        assertTrue(pergunta.contains("R.string.net_photos_dim_kept"))
        for (k in listOf("net_photos_dim_title", "net_photos_dim_text", "net_photos_dim_switch", "net_photos_dim_keep", "net_photos_dim_kept"))
            for ((pasta, t) in emTodas(k)) assertTrue("$pasta sem $k", t.isNotBlank())
    }

    // ---------------------------------------------------------------- watts e tarifa na TV

    @Test fun faixasDaEnergiaSaoAsDoAdb() {
        assertTrue(Extras.energyWattsOk(0) && Extras.energyWattsOk(2000))
        assertFalse(Extras.energyWattsOk(-1) || Extras.energyWattsOk(2001))
        assertTrue(Extras.energyCentsOk(0) && Extras.energyCentsOk(100_000))
        assertFalse(Extras.energyCentsOk(-1) || Extras.energyCentsOk(100_001))
        val adb = fonte("ComandosExtras.kt").substringAfter("\"energy\" ->").substringBefore("\n        }")
        assertTrue(adb.contains("Extras.energyWattsOk(w)") && adb.contains("Extras.energyCentsOk(c)"))
    }

    @Test fun abaTelaEEnergiaGravaWattsETarifaAoLadoDaRetrospectiva() {
        val extras = fonte("ConfigLauncherActivity.kt").substringAfter("internal fun extrasDaAba(").substringBefore("\n    }\n")
        assertTrue(extras.contains("if (k == Extras.Chave.RETROSPECTIVA) linhasEnergia(c)"))
        val linhas = fonte("ConfigPowerTab.kt").substringAfter("internal fun ConfigLauncherActivity.linhasEnergia(").substringBefore("\n}")
        assertTrue(linhas.contains("Extras.KEY_ENERGY_WATTS") && linhas.contains("Extras.KEY_ENERGY_CENTS_KWH"))
        assertTrue(linhas.contains("Extras.energyWattsOk") && linhas.contains("Extras.energyCentsOk"))
        for (k in listOf("energy_watts", "energy_watts_det", "energy_price", "energy_price_det", "energy_not_set", "energy_range"))
            for ((pasta, t) in emTodas(k)) assertTrue("$pasta sem $k", t.isNotBlank())
    }

    @Test fun energiaComWattsEntraNoCartaoDaSemana() {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val agora = System.currentTimeMillis()
        semanaPronta(ctx, agora)
        assertFalse(Retrospectiva.cartao(ctx, agora)!!.third.contains("kWh"))
        Extras.definirNumero(ctx, Extras.KEY_ENERGY_WATTS, 120)
        assertTrue(Retrospectiva.cartao(ctx, agora)!!.third.contains("kWh"))
    }
}
