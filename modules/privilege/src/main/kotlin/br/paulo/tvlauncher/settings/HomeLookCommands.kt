package br.paulo.tvlauncher.settings

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.home.MovimentoAdaptativo

/**
 * Os comandos de adb do EXTRAS que mudam o jeito da HOME, das telas e do descanso (antes no `when` do
 * [ComandosExtras.tratar], fase 5 da refatoração G): movimento, peças do desenho, cards, personalidade, telas, visual e foco.
 * Mesmas palavras e respostas de antes.
 */
internal object HomeLookCommands {
    /** A resposta do comando [o], ou null quando não é um destes (o [ComandosExtras] segue para o próximo grupo). */
    fun handle(ctx: Context, i: Intent, o: String?): String? = when (o) {
        // O movimento dos ícones (MovimentoAdaptativo).
        "movimento" -> MovimentoAdaptativo.comando(ctx, i.getStringExtra("nivel"))
        // Medição da HOME (03/12/2026): desliga peças do desenho (fundo, sombra, recorte...) ou liga reduções candidatas
        // (--es reduzir sombra_texto_leve,sombra_foco...) para medir uma por vez; as duas listas vazias = volta tudo.
        "home_pecas" -> br.paulo.tvlauncher.home.HomeDrawDebug.comando(i.getStringExtra("desligar"), i.getStringExtra("reduzir"))
        // A/B da rolagem de Filmes e Séries no :player (PlayerDrawDebug.kt): grava o pedido; vale ao abrir o catálogo de novo.
        "player_pecas" -> br.paulo.tvlauncher.player.PlayerDrawDebug.comando(ctx, i.getStringExtra("reduzir"))
        // Os textos de fora da linha do mundo, numerados para `home_pecas --es desligar fora_<n>` (10/12/2026).
        "home_textos" -> br.paulo.tvlauncher.home.HomeDrawDebug.inventario()
        // Quem faz a HOME parada desenhar (10/12/2026): conta por --ei seg (padrão 5) e mostra com home_quadros_ver.
        "home_quadros" -> br.paulo.tvlauncher.home.HomeFrameCensus.comecar(if (i.hasExtra("seg")) i.getIntExtra("seg", 5) else null)
        "home_quadros_ver" -> br.paulo.tvlauncher.home.HomeFrameCensus.ver()
        // Jeito da HOME (26/11/2026): cross, bar, strip, rows (Fileiras, clone do Projectivy). Aperte HOME depois.
        // Medição das telas de entrada (30/11/2026, #714): o mesmo para a CruzOuvir (Rádio, Podcasts, Jogos); reabra a tela.
        // Jeito dos cards da barra única (24/11/2026): wide, classic, square, logo, grid, round, only (aperte HOME).
        "cards" -> (i.getStringExtra("nome") ?: "").let { n ->
            val F = br.paulo.tvlauncher.home.StripHome.Format.entries
            F.firstOrNull { it.name.equals(n, true) }?.let { Extras.definirNumero(ctx, br.paulo.tvlauncher.home.StripHome.KEY_FORMAT, it.ordinal); "cards=${it.name} (aperte HOME)" }
                ?: "cards=${br.paulo.tvlauncher.home.StripHome.options(ctx).format}; opções: ${F.joinToString { it.name.lowercase() }}"
        }
        // Placa dos cards nossos da barra (25/11/2026): white, glass, dark (aperte HOME).
        "proprios" -> (i.getStringExtra("nome") ?: "").let { n ->
            val O = br.paulo.tvlauncher.home.StripHome.Own.entries
            O.firstOrNull { it.name.equals(n, true) }?.let { Extras.definirNumero(ctx, br.paulo.tvlauncher.home.StripHome.KEY_OWN, it.ordinal); "proprios=${it.name} (aperte HOME)" }
                ?: "proprios=${br.paulo.tvlauncher.home.StripHome.options(ctx).own} icones=${br.paulo.tvlauncher.home.LayoutHome.iconesCruz(ctx)}; opções: ${O.joinToString { it.name.lowercase() }}"
        }
        // Personalidade dos ícones dos cards nossos (25/11/2026): `--es nome color|glow|tile`.
        "animacao_mundo" -> (i.getStringExtra("nome") ?: "").let { n ->
            val M = br.paulo.tvlauncher.home.StripHome.WorldAnim.entries
            M.firstOrNull { it.name.equals(n, true) }?.let { Extras.definirNumero(ctx, br.paulo.tvlauncher.home.StripHome.KEY_WORLD_ANIM, it.ordinal); "animacao_mundo=${it.name} (aperte HOME)" }
                ?: "animacao_mundo=${br.paulo.tvlauncher.home.StripHome.options(ctx).worldAnim}; opções: ${M.joinToString { it.name.lowercase() }}"
        }
        // Home que vai escurecendo × descanso de tela (28/11/2026): EXTRAS --es o parada [--es modo dim|saver]
        "parada" -> {
            when (i.getStringExtra("modo")?.lowercase()) {
                // HomeDimmer fica no :app: os mesmos valores (DIM = "dim", SAVER = "saver") pelo SettingsHost.
                "dim" -> SettingsHost.setHomeDims(ctx, true)
                "saver" -> SettingsHost.setHomeDims(ctx, false)
            }
            "parada modo=" + (if (SettingsHost.homeDims(ctx)) "dim" else "saver") +
                " ambiente_ms=" + br.paulo.tvlauncher.home.CruzOnda3.ambienteMs(ctx) + " descanso_ms=" + br.paulo.tvlauncher.privilege.PrivilegioDO.tempoDescanso(ctx)
        }
        // Jeito dos widgets do descanso: EXTRAS --es o descanso_look [--es hora ring] [--es cartao card] [--es lugar top_end] [--es ilha center]
        "descanso_look" -> {
            val L = br.paulo.tvlauncher.screensaver.SleepingLook
            fun gravar(extra: String, chave: String, nomes: List<String>) = i.getStringExtra(extra)?.let { n ->
                nomes.firstOrNull { it.equals(n, true) }?.let { L.set(ctx, chave, it) }
            }
            gravar("hora", L.KEY_CLOCK, br.paulo.tvlauncher.screensaver.SleepingLook.Clock.entries.map { it.name })
            gravar("cartao", L.KEY_CARD, br.paulo.tvlauncher.screensaver.SleepingLook.Card.entries.map { it.name })
            gravar("lugar", L.KEY_PLACE, br.paulo.tvlauncher.screensaver.SleepingLook.Place.entries.map { it.name })
            gravar("ilha", L.KEY_ISLAND, br.paulo.tvlauncher.screensaver.SleepingLook.Island.entries.map { it.name })
            "descanso_look hora=${L.clock(ctx)} cartao=${L.card(ctx)} lugar=${L.place(ctx)} ilha=${L.island(ctx)}; " +
                "ilhas: ${br.paulo.tvlauncher.screensaver.SleepingLook.Island.entries.joinToString { it.name.lowercase() }}; horas: ${br.paulo.tvlauncher.screensaver.SleepingLook.Clock.entries.joinToString { it.name.lowercase() }}; " +
                "cartões: ${br.paulo.tvlauncher.screensaver.SleepingLook.Card.entries.joinToString { it.name.lowercase() }}; lugares: ${br.paulo.tvlauncher.screensaver.SleepingLook.Place.entries.joinToString { it.name.lowercase() }}"
        }
        "personalidade" -> (i.getStringExtra("nome") ?: "").let { n ->
            val M = br.paulo.tvlauncher.home.StripHome.Mood.entries
            M.firstOrNull { it.name.equals(n, true) }?.let { Extras.definirNumero(ctx, br.paulo.tvlauncher.home.StripHome.KEY_MOOD, it.ordinal); "personalidade=${it.name} (aperte HOME)" }
                ?: "personalidade=${br.paulo.tvlauncher.home.StripHome.options(ctx).mood}; opções: ${M.joinToString { it.name.lowercase() }}"
        }
        // Jeito das telas (Gaveta/Vidro/Barra) e forma do foco, para fotos e testes na TV: `--es nome drawer|glass|strip`.
        "telas" -> (i.getStringExtra("nome") ?: "").let { n ->
            val J = br.paulo.tvlauncher.home.ScreenStyle.entries
            J.firstOrNull { it.name.equals(n, true) }?.let { br.paulo.tvlauncher.home.ScreenStyle.set(ctx, it); "telas=${it.name}" }
                ?: "telas=${br.paulo.tvlauncher.home.ScreenStyle.of(ctx)}; opções: ${J.joinToString { it.name.lowercase() }}"
        }
        // Tema do sistema (28/11/2026): `EXTRAS --es o visual --es nome cozy|tiles|glass` (ou aconchego|azulejos|vidro).
        "visual" -> (i.getStringExtra("nome") ?: "").let { n ->
            SystemLook.deNome(n)?.let { SystemLook.gravar(ctx, it); "visual=${it.name}" }
                ?: "visual=${SystemLook.ler(ctx)}; opções: ${SystemLook.entries.joinToString { it.name.lowercase() }}"
        }
        "foco" -> (i.getStringExtra("nome") ?: "").let { n ->
            val F = FocusStyle.entries
            F.firstOrNull { it.name.equals(n, true) }?.let { FocusStyle.gravar(ctx, it); "foco=${it.name}" }
                ?: "foco=${FocusStyle.ler(ctx)}; opções: ${F.joinToString { it.name.lowercase() }}"
        }
        else -> null
    }
}
