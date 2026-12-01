package br.paulo.tvlauncher.alarm

/**
 * Teto de volume à noite para a casa toda (01/12/2026, ideia do cleanyourtv, add-on de volume noturno).
 *
 * Porquê: o teto da noite (ideia 21, 23 h às 6 h, SofyHabitsTv.KEY_NIGHT_CEILING) só ligava aceitando a sugestão da
 * Sofy, e depois não havia como mudar nem desligar. Quem quer o teto sem esperar a Sofy aprender não tinha onde ligar.
 * Para quê: ninguém acorda a casa com o volume alto de madrugada, adulto ou criança, escolhendo o teto em Extras.
 * Como: uma linha em Extras > Hora de dormir passa pelos degraus de [DEGRAUS] (0 = desligado). Quem aplica o teto é o
 * mesmo caminho de antes: HoraDormirTv (tecla VOLUME + e a vigia da LG pareada) lê ceilingNow.
 * Liga com: a Hora de dormir das crianças (que manda quando está valendo), a sugestão TETO_NOITE da Sofy (que some
 * quando já há teto) e o HeadphonesGuard (o outro jeito de não acordar a casa).
 */
object NightVolume {
    /** % do volume máximo; 0 = desligado. */
    val DEGRAUS = listOf(0, 20, 30, 40, 50, 60, 70, 80)

    /** O próximo degrau a partir de [atual] (+1 = sobe, -1 = desce, dá a volta). Valor fora da lista vai ao mais próximo. */
    fun proximo(atual: Int, delta: Int): Int {
        val i = DEGRAUS.indices.minByOrNull { kotlin.math.abs(DEGRAUS[it] - atual) } ?: 0
        return DEGRAUS[Math.floorMod(i + delta, DEGRAUS.size)]
    }
}
