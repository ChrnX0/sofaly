package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.FontesMidia
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.settings.AjudaQr
import br.paulo.tvlauncher.settings.Manual
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Versão da Play enxuta, segunda caçada (03/12/2026): portas que ainda levavam a poderes que a [PlayPolicy] tira
 * (TV ao vivo e listas M3U, emprestar o shell, congelar apps). Cada porta consulta a regra; fora da Play nada muda.
 */
class PlayGates2Test {
    private fun fonte(nome: String) = CodeSource.file(nome).readText()
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** Os textos de [chave] em todas as línguas do app (menos o klingon): pasta -> texto. */
    private fun emTodas(chave: String): Map<String, String> =
        res.listFiles { d -> d.isDirectory && d.name.startsWith("values") && d.name != "values-b+tlh" && File(d, "strings.xml").isFile }!!
            .associate { d ->
                // + o corpo da Ajuda, que mora em assets/help/<pasta>.xml (HelpText, 04/12/2026)
                d.name to (d.listFiles { a -> a.name.endsWith(".xml") }!!.toList() + File(res.parentFile, "assets/help/${d.name}.xml")).filter { it.isFile }.firstNotNullOfOrNull { a ->
                    Regex("""<string name="${Regex.escape(chave)}">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(a.readText())?.groupValues?.get(1)
                }.orEmpty()
            }

    // ---------------------------------------------------------------- 1. atalhos de voz Filmes e Séries

    @Test fun atalhosDeVozDeFilmesESeriesSaemDaPlay() {
        val m = File("src/play/AndroidManifest.xml").readText()
        // Play completa (07/12/2026): os atalhos de voz ficam na Play, atrás da regra (listas só depois dos termos).
        for (a in listOf(".VozFilmes", ".VozSeries"))
            assertFalse(a, Regex("""<activity-alias android:name="${Regex.escape(a)}"\s+tools:node="remove"""").containsMatchIn(m))
        val voz = fonte("AtalhoVozActivity.kt")
        assertTrue(voz.contains("PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY)"))
        assertTrue(voz.contains("AtalhosVoz.Destino.FILMES -> if (temCatalogo())"))
        assertTrue(voz.contains("AtalhosVoz.Destino.SERIES -> if (temCatalogo())"))
    }

    // ---------------------------------------------------------------- 2. catálogo vazio sem "Adicionar lista"

    @Test fun permissoesDeEmprestimoEMigracaoSaemSoNaPlay() {
        val play = File("src/play/AndroidManifest.xml").readText()
        val main = File("src/main/AndroidManifest.xml").readText()
        for (p in listOf("moe.shizuku.manager.permission.API_V23", "com.rosan.dhizuku.permission.API", "tv.sofaly.permission.MIGRATION")) {
            assertTrue(p, Regex("""<uses-permission android:name="${Regex.escape(p)}" tools:node="remove"""").containsMatchIn(play))
            assertTrue("o build normal mantém $p", main.contains("android:name=\"$p\""))
        }
    }

    @Test fun acessoATodosOsArquivosFicaNaPlayDeclarado() {
        val play = File("src/play/AndroidManifest.xml").readText()
        val main = File("src/main/AndroidManifest.xml").readText()
        assertTrue(main.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
        assertFalse(Regex("""<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"\s+tools:node="remove"""").containsMatchIn(play))
    }

    @Test fun chaveDoShellPeloClaudeSomeNaPlay() {
        // Na Play a ferramenta executar_shell não existe: a linha das Configurações seria uma chave que não liga nada.
        assertFalse(PlayPolicy.mcpToolAllowed("executar_shell", play = true))
        val f = fonte("ConfigRemoteTab.kt")
        val gate = f.indexOf("if (PlayPolicy.mcpToolAllowed(\"executar_shell\", BuildConfig.PLAY))")
        assertTrue(gate >= 0)
        assertTrue("a linha fica dentro do gate", gate < f.indexOf("R.string.cl_shell_claude)"))
    }

    @Test fun catalogoVazioNaPlayNaoMandaAdicionarLista() {
        val f = fonte("CatalogEmptyState.kt")
        val corpo = f.substringAfter("fun vazioDoCatalogo(").substringBefore("\n}")
        val gate = corpo.indexOf("if (!PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY))")
        assertTrue(gate >= 0)
        assertTrue("a Play volta antes do botão", gate < corpo.indexOf("vod_adicionar_lista"))
        assertTrue(corpo.contains("R.string.vod_vazio_texto_play"))
        for ((pasta, t) in emTodas("vod_vazio_texto_play")) assertTrue("$pasta sem vod_vazio_texto_play", t.isNotBlank())
        val en = emTodas("vod_vazio_texto_play")["values"]!!
        assertFalse(en.contains("list", ignoreCase = true) || en.contains("Settings"))
    }

    // ---------------------------------------------------------------- 3. link da Rede: sem lista M3U na Play

    @Test fun linkDaRedeNaPlayNaoViraListaM3u() {
        assertTrue(FontesMidia.listasPermitidas(play = true))    // Play completa (07/12/2026): listas só depois dos termos
        assertTrue(FontesMidia.listasPermitidas(play = false))   // Sala e site: como sempre
        // A detecção continua a mesma; quem decide é a regra (o formulário recusa e o listarLink não abre a lista).
        val lista = "#EXTM3U\n#EXTINF:-1,Canal 1\nhttp://x/1.ts\n#EXTINF:-1,Canal 2\nhttp://x/2.ts\n"
        assertTrue(FontesMidia.ehListaDeEntradas(lista))
        val f = fonte("FontesMidia.kt")
        val listar = f.substringAfter("fun listarLink(").substringBefore("\n    }")
        assertTrue(listar.indexOf("if (!listasPermitidas(play)) return sozinho") in 0 until listar.indexOf("baixarTexto("))
        val form = fonte("NetworkMediaAccounts.kt").substringAfter("fun MidiaRedeActivity.formularioLink()").substringBefore("\n}")
        assertTrue(form.contains("FontesMidia.listasPermitidas(BuildConfig.PLAY)"))
        assertTrue(form.contains("if (lista && !listas)"))
        assertTrue(form.contains("R.string.rede_link_explica_play"))
        assertTrue(fonte("MidiaRedeActivity.kt").contains("R.string.rede_sub_link_play"))
        for (k in listOf("rede_sub_link_play", "rede_link_explica_play", "rede_link_lista_play"))
            for ((pasta, t) in emTodas(k)) assertTrue("$pasta sem $k", t.isNotBlank())
        for (k in listOf("rede_sub_link_play", "rede_link_explica_play"))
            for ((pasta, t) in emTodas(k)) assertFalse("$pasta/$k oferece lista M3U", t.contains("M3U"))
    }

    // ---------------------------------------------------------------- 4. controle parental: canais e categorias

    @Test fun parentalSoEscolheCanaisComContasDeTv() {
        val f = fonte("ConfigParentalTab.kt")
        assertTrue(f.contains("val temCanais = PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY)"))
        assertTrue(f.contains("if (temCanais) c.addView(linhaCelular(getString(R.string.cl_escolher_bloqueados)"))
        assertTrue(f.contains("if (temCanais && !r.vazio)"))
        assertTrue(f.contains("if (temCanais) c.addView(linhaCelular(getString(R.string.cfg_infantil_escolher)"))
    }

    // ---------------------------------------------------------------- 5. ajuda: sem o assunto "tv" na Play

    @Test fun ajudaDaPlaySemTvAoVivo() {
        assertEquals(Manual.TOPICOS, Manual.topicos(play = false))   // fora da Play: os de sempre, na mesma ordem
        val play = Manual.topicos(play = true)
        assertTrue("tv" in play)                                     // Play completa (07/12/2026): TV ao vivo existe
        assertEquals(Manual.TOPICOS, play)
        assertEquals("tv", AjudaQr.topicoDaAba(1, play = false))
        assertEquals("tv", AjudaQr.topicoDaAba(1, play = true))
        assertTrue(AjudaQr.topicoDaAba(1, play = true) in play)
        for (i in 0 until 9) AjudaQr.topicoDaAba(i, play = true)?.let { assertTrue("aba $i: $it", it in play) }
        assertEquals(0, Manual.vizinho(play.size - 1, 1, play.size))
        assertEquals(play.size - 1, Manual.vizinho(0, -1, play.size))
        // Todas as telas usam a lista desta versão (o índice da Intent é o dela).
        assertTrue(fonte("AjudaActivity.kt").contains("Manual.topicos(BuildConfig.PLAY)"))
        assertTrue(fonte("BuscaActivity.kt").contains("Manual.topicos(BuildConfig.PLAY).mapIndexed"))
        assertTrue(fonte("ConfigSystemTab.kt").contains("Manual.topicos(BuildConfig.PLAY).forEachIndexed"))
        val cfg = fonte("ConfigLauncherActivity.kt")
        assertTrue(cfg.contains("AjudaQr.topicoDaAba(i, BuildConfig.PLAY)"))
        assertTrue(cfg.contains("Manual.topicos(BuildConfig.PLAY).indexOf(id)"))
        for (f in listOf("AjudaActivity.kt", "BuscaActivity.kt", "ConfigSystemTab.kt", "ConfigLauncherActivity.kt"))
            assertFalse("$f ainda usa Manual.TOPICOS", fonte(f).contains("Manual.TOPICOS"))
        // Play completa (07/12/2026): a Play tem o player de listas Xtream/M3U da pessoa (LIVE_TV_LISTS), então a ajuda
        // de filmes, serviços, família e voz na Play diz o mesmo que a de sempre, em todas as línguas.
        assertEquals("aj_filmes_texto_play", Manual.recurso("filmes", Manual.Parte.TEXTO, play = true))
        for (id in listOf("filmes", "servicos", "familia", "voz")) {
            val normal = emTodas("aj_${id}_texto")
            for ((pasta, t) in emTodas("aj_${id}_texto_play")) {
                assertTrue("$pasta sem aj_${id}_texto_play", t.isNotBlank())
                assertEquals("$pasta: aj_${id}_texto_play difere do texto de sempre", normal[pasta], t)
            }
        }
        assertTrue("filmes na Play cita a conta IPTV", emTodas("aj_filmes_texto_play")["values"]!!.contains("IPTV"))
    }

    // ---------------------------------------------------------------- 6. explicação da aba Conta

    @Test fun abaContaNaPlaySemIptv() {
        assertTrue(fonte("ConfigLauncherActivity.kt").contains("R.string.cl_aba_conta_det else R.string.cl_aba_conta_det_play"))
        for ((pasta, t) in emTodas("cl_aba_conta_det_play")) {
            assertTrue("$pasta sem cl_aba_conta_det_play", t.isNotBlank())
            assertFalse("$pasta: cl_aba_conta_det_play cita IPTV", t.contains("IPTV"))
        }
    }

    // ---------------------------------------------------------------- 7. canal vindo de outra TV

    @Test fun canalDeOutraTvRecusadoNaPlay() {
        val canal = JuntoRegras.chave(JuntoRegras.Tipo.CANAL, null, nome = "Globo HD")
        assertEquals(JuntoRegras.Tipo.CANAL, JuntoRegras.tipoDaChave(canal))
        assertTrue(JuntoRegras.chaveNestaVersao(canal, play = true))   // Play completa (07/12/2026): canal existe lá
        assertTrue(JuntoRegras.chaveNestaVersao(canal, play = false))
        for (outra in listOf("tmdb:filme:603", "tmdb:serie:1399:s1e3", "arquivo:ferias.mp4"))
            assertTrue(outra, JuntoRegras.chaveNestaVersao(outra, play = true))
        val gate = "JuntoRegras.chaveNestaVersao(c.chave, BuildConfig.PLAY)"
        assertTrue(fonte("ContinuarOutraTv.kt").contains(gate))
        val junto = fonte("SessaoJunto.kt")
        assertTrue(junto.substringAfter("fun receberConvite(").substringBefore("\n    }").contains(gate))
        assertTrue(junto.substringAfter("fun doRelay(").substringBefore("\n    }").contains(gate))
    }

    // ---------------------------------------------------------------- 8. emprestar shell e dono

    @Test fun emprestimoSoComLendPowers() {
        val corpo = fonte("ConfigParentalTab.kt").substringAfter("fun ConfigLauncherActivity.emprestimoShell(").substringBefore("\n}")
        val gate = corpo.indexOf("if (!PlayPolicy.allowed(PlayPolicy.Power.LEND_POWERS, BuildConfig.PLAY)) return")
        assertTrue(gate >= 0)
        assertTrue("a regra vem antes da primeira linha", gate < corpo.indexOf("secao(c, getString(R.string.emp_secao))"))
    }

    // ---------------------------------------------------------------- 9. congelar sob demanda e "congelar de novo"

    @Test fun congelarSobDemandaNaPlaySoComoDono() {
        // Play completa (08/12/2026): congelar volta só como Device Owner (setApplicationHidden); o shell segue barrado.
        assertFalse(OnDemandTv.available(play = true, owner = false))
        assertTrue(OnDemandTv.available(play = true, owner = true))
        assertTrue(OnDemandTv.available(play = false, owner = false))
        assertFalse(PlayPolicy.allowed(PlayPolicy.Power.FREEZE_APPS, play = true))
        assertTrue(fonte("Congelar.kt").contains("if (congelar && !PlayPolicy.allowed(PlayPolicy.Power.FREEZE_APPS, BuildConfig.PLAY)) return false"))
        val od = fonte("OnDemandTv.kt").substringAfter("fun mark(").substringBefore("\n    }")
        assertTrue(od.contains("if (!available()) return"))
        assertTrue("a regra vem antes de congelar", od.indexOf("if (!available()) return") < od.indexOf("TvOwner.hide("))
        assertTrue(fonte("AppProfileTv.kt").contains("?.takeIf { OnDemandTv.available() }?.let { tip ->"))
        val home = fonte("HomeAppFreeze.kt")
        assertTrue(home.contains("getString(R.string.aa_unfreeze_refreeze).takeIf { podeCongelar() }"))
        val recongelar = home.substringAfter("fun MainActivity.recongelarPendentes()").substringBefore("\n}")
        assertTrue(recongelar.indexOf("if (!podeCongelar())") in 0 until recongelar.indexOf("PainelApps.ocultar("))
        assertTrue(fonte("HomeCrossApps.kt").contains("OnDemandTv.available() && OnDemandTv.eligible(this, pacote) -> opcoes += Opcao(getString(R.string.home_sob_demanda))"))
        assertTrue(fonte("JogosActions.kt").contains("!OnDemandTv.available() || !OnDemandTv.eligible("))
    }
}
