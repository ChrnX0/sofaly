package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.Tema

/**
 * Ajustes da tela inicial em cruz (HomeCruz), a ÚNICA HOME desde 21/11/2026: o PR que apagou a antiga (fileira/grade,
 * tamanho e transparência dos cartões, pilhas, mover) levou junto as chaves dela. Cada ajuste mora em Extras.numero.
 */
object LayoutHome {
    /**
     * Como os APPS aparecem na cruz (18/11/2026: o dono não gostou dos ícones quadrados). [BANNER] = a arte 16:9 de TV
     * do app com cantos arredondados (sem banner: o ícone num retângulo da cor dele); [REDONDO] = o ícone recortado em
     * círculo; [SOLTO] = só o traço do ícone, sem fundo (sem traço legível: o redondo).
     */
    enum class IconeAppCruz { BANNER, REDONDO, SOLTO }
    const val CHAVE_APPS_ICONE = "cruz_apps_icone"
    fun iconeAppCruz(ctx: Context) = iconeAppCruz(Extras.numero(ctx, CHAVE_APPS_ICONE, IconeAppCruz.BANNER.ordinal))
    fun iconeAppCruz(valor: Int) = IconeAppCruz.entries.getOrElse(valor) { IconeAppCruz.BANNER }
    fun proximoIconeAppCruz(ctx: Context) = IconeAppCruz.entries.let { it[(iconeAppCruz(ctx).ordinal + 1) % it.size] }
        .also { Extras.definirNumero(ctx, CHAVE_APPS_ICONE, it.ordinal) }

    /** Estilo dos ícones da cruz: o número é a ordem do enum (0 = Objeto ... 3 = Linha ... 8 = Azulejo, padrão desde 23/11/2026). */
    const val CHAVE_ICONES = "cruz_icones"
    /** Conjunto de quem nunca escolheu (23/11/2026: o Azulejo, caminho B do visual; antes a Linha). */
    val PADRAO_ICONES = IconeCruz.Estilo.AZULEJO
    fun iconesCruz(ctx: Context) = iconesCruz(Extras.numero(ctx, CHAVE_ICONES, PADRAO_ICONES.ordinal))
    fun iconesCruz(valor: Int) = IconeCruz.Estilo.entries.getOrElse(valor) { PADRAO_ICONES }
    fun definirIconesCruz(ctx: Context, e: IconeCruz.Estilo) = Extras.definirNumero(ctx, CHAVE_ICONES, e.ordinal)
    fun proximoIconesCruz(ctx: Context) = IconeCruz.Estilo.entries.let { it[(iconesCruz(ctx).ordinal + 1) % it.size] }
        .also { definirIconesCruz(ctx, it) }

    /**
     * Troca item a item (21/11/2026, Paulo: "aplica a proposta do trocar ícones"). Por quê: cada casa gosta de um desenho
     * para cada coisa (a TV vintage, o rádio fotorrealista). Para quê: segurar OK num item do Sofaly (ou o painel web)
     * escolhe o desenho DAQUELE tipo em qualquer conjunto, e a escolha vence o conjunto de Aparência. Como: um número
     * por tipo nas Extras (o índice do estilo; sem número = segue o conjunto), então vai junto no backup.
     */
    fun chaveIcone(t: IconeCruz.Tipo) = "cruz_icone_" + t.name
    fun iconeTrocado(ctx: Context, t: IconeCruz.Tipo): IconeCruz.Estilo? =
        IconeCruz.Estilo.entries.getOrNull(Extras.numero(ctx, chaveIcone(t), -1))
    fun trocarIcone(ctx: Context, t: IconeCruz.Tipo, e: IconeCruz.Estilo?) = Extras.definirNumero(ctx, chaveIcone(t), e?.ordinal ?: -1)
    fun iconesTrocados(ctx: Context): Map<IconeCruz.Tipo, IconeCruz.Estilo> =
        IconeCruz.Tipo.entries.mapNotNull { t -> iconeTrocado(ctx, t)?.let { t to it } }.toMap()

    /** Nome de cada conjunto na tela (o mesmo texto em Aparência, no Trocar ícone e no painel). */
    fun nomeIcones(e: IconeCruz.Estilo): Int = when (e) {
        IconeCruz.Estilo.OBJETO -> R.string.cruz_objeto
        IconeCruz.Estilo.SIMBOLO -> R.string.cruz_simbolo
        IconeCruz.Estilo.DUOTOM -> R.string.cruz_duotom
        IconeCruz.Estilo.LINHA -> R.string.cruz_linha
        IconeCruz.Estilo.VINTAGE -> R.string.cruz_vintage
        IconeCruz.Estilo.JOIA -> R.string.cruz_joia
        IconeCruz.Estilo.FOTO -> R.string.cruz_foto
        IconeCruz.Estilo.VINTAGE2 -> R.string.cruz_vintage2
        IconeCruz.Estilo.AZULEJO -> R.string.cruz_azulejo
    }

    /**
     * Cores dos ícones (10/12/2026; decisão do Paulo de 09/12: "Cores do Sofaly" de padrão + "Cor única" à escolha,
     * nunca só laranja). Por quê: tem casa que acha a HOME colorida demais. Para quê: um tom só em todos os ícones e
     * mundos, sem mexer no foco, na seleção e no progresso, que seguem no laranja da marca. Como: um número nas Extras
     * (vai no backup) que vira [IconeCruz.corUnica]. A paleta usa os tons dos mundos (já medidos no fundo escuro) e um
     * gelo neutro; fica sem laranja (é da marca e da seleção) e sem rosa.
     */
    enum class CorIcones(val cor: Int?, val nome: Int) {
        SOFALY(null, R.string.cruz_cores_sofaly),
        AMBAR(DesignTokens.WORLD_CONTINUE, R.string.cruz_cor_ambar),
        TURQUESA(DesignTokens.WORLD_LISTEN, R.string.cruz_cor_turquesa),
        VIOLETA(DesignTokens.WORLD_PLAY, R.string.cruz_cor_violeta),
        VERDE(DesignTokens.WORLD_APPS, R.string.cruz_cor_verde),
        GELO(DesignTokens.PAPER, R.string.cruz_cor_gelo),
    }
    const val CHAVE_COR_ICONES = "cruz_cor_icones"
    fun corIcones(ctx: Context) = corIcones(Extras.numero(ctx, CHAVE_COR_ICONES, CorIcones.SOFALY.ordinal))
    fun corIcones(valor: Int) = CorIcones.entries.getOrElse(valor) { CorIcones.SOFALY }
    fun proximaCorIcones(ctx: Context) = CorIcones.entries.let { it[(corIcones(ctx).ordinal + 1) % it.size] }
        .also { Extras.definirNumero(ctx, CHAVE_COR_ICONES, it.ordinal); IconeCruz.corUnica = it.cor }
    /** Roda antes de cada tela (LauncherApp), como o alto contraste: a escolha vale em todo processo. */
    fun aplicarCorIcones(ctx: Context) { IconeCruz.corUnica = corIcones(ctx).cor }

    /** Arte do item em foco atrás da cruz (capa à direita, sobre o fundo escolhido em Tema). Ligada de fábrica. */
    const val CHAVE_ARTE = "cruz_arte"
    fun arteCruz(ctx: Context) = Extras.numero(ctx, CHAVE_ARTE, 1) != 0
    fun definirArteCruz(ctx: Context, sim: Boolean) = Extras.definirNumero(ctx, CHAVE_ARTE, if (sim) 1 else 0)

    /**
     * A arte do card em foco (CapaFoco) existe na HOME? Só com o fundo "Do tema" da barra única (com a foto Vale, Serra,
     * Noite ou "Com o tempo", a foto é o fundo), num tema que não é ele mesmo a obra (Galeria, Meu fundo, plugin) e com a
     * arte ligada. Fonte única da HOME ([br.paulo.tvlauncher.MainActivity], montarTela) e da linha "Movimento da arte"
     * das Configurações, que sem a arte não tem o que mover (achado de 04/12/2026: de fábrica a linha não fazia nada).
     */
    fun temArte(ctx: Context, tema: Tema = Tema.atual(ctx)): Boolean =
        tema != Tema.GALERIA && tema != Tema.MEU && tema != Tema.PLUGIN &&
            StripBackground.choice(ctx) == StripBackground.Choice.THEME && arteCruz(ctx)
}
