package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Environment
import android.os.StatFs
import br.paulo.tvlauncher.Avisos
import br.paulo.tvlauncher.resources.R
import java.time.LocalDate

/**
 * Ideia 41, quando o armazenamento enche: a medida de cada dia e o aviso. A conta é do [TendenciaDisco] (no :core);
 * aqui fica o que é Android (StatFs, prefs, aviso). Refatoração G, 01/12/2026: era o PainelSaude.registrarDisco, no
 * :app; desceu para o HistoricoRede (que chama uma vez por dia) poder morar no :system.
 */
object DiskTrend {
    /** Prefs com as medidas ("disco") e o último aviso ("avisado"). O nome é o de antes: está no backup completo. */
    const val PREFS = "saude_tendencia"

    /** As medidas guardadas (uma por dia). */
    fun points(ctx: Context) =
        TendenciaDisco.ler(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("disco", null))

    /**
     * Guarda o espaço livre de hoje (uma vez por dia, chamado pelo HistoricoRede) e, se a reta diz que enche em até
     * [TendenciaDisco.AVISAR_DIAS] dias, avisa no celular (no máximo uma vez por semana).
     */
    fun record(ctx: Context) {
        val app = ctx.applicationContext
        val s = StatFs(Environment.getDataDirectory().path)
        val hoje = LocalDate.now()
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val l = TendenciaDisco.registrar(points(app), hoje, s.availableBytes)
        p.edit().putString("disco", TendenciaDisco.escrever(l)).apply()
        val dias = TendenciaDisco.diasAteEncher(l, hoje, s.totalBytes) ?: return
        if (dias > TendenciaDisco.AVISAR_DIAS) return
        val avisado = runCatching { LocalDate.parse(p.getString("avisado", "")) }.getOrNull()
        if (avisado != null && avisado > hoje.minusDays(7)) return
        p.edit().putString("avisado", hoje.toString()).apply()
        // Disco previsto (Sofy, ideia 45): a Ilha e o barramento também ficam sabendo, não só o celular.
        runCatching {
            SofyBusTv.emit(app, SofyBus.Source.SOFY, "disk_filling", ok = false, detail = "$dias dias")
            ObserverStore.enqueueNote(app, ObserverCore.sofyNote(
                ObserverCore.Kind.DISK_FILLING, System.currentTimeMillis(),
                ObserverCore.Step.SUGGESTS, listOf(dias.toString())))
        }
        Avisos.enviar(app, Avisos.Tipo.ARMAZENAMENTO, app.getString(R.string.rd_disco_titulo),
            app.getString(R.string.rd_disco_texto, dias, s.availableBytes / (1L shl 20)))
    }
}
