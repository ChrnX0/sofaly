package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.AlarmScreenLogic
import br.paulo.tvlauncher.alarm.AlarmePerdido
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.RingingAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Caça 03/12/2026 (despertador): regras puras e guardas de código de cada conserto. */
class AlarmHuntRulesTest {
    private val TODO_DIA = 0b1111111

    // alarm-1: o 2º timer com a tela do 1º aberta era jogado fora e o 3º nunca era armado.
    @Test fun timerNovoComTimerNaTelaEntraNaMesmaTela() {
        assertEquals(AlarmScreenLogic.NovoToque.JUNTAR_TIMER, AlarmScreenLogic.novoToque(true, 0, true, 0))
        assertEquals(AlarmScreenLogic.NovoToque.MESMO, AlarmScreenLogic.novoToque(false, 3, false, 3))
        assertEquals(AlarmScreenLogic.NovoToque.FILA, AlarmScreenLogic.novoToque(false, 3, false, 4))
        assertEquals(AlarmScreenLogic.NovoToque.FILA, AlarmScreenLogic.novoToque(true, 0, false, 3))
        assertEquals(AlarmScreenLogic.NovoToque.FILA, AlarmScreenLogic.novoToque(false, 3, true, 0))
        assertEquals("arroz e feijão", AlarmScreenLogic.juntarNomes("arroz", "feijão", " e "))
        assertEquals("feijão", AlarmScreenLogic.juntarNomes("", "feijão", " e "))
        assertEquals("arroz", AlarmScreenLogic.juntarNomes("arroz", "arroz", " e "))
        assertEquals("", AlarmScreenLogic.juntarNomes("", " ", " e "))
    }

    @Test fun juntarTimerArmaOProximo() {
        val fonte = CodeSource.file("AlarmeTocandoActivity.kt").readText()
        val ramo = fonte.substringAfter("NovoToque.JUNTAR_TIMER ->").substringBefore("NovoToque.FILA ->")
        assertTrue("o timer que chega com a tela aberta precisa passar pelo Timer.tocou (arma o seguinte)", ramo.contains("Timer.tocou("))
    }

    // alarm-2: relógio adiantado e depois corrigido calava o toque de verdade como "repetido".
    @Test fun marcaNoFuturoVoltaParaAgora() {
        val agora = 1_000_000_000L
        assertEquals(agora, AlarmePerdido.marcaNoRelogio(agora + 9 * 3600_000L, agora))
        assertEquals(agora + 30_000L, AlarmePerdido.marcaNoRelogio(agora + 30_000L, agora))   // alarme uns segundos adiantado: fica
        assertEquals(agora - 5_000L, AlarmePerdido.marcaNoRelogio(agora - 5_000L, agora))
        assertEquals(0L, AlarmePerdido.marcaNoRelogio(0L, agora))
    }

    // alarm-3: dois alarmes no mesmo minuto.
    private fun alarme(id: Int, h: Int, m: Int, dias: Int, ativo: Boolean = true) =
        Despertador.Alarme(id, h, m, dias, "n$id", ativo, cena = "c$id")

    @Test fun outrosAlarmesDoMesmoMinutoTocamJunto() {
        val a = alarme(1, 7, 0, TODO_DIA)
        val b = alarme(2, 7, 0, 0)
        val c = alarme(3, 7, 5, 0)
        val d = alarme(4, 7, 0, 0, ativo = false)
        val previsto = Despertador.proximaVez(a, 1_000_000_000L)!!
        assertEquals(listOf(2), Despertador.juntos(listOf(a, b, c, d), emptyMap(), 1, previsto).map { it.id })
        assertEquals(emptyList<Int>(), Despertador.juntos(listOf(a, b), emptyMap(), 1, 0L).map { it.id })   // sem hora (adb)
        // na soneca: a soneca do outro no mesmo instante também toca junto
        assertEquals(listOf(3), Despertador.juntos(listOf(a, c), mapOf(3 to previsto), 1, previsto).map { it.id })
    }

    @Test fun pararUsaOsAlarmesDoMesmoMinuto() {
        val fonte = CodeSource.file("AlarmeTocandoActivity.kt").readText()
        val parar = fonte.substringAfter("private fun parar(").substringBefore("private fun soneca()")
        assertTrue(parar.contains("Despertador.juntos("))
        assertTrue(parar.contains("Despertador.tocou(this, id, previsto)"))
        assertTrue(fonte.substringAfter("private fun soneca()").substringBefore("finish()").contains("previsto = previsto"))
    }

    // alarm-5: rotina ou lembrete abrindo tela por cima mandava o alarme para a soneca.
    @Test fun aberturasDeFundoEsperamOAlarme() {
        assertTrue(CodeSource.file("Rotinas.kt").readText().substringAfter("private fun acordar(").contains("RingingAlarm.startOrQueue("))
        assertTrue(CodeSource.file("LembretesTv.kt").readText().substringAfter("private fun abrirPergunta(").contains("RingingAlarm.startOrQueue("))
        assertTrue(CodeSource.file("RotinaAcordarActivity.kt").readText().contains("RingingAlarm.startOrQueue("))
        val tela = CodeSource.file("AlarmeTocandoActivity.kt").readText()
        assertTrue(tela.contains("RingingAlarm.active = true"))
        assertTrue(tela.substringAfter("override fun onDestroy()").substringBefore("super.onDestroy()").contains("RingingAlarm.release()"))
    }

    // alarm-6: o toque armado inexato (Play sem alarme exato) chegava 20 min depois e não tocava.
    @Test fun inexatoTemFolgaDeUmaHora() {
        val p = 1_000_000_000L
        assertTrue(AlarmePerdido.atrasado(p, p + 20 * 60_000L))
        assertFalse(AlarmePerdido.atrasado(p, p + 20 * 60_000L, inexato = true))
        assertTrue(AlarmePerdido.atrasado(p, p + 66 * 60_000L, inexato = true))
        assertFalse(AlarmePerdido.atrasado(0L, p, inexato = false))
        val diario = AlarmePerdido.Item(1, 6, 30, TODO_DIA, true)
        val devido = Despertador.proximaVez(Despertador.Alarme(1, 6, 30, TODO_DIA, "", true), p)!!
        val agora = devido + 30 * 60_000L
        assertTrue(AlarmePerdido.avaliar(listOf(diario), devido, 1, 0, agora).tocarAgora == null)
        assertEquals(devido, AlarmePerdido.avaliar(listOf(diario), devido, 1, 0, agora,
            tolerancia = AlarmePerdido.tolerancia(true)).tocarAgora?.em)
        assertTrue(CodeSource.file("AlarmeTocandoActivity.kt").readText().contains("AlarmeGarantia.EXTRA_INEXATO"))
    }

    // alarm-7: timer de sono perdido no reinício, com a contagem ainda na HOME.
    @Test fun bootArmaDeNovoOTimerDeSono() {
        assertTrue(CodeSource.file("BootReceiver.kt").readText().contains("Desligamento.reagendar("))
    }

    // listen-4: o ruído da noite (ou a rádio) tocava por cima do despertador.
    @Test fun alarmeCalaOOuvir() {
        val tela = CodeSource.file("AlarmeTocandoActivity.kt").readText()
        assertTrue(tela.substringAfter("override fun onCreate(").substringBefore("override fun onSaveInstanceState").contains("calarOuvir()"))
        val calar = tela.substringAfter("private fun calarOuvir()").substringBefore("private fun pararSom()")
        assertTrue(calar.contains("OuvirEstado.PARAR") && calar.contains("OuvirEstado.PAUSAR"))
    }
}

/** alarm-9 e a fila do alarme tocando (caça 03/12/2026), com as preferências de verdade. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AlarmSnoozeTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Before fun limpar() {
        ctx.getSharedPreferences(Despertador.PREFS, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        RingingAlarm.release()
    }

    @Test fun pararOutroAlarmeNaoApagaASoneca() {
        val a = Despertador.salvar(ctx, Despertador.Alarme(0, 7, 0, 0b1111111, "A", true))
        val b = Despertador.salvar(ctx, Despertador.Alarme(0, 7, 5, 0b1111111, "B", true))
        Despertador.soneca(ctx, a.id)
        Despertador.tocou(ctx, b.id)
        assertEquals(setOf(a.id), Despertador.sonecas(ctx).keys)
        Despertador.soneca(ctx, b.id)   // adiar o B também não toma a vaga do A
        assertEquals(setOf(a.id, b.id), Despertador.sonecas(ctx).keys)
        Despertador.tocou(ctx, a.id)
        assertEquals(setOf(b.id), Despertador.sonecas(ctx).keys)
    }

    @Test fun sonecaAntigaDeQuemAtualizouContinua() {
        // O alarme fica 12 h longe de agora: com hora fixa (07:00) o teste falhava toda manhã entre 06:55 e 07:00 do relógio
        // do CI, porque o próximo toque do alarme chegava antes da soneca de 5 min (a main ficou vermelha em 04/12/2026).
        val hora = (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) + 12) % 24
        val a = Despertador.salvar(ctx, Despertador.Alarme(0, hora, 0, 0b1111111, "A", true))
        val em = System.currentTimeMillis() + 5 * 60_000L
        ctx.getSharedPreferences(Despertador.PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putLong("soneca_em", em).putInt("soneca_id", a.id).commit()
        assertEquals(mapOf(a.id to em), Despertador.sonecas(ctx))
        assertEquals(em, Despertador.proximo(ctx)?.second)
    }

    @Test fun pararDesligaOUmaVezDoMesmoMinuto() {
        val a = Despertador.salvar(ctx, Despertador.Alarme(0, 7, 0, 0b1111111, "A", true))
        val b = Despertador.salvar(ctx, Despertador.Alarme(0, 7, 0, 0, "B", true))
        val previsto = Despertador.proximaVez(a)!!
        Despertador.tocou(ctx, a.id, previsto)
        assertFalse(Despertador.listar(ctx).first { it.id == b.id }.ativo)
        assertTrue(Despertador.listar(ctx).first { it.id == a.id }.ativo)
    }

    @Test fun telaPedidaComAlarmeTocandoEsperaNaFila() {
        val i = android.content.Intent("x").setPackage(ctx.packageName)
        assertFalse(RingingAlarm.queue(i))
        RingingAlarm.active = true
        assertTrue(RingingAlarm.queue(i))
        assertEquals(1, RingingAlarm.release().size)
        assertFalse(RingingAlarm.active)
        assertTrue(RingingAlarm.release().isEmpty())
    }
}
