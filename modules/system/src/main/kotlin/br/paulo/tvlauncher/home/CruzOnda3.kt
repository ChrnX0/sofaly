package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.settings.Extras

/**
 * Onda 3 do estudo da tela inicial (aprovada pelo Paulo em 18/11/2026, "Sim, tudo"; o modo ambiente saiu em 03/12/2026): arte que desliza
 * (paralaxe), barra de cima em vidro, "Quem está vendo?" ao ligar e "Dormir em 30 min" à noite.
 *
 * Aqui ficam as regras puras (teste JVM: CruzOnda3Test) e as chaves de cada parte, todas ligadas de fábrica e com
 * linha própria em Configurações › Tela inicial. Quem desenha é a MainActivity/HomeCruz.
 */
object CruzOnda3 {
    // ---- chaves (Extras.numero: 1 ligado, 0 desligado)
    const val CHAVE_PARALAXE = "cruz_paralaxe"
    const val CHAVE_QUEM = "cruz_quem"
    const val CHAVE_PARAVER = "cruz_paraver"   // cartão "Para ver" em Assistir (08/12/2026); ligado de fábrica

    const val CHAVE_OUTROS = "cruz_outros"     // cartão "Continuar" dos outros apps (Watch Next); DESLIGADO de fábrica (Paulo, 22/11/2026)

    /** Padrão de cada chave: todas ligadas de fábrica, menos o "Continuar" dos outros apps. */
    fun padrao(chave: String) = if (chave == CHAVE_OUTROS) 0 else 1
    fun ligado(ctx: Context, chave: String) = Extras.numero(ctx, chave, padrao(chave)) != 0
    fun alternar(ctx: Context, chave: String) = Extras.definirNumero(ctx, chave, if (ligado(ctx, chave)) 0 else 1)

    // ---- tempo até a home escurecer

    /** Depois de quanto tempo sem tecla a home escurece (o tempo 1 do descanso; a chave e o nome vêm do antigo modo
     *  ambiente da cruz, que saiu em 03/12/2026). Índice em Extras.numero. */
    const val CHAVE_AMBIENTE_MIN = "cruz_ambiente_min"
    val AMBIENTE_MINUTOS = listOf(1, 2, 5, 10, 30)
    fun ambienteMs(ctx: Context) = ambienteMs(Extras.numero(ctx, CHAVE_AMBIENTE_MIN, 1))
    fun ambienteMs(i: Int) = AMBIENTE_MINUTOS.getOrElse(i) { 2 } * 60_000L

    /** Voltar duas vezes na HOME abre o protetor de tela (o "Modo ambiente com Voltar duplo" dele). 0 = desligado. */
    const val CHAVE_VOLTAR2 = "cruz_voltar2"
    const val VOLTAR2_MS = 600L
    fun voltar2(ctx: Context) = Extras.numero(ctx, CHAVE_VOLTAR2, 0) == 1
    /** Regra pura: o 2º Voltar conta se veio a tempo depois do 1º. */
    fun voltarDuplo(antes: Long, agora: Long) = antes > 0 && agora - antes in 1..VOLTAR2_MS

    // ---- paralaxe

    /** Quanto a arte anda para o lado oposto da tecla (dp). Só translação: barata no Chromecast. */
    const val PARALAXE_DP = 8f
    const val PARALAXE_MS = 450L

    /** Direção (x, y) da arte para cada tecla: ◀ empurra a arte para a direita, ▼ para cima etc. */
    fun paralaxe(t: CruzLogica.Tecla): Pair<Int, Int> = when (t) {
        CruzLogica.Tecla.ESQUERDA -> 1 to 0
        CruzLogica.Tecla.DIREITA -> -1 to 0
        CruzLogica.Tecla.CIMA -> 0 to 1
        CruzLogica.Tecla.BAIXO -> 0 to -1
        else -> 0 to 0
    }

    // ---- "Quem está vendo?"

    /** A TV precisa ter dormido pelo menos isto para perguntar de novo (desligar e ligar logo não pergunta). */
    const val QUEM_DORMIU_MS = 60 * 60_000L
    /** Ligou a TV e a HOME só apareceu bem depois (estava num app): não pergunta mais. */
    const val QUEM_JANELA_MS = 5 * 60_000L

    /** Com menos perfis que isto não há o que escolher. */
    const val QUEM_MIN_PERFIS = 2

    fun perguntaQuemVe(ligado: Boolean, contas: Int, dormiuMs: Long, desdeQueLigouMs: Long, visita: Boolean) =
        ligado && !visita && contas >= QUEM_MIN_PERFIS && dormiuMs >= QUEM_DORMIU_MS && desdeQueLigouMs in 0..QUEM_JANELA_MS

    // ---- "Dormir em 30 min"

    const val DORMIR_MIN = 30
}
