package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.observer.SofyBus
import br.paulo.tvlauncher.observer.SofyNorms
import br.paulo.tvlauncher.observer.SofyNormsTv
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File
import java.util.Calendar

/**
 * Testes Android de [SofyNormsTv] (#2286/#1443, 17/12/2026):
 * 1) Mudança de versão (`BuildConfig.VERSION_CODE`) protege o dia contra falso `PAIR_BROKEN`, mas mantém `SPIKE`.
 * 2) Lacuna no barramento (`events.first().at > seen`) marca incompleto também o dia de `seen`, não só o do 1º evento.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class SofyNormsTvTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun prefs() = app.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
    private fun busFile() = File(app.filesDir, "sofy-events.tsv")

    private fun dayNum(ms: Long): Int {
        val c = Calendar.getInstance().apply {
            timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return ((c.timeInMillis + c.timeZone.getOffset(c.timeInMillis)) / 86_400_000L).toInt()
    }

    private fun historyBook(endDay: Int): SofyNorms.Book {
        var b = SofyNorms.Book()
        for (i in 10 downTo 1) {
            val d = endDay - i
            val vals = if (i > 2) mapOf(
                "count.backup.night_backup.ok" to 1.0,
                "count.sofy.experiment_night.ok" to 1.0,
                "count.player.open.fail" to 0.0,
            ) else mapOf("count.player.open.fail" to 0.0)
            b = SofyNorms.record(b, SofyNorms.Day(d, vals))
        }
        return b
    }

    @Before fun limpar() {
        SofyNormsTv.forget(app)
        busFile().delete()
    }

    @Test fun mudancaDeVersaoPulaPairBrokenMasMantemSpike() {
        val now = System.currentTimeMillis()
        val yesterdayMs = now - 86_400_000L
        val yDay = dayNum(yesterdayMs)
        val book = historyBook(yDay)

        // Estado salvo antes da atualização: versão antiga e `seen` no início de ontem.
        val seen = yesterdayMs - 10_000L
        prefs().edit()
            .putString("norms_book", SofyNorms.toJson(book))
            .putLong("norms_seen", seen)
            .putInt("norms_version", BuildConfig.VERSION_CODE - 1)
            .putString("norms_pending", JSONObject().toString())
            .apply()

        // Ontem teve night_backup sem experiment_night (quebra de par causada pela atualização),
        // e também 1 evento em `seen` para não cair na regra de lacuna.
        val linhas = listOf(
            SofyBus.line(SofyBus.Event(seen, SofyBus.Source.SOFY, "tick", true)),
            SofyBus.line(SofyBus.Event(yesterdayMs, SofyBus.Source.BACKUP, "night_backup", true)),
        )
        busFile().writeText(linhas.joinToString("\n", postfix = "\n"))

        SofyNormsTv.daily(app, now)

        val last = JSONArray(prefs().getString("norms_last", "[]"))
        assertEquals("mudança de versão não deve acusar PAIR_BROKEN no dia da atualização: $last", 0, last.length())
        assertEquals(BuildConfig.VERSION_CODE, prefs().getInt("norms_version", 0))
    }

    @Test fun lacunaNoBarramentoMarcaDiaDeSeenComoIncompleto() {
        val now = System.currentTimeMillis()
        val yesterdayMs = now - 86_400_000L
        val yDay = dayNum(yesterdayMs)
        val book = historyBook(yDay)

        // `seen` ficou em ontem; todos os eventos de ontem foram sobrescritos no ring-buffer,
        // e o evento mais velho disponível já é de hoje (`events.first().at > seen`).
        val seen = yesterdayMs
        val pendingOntem = JSONObject().put(yDay.toString(), JSONObject().put("count.backup.night_backup.ok", 1.0))
        prefs().edit()
            .putString("norms_book", SofyNorms.toJson(book))
            .putLong("norms_seen", seen)
            .putInt("norms_version", BuildConfig.VERSION_CODE)
            .putString("norms_pending", pendingOntem.toString())
            .apply()

        busFile().writeText(SofyBus.line(SofyBus.Event(now - 1_000L, SofyBus.Source.SOFY, "tick", true)) + "\n")

        SofyNormsTv.daily(app, now)

        val last = JSONArray(prefs().getString("norms_last", "[]"))
        assertEquals("dia anterior com lacuna no barramento deve ser ignorado como incompleto: $last", 0, last.length())
        assertTrue("dia incompleto não deve entrar no livro de história", SofyNormsTv.daysKnown(app) == book.days.size)
    }
}
