package br.paulo.tvlauncher.home

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.EntradasTv
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.screensaver.WallpaperPluginContract
import java.util.concurrent.ConcurrentHashMap

/**
 * Os apps da HOME (refatoração G, HOME passo 1, 02/12/2026): saiu da MainActivity sem mudar nada. Quais apps aparecem
 * (LEANBACK_LAUNCHER + congelados sob demanda + entradas HDMI), o ícone redondo de cada um guardado por APK, a categoria
 * que o app declara e a ordem da cruz. Não toca na tela: a MainActivity chama [load] na fila dela e desenha o resultado.
 *
 * Os mapas são do processo (não da Activity): depois de um recriar() a fila da HOME velha ainda termina a carga em
 * curso enquanto a nova já lê e grava aqui (caçada 27/11/2026), por isso são ConcurrentHashMap.
 */
object HomeAppLoader {
    /** Um app (ou entrada HDMI, chave "entrada:<id>") como a HOME mostra: pacote, nome e o ícone redondo já pronto. */
    class Item(val pacote: String, val nome: String, val icone: Drawable)

    /** pacote -> (chave do APK, item): app igual reaproveita nome e ícone. Chave = caminho do APK + activity + pacote de ícones. */
    val cache = ConcurrentHashMap<String, Pair<String, Item>>()

    /** Apps cujo ícone veio de um pacote de ícones (ou foi trocado à mão): no modo banner da cruz, o ícone vence o banner. */
    val fromIconPack: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Categoria que o app declara (ApplicationInfo.category; -1 = nenhuma). Preenchida em [load] (home-9). */
    private val categories = ConcurrentHashMap<String, Int>()

    /**
     * Resultado de [load]. [staleArt] = apps cujo APK mudou (a capa e o ícone da cruz guardados podem ser a arte antiga,
     * home-6): a MainActivity tira dos mapas dela, e tira também tudo que não está em [apps] (app desinstalado).
     */
    class Loaded(val apps: List<Item>, val gamesOnTv: Int, val staleArt: Set<String>)

    /** Todos os apps de TV instalados, sem ordem e sem tirar os ocultos (quem organiza é [visible]). Fora da thread da tela. */
    fun load(ctx: Context): Loaded {
        val pm = ctx.packageManager
        val res = ctx.resources
        val itens = LinkedHashMap<String, Item>()
        val jogos = HashSet<String>()   // pacotes de jogo com ícone na TV, de sistema também (a conta da tela Jogos)
        val velhos = HashSet<String>()
        val pacoteIcones = PacoteIcones.versao(ctx)
        // O idioma da TV entra nas chaves (caça 02/12/2026): o nome guardado (aqui e no AppsEmDisco) é o do idioma em que
        // foi lido; sem ele, trocar o idioma deixava os nomes dos apps no idioma velho, até depois de reiniciar.
        val idioma = res.configuration.locales.toLanguageTags()
        // Plugin (fundo animado no formato do Projectivy) não é app de abrir: some da grade e da conta (Paulo, 19/11/2026).
        // Ele continua achado pelo próprio serviço em WallpaperPlugins.
        val plugins = runCatching { pm.queryIntentServices(Intent(WallpaperPluginContract.ACTION), 0).map { it.serviceInfo.packageName }.toSet() }
            .getOrDefault(emptySet())
        // "Quais apps aparecem no menu de uma TV?" = os que declaram a categoria LEANBACK_LAUNCHER (regra em HomeApps).
        for (ri in HomeApps.launcherActivities(ctx)) {
            val pkg = ri.activityInfo.packageName
            if (HomeApps.isOurs(ctx, pkg) || pkg in itens || pkg in plugins) continue
            // Jogos contam ANTES do filtro de sistema (17/11/2026): a tela Jogos (JogosTv.listar) mostra também os de
            // sistema, como o Play Games; contar só os instalados por você dava "5 jogos" na cruz e "Todos · 6" no hub.
            JogosTv.primar(ctx, pkg, ri.activityInfo.applicationInfo.category)
            if (JogosTv.ehJogo(ctx, pkg)) jogos += pkg
            // Instalado por você, ou de sistema em SEMPRE_MOSTRAR (HomeApps.shows).
            if (!HomeApps.shows(ri)) continue
            // Cache por APK (04/11/2026): isto roda a cada volta à HOME (medido 107-260 ms quando rodava na thread da
            // tela). O caminho do APK muda quando o app é atualizado, então serve de chave: app igual = reaproveita nome e
            // ícone já carregados. Pacote de ícones (PacoteIcones.kt, desligado de fábrica) entra na chave: trocar redesenha.
            val chave = ri.activityInfo.applicationInfo.sourceDir + "|" + ri.activityInfo.name + "|" + pacoteIcones + "|" + idioma
            // A categoria já vem no ResolveInfo: sem IPC na thread da tela depois (home-9).
            categories[pkg] = ri.activityInfo.applicationInfo.category
            // APK novo (atualizado): a capa guardada pode ser a arte antiga; a MainActivity lê de novo (home-6).
            if (cache[pkg]?.first != null && cache[pkg]?.first != chave) velhos += pkg
            itens[pkg] = cache[pkg]?.takeIf { it.first == chave }?.second ?: run {
                // Só o ícone redondo fica guardado: o original (loadIcon) vira lixo logo depois de desenhado.
                // Ícone trocado à mão ou do pacote de ícones (CustomIcons; pacote de outro desenvolvedor = plano Pro).
                val doPacote = CustomIcons.icone(ctx, pkg, ri.activityInfo.name)
                if (doPacote != null) fromIconPack += pkg else fromIconPack -= pkg
                val original = doPacote ?: Images.systemIcon("home/HomeAppLoader", pm, ri)
                // Pacote embutido (Símbolo/Duotom, 18/11/2026): o traço do app no estilo da cruz; sem traço legível, o de sempre.
                val icone = PacoteIcones.embutido(ctx)?.let { DesenhoHome.iconeTraco(res, original, it == PacoteIcones.Embutido.DUOTOM) }
                    ?: DesenhoHome.iconeRedondo(res, original)
                Item(pkg, ri.loadLabel(pm).toString(), icone).also { cache[pkg] = chave to it }
            }
        }
        // Congelados sob demanda (OnDemandTv): congelado some da consulta acima; entra com o nome e o ícone guardados.
        // App de sistema marcado (ficha "seguro") entra também, mesmo fora de SEMPRE_MOSTRAR: foi o dono que pediu.
        for (e in OnDemandTv.entries(ctx)) {
            if (e.pkg in itens || e.pkg == ctx.packageName || !OnDemandTv.installed(ctx, e.pkg)) continue
            val chave = "sob-demanda|" + pacoteIcones + "|" + idioma
            itens[e.pkg] = cache[e.pkg]?.takeIf { it.first == chave }?.second ?: run {
                val original = OnDemandTv.icon(ctx, e.pkg) ?: Images.systemDefaultIcon("home/HomeAppLoader", pm)
                Item(e.pkg, e.label, DesenhoHome.iconeRedondo(res, original)).also { cache[e.pkg] = chave to it }
            }
        }
        // Entradas HDMI/AV (EntradasTv, degrau 1): só em TV com entrada; chave "entrada:<id>", ícone redondo como os apps.
        // Reaproveita só se o nome (renomeada na TV), o pacote de ícones e o idioma são os mesmos: antes o item guardado
        // valia para sempre, até no disco (caça 02/12/2026).
        for (e in EntradasTv.listar(ctx)) {
            val chave = entryKey(e.nome, pacoteIcones, idioma)
            if (cache[e.chave]?.first != null && cache[e.chave]?.first != chave) velhos += e.chave
            itens[e.chave] = cache[e.chave]?.takeIf { it.first == chave }?.second ?: Item(e.chave, e.nome,
                DesenhoHome.iconeRedondo(res, e.icone ?: IconeApp(IconeApp.Tipo.TV))).also { cache[e.chave] = chave to it }
        }
        cache.keys.retainAll(itens.keys)   // app desinstalado sai do cache
        return Loaded(itens.values.toList(), jogos.size, velhos)
    }

    /** A chave de cache de uma entrada HDMI/AV: muda quando o nome, o pacote de ícones ou o idioma mudam (caça 02/12/2026). */
    fun entryKey(nome: String, pacoteIcones: String, idioma: String): String = "entrada|$nome|$pacoteIcones|$idioma"

    /** Guarda a categoria de um app lido do disco (AppsEmDisco), sem perguntar ao PackageManager. */
    fun rememberCategory(pacote: String, categoria: Int) { categories[pacote] = categoria }

    /** Categoria que o app declara (-1 = nenhuma). Guardada: não muda enquanto o app existir. */
    fun category(ctx: Context, pacote: String): Int = categories.getOrPut(pacote) {
        try { ctx.packageManager.getApplicationInfo(pacote, 0).category } catch (e: Exception) { -1 }
    }

    /** A categoria já lida, sem perguntar ao sistema (null = ainda não lida). Para gravar no disco. */
    fun knownCategory(pacote: String): Int? = categories[pacote]

    /**
     * Os apps que a cruz mostra, na ordem de sempre (manual, fixos, uso recente, Config.ORDEM, nome): sem os ocultos, sem
     * os do modo visita e, com o card Jogos ligado, sem os jogos (eles moram em Jogar). A cruz reordena por categoria
     * (CruzLogica.ordenarApps) e usa esta ordem para desempatar. [usados] = pacote -> último uso (ms).
     */
    fun visible(ctx: Context, todos: List<Item>, usados: Map<String, Long>): List<Item> {
        val ocultos = Organizacao.ocultos(ctx)
        val daVisita = if (ModoVisita.ativo(ctx)) ModoVisita.apps(ctx) else emptySet()
        val semJogos = JogosTv.cardLigado(ctx)
        val manual = Organizacao.ordem(ctx).withIndex().associate { it.value to it.index }
        return todos.filter { it.pacote !in ocultos && it.pacote !in daVisita && !(semJogos && JogosTv.ehJogo(ctx, it.pacote)) }
            .sortedWith(compareBy<Item>({ manual[it.pacote] ?: Int.MAX_VALUE }, { fixo(it.pacote) }, { -(usados[it.pacote] ?: 0L) },
                { posicao(it.pacote) }, { it.nome.lowercase() }))
    }

    private fun fixo(pacote: String): Int {
        val i = Config.FIXOS.indexOf(pacote)
        return if (i >= 0) i else Int.MAX_VALUE
    }

    private fun posicao(pacote: String): Int {
        val i = Config.ORDEM.indexOf(pacote)
        return if (i >= 0) i else Int.MAX_VALUE
    }
}
