package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.StoredFile
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.alarm.AgendaPerfis
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.family.PerfilDados
import java.util.TimeZone
import br.paulo.tvlauncher.TvScreens

/**
 * Agenda da família (degrau 2): a parte do Android. Regras em AgendaPerfis.kt. Prefs "agenda_perfis" (entram no backup).
 *  - [agendar]: um alarme para a próxima troca (refeito a cada mudança, a cada processo novo e depois de cada troca);
 *  - o alarme (AgendaPerfisReceiver, no :ui; aberto pelo nome em TvScreens) e a HOME ao voltar ([conferir]) aplicam a troca que vale agora.
 * A troca automática não pede PIN (quem marcou foi o adulto, atrás do PIN), mas liga/desliga as regras de criança
 * como a troca à mão (PerfilCriancaTv.trocarSemPin).
 */
object AgendaPerfisTv {
    private const val TAG = "TvLauncher.AgendaPerfis"
    private const val PREFS = "agenda_perfis"
    private const val LISTA = "lista"
    private const val APLICADA = "aplicada_em"
    private const val ACAO = "br.paulo.tvlauncher.AGENDA_PERFIL"
    private val zona get() = TimeZone.getDefault()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lista(ctx: Context): List<AgendaPerfis.Entrada> = AgendaPerfis.ordenar(AgendaPerfis.ler(prefs(ctx).getString(LISTA, null)))

    fun gravar(ctx: Context, l: List<AgendaPerfis.Entrada>) {
        // Marca "aplicada agora": uma entrada nova cujo horário já passou hoje não troca o perfil na mesma hora.
        StoredFile.keepUnreadable(prefs(ctx), LISTA)
        prefs(ctx).edit().putString(LISTA, AgendaPerfis.escrever(l)).putLong(APLICADA, System.currentTimeMillis()).apply()
        agendar(ctx)
    }

    private fun pendente(ctx: Context) = PendingIntent.getBroadcast(ctx, 7302,
        TvScreens.intent(ctx, TvScreens.PROFILE_SCHEDULE_RECEIVER).setAction(ACAO), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun agendar(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendente(ctx))
        val (_, quando) = AgendaPerfis.proxima(lista(ctx), System.currentTimeMillis(), zona) ?: return
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(ctx))
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(ctx))
        } catch (e: Exception) { Log.w(TAG, "alarme: ${e.safeSummary()}") }
    }

    /** Tira da agenda as trocas para o perfil [id] (apagar um perfil local, PR 6) e refaz o alarme. */
    fun esquecerPerfil(ctx: Context, id: String) {
        val chave = PerfilDados.sanitizar(id)
        val l = lista(ctx)
        val fica = l.filter { PerfilDados.sanitizar(it.conta) != chave }
        if (fica.size == l.size) return
        prefs(ctx).edit().putString(LISTA, AgendaPerfis.escrever(fica)).apply()
        agendar(ctx)
    }

    /** Aplica a troca que vale agora, se ainda não aplicada. true = trocou o perfil. */
    fun conferir(ctx: Context): Boolean {
        val l = lista(ctx)
        if (l.isEmpty() || ModoVisita.ativo(ctx)) return false   // visita/hóspede: o perfil fica genérico
        val agora = System.currentTimeMillis()
        val e = AgendaPerfis.deveAplicar(l, agora, zona, prefs(ctx).getLong(APLICADA, 0L)) ?: return false
        prefs(ctx).edit().putLong(APLICADA, agora).apply()
        val contas = Perfil.perfis(ctx)   // um perfil local (01/12/2026) também pode estar na agenda; só Google o derrubaria
        val para = contas.firstOrNull { PerfilDados.sanitizar(it) == PerfilDados.sanitizar(e.conta) } ?: return false
        val de = Perfil.ativa(ctx, contas)
        if (de == para) return false
        PerfilCriancaTv.trocarSemPin(ctx, de, para)
        Log.i(TAG, "perfil trocado pela agenda")
        return true
    }
}
