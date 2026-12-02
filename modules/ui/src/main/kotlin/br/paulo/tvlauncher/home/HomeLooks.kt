package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.FocusStyle

/**
 * Visuais prontos da barra única (Paulo, 25/11/2026: "a gente tem opção pra caramba"; onda B da simplificação).
 *
 * Porquê: a cara da HOME tinha uns 15 botões soltos (foto, formato, tamanho, vão, cantos, placa, nome, card nosso,
 * personalidade, animação, foco...). Quem só quer "uma TV bonita" não sabe por onde começar.
 * Para quê: 5 conjuntos prontos aparecem PRIMEIRO; um OK troca tudo junto e a HOME atrás do painel muda na hora. Os
 * botões soltos continuam no Ajuste fino, para quem quer mexer peça por peça.
 * Como: cada visual é só uma lista "chave -> número" das mesmas preferências que o Ajuste fino já grava (nada novo para
 * guardar, nada novo no backup). [foto] guarda como estava antes do primeiro OK; "Como estava" volta exatamente a ela.
 *
 * Referências: Mobbin (Muse e stoic.: temas prontos em cartões com prévia; Joi: um toque aplica, desfazer ao lado),
 * Projectivy (temas da home) e Apple TV (fundos prontos). Lógica pura em [Rules] (HomeLooksTest).
 */
object HomeLooks {
    enum class Look(val valores: Map<String, Int>) {
        /** O de fábrica: Vale, cards em vidro escuro com o ícone na cor dele (pele das Fileiras, 28/11/2026), cena no ícone do mundo. */
        SOFALY(mapOf(
            StripBackground.KEY to StripBackground.Choice.VALE.ordinal,
            StripHome.KEY_FORMAT to StripHome.Format.WIDE.ordinal, StripHome.KEY_SIZE to StripHome.Size.SMALL.ordinal,
            StripHome.KEY_GAP to StripHome.Gap.WIDE.ordinal, StripHome.KEY_CORNERS to StripHome.Corners.ROUND.ordinal,
            StripHome.KEY_GLASS to 0, StripHome.KEY_NAME to 0,
            StripHome.KEY_OWN to StripHome.Own.DARK.ordinal, StripHome.KEY_MOOD to StripHome.Mood.COLOR.ordinal,
            StripHome.KEY_WORLD_ANIM to StripHome.WorldAnim.SCENE.ordinal, FocusStyle.KEY to FocusStyle.RING.ordinal)),
        /** Noite: céu escuro, cards de vidro sobre uma placa, cor própria nos ícones, luz calma no mundo. */
        NIGHT(mapOf(
            StripBackground.KEY to StripBackground.Choice.NOITE.ordinal,
            StripHome.KEY_FORMAT to StripHome.Format.WIDE.ordinal, StripHome.KEY_SIZE to StripHome.Size.SMALL.ordinal,
            StripHome.KEY_GAP to StripHome.Gap.NORMAL.ordinal, StripHome.KEY_CORNERS to StripHome.Corners.SOFT.ordinal,
            StripHome.KEY_GLASS to 1, StripHome.KEY_NAME to 0,
            StripHome.KEY_OWN to StripHome.Own.GLASS.ordinal, StripHome.KEY_MOOD to StripHome.Mood.COLOR.ordinal,
            StripHome.KEY_WORLD_ANIM to StripHome.WorldAnim.LIGHT.ordinal, FocusStyle.KEY to FocusStyle.RING.ordinal)),
        /** Serra: foto clara, cards brancos 4:3 em azulejo, o ícone do mundo pula. */
        MOUNTAIN(mapOf(
            StripBackground.KEY to StripBackground.Choice.SERRA.ordinal,
            StripHome.KEY_FORMAT to StripHome.Format.CLASSIC.ordinal, StripHome.KEY_SIZE to StripHome.Size.SMALL.ordinal,
            StripHome.KEY_GAP to StripHome.Gap.NORMAL.ordinal, StripHome.KEY_CORNERS to StripHome.Corners.ROUND.ordinal,
            StripHome.KEY_GLASS to 0, StripHome.KEY_NAME to 0,
            StripHome.KEY_OWN to StripHome.Own.WHITE.ordinal, StripHome.KEY_MOOD to StripHome.Mood.TILE.ordinal,
            StripHome.KEY_WORLD_ANIM to StripHome.WorldAnim.BOUNCE.ordinal, FocusStyle.KEY to FocusStyle.RING.ordinal)),
        /** Fácil de ver: cards grandes com o nome no foco, foco em quadro branco, movimento calmo. */
        EASY(mapOf(
            StripBackground.KEY to StripBackground.Choice.VALE.ordinal,
            StripHome.KEY_FORMAT to StripHome.Format.WIDE.ordinal, StripHome.KEY_SIZE to StripHome.Size.LARGE.ordinal,
            StripHome.KEY_GAP to StripHome.Gap.NORMAL.ordinal, StripHome.KEY_CORNERS to StripHome.Corners.SOFT.ordinal,
            StripHome.KEY_GLASS to 1, StripHome.KEY_NAME to 1,
            StripHome.KEY_OWN to StripHome.Own.DARK.ordinal, StripHome.KEY_MOOD to StripHome.Mood.COLOR.ordinal,
            StripHome.KEY_WORLD_ANIM to StripHome.WorldAnim.LIGHT.ordinal, FocusStyle.KEY to FocusStyle.BOX.ordinal)),
        /** Mínimo: o fundo do tema (sem foto), logos soltos com o nome no foco, quase nada se mexe. */
        MINIMAL(mapOf(
            StripBackground.KEY to StripBackground.Choice.THEME.ordinal,
            StripHome.KEY_FORMAT to StripHome.Format.LOGO.ordinal, StripHome.KEY_SIZE to StripHome.Size.SMALL.ordinal,
            StripHome.KEY_GAP to StripHome.Gap.WIDE.ordinal, StripHome.KEY_CORNERS to StripHome.Corners.ROUND.ordinal,
            StripHome.KEY_GLASS to 0, StripHome.KEY_NAME to 1,
            StripHome.KEY_OWN to StripHome.Own.DARK.ordinal, StripHome.KEY_MOOD to StripHome.Mood.COLOR.ordinal,
            StripHome.KEY_WORLD_ANIM to StripHome.WorldAnim.LIGHT.ordinal, FocusStyle.KEY to FocusStyle.LINE.ordinal));

        /** A foto de fundo deste visual (null = o fundo do tema). */
        val foto: StripBackground.Choice get() = StripBackground.resolve(valores.getValue(StripBackground.KEY))
        val cards: StripHome.Own get() = StripHome.Own.entries[valores.getValue(StripHome.KEY_OWN)]
    }

    /** Todas as chaves que um visual mexe (as mesmas em todos). */
    val CHAVES: Set<String> = Look.entries.flatMap { it.valores.keys }.toSet()

    /** Lógica pura (sem Android). [ler] devolve o número gravado de uma chave, ou null se ela nunca foi gravada. */
    object Rules {
        /**
         * Qual visual a TV está usando agora, ou null se a pessoa mexeu peça por peça. Chave nunca gravada vale o padrão
         * de fábrica, que é o [Look.SOFALY]: uma TV nova aparece como "Sofaly". Com [perfil], o foco é o que vale nele,
         * como em [FocusStyle.ler]: o próprio ("focus_style@ana", inclusive [FocusStyle.DO_TEMA], que não bate com nenhum
         * visual) e, sem ele ou com -1, o de todos (caça 02/12/2026: antes a fileira e o painel marcavam o visual errado).
         */
        fun atual(perfil: String = "", ler: (String) -> Int?): Look? {
            val efetivo: (String) -> Int? = if (perfil.isEmpty()) ler else { k ->
                if (k == FocusStyle.KEY) ler(FocusStyle.chaveDoPerfil(perfil))?.takeIf { it != -1 } ?: ler(k) else ler(k)
            }
            return Look.entries.firstOrNull { l ->
                l.valores.all { (k, v) -> (efetivo(k) ?: Look.SOFALY.valores.getValue(k)) == v }
            }
        }

        /**
         * A foto de como está agora (null = a chave nunca foi gravada), para o "Como estava" devolver igualzinho. Com
         * [perfil], também o foco próprio dele ("focus_style@ana"): o visual o apaga e o desfazer devolve a escolha do perfil
         * (caça 02/12/2026; antes o "Como estava" apagava o foco que o perfil tinha escolhido).
         */
        fun foto(perfil: String = "", ler: (String) -> Int?): Map<String, Int?> =
            (if (perfil.isEmpty()) CHAVES else CHAVES + FocusStyle.chaveDoPerfil(perfil)).associateWith { ler(it) }

        /**
         * A foto é tirada uma vez (no primeiro OK) e vale até o "Como estava"; se o perfil mudou no meio, o próximo visual
         * apaga o foco próprio do perfil novo, que a foto não tinha. Antes de cada visual, junta a chave dele lida agora
         * (o valor de antes deste visual); chave já guardada fica como está (caça 02/12/2026).
         */
        fun completarFoto(foto: Map<String, Int?>, perfil: String, ler: (String) -> Int?): Map<String, Int?> {
            if (perfil.isEmpty()) return foto
            val k = FocusStyle.chaveDoPerfil(perfil)
            return if (k in foto) foto else foto + (k to ler(k))
        }
    }

    private fun ler(ctx: Context): (String) -> Int? = { k -> Extras.numero(ctx, k, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } }

    fun atual(ctx: Context): Look? = Rules.atual(br.paulo.tvlauncher.family.PerfilDados.chaveAtiva(ctx), ler(ctx))
    fun foto(ctx: Context): Map<String, Int?> = Rules.foto(br.paulo.tvlauncher.family.PerfilDados.chaveAtiva(ctx), ler(ctx))

    /** A foto para o próximo visual: a primeira (null = ainda não há) ou a guardada mais o foco do perfil ativo agora. */
    fun fotoAntesDe(ctx: Context, foto: Map<String, Int?>?): Map<String, Int?> =
        foto?.let { Rules.completarFoto(it, br.paulo.tvlauncher.family.PerfilDados.chaveAtiva(ctx), ler(ctx)) } ?: foto(ctx)

    fun aplicar(ctx: Context, l: Look) {
        for ((k, v) in l.valores) Extras.definirNumero(ctx, k, v)
        FocusStyle.herdarNoPerfil(ctx)   // o foco do visual vale também no perfil ativo (caça 02/12/2026)
        FocusStyle.ler(ctx)   // as cores "no foco" do Estilo leem a escolha guardada em memória
    }

    /**
     * Volta à [foto]: chave que não existia volta a não existir (vale o padrão de fábrica de novo). O foco do perfil volta
     * pela própria foto (só é apagado se não existia), nunca por [FocusStyle.herdarNoPerfil].
     */
    fun voltar(ctx: Context, foto: Map<String, Int?>) {
        for ((k, v) in foto) if (v == null) Extras.apagar(ctx, k) else Extras.definirNumero(ctx, k, v)
        FocusStyle.ler(ctx)
    }
}
