package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.panel.FotosRede
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.SettingsHost
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingIsland
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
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

    /** Segunda 7/12/2026 às 9h: dentro da janela do cartão da semana (domingo 20h até segunda ao meio-dia). */
    private fun segundaDeManha(): Long =
        java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.DECEMBER, 7, 9, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis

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
        val agora = segundaDeManha()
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

    /** Uma TV na segunda 7 de dezembro de 2026, às 9h (a semana ainda vale), com "Sua TV no ano" já montado hoje (cache das prefs). */
    private fun dezembroComAno(ctx: Context): Long {
        val agora = segundaDeManha()
        Extras.definir(ctx, Extras.Chave.RETROSPECTIVA, false)
        Extras.definir(ctx, Extras.Chave.RETROSPECTIVA_ANO, true)
        val ano = org.json.JSONObject().put("em", agora).put("ano", 2026).put("min", 54_000L)
            .put("apps", org.json.JSONArray(listOf("YouTube"))).put("canal", "Canal X").put("minCanal", 6_000L)
        ctx.getSharedPreferences("retrospectiva", Context.MODE_PRIVATE).edit().putString("ano", ano.toString()).commit()
        return agora
    }

    @Test fun suaTvNoAnoSoNoDescansoNaoNaHomeAtiva() {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val agora = dezembroComAno(ctx)
        val titulo = ctx.getString(br.paulo.tvlauncher.resources.R.string.ra_titulo, 2026)
        // Descanso (a TV parada): o cartão do ano entra na fila, como a chave promete ("em dezembro, no descanso").
        val descanso = SleepingIsland.ler(ctx, agora, comMidia = false, idle = true).estado.resumo
        assertTrue("o ano não chegou ao descanso: $descanso", descanso.orEmpty().startsWith(titulo))
        // HOME ativa, player e painel: nada do ano.
        assertNull("a ilha da HOME ativa não mostra o ano", SleepingIsland.resumo(ctx, agora))
        assertNull("player/painel não mostram o ano", SleepingIsland.ler(ctx, agora, comMidia = false).estado.resumo)
        // A Retrospectiva da semana segue a chave dela, também na HOME ativa.
        semanaPronta(ctx, agora)
        val semana = ctx.getString(br.paulo.tvlauncher.resources.R.string.rt_titulo)
        assertTrue(SleepingIsland.resumo(ctx, agora).orEmpty().startsWith(semana))
        assertTrue(SleepingIsland.ler(ctx, agora, comMidia = false, idle = true).estado.resumo.orEmpty().startsWith(semana))
    }

    @Test fun modoVisitaEscondeOResumo() {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val agora = dezembroComAno(ctx)
        semanaPronta(ctx, agora)
        assertTrue(SleepingIsland.resumo(ctx, agora) != null)
        br.paulo.tvlauncher.family.ModoVisita.definir(ctx, true)
        try {
            assertNull("HOME na visita: sem apps da semana nem horas", SleepingIsland.resumo(ctx, agora))
            assertNull(SleepingIsland.resumo(ctx, agora, idle = true))
            assertNull("descanso na visita", SleepingIsland.ler(ctx, agora, comMidia = false, idle = true).estado.resumo)
            Extras.definir(ctx, Extras.Chave.RETROSPECTIVA, false)
            assertNull("nem o ano (apps e canal favorito)", SleepingIsland.ler(ctx, agora, comMidia = false, idle = true).estado.resumo)
        } finally { br.paulo.tvlauncher.family.ModoVisita.definir(ctx, false) }
    }

    @Test fun ilhaDaHomeLeOResumoForaDaTelaEOPoeNaFila() {
        // lerFontesIlha saiu para HomeIslandSignals.kt (refatoração G, 14/12/2026).
        val f = fonte("HomeIslandSignals.kt")
        val ler = f.substringAfter("internal fun MainActivity.lerFontesIlha()").substringBefore("\n}")
        assertTrue("a HOME lê o resumo fora da thread da tela", ler.contains("ilha.resumo = ") && ler.contains("SleepingIsland.resumo(this, agora)"))
        assertFalse("a HOME ativa não pede o cartão do ano", ler.contains("idle = true"))
        // atualizarIlha saiu para HomeIslandUpdate.kt (refatoração G, 08/12/2026).
        val atualizar = fonte("HomeIslandUpdate.kt").substringAfter("internal fun MainActivity.atualizarIlha()").substringBefore("\n}")
        assertTrue(atualizar.contains("resumo = ilha.resumo"))
        assertTrue(fonte("SleepingIsland.kt").contains("resumo = runCatching { resumo(ctx, agora, idle, viewer) }"))
        assertTrue("o descanso pede o ano", fonte("SleepingHome.kt").contains("SleepingIsland.ler(ctx, idle = true)"))
    }

    // ---------------------------------------------------------------- fotos da rede com a home que escurece

    /** A escolha de fotos de outro teste pode ainda estar indo para o disco (a CI de 21/12/2026 falhou em "a pergunta abriu"). */
    @Before fun semEscolhaPendente() = FotosRede.awaitPendingChoice()

    /**
     * A tela de mídia da rede aberta, com a home em "vai escurecendo" ([escurece]) e uma pasta com fotos. A conta não existe
     * de verdade (a cópia das fotos para sozinha): aqui vale a pergunta e o que a tela diz.
     */
    private fun telaDeFotos(escurece: Boolean): Pair<MidiaRedeActivity, FotosRede.Origem> {
        val a = Robolectric.buildActivity(MidiaRedeActivity::class.java).setup().get()
        SettingsHost.setHomeDims(a, escurece)
        assertEquals("o SettingsHost está ligado no teste", escurece, SettingsHost.homeDims(a))
        return a to FotosRede.Origem("conta-1", ContaMidia.WEBDAV, "/Fotos/Praia", "Praia")
    }

    private fun ocioso() = shadowOf(Looper.getMainLooper()).idle()

    /** A vista (dentro de [raiz]) cuja descrição ou texto começa com [inicio]. */
    private fun achar(raiz: View, inicio: String): View? {
        val t = (raiz as? TextView)?.text?.toString() ?: raiz.contentDescription?.toString()
        if (t != null && t.startsWith(inicio)) return raiz
        if (raiz is ViewGroup) for (i in 0 until raiz.childCount) achar(raiz.getChildAt(i), inicio)?.let { return it }
        return null
    }

    @Test fun usarEstasFotosComAHomeQueEscurecePerguntaETrocaParaODescanso() {
        val (a, origem) = telaDeFotos(escurece = true)
        a.okEmFotos(origem, 12); ocioso()
        val d = ShadowDialog.getLatestDialog()
        assertTrue("a pergunta abriu", d != null && d.isShowing)
        val trocar = a.getString(R.string.net_photos_dim_switch, a.getString(R.string.sh_modo_descanso))
        val linha = achar(d.window!!.decorView, trocar)
        assertTrue("a pergunta oferece \"$trocar\"", linha != null)
        linha!!.performClick(); ocioso()
        assertFalse("trocou para o descanso de tela", SettingsHost.homeDims(a))
        assertTrue("a tela diz que as fotos estão em uso", achar(a.window.decorView, a.getString(R.string.rede_fotos_usando)) != null)
    }

    @Test fun usarEstasFotosEManterAHomeQueEscureceDizOndeElasAparecem() {
        val (a, origem) = telaDeFotos(escurece = true)
        a.okEmFotos(origem, 12); ocioso()
        val d = ShadowDialog.getLatestDialog()
        val manter = a.getString(R.string.net_photos_dim_keep, a.getString(R.string.sh_modo_escurecer))
        achar(d.window!!.decorView, manter)!!.performClick(); ocioso()
        assertTrue("o modo ficou", SettingsHost.homeDims(a))
        assertTrue("a tela diz onde as fotos aparecem", achar(a.window.decorView, a.getString(R.string.net_photos_dim_kept)) != null)
        assertTrue(achar(a.window.decorView, a.getString(R.string.rede_fotos_usando)) == null)
    }

    @Test fun usarEstasFotosComODescansoNaoPergunta() {
        val (a, origem) = telaDeFotos(escurece = false)
        val antes = ShadowDialog.getLatestDialog()
        a.okEmFotos(origem, 12); ocioso()
        val d = ShadowDialog.getLatestDialog()
        assertTrue("sem pergunta", d == null || d === antes || !d.isShowing)
        assertTrue(achar(a.window.decorView, a.getString(R.string.rede_fotos_usando)) != null)
    }

    @Test fun textosDaPerguntaDasFotosEmTodasAsLinguas() {
        for (k in listOf("net_photos_dim_title", "net_photos_dim_text", "net_photos_dim_switch", "net_photos_dim_keep", "net_photos_dim_kept"))
            for ((pasta, t) in emTodas(k)) assertTrue("$pasta sem $k", t.isNotBlank())
    }

    // ---------------------------------------------------------------- watts e tarifa na TV

    @Test fun faixasDaEnergiaSaoAsDoAdb() {
        assertTrue(Extras.energyWattsOk(0) && Extras.energyWattsOk(2000))
        assertFalse(Extras.energyWattsOk(-1) || Extras.energyWattsOk(2001))
        assertTrue(Extras.energyCentsOk(0) && Extras.energyCentsOk(144_400) && Extras.energyCentsOk(250_000) && Extras.energyCentsOk(10_000_000))
        assertFalse(Extras.energyCentsOk(-1) || Extras.energyCentsOk(10_000_001))
        val adb = fonte("DiagnosticsCommands.kt").substringAfter("\"energy\" ->").substringBefore("\n        }")
        assertTrue(adb.contains("Extras.energyWattsOk(w)") && adb.contains("Extras.energyCentsOk(c)"))
    }

    @Test fun abaTelaEEnergiaGravaWattsETarifaAoLadoDaRetrospectiva() {
        val extras = fonte("ConfigExtrasRows.kt").substringAfter("internal fun ConfigLauncherActivity.extrasDaAba(").substringBefore("\n}\n")
        assertTrue(extras.contains("if (k == Extras.Chave.RETROSPECTIVA) linhasEnergia(c)"))
        val linhas = fonte("ConfigPowerTab.kt").substringAfter("internal fun ConfigLauncherActivity.linhasEnergia(").substringBefore("\n}")
        assertTrue(linhas.contains("Extras.KEY_ENERGY_WATTS") && linhas.contains("Extras.KEY_ENERGY_CENTS_KWH"))
        assertTrue(linhas.contains("Extras.energyWattsOk") && linhas.contains("Extras.energyCentsOk"))
        for (k in listOf("energy_watts", "energy_watts_det", "energy_price", "energy_price_det", "energy_not_set", "energy_range"))
            for ((pasta, t) in emTodas(k)) assertTrue("$pasta sem $k", t.isNotBlank())
    }

    @Test fun tarifaEmJaponesEhEmCentesimos() {
        // O número é sempre em centésimos da moeda (a TV divide por 100, ConfigPowerTab.linhasEnergia e Retrospectiva).
        val ja = emTodas("energy_price_det").getValue("values-ja")
        assertFalse("“menor unidade” do iene é o próprio iene: $ja", ja.contains("最小通貨単位"))
        assertTrue("diz centésimos (銭) e que 100 = 1 iene: $ja", ja.contains("銭") && ja.contains("100"))
    }

    @Test fun energiaComWattsEntraNoCartaoDaSemana() {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val agora = segundaDeManha()
        semanaPronta(ctx, agora)
        assertFalse(Retrospectiva.cartao(ctx, agora)!!.third.contains("kWh"))
        Extras.definirNumero(ctx, Extras.KEY_ENERGY_WATTS, 120)
        assertTrue(Retrospectiva.cartao(ctx, agora)!!.third.contains("kWh"))
    }
}
