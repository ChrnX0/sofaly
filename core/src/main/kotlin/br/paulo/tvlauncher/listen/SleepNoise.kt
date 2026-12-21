package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.alarm.NightVolume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/**
 * Ruído para dormir (01/12/2026, item 3 da lista do Paulo; ideia vista em launchers concorrentes).
 *
 * Porquê: tem gente que dorme com a TV ligada; um chiado constante abafa os barulhos da casa e da rua, e desligando
 * sozinho a TV não fica a noite toda tocando.
 * Para quê: ruído branco, rosa ou marrom feito NA PRÓPRIA TV (sem rede, sem arquivo de áudio licenciado), com timer
 * (15/30/60/90 min ou até a Noite da casa acabar) e um fim devagar, sem susto.
 * Como: esta parte é a pura (gerador, duração do timer, curva do volume, volume de partida), com teste no computador
 * (SleepNoiseTest). Quem toca é o SleepNoisePlayer (AudioTrack) dentro do OuvirServico, no :player; a escolha fica na
 * tela da Rádio (prateleira "Sons para dormir"). Liga com a Noite da casa ([br.paulo.tvlauncher.alarm.NoiteCasa]) e o
 * teto de volume da noite ([NightVolume], HoraDormirTv.tetoAgora).
 */
object SleepNoise {
    enum class Cor { BRANCO, ROSA, MARROM }

    /** Amostras por segundo do som gerado (mono). */
    const val TAXA = 44_100

    /** Os timers em minutos, na ordem da lista (o "até a noite acabar" vem antes, só dentro da noite). */
    val TIMER_MIN = listOf(15, 30, 60, 90)
    /** Escolha "até a Noite da casa acabar". */
    const val ATE_FIM_DA_NOITE = -1
    /** Escolha "sem timer" (toca até alguém parar ou a tela apagar). */
    const val SEM_TIMER = 0

    /** O ganho de partida do som: começa baixo (a pessoa sobe no volume da TV se quiser). */
    const val GANHO_INICIAL = 0.35f
    /** Subida do começo (do silêncio ao [GANHO_INICIAL]): sem estalo ao tocar. */
    const val SUBIDA_MS = 8_000L
    /** O fim devagar dura no máximo isto (e no máximo 1/3 do timer). */
    const val DESCIDA_MAX_MS = 10 * 60_000L

    /**
     * Gerador do ruído. [semente] fixa = a mesma sequência sempre (o teste repete exato). Xorshift de 32 bits: rápido,
     * sem objeto por amostra, e o ruído não precisa de aleatoriedade de verdade.
     */
    class Gerador(val cor: Cor, semente: Int = 0x2545F491) {
        private var x = if (semente == 0) 1 else semente
        // Filtro rosa de Paul Kellet (a versão "refinada"): soma de passa-baixas em oitavas.
        private var b0 = 0f; private var b1 = 0f; private var b2 = 0f; private var b3 = 0f
        private var b4 = 0f; private var b5 = 0f; private var b6 = 0f
        // Marrom: integrador com vazamento (não deriva para longe do zero).
        private var ultimo = 0f

        /** Branco uniforme em [-1, 1). */
        private fun branco(): Float {
            x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
            return (x ushr 8) / 8_388_608f - 1f   // 24 bits / 2^23 - 1
        }

        fun proxima(): Float {
            val w = branco()
            val s = when (cor) {
                Cor.BRANCO -> w * 0.35f
                Cor.ROSA -> {
                    b0 = 0.99886f * b0 + w * 0.0555179f
                    b1 = 0.99332f * b1 + w * 0.0750759f
                    b2 = 0.96900f * b2 + w * 0.1538520f
                    b3 = 0.86650f * b3 + w * 0.3104856f
                    b4 = 0.55000f * b4 + w * 0.5329522f
                    b5 = -0.7616f * b5 - w * 0.0168980f
                    val p = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362f
                    b6 = w * 0.115926f
                    p * 0.11f
                }
                Cor.MARROM -> {
                    ultimo = (ultimo + 0.02f * w) / 1.02f
                    ultimo * 3.5f
                }
            }
            return s.coerceIn(-1f, 1f)
        }

        /** Enche [buf] inteiro com o ruído. */
        fun encher(buf: FloatArray) { for (i in buf.indices) buf[i] = proxima() }
    }

    /**
     * Quanto dura o timer [escolha] (minutos, [ATE_FIM_DA_NOITE] ou [SEM_TIMER]) a partir de [minutoAgora] (desde 0 h),
     * com a noite da casa [inicioNoite]..[fimNoite]. 0 = sem timer. null = a escolha não vale agora: "até a noite acabar"
     * fora da noite (nunca vira "daqui a 20 horas") ou com a noite vazia (início igual ao fim).
     */
    fun duracaoMs(escolha: Int, minutoAgora: Int, inicioNoite: Int, fimNoite: Int): Long? = when {
        escolha == SEM_TIMER -> 0L
        escolha > 0 -> escolha * 60_000L
        escolha != ATE_FIM_DA_NOITE -> null
        !NightVolume.naNoite(minutoAgora, inicioNoite, fimNoite) -> null
        else -> {
            // A mesma conta do FiltroNoturno.minutosAteVirar: dá a volta na meia-noite.
            val min = ((fimNoite - minutoAgora) % 1440 + 1440) % 1440
            if (min <= 0) null else min * 60_000L
        }
    }

    /** As escolhas da lista do timer, na ordem: "até a noite acabar" primeiro (só dentro da noite), os minutos, e sem timer. */
    /**
     * À noite, "Sons para dormir" sobe para logo depois do que toca e ganha o foco ao abrir o Ouvir, mas só para quem já
     * tocou um som alguma vez (15/12/2026, vieses rodada 2, OK do Paulo): quem nunca usou continua vendo as rádios dele
     * primeiro (favoritas/recentes), sem uma prateleira estranha roubando o lugar toda noite.
     */
    fun dormirPrimeiro(naNoite: Boolean, jaUsouRuido: Boolean): Boolean = naNoite && jaUsouRuido

    fun opcoes(naNoite: Boolean): List<Int> = (if (naNoite) listOf(ATE_FIM_DA_NOITE) else emptyList()) + TIMER_MIN + SEM_TIMER

    /**
     * O ganho da amostra no instante [decorridoMs] de um timer de [totalMs] (0 ou menos = sem fim): sobe do zero em
     * [SUBIDA_MS], fica em [alvo], e nos últimos min([DESCIDA_MAX_MS], total/3) desce por um cosseno até zero exato no fim.
     */
    fun ganho(decorridoMs: Long, totalMs: Long, alvo: Float = GANHO_INICIAL): Float {
        if (decorridoMs <= 0) return 0f
        val subida = min(1f, decorridoMs.toFloat() / SUBIDA_MS)
        if (totalMs <= 0) return alvo * subida
        if (decorridoMs >= totalMs) return 0f
        val descida = min(DESCIDA_MAX_MS, totalMs / 3).coerceAtLeast(1L)
        val falta = totalMs - decorridoMs
        val fim = if (falta >= descida) 1f else (0.5 - 0.5 * cos(PI * falta / descida)).toFloat()
        return alvo * subida * fim
    }

    /**
     * Quanto o ganho pode SUBIR por bloco de [blocoMs]: do zero ao [GANHO_INICIAL] em [SUBIDA_MS], como no começo.
     * Descer não tem limite (o fim devagar já é suave).
     */
    fun subidaMaxima(blocoMs: Long): Float = GANHO_INICIAL * blocoMs / SUBIDA_MS

    /**
     * O ganho do próximo bloco: o [alvo] de [ganho], mas subindo no máximo [subidaMaxima] por bloco a partir do [antes].
     * Trocar o timer no meio do fim devagar ("Desligado" ou "+15 min" no menu Som) fazia o ganho pular de ~0,03 para
     * 0,35 em 100 ms, uns 20 dB de uma vez de madrugada (revisão do #809). Agora volta devagar.
     */
    fun suavizar(antes: Float, alvo: Float, blocoMs: Long): Float = min(alvo, antes + subidaMaxima(blocoMs))

    /** Já acabou (o fim devagar chegou ao zero)? */
    fun acabou(decorridoMs: Long, totalMs: Long): Boolean = totalMs > 0 && decorridoMs >= totalMs

    /**
     * O volume da TV ao começar (0..[max]): desce até o teto da noite [tetoPct] (null = sem teto: não mexe),
     * nunca sobe acima de [atual]. Volume já zerado fica zerado (a pessoa calou de propósito).
     */
    fun volumeInicial(atual: Int, max: Int, tetoPct: Int?): Int {
        if (max <= 0 || atual <= 0) return atual.coerceAtLeast(0)
        // Sem teto (de dia): não mexe. O ruído já começa baixo e sobe devagar; baixar a TV de dia e nunca devolver deixava
        // o volume mais baixo sem explicação (revisão do #809).
        val pct = (tetoPct ?: return atual).coerceIn(0, 100)
        val limite = (max * pct / 100).coerceAtLeast(1)
        return min(atual, limite)
    }

    /**
     * O volume para devolver quando o ruído acaba: o de [antes], se o volume [atual] ainda é o que o ruído pôs ([posto]:
     * ninguém mexeu) e não é [noite] (de madrugada a TV não sobe sozinha; o volume baixo fica). null = não mexe.
     */
    fun volumeDeVolta(antes: Int, posto: Int, atual: Int, noite: Boolean): Int? =
        if (antes < 0 || noite || atual != posto || antes <= atual) null else antes

    /** Minutos que faltam até [fimEm] (relógio do aparelho), arredondado para cima; 0 = sem timer ou já passou. */
    fun minutosRestantes(fimEm: Long, agora: Long): Int =
        if (fimEm <= 0 || fimEm <= agora) 0 else ((fimEm - agora + 59_999) / 60_000).toInt()
}
