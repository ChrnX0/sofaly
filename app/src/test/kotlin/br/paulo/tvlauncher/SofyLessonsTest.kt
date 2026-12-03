package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.SofyBus
import br.paulo.tvlauncher.observer.SofyLessons
import br.paulo.tvlauncher.observer.SofyLessons.Lesson
import br.paulo.tvlauncher.observer.SofyRepair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** As lições da caça de defeitos (02/12/2026): cada defeito consertado vira algo que a TV reconhece sozinha. */
class SofyLessonsTest {
    private val pkg = "tv.sofaly.launcher"

    @Test fun instalacaoSemMemoriaDoSistema() {
        // Sala, 01/12: o APK íntegro voltou como "não é APK"; no logcat, mmap do resources.arsc falhou.
        val msg = "INSTALL_PARSE_FAILED_NOT_APK: Failed to parse /data/app/vmdl1234.tmp/base.apk"
        assertEquals(Lesson.INSTALL_SYSTEM_MEMORY, SofyLessons.installCause(1, msg))
        assertEquals(Lesson.INSTALL_SYSTEM_MEMORY, SofyLessons.installCause(1, "Failed to mmap file 'resources.arsc'"))
        assertEquals(SofyRepair.Tool.REBOOT, Lesson.INSTALL_SYSTEM_MEMORY.cure)
    }

    @Test fun outrasCausasDeInstalacao() {
        assertEquals(Lesson.INSTALL_NO_STORAGE, SofyLessons.installCause(6, null))
        assertEquals(Lesson.INSTALL_NO_STORAGE, SofyLessons.installCause(1, "INSTALL_FAILED_INSUFFICIENT_STORAGE"))
        assertEquals(Lesson.INSTALL_SIGNATURE, SofyLessons.installCause(5, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: x"))
        assertEquals(Lesson.INSTALL_OTHER, SofyLessons.installCause(1, "INSTALL_FAILED_ABORTED"))
        assertNull("sucesso não é lição", SofyLessons.installCause(0, null))
        assertNull("esperando o usuário não é lição", SofyLessons.installCause(-1, null))
    }

    @Test fun soOCodigoDoErroFicaGuardado() {
        // A mensagem traz caminho de arquivo; o detalhe guarda só o código.
        assertEquals("INSTALL_PARSE_FAILED_NOT_APK", SofyLessons.installCode("INSTALL_PARSE_FAILED_NOT_APK: Failed to parse /data/app/x/base.apk"))
        assertEquals("", SofyLessons.installCode(null))
    }

    @Test fun saidasQueSaoLicao() {
        assertEquals(Lesson.ANR_NO_FOCUS, SofyLessons.exitCause(6,
            "Input dispatching timed out (Application does not have a focused window)", pkg, pkg))
        assertEquals(Lesson.ANR_OTHER, SofyLessons.exitCause(6, "Broadcast of Intent", pkg, pkg))
        assertEquals(Lesson.PROCESS_START_TIMEOUT, SofyLessons.exitCause(7, "start timeout", "$pkg:player", pkg))
        assertEquals(Lesson.PROCESS_START_TIMEOUT, SofyLessons.exitCause(13, "start timeout", "$pkg:player", pkg))
        assertEquals(Lesson.AUX_KILLED_LOW_MEMORY, SofyLessons.exitCause(3, null, "$pkg:browser", pkg))
        assertNull("o principal fechado por memória já vai às Vitais", SofyLessons.exitCause(3, null, pkg, pkg))
        assertNull("queda comum não é lição", SofyLessons.exitCause(4, "crash", pkg, pkg))
        assertEquals("player", SofyLessons.exitDetail("$pkg:player", pkg))
        assertEquals("main", SofyLessons.exitDetail(pkg, pkg))
    }

    @Test fun apostaDoReinicioEmSombra() {
        // Falhou às 10, a TV reiniciou às 11 e a versão entrou às 12: o reinício resolveu.
        assertEquals(SofyLessons.Verdict.HIT, SofyLessons.judgeInstallCure(10, 11, 12))
        // Entrou sem reiniciar: a aposta errou.
        assertEquals(SofyLessons.Verdict.MISS, SofyLessons.judgeInstallCure(10, 5, 12))
        assertNull("sem falha pendente não confere", SofyLessons.judgeInstallCure(0, 11, 12))
        assertNull("sucesso antes da falha não conta", SofyLessons.judgeInstallCure(10, 5, 9))
    }

    @Test fun livroContaEConfere() {
        var b = SofyLessons.note(SofyLessons.Book(), Lesson.INSTALL_SYSTEM_MEMORY, 100, "INSTALL_PARSE_FAILED_NOT_APK")
        b = SofyLessons.note(b, Lesson.INSTALL_SYSTEM_MEMORY, 200)
        assertEquals(2, b.counts[Lesson.INSTALL_SYSTEM_MEMORY]!!.n)
        assertEquals(100L, b.counts[Lesson.INSTALL_SYSTEM_MEMORY]!!.first)
        assertEquals("detalhe vazio mantém o anterior", "INSTALL_PARSE_FAILED_NOT_APK", b.counts[Lesson.INSTALL_SYSTEM_MEMORY]!!.detail)
        assertEquals("a aposta conta da primeira falha", 100L, b.pendingInstallAt)
        val (b2, v) = SofyLessons.installed(b, bootAt = 150, now = 300)
        assertEquals(SofyLessons.Verdict.HIT, v)
        assertEquals(1, b2.cures[Lesson.INSTALL_SYSTEM_MEMORY]!!.hit)
        assertEquals(0L, b2.pendingInstallAt)
        // Ida e volta pelo JSON.
        assertEquals(b2, SofyLessons.fromJson(SofyLessons.toJson(b2)))
        assertTrue(SofyLessons.report(b2).contains("aposta em sombra reboot (acertos 1"))
    }

    private fun ev(at: Long, kind: String, detail: String) = SofyBus.Event(at, SofyBus.Source.SOFY, kind, ok = true, detail = detail)

    @Test fun contadorDoPinQueVoltaParaTras() {
        // #936: o principal contou 5 e 6; o :browser, com a cópia velha, gravou 1 por cima.
        val voltou = SofyLessons.pinWentBack(listOf(
            ev(1_000, "pin_wrong", "config_pin:5"), ev(2_000, "pin_wrong", "config_pin:6"), ev(3_000, "pin_wrong", "config_pin:1")))
        assertEquals(listOf(SofyLessons.PinBack(3_000, "config_pin", 6, 1)), voltou)
    }

    @Test fun contadorDoPinNormalNaoAcusa() {
        val h = 60 * 60_000L
        val normal = listOf(
            ev(1, "pin_wrong", "config_pin:1"), ev(2, "pin_wrong", "config_pin:2"),
            ev(3, "pin_ok", "config_pin"), ev(4, "pin_wrong", "config_pin:1"),   // acertou no meio: voltar a 1 é certo
            ev(5, "pin_wrong", "player_pin:1"),                                   // outra área conta sozinha
            ev(6, "pin_wrong", "config_pin:2"),
            ev(6 + 25 * h, "pin_wrong", "config_pin:1"))                          // um dia sem errar: esqueceu sozinho
        assertTrue(SofyLessons.pinWentBack(normal).isEmpty())
    }

    /**
     * Revisão de 02/12/2026: errou 3, passou com o PIN da família, errou o 4º. O PinCounter regravava o 3 com rastro
     * ("config_pin:3" duas vezes) e a Sofy acusava o contador voltando; agora o PIN da família não deixa rastro (o
     * PinCounterTest confere o rastro de verdade).
     */
    @Test fun pinDaFamiliaNoMeioNaoAcusa() {
        val certo = (1..4).map { ev(it.toLong(), "pin_wrong", "config_pin:$it") }
        assertTrue(SofyLessons.pinWentBack(certo).isEmpty())
        val antigo = certo.take(3) + ev(3, "pin_wrong", "config_pin:3") + certo.last()
        assertEquals(listOf(SofyLessons.PinBack(3, "config_pin", 3, 3)), SofyLessons.pinWentBack(antigo))
    }

    @Test fun homeGuardaSoOTipoDoDefeito() {
        assertEquals("cortado 1, sobreposto 2", SofyLessons.screenDetail(listOf("SOBREPOSTO", "CORTADO", "SOBREPOSTO")))
    }

    @Test fun painelMudandoSemPin() {
        // #931: "descongelar" pediu o PIN uma vez (403 precisaPin) e depois passou para uma sessão sem PIN.
        val r = SofyLessons.panelRoute("POST", "/api/apps/descongelar")!!
        var (l, acusou) = SofyLessons.panelSaw(emptySet(), r, 403, pinRefused = true, elevated = false, bodyHasPin = false)
        assertTrue(!acusou && r in l)
        acusou = SofyLessons.panelSaw(l, r, 200, pinRefused = false, elevated = false, bodyHasPin = false).second
        assertTrue("passou sem PIN", acusou)
        assertEquals("POST /api/apps", SofyLessons.panelFamily(r))
    }

    @Test fun painelComPinNaoAcusa() {
        val r = SofyLessons.panelRoute("POST", "/api/apps/descongelar")!!
        val l = setOf(r)
        assertTrue("sessão elevada", !SofyLessons.panelSaw(l, r, 200, false, elevated = true, bodyHasPin = false).second)
        assertTrue("PIN no próprio pedido", !SofyLessons.panelSaw(l, r, 200, false, elevated = false, bodyHasPin = true).second)
        assertTrue("rota nunca recusada", !SofyLessons.panelSaw(emptySet(), r, 200, false, false, false).second)
        assertTrue("recusou de novo", !SofyLessons.panelSaw(l, r, 403, true, false, false).second)
        assertNull("ideias dependem do corpo", SofyLessons.panelRoute("POST", "/api/ideias/x"))
        assertNull("cena tem token próprio", SofyLessons.panelRoute("GET", "/cena/abc"))
        // O detalhe nunca leva nome de arquivo do caminho.
        assertEquals("GET /api/arquivos", SofyLessons.panelFamily(SofyLessons.panelRoute("GET", "/api/arquivos/fotos/ferias.jpg")!!))
    }

    @Test fun custoPorQuadroDaHome() {
        // Sala, 01/12: ~7 ms de issue draw por quadro. Rodadas normais oscilam; só acusa subida clara.
        val base = listOf(6_900, 7_100, 7_000, 6_800, 7_200)
        assertTrue("poucas rodadas ainda", !SofyLessons.drawCostRose(base.take(4), 20_000))
        assertTrue("oscilação normal", !SofyLessons.drawCostRose(base, 8_500))
        assertTrue("subiu 3 ms", SofyLessons.drawCostRose(base, 10_000))
        var b = SofyLessons.Book()
        for (u in base) b = SofyLessons.drawRound(b, u).first
        val (b2, detalhe) = SofyLessons.drawRound(b, 10_000)
        assertEquals("issue 10.0 ms (base 7.0)", detalhe)
        assertEquals(6, b2.drawHistory.size)
        assertEquals(b2, SofyLessons.fromJson(SofyLessons.toJson(b2)))
        var cheio = b2
        repeat(20) { cheio = SofyLessons.drawRound(cheio, 7_000).first }
        assertEquals(SofyLessons.DRAW_HISTORY, cheio.drawHistory.size)
    }

    @Test fun siteInfantilQueCarregou() {
        val e = SofyBus.Event(5L, SofyBus.Source.SOFY, "kids_site_loaded", ok = false, detail = "")
        assertEquals(listOf(5L to Lesson.KIDS_SITE_LOADED), SofyLessons.busLessons(listOf(e, ev(6, "pin_ok", "x"))))
        assertNull("o aviso do :browser não abre caso", SofyRepair.fromBus(e))
    }

    @Test fun vpnRecusandoDeNovo() {
        val m = 60_000L
        assertTrue(SofyLessons.vpnStuck("com.b", 0, "com.b", pinned = false, now = 2 * m))
        assertTrue("fixou", !SofyLessons.vpnStuck("com.b", 0, "com.b", pinned = true, now = 2 * m))
        assertTrue("passou para o próximo", !SofyLessons.vpnStuck("com.b", 0, "com.c", pinned = false, now = 2 * m))
        assertTrue("muito depois", !SofyLessons.vpnStuck("com.b", 0, "com.b", pinned = false, now = 11 * m))
        assertTrue("nenhuma", !SofyLessons.vpnStuck("", 0, "", pinned = false, now = m))
    }

    @Test fun homeEngasgando() {
        // #926: a troca de mundo nova levou a HOME de ~3% a ~24% de quadros lentos na Sala.
        val base = listOf(3, 4, 3, 2, 4)
        assertTrue(SofyLessons.jankRose(base, 24))
        assertTrue("ruído comum", !SofyLessons.jankRose(base, 9))
        assertTrue("poucas rodadas", !SofyLessons.jankRose(base.take(3), 40))
        var b = SofyLessons.Book()
        for (p in base) b = SofyLessons.jankRound(b, p).first
        val (b2, d) = SofyLessons.jankRound(b, 24)
        assertEquals("lentos 24% (base 3%)", d)
        assertEquals(b2, SofyLessons.fromJson(SofyLessons.toJson(b2)))
    }

    @Test fun listaQuePulouItens() {
        // #974: uma regra de tipo desconhecido zerava todas; agora só ela é pulada, e a Sofy fica sabendo.
        br.paulo.tvlauncher.observer.StoreSkips.drain()
        br.paulo.tvlauncher.observer.StoreSkips.skipped("sofy_rules", 2)
        br.paulo.tvlauncher.observer.StoreSkips.skipped("sofy_norms")
        br.paulo.tvlauncher.observer.StoreSkips.skipped("vazia", 0)
        assertEquals("sofy_norms 1, sofy_rules 2", SofyLessons.skipsDetail(br.paulo.tvlauncher.observer.StoreSkips.drain()))
        assertTrue("zera depois de ler", br.paulo.tvlauncher.observer.StoreSkips.drain().isEmpty())
    }

    @Test fun licaoNaoAbreCasoDeConserto() {
        // Sombra de verdade: o evento do barramento não vira caso no SofyRepair (nenhuma ferramenta roda).
        val e = SofyBus.Event(1L, SofyBus.Source.SOFY, "lesson_install_system_memory", ok = false, detail = "x")
        assertNull(SofyRepair.fromBus(e))
    }

    @Test fun trocaDeMundoEngasgando() {
        // #926/#966: a Sala media 3-4% de quadros lentos nas trocas; com o #926 foi a 19-23%.
        var b = SofyLessons.Book()
        for (p in listOf(3, 4, 3, 4, 3)) { val (nb, d) = SofyLessons.switchRound(b, p); assertNull(d); b = nb }
        val (b2, d) = SofyLessons.switchRound(b, 21)
        assertEquals("troca lentos 21% (base 3%)", d)
        assertEquals(6, b2.switchHistory.size)
        assertNull("pouco acima não avisa", SofyLessons.switchRound(b, 9).second)
        val volta = SofyLessons.fromJson(SofyLessons.toJson(b2))
        assertEquals(b2.switchHistory, volta.switchHistory)
        assertTrue("a HOME geral não mistura", volta.jankHistory.isEmpty())
    }

    @Test fun quadrosSemDesenhar() {
        // #996: depois de trocar de aba nas Configurações, um quadro pedido a cada vsync sem nada mudar.
        assertEquals("vsync 60/s, desenhos 0", SofyLessons.frameSpin(180, 0, 3_000))
        assertNull("tela animando de verdade", SofyLessons.frameSpin(180, 170, 3_000))
        assertNull("parado de verdade", SofyLessons.frameSpin(2, 0, 3_000))
        assertNull("um foco que anda", SofyLessons.frameSpin(20, 15, 3_000))
        assertNull(SofyLessons.frameSpin(180, 0, 0))
    }

    @Test fun siteFalhandoComInternetViva() {
        // #1003: um serviço que falha sempre, enquanto os outros respondem. Só o domínio curto; a casa vira "lan".
        val f = br.paulo.tvlauncher.observer.HttpFailures
        f.reset()
        assertEquals("met.no", f.key("api.met.no"))
        assertEquals("lan", f.key("192.168.0.5"))
        assertEquals("lan", f.key("nas.local"))
        assertEquals("lan", f.key("plex"))
        repeat(4) { f.failed("api.met.no", 1_000L + it) }
        f.ok("api.themoviedb.org", 2_000L)
        f.failed("api.met.no", 3_000L)
        assertEquals(mapOf("met.no" to 5), f.drain())
        f.failed("api.met.no", 4_000L)
        assertTrue("avisa uma vez por sequência", f.drain().isEmpty())
        // Internet caída: todos falham, ninguém responde, nada é anotado.
        repeat(6) { f.failed("a.example.com", 10_000L + it); f.failed("b.example.org", 10_000L + it) }
        assertTrue(f.drain().isEmpty())
    }

    @Test fun aparelhoDaCasaNaoProvaInternetViva() {
        // Caça 02/12/2026: internet caída, o Home Assistant da LAN respondendo no meio. Não é o met.no que está quebrado.
        val f = br.paulo.tvlauncher.observer.HttpFailures
        f.reset()
        repeat(5) { f.failed("api.met.no", 1_000L + it * 10); f.ok("192.168.1.10", 1_005L + it * 10) }
        assertTrue(f.drain().isEmpty())
        f.ok("homeassistant.local", 2_000L)
        f.failed("api.met.no", 2_001L)
        assertTrue(f.drain().isEmpty())
        // A internet voltou: um site de fora respondeu, a sequência que segue acusa.
        f.ok("api.themoviedb.org", 2_002L)
        f.failed("api.met.no", 2_003L)
        assertEquals(mapOf("met.no" to 7), f.drain())
        f.reset()
    }

    @Test fun sufixoDeDoisNiveisNaoJuntaSites() {
        // Caça 02/12/2026: todo ".com.br" virava "com.br"; o sucesso de um apagava a falha do outro.
        val f = br.paulo.tvlauncher.observer.HttpFailures
        assertEquals("provedor.com.br", f.key("painel.provedor.com.br"))
        assertEquals("globo.com.br", f.key("g1.globo.com.br"))
        assertEquals("bbc.co.uk", f.key("www.bbc.co.uk"))
        assertEquals("abc.net.au", f.key("api.abc.net.au"))
        assertEquals("globo.com", f.key("g1.globo.com"))
        assertEquals("met.no", f.key("api.met.no"))
        assertEquals("youtube.co", f.key("www.youtube.co"))
        assertEquals("com.br", f.key("com.br"))
        f.reset()
        repeat(10) { f.failed("painel.provedor.com.br", 1_000L + it * 10); f.ok("g1.globo.com.br", 1_005L + it * 10) }
        assertEquals(mapOf("provedor.com.br" to 5), f.drain())
        f.reset()
    }

    @Test fun versaoSemAotNaoEnsinaLentidao() {
        // Sala 02/12: os 78%/72% vieram com aot "not_yet", logo depois de instalar.
        assertFalse(SofyLessons.roundCounts("not_yet", 5 * 60_000L))
        assertFalse(SofyLessons.roundCounts("pending_restart", 60_000L))
        assertTrue(SofyLessons.roundCounts("running", 60_000L))
        assertTrue("sem como saber, conta", SofyLessons.roundCounts("unknown", 0L))
        assertTrue("TV sem shell: depois de um dia vale", SofyLessons.roundCounts("not_yet", SofyLessons.FRESH_INSTALL_MS))
    }

    @Test fun tvQueAcabouDeLigarNaoEnsinaLentidao() {
        // Sala 02/12: 24% e 32% de lentos 42 s e 78 s depois do tv_ligou, com o AOT já rodando.
        assertFalse(SofyLessons.roundCounts("running", 3_600_000L, 42_000L))
        assertFalse(SofyLessons.roundCounts("running", 3_600_000L, 527_000L))
        assertTrue(SofyLessons.roundCounts("running", 3_600_000L, SofyLessons.TV_WAKE_QUIET_MS))
        assertTrue("sem registro de ligar, conta", SofyLessons.roundCounts("running", 3_600_000L))
        val h = SofyBus.Source.HOUSE
        val ev = listOf(SofyBus.Event(1_000L, h, "tv_ligou"), SofyBus.Event(5_000L, h, "tv_ligou"),
            SofyBus.Event(6_000L, h, "midia_tocou"), SofyBus.Event(9_000L, SofyBus.Source.DEVICE, "tv_ligou"))
        assertEquals("o último tv_ligou da casa", 3_000L, SofyLessons.sinceTvOn(ev, 8_000L))
        assertEquals(Long.MAX_VALUE, SofyLessons.sinceTvOn(emptyList(), 8_000L))
    }

    @Test fun focavelSemNomeParaOTalkback() {
        assertNull(SofyLessons.unnamedFocus("config", 0))
        assertEquals("config: 3 sem nome", SofyLessons.unnamedFocus("config", 3))
    }

    @Test fun imagensVivasDemais() {
        fun linha(o: String, mb: Int) = br.paulo.tvlauncher.image.ImageTally.Line(o, 3, mb * 1_048_576L, 100, 100)
        assertNull(SofyLessons.imageMemory(listOf(linha("home/Fundos", 60), linha("home/Icones", 40))))
        assertNull(SofyLessons.imageMemory(emptyList()))
        assertEquals("170 MB vivos; maior home/Fundos 110 MB",
            SofyLessons.imageMemory(listOf(linha("home/Icones", 60), linha("home/Fundos", 110))))
    }

    @Test fun descansoPesadoDemais() {
        assertNull(SofyLessons.sleepMemory(279, false))   // fora do protetor o processo pode pesar mais: não é esta lição
        assertNull(SofyLessons.sleepMemory(199, true))
        assertEquals("245 MB no descanso (teto 200)", SofyLessons.sleepMemory(245, true))
    }

    @Test fun eventoQueSoFalha() {
        fun ev(src: SofyBus.Source, kind: String, ok: Boolean, n: Int) = (1..n).map { SofyBus.Event(1_000L + it, src, kind, ok) }
        val d = SofyBus.Source.DEVICE
        // 12 falhas sem sucesso: lição. Com um sucesso no meio: não (a TV falha de verdade só às vezes).
        assertEquals("device.audio_route x12", SofyLessons.alwaysFailing(ev(d, "audio_route", false, 12), 0))
        assertNull(SofyLessons.alwaysFailing(ev(d, "audio_route", false, 12) + ev(d, "audio_route", true, 1), 0))
        assertNull(SofyLessons.alwaysFailing(ev(d, "audio_route", false, 9), 0))
        // As lições da Sofy, as quedas e a rede falham por natureza.
        assertNull(SofyLessons.alwaysFailing(ev(SofyBus.Source.SOFY, "found_slow_home", false, 20) +
            ev(SofyBus.Source.CRASH, "home", false, 20) + ev(SofyBus.Source.NETWORK, "x", false, 20), 0))
        // Fora da janela de 24 h não conta.
        assertNull(SofyLessons.alwaysFailing(ev(d, "audio_route", false, 12), 5_000L))
        // Caça 02/12/2026: tipos que só existem como falha (dez PINs errados = alguém tentando, não marcação errada).
        assertNull(SofyLessons.alwaysFailing(ev(SofyBus.Source.HOUSE, "panel_pin_wrong", false, 10) + ev(d, "key_stuck", false, 10) +
            ev(d, "battery_low", false, 10) + ev(d, "remote_stuck", false, 10) + ev(SofyBus.Source.UPDATE, "google_broke", false, 10) +
            ev(SofyBus.Source.PLUGIN, "disabled", false, 10), 0))
        assertEquals(listOf("device.audio_route" to 12, "house.x" to 10),
            SofyLessons.alwaysFailingKinds(ev(SofyBus.Source.HOUSE, "x", false, 10) + ev(d, "audio_route", false, 12), 0))
    }

    @Test fun todoTipoQueSoFalhaEstaNaLista() {
        // Todo emit(..., "tipo", ok = false) com tipo fixo, fora das fontes que já ficam de fora, é um tipo que só falha:
        // precisa estar em FAILURE_ONLY_KINDS, senão dez dele num dia viram "marcação errada" (caça 02/12/2026).
        val re = Regex("""SofyBus\.Source\.([A-Z_]+),\s*"([a-z0-9_]+)",\s*ok\s*=\s*false""")
        val achados = CodeSource.all().flatMap { f -> re.findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2] } }
            .filter { (src, _) -> SofyBus.Source.valueOf(src) !in SofyLessons.ALWAYS_FAILS_SKIP_SOURCES }
            .map { (src, k) -> "${src.lowercase()}.$k" }.toSet()
        assertTrue("achou os emissores: $achados", "house.panel_pin_wrong" in achados)
        assertEquals(emptySet<String>(), achados - SofyLessons.FAILURE_ONLY_KINDS)
    }

    @Test fun videoEnviadoENuncaTocado() {
        fun e(kind: String, d: String = "", at: Long = 1_000L) = SofyBus.Event(at, SofyBus.Source.HOUSE, kind, true, d)
        val tres = listOf(e("sleep_stage", "videos=2"), e("sleep_stage", "videos=2"), e("sleep_stage", "videos=2"))
        assertEquals("3 descansos com vídeo, 0 tocados", SofyLessons.videoNeverPlayed(tres, 0))
        assertNull(SofyLessons.videoNeverPlayed(tres + e("sleep_video"), 0))          // tocou um: a lista funciona
        assertNull(SofyLessons.videoNeverPlayed(tres.take(2), 0))                     // poucos descansos para concluir
        assertNull(SofyLessons.videoNeverPlayed(List(5) { e("sleep_stage", "videos=0") }, 0))   // sem vídeo na lista, nada a tocar
        assertNull(SofyLessons.videoNeverPlayed(tres, 5_000L))                        // fora da janela
        // Só o vídeo que apareceu conta (caça 02/12/2026): um sleep_video de falha não é "tocou".
        assertEquals("3 descansos com vídeo, 0 tocados",
            SofyLessons.videoNeverPlayed(tres + SofyBus.Event(1_000L, SofyBus.Source.HOUSE, "sleep_video", false), 0))
    }

    @Test fun descansoContaOVideoQuandoOQuadroAparece() {
        // Caça 02/12/2026: o evento saía ao criar a camada (pelo nome do arquivo) e uma vez por vídeo, a cada minuto.
        val src = CodeSource.file("SleepingHome.kt").readText()
        val entrar = src.substringAfter("private fun entrarMidia(").substringBefore("\n    }\n")
        assertFalse("não emite direto ao criar", Regex("""if \(entra\.temVideo\) runCatching \{[^\n]*sleep_video""").containsMatchIn(entrar))
        assertTrue(entrar.contains("aoVideoTocou"))
        assertTrue("uma vez por descanso", entrar.contains("videoContado = true") && src.substringAfter("private fun montarPalco()").substringBefore("\n    }\n").contains("videoContado = false"))
        assertTrue(CodeSource.file("FundoMeu.kt").readText().contains("aoPrimeiroQuadro = { aoVideoTocou?.invoke() }"))
    }

    @Test fun telaFechadaQueFicouNaMemoria() {
        assertNull(SofyLessons.screenLeak(emptyMap()))
        assertNull(SofyLessons.screenLeak(mapOf("PlayerActivity" to 1)))   // uma só pode ser o GC ainda não passou
        assertEquals("PlayerActivity x3, SeriesActivity x2", SofyLessons.screenLeak(mapOf("SeriesActivity" to 2, "PlayerActivity" to 3, "X" to 1)))
    }

    @Test fun discoCaindoRapido() {
        val h = 3_600_000L
        fun d(horas: Double, mb: Long) = (horas * h).toLong() + 20 * h to mb
        val agora = 22 * h
        // Sala 02/12: 465 -> 222 MB em ~1 h.
        assertEquals("243 MB em 60 min (livre 222 MB)", SofyLessons.diskFalling(listOf(d(0.0, 465), d(0.5, 330), d(1.0, 222)), agora))
        assertNull(SofyLessons.diskFalling(listOf(d(0.0, 465), d(1.0, 400)), agora))        // caiu pouco
        assertNull(SofyLessons.diskFalling(listOf(d(0.0, 9000), d(1.0, 8000)), agora))      // caiu, mas sobra espaço
        assertNull(SofyLessons.diskFalling(listOf(d(1.0, 222)), agora))                      // uma medida só
        assertNull(SofyLessons.diskFalling(listOf(d(0.0, 465), d(1.0, 222)), 40 * h))        // fora da janela de 12 h
        assertNull(SofyLessons.diskFalling(listOf(d(0.0, 222), d(1.0, 465)), agora))        // subindo
    }

    @Test fun medidasDoDiscoForaDoBarramento() {
        // Caça 02/12/2026: 48 "disk_free" por dia no barramento de 500 linhas empurravam para fora os eventos de 7 dias.
        // Agora uma lista própria: no máximo uma a cada 30 min, só as 12 h da janela.
        val min = 60_000L
        var l = emptyList<Pair<Long, Long>>()
        for (i in 0 until 20 * 60) l = SofyLessons.diskSample(l, i * min, 5_000L - i)   // uma batida por minuto, 20 h
        assertTrue("só a janela de 12 h: ${l.size}", l.size in 24..25)
        assertTrue(l.zipWithNext().all { (a, b) -> b.first - a.first >= SofyLessons.DISK_SAMPLE_GAP_MS })
        assertTrue(l.all { 19 * 60 * min - it.first <= SofyLessons.DISK_WINDOW_MS })
        assertEquals(l, SofyLessons.diskSamplesOf(SofyLessons.diskSamplesToString(l)))
        assertEquals(listOf(1L to 2L, 5L to 6L), SofyLessons.diskSamplesOf("5:6,lixo,1:2,:3,4:"))
        assertTrue(SofyLessons.diskSamplesOf(null).isEmpty())
        // A queda de verdade continua aparecendo a partir da lista.
        val h = 3_600_000L
        val queda = listOf(465L, 330L, 222L).foldIndexed(emptyList<Pair<Long, Long>>()) { i, acc, mb -> SofyLessons.diskSample(acc, i * h / 2, mb) }
        assertEquals("243 MB em 60 min (livre 222 MB)", SofyLessons.diskFalling(queda, h))
    }

    @Test fun licaoDeEstadoAnotaUmaVezPorCondicao() {
        // Caça 02/12/2026: o autoexame (a cada 6 h e a cada início) anotava a mesma condição de novo a cada passada.
        var b = SofyLessons.Book()
        fun passo(keys: Set<String>?, at: Long, d: String = "x"): Boolean { val (nb, anotou) = SofyLessons.noteState(b, Lesson.IMAGE_MEMORY_HIGH, keys, at, d); b = nb; return anotou }
        assertTrue(passo(setOf(""), 1, "160 MB"))
        assertFalse("ainda a mesma condição", passo(setOf(""), 2, "170 MB"))
        assertFalse(passo(setOf(""), 3))
        assertEquals(1, b.counts[Lesson.IMAGE_MEMORY_HIGH]!!.n)
        assertEquals("160 MB", b.counts[Lesson.IMAGE_MEMORY_HIGH]!!.detail)
        // O processo reiniciou: o livro gravado lembra que já anotou.
        b = SofyLessons.fromJson(SofyLessons.toJson(b))
        assertFalse(passo(setOf(""), 4))
        // A condição acabou e voltou: conta de novo.
        assertFalse(passo(null, 5))
        assertTrue(passo(setOf(""), 6))
        assertEquals(2, b.counts[Lesson.IMAGE_MEMORY_HIGH]!!.n)
        // Com chaves (tipos de evento, telas): só uma chave NOVA conta de novo; uma que saiu não.
        var c = SofyLessons.Book()
        fun ev(keys: Set<String>): Boolean { val (nb, anotou) = SofyLessons.noteState(c, Lesson.EVENT_ALWAYS_FAILS, keys, 1, "d"); c = nb; return anotou }
        assertTrue(ev(setOf("device.a")))
        assertFalse(ev(setOf("device.a")))
        assertTrue(ev(setOf("device.a", "house.b")))
        assertFalse(ev(setOf("house.b")))
        assertEquals(2, c.counts[Lesson.EVENT_ALWAYS_FAILS]!!.n)
        assertEquals(c, SofyLessons.fromJson(SofyLessons.toJson(c)))
        // Um livro gravado antes (sem "active") continua lendo.
        assertTrue(SofyLessons.fromJson(org.json.JSONObject("{\"counts\":{}}")).active.isEmpty())
    }

    @Test fun autoexameUsaALicaoDeEstado() {
        // As lições de estado do autoexame passam por noteState, não por note (que anotava a cada passada).
        val src = CodeSource.file("SofyLessonsTv.kt").readText()
        val scan = src.substringAfter("fun scanStores(").substringBefore("fun noteState(")
        for (l in listOf("IMAGE_MEMORY_HIGH", "EVENT_ALWAYS_FAILS", "SLEEP_VIDEO_NEVER_PLAYED", "DISK_FALLING_FAST", "SCREEN_LEAKED", "SLEEP_MEMORY_HIGH")) {
            assertTrue("$l por noteState", Regex("""noteState\(ctx, SofyLessons\.Lesson\.$l\b""").containsMatchIn(scan))
            assertFalse("$l não por note", Regex("""\bnote\(ctx, SofyLessons\.Lesson\.$l\b""").containsMatchIn(scan))
        }
        assertFalse("disk_free saiu do barramento", CodeSource.all().any { it.readText().contains("\"disk_free\"") })
    }

    @Test fun navegadorAvisaPeloBarramento() {
        val e = listOf(SofyBus.Event(5L, SofyBus.Source.SOFY, "browser_memory_high", false),
            SofyBus.Event(6L, SofyBus.Source.SOFY, "browser_second_screen", false),
            SofyBus.Event(7L, SofyBus.Source.SOFY, "browser_renderer_gone", false))
        assertEquals(listOf(5L to Lesson.BROWSER_MEMORY_HIGH, 6L to Lesson.BROWSER_SECOND_SCREEN, 7L to Lesson.BROWSER_RENDERER_GONE),
            SofyLessons.busLessons(e))
    }

    @Test fun quedaDoRenderizadorViraLicao() {
        // Revisão 02/12/2026: o :browser avisava "browser_renderer_gone" e nada virava lição.
        assertEquals(Lesson.BROWSER_RENDERER_GONE, SofyLessons.BUS_LESSONS["browser_renderer_gone"])
        // Só vale vindo da Sofy: o mesmo nome vindo do aparelho não é lição.
        assertEquals(emptyList<Pair<Long, Lesson>>(),
            SofyLessons.busLessons(listOf(SofyBus.Event(1L, SofyBus.Source.DEVICE, "browser_renderer_gone", false))))
    }
}
