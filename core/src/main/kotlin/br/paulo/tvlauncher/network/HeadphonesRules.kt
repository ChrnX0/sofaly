package br.paulo.tvlauncher.network

/**
 * A regra do "fone caiu, o som para" (01/12/2026, ideia do cleanyourtv, add-on Headphones). O lado Android é o
 * HeadphonesGuard (:system).
 *
 * Porquê: a bateria do fone Bluetooth acaba (ou alguém o desliga) no meio do filme e o Android manda o som para os
 * alto-falantes da TV, no volume do fone. À noite isso acorda a casa.
 * Para quê: quem assiste de fone continua em silêncio: o que tocava pausa, como no celular.
 * Como: o Android avisa (ACTION_AUDIO_BECOMING_NOISY) quando a saída sai de um fone para o alto-falante; o guarda manda
 * a tecla "pausar" para o app que está tocando (qualquer app com sessão de mídia: YouTube, Netflix, o nosso player).
 * Liga com: AudioSyncTv (que já percebe a troca de saída para o atraso do Som no fone), a Hora de dormir e a Noite
 * (NoiteRegras), e o nosso player (PlayerEngine também pausa sozinho com o mesmo aviso).
 */
object HeadphonesRules {
    /** Chave nas preferências comuns; ligado de fábrica, como em todo celular. */
    const val PREF = "pausar_ao_tirar_fone"

    /** Pausar agora? Só se a regra está ligada e há som tocando (sem som não há o que pausar nem tecla a mandar). */
    fun shouldPause(enabled: Boolean, musicActive: Boolean): Boolean = enabled && musicActive
}
