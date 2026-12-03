package br.paulo.tvlauncher.weather

import android.content.Context
import br.paulo.tvlauncher.DicasClima
import br.paulo.tvlauncher.resources.R

/**
 * A previsão de amanhã na ilha, à noite (estruturação, 03/12/2026, proposta 1 aprovada pelo Paulo).
 *
 * Porquê: a HOME já grava a previsão de amanhã a cada busca ([SavedWeather], chaves `amanha_*`), mas nenhuma tela lia
 * esse dado desde que a barra do protetor antigo saiu. À noite, "como vai estar amanhã?" é a pergunta da casa (roupa,
 * guarda-chuva, sair cedo).
 * Para quê: a ilha da HOME e a do descanso mostram "Amanhã · Chuva fraca, 24° / 16° · 70%" das [DESDE_HORA] até a
 * meia-noite, por último na fila (só aparece quando há lugar; nunca cresce nem pede atenção).
 * Como: lê só o que já está gravado (sem rede); um dado mais velho que [VALIDADE_MS] não vale (TV sem rede desde cedo).
 * Os textos já existem em todas as línguas (`pr_amanha`, o nome do tempo de [IconesClima], a chance de [RainChance]).
 */
object TomorrowLine {
    /** A partir desta hora local (inclusive) a ilha fala de amanhã. */
    const val DESDE_HORA = 18
    /** Previsão gravada há mais tempo que isso não aparece. */
    const val VALIDADE_MS = 6 * 3_600_000L

    /** Mostra agora? [hora] = hora local (0-23); [emMs] = quando a previsão foi gravada. Pura (TomorrowLineTest). */
    fun mostrar(hora: Int, emMs: Long, agoraMs: Long): Boolean =
        hora >= DESDE_HORA && emMs > 0 && agoraMs - emMs in 0..VALIDADE_MS

    /**
     * "Amanhã · Chuva fraca, 24° / 16°" e, com chuva provável ([DicasClima.SECO] ou mais), " · 70%". [tempo] vazio = só as
     * temperaturas. Pura (TomorrowLineTest).
     */
    fun texto(rotulo: String, tempo: String, max: Int, min: Int, chuva: Int, chance: (Int) -> String): String {
        val temps = "$max° / $min°"
        val corpo = if (tempo.isBlank()) temps else "${tempo.trim()}, $temps"
        return "$rotulo · $corpo" + if (chuva >= DicasClima.SECO) " · ${chance(chuva)}" else ""
    }

    /** A linha de agora, ou null (fora do horário, sem previsão de amanhã ou velha demais). */
    fun ler(ctx: Context, agora: Long = System.currentTimeMillis()): String? {
        val hora = java.util.Calendar.getInstance().apply { timeInMillis = agora }.get(java.util.Calendar.HOUR_OF_DAY)
        val a = SavedWeather.tomorrow(ctx) ?: return null
        if (!mostrar(hora, a.em, agora)) return null
        return texto(ctx.getString(R.string.pr_amanha), IconesClima.texto(a.codigo), a.max, a.min, a.chuva) { RainChance.texto(ctx, it) }
    }
}
