package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.player.Canal

/**
 * Regras puras do controle da família (ideias 33 e 34 do estudo de 13/11/2026), sem nada do Android, para testar no
 * computador (FamiliaTest). Quem usa: TempoTelaTv (cota diária). O PIN das crianças mora em PinFamilia.kt.
 */

/**
 * Tempo de tela por dia (ideia 33): uma cota de minutos por dia para os apps. Conta só com a tela acesa e um app que
 * conta na frente (fora dos essenciais e da lista de apps liberados da hora de dormir). Acabou: o app volta para a HOME
 * com aviso, como na hora de dormir. Com o PIN, dá para dar mais tempo só para hoje. Zera à meia-noite.
 */
object TempoTela {
    const val CHAVE_COTA = "tela_cota"         // minutos por dia
    const val CHAVE_ESTADO = "tela_estado"     // "dia;usadoMs;extraMin"
    const val PADRAO_COTA = 120
    const val PASSO_COTA = 30
    const val MIN_COTA = 30
    const val MAX_COTA = 8 * 60
    const val EXTRA_MIN = 30
    const val AVISO_ANTES_MS = 5 * 60_000L
    /** Um intervalo maior que isto entre duas contagens (TV dormiu, processo parado) não conta inteiro. */
    const val MAX_PASSO_MS = 90_000L

    /** [dia] = AAAAMMDD do dia da conta. [usadoMs] = tempo contado hoje. [extraMin] = tempo a mais dado hoje com o PIN. */
    data class Estado(val dia: Int, val usadoMs: Long, val extraMin: Int)

    fun ler(texto: String?): Estado {
        val p = texto.orEmpty().split(';')
        return Estado(p.getOrNull(0)?.toIntOrNull() ?: 0, (p.getOrNull(1)?.toLongOrNull() ?: 0L).coerceAtLeast(0L),
            (p.getOrNull(2)?.toIntOrNull() ?: 0).coerceIn(0, 24 * 60))
    }

    fun escrever(e: Estado): String = "${e.dia};${e.usadoMs};${e.extraMin}"

    /** O estado de [hoje]: se o guardado é de outro dia, começa do zero. */
    fun doDia(e: Estado, hoje: Int): Estado = if (e.dia == hoje) e else Estado(hoje, 0L, 0)

    /** Soma [passoMs] ao dia [hoje] (limitado a [MAX_PASSO_MS]; negativo, de relógio que voltou, não conta). */
    fun somar(e: Estado, hoje: Int, passoMs: Long): Estado {
        val d = doDia(e, hoje)
        return d.copy(usadoMs = d.usadoMs + passoMs.coerceIn(0L, MAX_PASSO_MS))
    }

    /** Dá [min] a mais só para hoje. */
    fun darMais(e: Estado, hoje: Int, min: Int = EXTRA_MIN): Estado = doDia(e, hoje).let { it.copy(extraMin = (it.extraMin + min).coerceAtMost(24 * 60)) }

    /** Quanto falta hoje, em ms (0 = acabou). */
    fun restanteMs(e: Estado, hoje: Int, cotaMin: Int): Long {
        val d = doDia(e, hoje)
        return ((cotaMin + d.extraMin) * 60_000L - d.usadoMs).coerceAtLeast(0L)
    }

    fun acabou(e: Estado, hoje: Int, cotaMin: Int): Boolean = restanteMs(e, hoje, cotaMin) == 0L

    /**
     * Este app gasta a cota? A HOME, as janelas do sistema e os apps liberados da hora de dormir não gastam. No nosso
     * pacote, as telas de assistir e jogar ([classe] em KidsBreak.NOSSAS_QUE_CONTAM) gastam: antes o pacote inteiro era
     * isento e o nosso player, Filmes e Séries passavam da cota sem contar (caça 02/12/2026). A regra é a da hora de dormir.
     */
    fun conta(pacote: String?, permitidos: Set<String>, classe: String? = null): Boolean =
        HoraDormir.barra(pacote, classe, permitidos)

    /**
     * A hora que decide o dia da cota (caça 02/12/2026): com a hora automática (ou travada pelo dono, TravaRelogio), a
     * do sistema. Com a hora manual, a do sistema quando este processo a viu por último em hora automática ou subiu
     * ([refParede]/[refElapsed]) mais o elapsedRealtime desde então: adiantar a data à mão não zera o tempo usado hoje.
     */
    fun horaDaConta(automatica: Boolean, parede: Long, elapsed: Long, refParede: Long, refElapsed: Long): Long =
        if (automatica || refParede <= 0L) parede else refParede + (elapsed - refElapsed).coerceAtLeast(0L)

    /** A contagem acabou de cruzar os 5 min finais? (avisa uma vez só) */
    fun cruzouAviso(antesMs: Long, depoisMs: Long): Boolean = antesMs > AVISO_ANTES_MS && depoisMs <= AVISO_ANTES_MS && depoisMs > 0

    /** A próxima cota da linha das Configurações: +30 min, dando a volta de 8 h para 30 min. */
    fun proximaCota(atual: Int, passo: Int = PASSO_COTA): Int {
        val v = atual + passo
        return when { v > MAX_COTA -> MIN_COTA; v < MIN_COTA -> MAX_COTA; else -> v }
    }

    /** "1 h 30 min", "45 min", "2 h". */
    fun texto(ms: Long, h: String = "h", min: String = "min"): String {
        val total = ((ms + 59_999) / 60_000).toInt()
        val hs = total / 60; val m = total % 60
        return when { hs == 0 -> "$m $min"; m == 0 -> "$hs $h"; else -> "$hs $h $m $min" }
    }
}

/** Despertador com canal (ideia 30): qual canal tocar. Pura (FamiliaTest). */
object CanalDespertar {
    /** O canal [id] da lista, se existir e não estiver bloqueado pelo controle parental. null = toca o som suave. */
    fun escolher(canais: List<Canal>, id: String?, parental: ControleParental.Regras): Canal? {
        if (id.isNullOrBlank()) return null
        val c = canais.firstOrNull { it.id == id } ?: return null
        return if (ControleParental.bloqueado(c, parental)) null else c
    }
}
