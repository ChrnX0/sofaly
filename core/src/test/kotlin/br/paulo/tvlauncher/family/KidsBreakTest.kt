package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.family.KidsBreak.Evento
import br.paulo.tvlauncher.family.KidsBreak.Fase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pausa no modo infantil (01/12/2026): usar X min seguidos, descansar Y (KidsBreak). */
class KidsBreakTest {
    private val MIN = 60_000L

    /** Roda [n] tiques de 1 min com a mesma situação; devolve o estado final e os eventos que aconteceram. */
    private fun minutos(e0: KidsBreak.Estado, n: Int, acesa: Boolean = true, usando: Boolean = true, x: Int = 30, y: Int = 10):
            Pair<KidsBreak.Estado, List<Evento>> {
        var e = e0
        val eventos = mutableListOf<Evento>()
        repeat(n) {
            val p = KidsBreak.tique(e, MIN, acesa, usando, x, y)
            e = p.estado
            if (p.evento != Evento.NADA) eventos += p.evento
        }
        return e to eventos
    }

    @Test fun usaAvisaDescansaELibera() {
        // 27 min de uso: ainda nada.
        val (a, ev1) = minutos(KidsBreak.INICIO, 27)
        assertEquals(Fase.USANDO, a.fase); assertTrue(ev1.isEmpty())
        // 28º min: faltam 2 -> avisa uma vez só.
        val (b, ev2) = minutos(a, 1)
        assertEquals(listOf(Evento.AVISAR), ev2); assertEquals(Fase.AVISADO, b.fase)
        val (c, ev3) = minutos(b, 1)
        assertTrue(ev3.isEmpty())
        // 30º min: pausa de 10 min.
        val (d, ev4) = minutos(c, 1)
        assertEquals(listOf(Evento.DESCANSAR), ev4)
        assertTrue(KidsBreak.descansando(d)); assertEquals(10, KidsBreak.minutosDescanso(d))
        // Descansando, a tela acesa e o app "na frente" não mudam nada; 9 min depois ainda falta 1.
        val (e, ev5) = minutos(d, 9)
        assertTrue(ev5.isEmpty()); assertEquals(1, KidsBreak.minutosDescanso(e))
        // 10º min: libera e a conta recomeça do zero.
        val (f, ev6) = minutos(e, 1)
        assertEquals(listOf(Evento.LIBERAR), ev6); assertEquals(KidsBreak.INICIO, f)
    }

    @Test fun desligadaNaoFazNada() {
        val (e, ev) = minutos(KidsBreak.INICIO, 120, x = 0)
        assertEquals(KidsBreak.INICIO, e); assertTrue(ev.isEmpty())
        // Desligar no meio do descanso volta ao início (sem prender a criança).
        val descansando = KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 5 * MIN)
        assertEquals(KidsBreak.INICIO, KidsBreak.tique(descansando, MIN, true, true, 0, 10).estado)
    }

    @Test fun homeEAppsLiberadosNaoContamNemZeram() {
        val (a, _) = minutos(KidsBreak.INICIO, 20)
        val (b, ev) = minutos(a, 60, usando = false)   // 1 h na HOME, tela acesa
        assertTrue(ev.isEmpty()); assertEquals(20 * MIN, b.usoMs)
        val (_, ev2) = minutos(b, 10)
        assertEquals(listOf(Evento.AVISAR, Evento.DESCANSAR), ev2)
    }

    @Test fun telaApagadaPorYMinutosZeraOUso() {
        val (a, _) = minutos(KidsBreak.INICIO, 25)
        // 9 min apagada (Y = 10): não zera; acendeu, continua de onde estava.
        val (b, _) = minutos(a, 9, acesa = false)
        assertEquals(25 * MIN, b.usoMs)
        val (c, _) = minutos(b, 1)
        assertEquals(26 * MIN, c.usoMs); assertEquals(0L, c.paradoMs)
        // 10 min apagada seguidos: descansou, zera.
        val (d, _) = minutos(c, 10, acesa = false)
        assertEquals(KidsBreak.INICIO, d)
    }

    @Test fun apagadaEmPedacosNaoSomaComoDescanso() {
        var e = minutos(KidsBreak.INICIO, 20).first
        repeat(3) { e = minutos(e, 5, acesa = false).first; e = minutos(e, 1, usando = false).first }
        assertEquals(20 * MIN, e.usoMs)   // 3 x 5 min apagada, com a tela acesa no meio: não é descanso seguido
    }

    @Test fun tvDormindoContaComoDescanso() {
        val (a, _) = minutos(KidsBreak.INICIO, 29)
        // O relógio de 1 min parou no sono profundo: o próximo tique vem 40 min depois, já com a tela acesa.
        val p = KidsBreak.tique(a, 40 * MIN, acesa = true, usando = true, usoMin = 30, descansoMin = 10)
        assertEquals(KidsBreak.INICIO, p.estado); assertEquals(Evento.NADA, p.evento)
        // Um sono curto (3 min) não zera nem vira uso.
        val q = KidsBreak.tique(a, 3 * MIN, acesa = true, usando = true, usoMin = 30, descansoMin = 10)
        assertEquals(a.usoMs, q.estado.usoMs); assertEquals(3 * MIN, q.estado.paradoMs)
    }

    @Test fun descansoCorreComATvDormindo() {
        val d = KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 10 * MIN)
        assertEquals(Evento.LIBERAR, KidsBreak.tique(d, 15 * MIN, false, false, 30, 10).evento)
        val p = KidsBreak.tique(d, 4 * MIN, false, false, 30, 10)
        assertEquals(6, KidsBreak.minutosDescanso(p.estado))
    }

    @Test fun relogioQueVoltaNaoConta() {
        val (a, _) = minutos(KidsBreak.INICIO, 10)
        val p = KidsBreak.tique(a, -5 * MIN, true, true, 30, 10)
        assertEquals(a, p.estado)
        val d = KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 7 * MIN)
        assertEquals(d, KidsBreak.tique(d, -60 * MIN, true, true, 30, 10).estado)
    }

    @Test fun passoDesdeAMarcaGravada() {
        assertEquals(60_000L, KidsBreak.passoDesde(1_000_000L, 1_060_000L))
        assertEquals(0L, KidsBreak.passoDesde(5_000_000L, 20_000L))   // reiniciou: o elapsedRealtime recomeçou
        assertEquals(0L, KidsBreak.passoDesde(0L, 20_000L))           // nada gravado
    }

    @Test fun reiniciarNoMeioDoDescansoNaoLibera() {
        val d = KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 8 * MIN)
        val (lido, marca) = KidsBreak.ler(KidsBreak.escrever(d, 9_000_000L))
        assertEquals(d, lido)
        val p = KidsBreak.tique(lido, KidsBreak.passoDesde(marca, 30_000L), true, true, 30, 10)
        assertEquals(8, KidsBreak.minutosDescanso(p.estado)); assertTrue(KidsBreak.descansando(p.estado))
    }

    @Test fun yMenorNoMeioDoDescansoValeONovo() {
        val d = KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 15 * MIN)
        val p = KidsBreak.tique(d, MIN, true, false, 30, 5)
        assertEquals(4, KidsBreak.minutosDescanso(p.estado))
    }

    @Test fun xMaiorDepoisDoAvisoAvisaDeNovo() {
        val (a, ev) = minutos(KidsBreak.INICIO, 19, x = 20)
        assertEquals(listOf(Evento.AVISAR), ev); assertEquals(Fase.AVISADO, a.fase)
        val (b, ev2) = minutos(a, 1, x = 45)
        assertTrue(ev2.isEmpty()); assertEquals(Fase.USANDO, b.fase)
        val (_, ev3) = minutos(b, 25, x = 45)
        assertEquals(listOf(Evento.AVISAR, Evento.DESCANSAR), ev3)
    }

    @Test fun xMenorQueOUsoDescansaNaHora() {
        val (a, _) = minutos(KidsBreak.INICIO, 40, x = 60)
        assertEquals(listOf(Evento.DESCANSAR), minutos(a, 1, x = 20).second)
    }

    @Test fun pausaSoComecaComAppQueConta() {
        val (a, _) = minutos(KidsBreak.INICIO, 40, x = 60)
        val (b, ev) = minutos(a, 5, usando = false, x = 20)   // X baixou com a criança na HOME
        assertTrue(ev.isEmpty()); assertFalse(KidsBreak.descansando(b))
        assertEquals(listOf(Evento.DESCANSAR), minutos(b, 1, x = 20).second)
    }

    @Test fun pularRecomeca() {
        val d = KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 9 * MIN)
        assertFalse(KidsBreak.descansando(KidsBreak.pular()))
        assertEquals(KidsBreak.INICIO, KidsBreak.pular())
        assertTrue(KidsBreak.descansando(d))
    }

    @Test fun minutosParaOsTextos() {
        assertEquals(1, KidsBreak.minutosDescanso(KidsBreak.Estado(Fase.DESCANSANDO, 0, 0, 1_000)))
        assertEquals(0, KidsBreak.minutosDescanso(KidsBreak.INICIO))
        assertEquals(30, KidsBreak.minutosAtePausa(KidsBreak.INICIO, 30))
        assertEquals(5, KidsBreak.minutosAtePausa(KidsBreak.Estado(usoMs = 25 * MIN), 30))
        assertEquals(0, KidsBreak.minutosAtePausa(KidsBreak.INICIO, 0))
    }

    @Test fun degrausDaLinhaDeExtras() {
        assertEquals(20, KidsBreak.proximo(KidsBreak.USOS, 0, 1))
        assertEquals(0, KidsBreak.proximo(KidsBreak.USOS, 60, 1))     // dá a volta: desligada
        assertEquals(60, KidsBreak.proximo(KidsBreak.USOS, 0, -1))
        assertEquals(30, KidsBreak.proximo(KidsBreak.USOS, 25, 1))    // fora da lista: o vizinho na direção
        assertEquals(5, KidsBreak.proximo(KidsBreak.DESCANSOS, 15, 1))
        assertEquals(15, KidsBreak.proximo(KidsBreak.DESCANSOS, 5, -1))
        assertEquals(0, KidsBreak.usoValido(25)); assertEquals(45, KidsBreak.usoValido(45))
        assertEquals(10, KidsBreak.descansoValido(7)); assertEquals(5, KidsBreak.descansoValido(5))
    }

    @Test fun textoEstragadoVoltaAoInicio() {
        assertEquals(KidsBreak.INICIO to 0L, KidsBreak.ler(null))
        assertEquals(KidsBreak.INICIO to 0L, KidsBreak.ler("lixo;1;2"))
        val e = KidsBreak.Estado(Fase.AVISADO, 28 * MIN, 0, 0)
        assertEquals(e to 123L, KidsBreak.ler(KidsBreak.escrever(e, 123L)))
        assertEquals(KidsBreak.Estado(Fase.USANDO, 0, 0, 0) to 0L, KidsBreak.ler("USANDO;-5;x"))
    }

    // ---- revisão do #797

    private val nossos = setOf("tv.sofaly.launcher", "br.paulo.tvlauncher")
    private val isentos = setOf("tv.sofaly.launcher", "com.google.android.apps.tv.launcherx", "com.android.tv.settings", "com.google.android.tvkeyboard")

    @Test fun nossoPlayerEJogosContamAHomeNao() {
        assertTrue(KidsBreak.conta("tv.sofaly.launcher", "br.paulo.tvlauncher.PlayerActivity", nossos, isentos, emptySet()))
        assertTrue(KidsBreak.conta("tv.sofaly.launcher", "br.paulo.tvlauncher.JogosActivity", nossos, isentos, emptySet()))
        assertTrue(KidsBreak.conta("tv.sofaly.launcher", "SeriesActivity", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta("tv.sofaly.launcher", "br.paulo.tvlauncher.MainActivity", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta("tv.sofaly.launcher", "br.paulo.tvlauncher.ExtrasActivity", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta("tv.sofaly.launcher", null, nossos, isentos, emptySet()))
    }

    @Test fun homeDoGoogleContaEssenciaisEPermitidosNao() {
        assertTrue(KidsBreak.conta("com.google.android.apps.tv.launcherx", "x.Trailer", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta("com.android.tv.settings", null, nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta("com.google.android.tvkeyboard", null, nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta("com.app.livros", null, nossos, isentos, setOf("com.app.livros")))
        assertTrue(KidsBreak.conta("com.google.android.youtube.tv", null, nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta(null, null, nossos, isentos, emptySet()))
    }

    @Test fun reinicioLongoZeraOUsoCurtoNao() {
        assertTrue(KidsBreak.reiniciou(marca = 5_000_000L, agora = 30_000L))
        assertFalse(KidsBreak.reiniciou(marca = 0L, agora = 30_000L))
        assertFalse(KidsBreak.reiniciou(marca = 30_000L, agora = 90_000L))
        val usando = KidsBreak.Estado(KidsBreak.Fase.AVISADO, usoMs = 28 * 60_000L)
        // Desligada a noite toda (8 h): o uso zera.
        assertEquals(KidsBreak.INICIO, KidsBreak.depoisDeReiniciar(usando, 8 * 3_600_000L, 10))
        // O "Reiniciar" das Configurações (1 min) não dá mais 30 min: o uso continua (revisão do #801).
        val curto = KidsBreak.depoisDeReiniciar(usando, 60_000L, 10)
        assertEquals(28 * 60_000L, curto.usoMs)
        assertEquals(KidsBreak.Fase.AVISADO, curto.fase)
        // Desligada exatamente Y: zera.
        assertEquals(KidsBreak.INICIO, KidsBreak.depoisDeReiniciar(usando, 10 * 60_000L, 10))
        // Hora inválida (0): o uso continua.
        assertEquals(28 * 60_000L, KidsBreak.depoisDeReiniciar(usando, 0L, 10).usoMs)
    }

    @Test fun reinicioNoDescansoDescontaMasNaoEncerraAntes() {
        val descansando = KidsBreak.Estado(KidsBreak.Fase.DESCANSANDO, descansoMs = 4 * 60_000L)
        assertEquals(KidsBreak.Estado(KidsBreak.Fase.DESCANSANDO, descansoMs = 3 * 60_000L),
            KidsBreak.depoisDeReiniciar(descansando, 60_000L, 10))
        assertEquals(KidsBreak.INICIO, KidsBreak.depoisDeReiniciar(descansando, 5 * 60_000L, 10))
        assertEquals(descansando, KidsBreak.depoisDeReiniciar(descansando, 0L, 10))
    }

    @Test fun desligadaPelaHoraDoSistema() {
        assertEquals(0L, KidsBreak.desligadaMs(0L, 1_000_000L))                       // sem marca
        assertEquals(0L, KidsBreak.desligadaMs(2_000_000L, 1_000_000L))               // relógio para trás (antes do NTP)
        assertEquals(60_000L, KidsBreak.desligadaMs(1_000_000L, 1_060_000L))
        assertEquals(0L, KidsBreak.desligadaMs(1_000_000L, 1_000_000L + 31L * 24 * 3_600_000L))   // mais de 30 dias
    }

    @Test fun maiorTrechoApagadoSeguido() {
        val h = 3_600_000L
        // Tique às 22h com a tela acesa; apagou às 23h, acendeu às 7h: 8 h seguidas.
        assertEquals(8 * h, KidsBreak.maiorApagadaMs(listOf(23 * h to false, 31 * h to true), 22 * h, 32 * h, false))
        // Apagada no último tique e nenhum evento até agora: tudo apagado.
        assertEquals(10 * h, KidsBreak.maiorApagadaMs(emptyList(), 22 * h, 32 * h, true))
        // Acesa e nenhum evento: nada apagado (o processo parou com a TV ligada).
        assertEquals(0L, KidsBreak.maiorApagadaMs(emptyList(), 22 * h, 32 * h, false))
        // Dois trechos de 5 min não somam: vale o maior seguido.
        val m = 60_000L
        assertEquals(5 * m, KidsBreak.maiorApagadaMs(listOf(10 * m to false, 15 * m to true, 20 * m to false, 25 * m to true), 0L, 30 * m, false))
        // Eventos fora da janela não contam; fora de ordem são ordenados.
        assertEquals(8 * h, KidsBreak.maiorApagadaMs(listOf(31 * h to true, 23 * h to false, 5 * h to false), 22 * h, 32 * h, false))
        assertEquals(0L, KidsBreak.maiorApagadaMs(emptyList(), 10L, 5L, true))
    }

    @Test fun processoNovoDepoisDaNoiteZeraDoDiaNao() {
        val usando = KidsBreak.Estado(KidsBreak.Fase.USANDO, usoMs = 25 * 60_000L, paradoMs = 30_000L)
        assertEquals(KidsBreak.INICIO, KidsBreak.depoisDeParar(usando, 8 * 3_600_000L, 10))
        assertEquals(usando.copy(paradoMs = 0L), KidsBreak.depoisDeParar(usando, 2 * 60_000L, 10))
        val descansando = KidsBreak.Estado(KidsBreak.Fase.DESCANSANDO, descansoMs = 4 * 60_000L)
        assertEquals(descansando, KidsBreak.depoisDeParar(descansando, 8 * 3_600_000L, 10))
    }

    @Test fun telaDoGoogleQueNaoConta() {
        val g = KidsBreak.LAUNCHER_GOOGLE
        // A HOME do Google: o fechar da pausa a abre; contar fazia o laço de HOME.
        assertFalse(KidsBreak.conta(g, "$g.home.HomeActivity", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta(g, "$g.dashboard.DashboardHandler", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta(g, "$g.profile.chooser.ProfileChooserActivity", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta(g, "$g.gemini.chat.ChatActivity", nossos, isentos, emptySet()))
        assertFalse(KidsBreak.conta(g, null, nossos, isentos, emptySet()))
        assertTrue(KidsBreak.conta(g, "$g.details.DetailsActivity", nossos, isentos, emptySet()))
    }

    @Test fun sobrepostosNaoMudamAFrente() {
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", "android.app.Dialog", nossos))
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", "android.widget.FrameLayout", nossos))
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", null, nossos))
        assertTrue(KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.PlayerActivity", nossos))
        assertTrue(KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.MainActivity", nossos))
        assertFalse(KidsBreak.mudaAFrente("com.google.android.tvkeyboard", "x", nossos))
        assertFalse(KidsBreak.mudaAFrente("com.google.android.katniss", "x", nossos))
        assertFalse(KidsBreak.mudaAFrente("android", null, nossos))
        assertFalse(KidsBreak.mudaAFrente("com.outro.teclado", "x", nossos, setOf("com.outro.teclado")))
        assertTrue(KidsBreak.mudaAFrente("com.google.android.youtube.tv", null, nossos))
        assertTrue(KidsBreak.mudaAFrente(KidsBreak.LAUNCHER_GOOGLE, "x.home.HomeActivity", nossos))
        assertFalse(KidsBreak.mudaAFrente(null, null, nossos))
    }

    @Test fun paineisPorCimaNaoMudamAFrente() {
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.PainelRapidoActivity", nossos))
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.TimerActivity", nossos))
        assertFalse(KidsBreak.mudaAFrente("com.android.tv.settings", "x.MainSettings", nossos))
        assertFalse(KidsBreak.mudaAFrente(KidsBreak.LAUNCHER_GOOGLE, "x.dashboard.DashboardHandler", nossos))
        assertTrue(KidsBreak.mudaAFrente(KidsBreak.LAUNCHER_GOOGLE, "x.details.DetailsActivity", nossos))
    }

    @Test fun processoNovoNaoPerdeODescansoQueJaContava() {
        val m = 60_000L
        // 8 min apagada antes de o processo parar; parado 1 min, ainda apagada: 9 min seguidos e aberto.
        assertEquals(9 * m to 9 * m, KidsBreak.trechosApagados(emptyList(), 0L, m, true, 8 * m))
        val e = KidsBreak.Estado(usoMs = 20 * m, paradoMs = 8 * m)
        assertEquals(e.copy(paradoMs = 9 * m), KidsBreak.depoisDeParar(e, 9 * m, 10, 9 * m))
        // O que já vinha apagado não soma se a tela estava acesa no último tique.
        assertEquals(0L to 0L, KidsBreak.trechosApagados(emptyList(), 0L, m, false, 8 * m))
        // Apagada 8 min antes, acendeu depois de 3 min: o trecho fechou em 11 min (>= Y=10: zera), nada aberto agora.
        val (maior, aberto) = KidsBreak.trechosApagados(listOf(3 * m to true), 0L, 5 * m, true, 8 * m)
        assertEquals(11 * m, maior); assertEquals(0L, aberto)
        assertEquals(KidsBreak.INICIO, KidsBreak.depoisDeParar(e, maior, 10, aberto))
    }

    @Test fun gravaHoraETelaETextoAntigoAindaLe() {
        val e = KidsBreak.Estado(KidsBreak.Fase.USANDO, usoMs = 5L)
        val t = KidsBreak.escrever(e, 123L, 456L, apagada = true)
        assertEquals(e to 123L, KidsBreak.ler(t))
        assertEquals(456L to true, KidsBreak.lerTique(t))
        assertEquals(0L to false, KidsBreak.lerTique("USANDO;5;0;0;123"))
        assertEquals(0L to false, KidsBreak.lerTique(null))
        assertEquals(0L to false, KidsBreak.lerTique("lixo"))
    }

    // ---- Revisão do #806 ----

    private val VERSAO = 481_012   // versionCode de exemplo (minutos desde 01/01/2026)
    private val BUILD = KidsBreak.EPOCA_VERSAO_MS + VERSAO * 60_000L

    @Test fun horaAntesDoBuildNaoVale() {
        assertFalse(KidsBreak.relogioValido(BUILD - 1, VERSAO, automatica = true))   // antes do NTP: data da imagem
        assertTrue(KidsBreak.relogioValido(BUILD, VERSAO, automatica = true))
        assertTrue(KidsBreak.relogioValido(BUILD + 86_400_000L, VERSAO, automatica = true))
        assertFalse(KidsBreak.relogioValido(BUILD + 86_400_000L, VERSAO, automatica = false))   // hora manual: nunca
    }

    @Test fun reinicioSemHoraCertaEsperaENaoPerdeANoite() {
        val m = 60_000L
        val x28 = KidsBreak.Estado(usoMs = 28 * m)
        val antes = BUILD + 10 * 3_600_000L          // último tique, à noite, com a hora certa
        // De manhã liga antes do NTP: espera, sem mexer na conta.
        val (e1, p1) = KidsBreak.aoReiniciar(x28, reiniciouAgora = true, pendente = false, paredeAntes = antes,
            bootParede = BUILD - 5 * 86_400_000L, automatica = true, valido = false, descansoMin = 10)
        assertEquals(x28, e1); assertTrue(p1)
        // 1 min depois (o uso andou 1 min) o NTP chegou: a TV ficou 8 h desligada -> a conta zera (sem pausa aos 2 min).
        val (e2, p2) = KidsBreak.aoReiniciar(x28.copy(usoMs = 29 * m), reiniciouAgora = false, pendente = true,
            paredeAntes = antes, bootParede = antes + 8 * 3_600_000L, automatica = true, valido = true, descansoMin = 10)
        assertEquals(KidsBreak.INICIO, e2); assertFalse(p2)
    }

    @Test fun reinicioComHoraCertaDecideJa() {
        val m = 60_000L
        val x28 = KidsBreak.Estado(usoMs = 28 * m)
        // "Reiniciar" das Configurações: 1 min desligada não zera.
        val (e, p) = KidsBreak.aoReiniciar(x28, true, false, BUILD, BUILD + m, automatica = true, valido = true, descansoMin = 10)
        assertEquals(x28.copy(paradoMs = m), e); assertFalse(p)
        // Sem reinício nada muda.
        assertEquals(x28 to false, KidsBreak.aoReiniciar(x28, false, false, BUILD, BUILD + 99 * m, true, true, 10))
    }

    @Test fun horaManualOuSegundoReinicioDecideComZero() {
        val m = 60_000L
        val x28 = KidsBreak.Estado(usoMs = 28 * m)
        // Hora manual: decide já, sem tempo desligada (não fica esperando para sempre).
        assertEquals(x28 to false, KidsBreak.aoReiniciar(x28, true, false, BUILD, BUILD + 9 * 3_600_000L, false, false, 10))
        // Reiniciou de novo ainda sem a hora certa: a sessão de antes não foi descanso, decide com 0.
        assertEquals(x28 to false, KidsBreak.aoReiniciar(x28, true, true, BUILD, BUILD + 9 * 3_600_000L, true, true, 10))
        // No meio do descanso, o pendente também espera e depois desconta o tempo desligada.
        val desc = KidsBreak.Estado(KidsBreak.Fase.DESCANSANDO, descansoMs = 8 * m)
        assertEquals(desc to true, KidsBreak.aoReiniciar(desc, true, false, BUILD, 0L, true, false, 10))
        assertEquals(desc.copy(descansoMs = 5 * m) to false,
            KidsBreak.aoReiniciar(desc, false, true, BUILD, BUILD + 3 * m, true, true, 10))
    }

    @Test fun primeiroPassoDepoisDoBootContaOTempoDesdeOBoot() {
        assertEquals(45_000L, KidsBreak.passoDepoisDoBoot(45_000L))
        // Mais que o passo máximo não vira "a TV dormiu".
        assertEquals(KidsBreak.MAX_PASSO_MS, KidsBreak.passoDepoisDoBoot(120_000L))
        assertFalse(KidsBreak.passoDepoisDoBoot(120_000L) > KidsBreak.MAX_PASSO_MS)
        assertEquals(0L, KidsBreak.passoDepoisDoBoot(-5L))
        // No descanso, esse tempo desconta: reiniciar no meio do descanso não o alonga.
        val desc = KidsBreak.Estado(KidsBreak.Fase.DESCANSANDO, descansoMs = 5 * MIN)
        val p = KidsBreak.tique(desc, KidsBreak.passoDepoisDoBoot(80_000L), true, false, 30, 10)
        assertEquals(5 * MIN - 80_000L, p.estado.descansoMs)
    }

    @Test fun renovaAMarcaAntesDeOPrimeiroTiqueVirarSono() {
        // O 1º tique vem PASSO_MS depois do armar: qualquer intervalo acima de RENOVAR_MARCA_MS passaria do MAX.
        assertEquals(KidsBreak.MAX_PASSO_MS, KidsBreak.RENOVAR_MARCA_MS + KidsBreak.PASSO_MS)
        assertTrue(KidsBreak.RENOVAR_MARCA_MS > 0L)
    }

    @Test fun reinicioPendenteGravaELe() {
        val e = KidsBreak.Estado(usoMs = 5L)
        val t = KidsBreak.escrever(e, 123L, 456L, apagada = false, pendente = true)
        assertTrue(KidsBreak.reinicioPendente(t))
        assertEquals(e to 123L, KidsBreak.ler(t))
        assertEquals(456L to false, KidsBreak.lerTique(t))
        assertFalse(KidsBreak.reinicioPendente(KidsBreak.escrever(e, 123L, 456L)))
        assertFalse(KidsBreak.reinicioPendente("USANDO;5;0;0;123;456;0"))   // texto de antes (7 campos)
        assertFalse(KidsBreak.reinicioPendente(null))
    }

    @Test fun configuracoesECuidarSaoSobrepostas() {
        val nossos = setOf("tv.sofaly.launcher")
        for (c in listOf("ConfigLauncherActivity", "CuidarTelaActivity", "RotinaAcordarActivity"))
            assertFalse(c, KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.$c", nossos))
        assertTrue(KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.MainActivity", nossos))
    }

    // ---- Revisão do 3º turno ----

    @Test fun imagemDoSistemaMaisNovaQueOApkNaoEnganaOReinicio() {
        val m = 60_000L
        val ultima = BUILD + 60L * 86_400_000L   // última hora certa gravada: 2 meses depois do build do APK
        // Boot antes do NTP com a data da imagem (depois do APK, antes da última hora certa): não vale.
        assertFalse(KidsBreak.relogioValido(ultima - 30L * 86_400_000L, VERSAO, true, ultima))
        assertTrue(KidsBreak.relogioValido(ultima + 8 * 3_600_000L, VERSAO, true, ultima))
        val x28 = KidsBreak.Estado(usoMs = 28 * m)
        assertEquals(x28 to true, KidsBreak.aoReiniciar(x28, true, false, ultima, ultima - 30L * 86_400_000L, true,
            KidsBreak.relogioValido(ultima - 30L * 86_400_000L, VERSAO, true, ultima), 10, desdeBootMs = 40_000L))
    }

    @Test fun semHoraCertaDesisteDepoisDeDezMinutos() {
        val x28 = KidsBreak.Estado(usoMs = 28 * MIN)
        assertEquals(x28 to true, KidsBreak.aoReiniciar(x28, false, true, BUILD, 0L, true, false, 10, desdeBootMs = 9 * MIN))
        assertEquals(x28 to false, KidsBreak.aoReiniciar(x28, false, true, BUILD, 0L, true, false, 10,
            desdeBootMs = KidsBreak.ESPERA_HORA_MAX_MS))
    }

    @Test fun contaDeBootsMostraOReinicio() {
        assertTrue(KidsBreak.reiniciouPelaConta(41, 42))
        assertFalse(KidsBreak.reiniciouPelaConta(42, 42))
        assertFalse(KidsBreak.reiniciouPelaConta(0, 42))   // texto antigo
        assertFalse(KidsBreak.reiniciouPelaConta(42, 0))   // o sistema não informa
        val t = KidsBreak.escrever(KidsBreak.INICIO, 5L, 6L, false, pendente = false, boot = 42)
        assertEquals(42, KidsBreak.lerBoot(t)); assertFalse(KidsBreak.reinicioPendente(t))
        assertEquals(6L to false, KidsBreak.lerTique(t))
        val t2 = KidsBreak.escrever(KidsBreak.INICIO, 5L, 6L, false, pendente = true, boot = 42)
        assertEquals(42, KidsBreak.lerBoot(t2)); assertTrue(KidsBreak.reinicioPendente(t2))
        assertEquals(0, KidsBreak.lerBoot("USANDO;5;0;0;123;456;0"))
    }

    @Test fun dormiuLogoDepoisDeLigarContaComoDescanso() {
        // Armou aos 30 s; a TV dormiu e o 1º tique veio 3 h depois: passo grande (descanso), não 90 s.
        val p = KidsBreak.passoDepoisDoBoot(30_000L + 3 * 3_600_000L, armadoEm = 30_000L)
        assertEquals(30_000L + 3 * 3_600_000L, p)
        // Armou aos 50 s e o tique veio 60 s depois (acordada): até 90 s, sem virar sono.
        assertEquals(KidsBreak.MAX_PASSO_MS, KidsBreak.passoDepoisDoBoot(110_000L, armadoEm = 50_000L))
    }

    @Test fun pisoDaHoraCertaNaoSomeQuandoATickeVemSemHora() {
        // Tique com hora certa grava 1000; depois um tique sem hora certa grava parede 0, mas o piso fica.
        val certo = KidsBreak.escrever(KidsBreak.INICIO, 5L, 1_000L, boot = 3)
        assertEquals(1_000L, KidsBreak.lerMelhor(certo))
        val semHora = KidsBreak.escrever(KidsBreak.INICIO, 6L, 0L, boot = 3, melhor = KidsBreak.lerMelhor(certo))
        assertEquals(0L to false, KidsBreak.lerTique(semHora))
        assertEquals(1_000L, KidsBreak.lerMelhor(semHora))
        assertEquals(456L, KidsBreak.lerMelhor("USANDO;5;0;0;123;456;0"))   // texto de antes: a parede
        assertEquals(0L, KidsBreak.lerMelhor(null))
    }

    // ---- Revisão do #812 ----

    private val m = 60_000L
    private fun vendo(min: Int, w: KidsBreak.Espera = KidsBreak.Espera()) =
        (1..min).fold(w) { a, _ -> KidsBreak.tiqueEspera(a, m, acesa = true, usando = true, descansoMin = 5) }
    private fun apagada(min: Int, w: KidsBreak.Espera) =
        (1..min).fold(w) { a, _ -> KidsBreak.tiqueEspera(a, m, acesa = false, usando = false, descansoMin = 5) }

    @Test fun usoDaEsperaNaoSomeAoEsgotarAEspera() {
        val x28 = KidsBreak.Estado(usoMs = 28 * m)
        // Espera de 10 min esgotada sem hora certa: decide com 0 e soma os 9 min vistos durante a espera.
        val (e, p) = KidsBreak.aoReiniciar(x28, false, true, 0L, 0L, automatica = true, valido = false, descansoMin = 5,
            desdeBootMs = KidsBreak.ESPERA_HORA_MAX_MS, espera = vendo(9))
        assertFalse(p)
        assertEquals(37 * m, e.usoMs)
        // Reiniciou de novo no meio da espera: também soma.
        val (e2, _) = KidsBreak.aoReiniciar(x28, true, true, 0L, 0L, true, false, 5, espera = vendo(5))
        assertEquals(33 * m, e2.usoMs)
    }

    @Test fun usoDaEsperaFicaSozinhoQuandoATvDescansouDesligada() {
        val x28 = KidsBreak.Estado(usoMs = 28 * m)
        val antes = 1_800_000_000_000L
        // Desligada 2 h (>= Y): a conta zera e fica só o uso visto na espera.
        val (e, p) = KidsBreak.aoReiniciar(x28, false, true, antes, antes + 120 * m, true, true, 5, espera = vendo(4))
        assertFalse(p)
        assertEquals(4 * m, e.usoMs)
        assertEquals(0L, e.paradoMs)
        // Desligada 3 min (< Y): soma, e o "parado seguido" é cortado pelo uso.
        val (e3, _) = KidsBreak.aoReiniciar(x28, false, true, antes, antes + 3 * m, true, true, 5, espera = vendo(4))
        assertEquals(32 * m, e3.usoMs)
        assertEquals(0L, e3.paradoMs)
    }

    @Test fun descansoDentroDaEsperaZeraTudo() {
        // O caso da revisão: 20 guardados, 8 vistos na espera, tela apagada 6 min (Y = 5) ainda dentro da espera.
        val w = apagada(6, vendo(8))
        assertTrue(w.descansou)
        assertEquals(0L, w.usoMs)
        val e = KidsBreak.resolverEspera(KidsBreak.Estado(usoMs = 20 * m), 0L, w, 5)
        assertEquals(0L, e.usoMs)
        // Apagada 2 min no fim da espera: o apagado segue contando depois (não vira 0 na resolução).
        val w2 = apagada(2, vendo(8))
        val e2 = KidsBreak.resolverEspera(KidsBreak.Estado(usoMs = 20 * m), 0L, w2, 5)
        assertEquals(28 * m, e2.usoMs)
        assertEquals(2 * m, e2.paradoMs)
        // E mais 3 min apagada depois da resolução completam o descanso.
        assertEquals(KidsBreak.INICIO, KidsBreak.tique(e2, 3 * m, acesa = false, usando = false, usoMin = 30, descansoMin = 5).estado)
    }

    @Test fun esperaToda_ApagadaContinuaOParadoDeAntes() {
        // A TV voltou com a tela apagada e ficou assim: o parado de antes do reinício e o da espera se somam.
        val antes = KidsBreak.Estado(usoMs = 20 * m, paradoMs = 2 * m)
        val e = KidsBreak.resolverEspera(antes, 0L, apagada(2, KidsBreak.Espera()), 5)
        assertEquals(4 * m, e.paradoMs)
        assertEquals(20 * m, e.usoMs)
        assertEquals(KidsBreak.INICIO, KidsBreak.resolverEspera(antes, 0L, apagada(3, KidsBreak.Espera()), 5))
        // Acesa sem uso (na HOME) corta o parado, como no tique.
        val naHome = KidsBreak.tiqueEspera(KidsBreak.Espera(), m, acesa = true, usando = false, descansoMin = 5)
        assertEquals(0L, KidsBreak.resolverEspera(antes, 0L, naHome, 5).paradoMs)
    }

    @Test fun reiniciarACadaEsperaNaoPulaAPausa() {
        var e = KidsBreak.Estado(usoMs = 28 * m)
        // A criança reinicia logo que cada espera de 10 min acaba, vendo o tempo todo, sem hora certa (Wi-Fi desligado).
        repeat(3) {
            var r = KidsBreak.aoReiniciar(e, true, false, 0L, 0L, true, false, 10, desdeBootMs = m)
            assertTrue(r.second)
            r = KidsBreak.aoReiniciar(r.first, false, true, 0L, 0L, true, false, 10,
                desdeBootMs = KidsBreak.ESPERA_HORA_MAX_MS, espera = vendo(9))
            assertFalse(r.second)
            e = r.first
        }
        assertEquals(55 * m, e.usoMs)
        // E o próximo minuto de uso dá a pausa (X = 30).
        assertEquals(Evento.DESCANSAR, KidsBreak.tique(e, m, acesa = true, usando = true, usoMin = 30, descansoMin = 10).evento)
    }

    @Test fun apagadaNoComecoDaEsperaEmendaComOParadoDeAntes() {
        // 3 min parada antes do reinício + 2 min apagada no começo da espera (Y = 5): descansou, mesmo acendendo depois.
        val antes = KidsBreak.Estado(usoMs = 20 * m, paradoMs = 3 * m)
        val w = vendo(4, apagada(2, KidsBreak.Espera()))
        assertEquals(2 * m, w.inicioApagadaMs)
        val e = KidsBreak.resolverEspera(antes, 0L, w, 5)
        assertEquals(4 * m, e.usoMs)
        // Só 1 min apagada no começo: não emenda o bastante, soma.
        assertEquals(24 * m, KidsBreak.resolverEspera(antes, 0L, vendo(4, apagada(1, KidsBreak.Espera())), 5).usoMs)
        // Apagada depois de acender não entra no começo.
        assertEquals(0L, apagada(2, vendo(1)).inicioApagadaMs)
    }

    @Test fun esperaSoContaUsoDeVerdade() {
        val w = KidsBreak.Espera()
        assertEquals(m, KidsBreak.tiqueEspera(w, m, true, true, 5).usoMs)
        assertEquals(0L, KidsBreak.tiqueEspera(w, m, true, false, 5).usoMs)
        // Sono profundo conta como apagada, não como uso.
        val dormiu = KidsBreak.tiqueEspera(w, KidsBreak.MAX_PASSO_MS + 1, true, true, 5)
        assertEquals(0L, dormiu.usoMs)
        assertEquals(0L, KidsBreak.tiqueEspera(w, -1L, true, true, 5).usoMs)
    }

    @Test fun esperaGravaELe() {
        val e = KidsBreak.Estado(usoMs = 5L)
        val w = KidsBreak.Espera(777L, 30L, acendeu = true, descansou = true, inicioApagadaMs = 42L)
        val t = KidsBreak.escrever(e, 123L, 456L, pendente = true, boot = 3, melhor = 456L, espera = w)
        assertEquals(w, KidsBreak.lerEspera(t))
        assertTrue(KidsBreak.reinicioPendente(t))
        assertEquals(3, KidsBreak.lerBoot(t))
        assertEquals(456L, KidsBreak.lerMelhor(t))
        assertEquals(e to 123L, KidsBreak.ler(t))
        // Sem reinício pendente o campo não é escrito nem lido.
        assertEquals(KidsBreak.Espera(), KidsBreak.lerEspera(KidsBreak.escrever(e, 123L, 456L, boot = 3, espera = w)))
        assertEquals(KidsBreak.Espera(), KidsBreak.lerEspera(KidsBreak.escrever(e, 123L, 456L, pendente = true, boot = 3)))
        assertEquals(KidsBreak.Espera(), KidsBreak.lerEspera("USANDO;5;0;0;123;456;0;1;3;456"))   // texto do #812
        assertEquals(KidsBreak.Espera(7L, 8L, true, false), KidsBreak.lerEspera("USANDO;5;0;0;123;456;0;1;3;456;7,8,1,0"))
        assertEquals(KidsBreak.Espera(), KidsBreak.lerEspera(null))
    }

    @Test fun configuracoesOpacasMudamAFrente() {
        val nossos = setOf("tv.sofaly.launcher")
        val cfg = "br.paulo.tvlauncher.ConfigLauncherActivity"
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", cfg, nossos, sobrepostos = KidsBreak.sobrepostos(true)))
        assertTrue(KidsBreak.mudaAFrente("tv.sofaly.launcher", cfg, nossos, sobrepostos = KidsBreak.sobrepostos(false)))
        // As outras sobrepostas seguem sobrepostas nos dois estilos.
        assertFalse(KidsBreak.mudaAFrente("tv.sofaly.launcher", "br.paulo.tvlauncher.TimerActivity", nossos,
            sobrepostos = KidsBreak.sobrepostos(false)))
    }
}
