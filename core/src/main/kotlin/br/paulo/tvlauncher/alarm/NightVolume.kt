package br.paulo.tvlauncher.alarm

/**
 * Teto de volume à noite para a casa toda (01/12/2026, ideia do cleanyourtv, add-on de volume noturno).
 *
 * Porquê: o teto da noite (ideia 21, na Noite da casa [NoiteCasa], SofyHabitsTv.KEY_NIGHT_CEILING) só ligava aceitando a sugestão da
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

    /**
     * O próximo degrau a partir de [atual] (+1 = sobe, -1 = desce, dá a volta). Valor fora da lista (a Sofy grava 25, 35,
     * 45...) vai ao degrau vizinho NA DIREÇÃO pedida: 25 desce a 20 e sobe a 30 (antes 25 descia a 0 e desligava o teto;
     * revisão do #778).
     */
    fun proximo(atual: Int, delta: Int): Int {
        val i = DEGRAUS.indexOf(atual)
        if (i >= 0) return DEGRAUS[Math.floorMod(i + delta, DEGRAUS.size)]
        return if (delta > 0) DEGRAUS.firstOrNull { it > atual } ?: DEGRAUS.first()
        else DEGRAUS.lastOrNull { it < atual } ?: DEGRAUS.last()
    }

    /**
     * [minuto] (desde 0h) cai na noite da casa [inicio]..[fim]? A noite que passa da meia-noite (23:00-07:00) dá a volta.
     * Porquê: o teto era fixo 23 h às 6 h e ignorava a Noite da casa que o Não perturbe e o filtro já seguem (Revisão na
     * Sala, 01/12/2026). Início igual ao fim = noite vazia (nunca vale).
     */
    fun naNoite(minuto: Int, inicio: Int, fim: Int): Boolean =
        if (inicio <= fim) minuto in inicio until fim else minuto >= inicio || minuto < fim

    /** "23:00–07:00", o horário mostrado na linha de Extras e na sugestão da Sofy. */
    fun faixa(inicio: Int, fim: Int): String = br.paulo.tvlauncher.TimeText.minuteOfDay(inicio) + "–" + br.paulo.tvlauncher.TimeText.minuteOfDay(fim)
}
