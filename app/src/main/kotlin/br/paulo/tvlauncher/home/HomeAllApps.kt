package br.paulo.tvlauncher.home

import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.ComunidadeApps
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.CARTAO_TRANCA
import br.paulo.tvlauncher.home.HomeConstants.COR_CONGELADOS
import br.paulo.tvlauncher.home.HomeConstants.COR_ESCONDIDOS
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.privilege.PrivilegioDO

/** "Todos os apps" da HOME (AllAppsScreen); o menu, a abertura e a contagem de aberturas dos apps da cruz moram em HomeCrossApps.kt; congelar e descongelar, em HomeAppFreeze.kt; pastas e ordem, em HomeAppFolders.kt; prateleiras, em HomeAppShelves.kt; o que a tela pede à HOME para cada card (host, ficha, banner e menu), em HomeAllAppsHost.kt. Saiu da MainActivity na refatoração de 21/11/2026: funções de extensão; o estado continua na MainActivity. */

internal fun MainActivity.abrirTodos() {
    val c = cruz ?: return
    todosAbertos = true
    todosEstado.escondidosLiberados = false
    c.visibility = View.GONE
    todosEstado.pastaAberta = null
    todosEstado.filtroTodos = AllAppsLayout.Filter.ALL
    val tela = telaTodos ?: AllAppsScreen(this, hostTodos, AllAppsLayout.mode(this)).also { t ->
        telaTodos = t
        (raizCruz ?: c.parent as? FrameLayout)?.addView(t, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }
    tela.visibility = View.VISIBLE
    tela.bringToFront()
    if (todosEstado.dadosTodos != null) {
        val t0 = android.os.SystemClock.elapsedRealtime()
        montarTodos(null)   // mostra já com o que sabia; os dados novos redesenham em seguida
        android.util.Log.i("TvLauncher.Todos", "abrir: montar com o que sabia ${android.os.SystemClock.elapsedRealtime() - t0} ms")
    }
    lerDadosTodos(null)
}

internal fun MainActivity.fecharTodos() {
    val c = cruz ?: return
    todosAbertos = false
    todosEstado.escondidosLiberados = false
    telaTodos?.visibility = View.GONE
    c.visibility = View.VISIBLE
    c.requestFocus()
}

/**
 * Tranca de novo os escondidos: o PIN vale só enquanto se está na grade. Antes ficavam abertos até fechar a grade, mesmo
 * depois de abrir um app ou a tela apagar (caça 02/12/2026). Quem chama: onStop da HOME e a tela apagando, como o TravaCartaoTv.
 */
internal fun MainActivity.trancarEscondidos() {
    if (!todosEstado.escondidosLiberados) return
    todosEstado.escondidosLiberados = false
    if (todosAbertos) montarTodos(null)
}

internal fun MainActivity.lerDadosTodos(foco: String?) {
    // Tempo de cada parte no log (15/12/2026): na 1ª abertura a grade só aparece quando estes dados chegam, e não havia número.
    val t0 = android.os.SystemClock.elapsedRealtime()
    Fundo.rodar("TodosApps") {
        val pm = packageManager
        val t1 = android.os.SystemClock.elapsedRealtime()
        if (catsFicha == null) catsFicha = runCatching { AppShelf.sheetCategories(ComunidadeApps.fichasJuntas(this)) }.getOrDefault(emptyMap())
        val t2 = android.os.SystemClock.elapsedRealtime()
        val sistema = instalados.filter { PainelApps.eSistema(this, it.pacote) }.map { it.pacote }.toSet()
        val t3 = android.os.SystemClock.elapsedRealtime()
        // 1ª abertura (15/12/2026): a varredura dos congelados custa ~200 ms (todos os pacotes × estaOculto) e a grade
        // esperava por ela. Agora mostra já com os congelados da última varredura (só esses pacotes são conferidos) e a
        // varredura inteira vem depois; só redesenha se a lista mudou.
        val guardados = if (todosEstado.dadosTodos == null) runCatching { congeladosGuardados(pm) }.getOrNull() else null
        if (guardados != null) {
            val tg = android.os.SystemClock.elapsedRealtime()
            ui.post {
                if (isDestroyed || todosEstado.dadosTodos != null) return@post
                todosEstado.dadosTodos = DadosTodos(sistema, guardados)
                if (todosAbertos) montarTodos(foco ?: (currentFocus?.tag as? AllAppsScreen.Card)?.pkg)
                android.util.Log.i("TvLauncher.Todos", "dados guardados: ${guardados.size} congelados em ${tg - t3} ms (total ${android.os.SystemClock.elapsedRealtime() - t0})")
            }
        }
        val congelados = runCatching { appsCongelados(pm) }.getOrDefault(emptyList())
        val t4 = android.os.SystemClock.elapsedRealtime()
        runCatching { prefsApps().edit().putStringSet(CHAVE_CONGELADOS, congelados.map { it.pacote }.toSet()).apply() }
        ui.post {
            if (isDestroyed) return@post
            val t5 = android.os.SystemClock.elapsedRealtime()
            val antes = todosEstado.dadosTodos
            todosEstado.dadosTodos = DadosTodos(sistema, congelados)
            val igual = guardados != null && antes != null && antes.congelados.map { it.pacote } == congelados.map { it.pacote }
            if (todosAbertos && !igual) montarTodos(foco ?: (currentFocus?.tag as? AllAppsScreen.Card)?.pkg)
            android.util.Log.i("TvLauncher.Todos", "dados: espera ${t1 - t0}, fichas ${t2 - t1}, sistema ${t3 - t2}, congelados ${t4 - t3}, fila ${t5 - t4}, montar ${android.os.SystemClock.elapsedRealtime() - t5} ms (total ${android.os.SystemClock.elapsedRealtime() - t0})")
        }
    }
}

/** Pacotes congelados da última varredura (prefs da cruz), para a 1ª abertura não esperar a varredura inteira. */
private const val CHAVE_CONGELADOS = "todos_congelados"

private const val FLAGS_CONGELADOS = android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES or android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS

/** Apps de TV congelados (ocultos pelo dono ou desativados pelo shell): só os que têm tela de abrir. */
internal fun MainActivity.appsCongelados(pm: android.content.pm.PackageManager): List<Item> =
    pm.getInstalledApplications(FLAGS_CONGELADOS).mapNotNull { itemCongelado(pm, it) }.sortedBy { it.nome.lowercase() }

/**
 * Os congelados da última varredura, conferidos um a um (ainda instalados e ainda ocultos); null = nunca varreu.
 * Um app congelado depois da última varredura só aparece quando a varredura inteira chega, logo em seguida.
 */
internal fun MainActivity.congeladosGuardados(pm: android.content.pm.PackageManager): List<Item>? {
    val pacotes = prefsApps().getStringSet(CHAVE_CONGELADOS, null) ?: return null
    return pacotes.mapNotNull { p ->
        runCatching { pm.getApplicationInfo(p, FLAGS_CONGELADOS) }.getOrNull()?.let { itemCongelado(pm, it) }
    }.sortedBy { it.nome.lowercase() }
}

private fun MainActivity.itemCongelado(pm: android.content.pm.PackageManager, ai: android.content.pm.ApplicationInfo): Item? {
    val p = ai.packageName
    if (p == packageName || !PrivilegioDO.estaOculto(this, p)) return null
    val tela = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(p)
    if (pm.queryIntentActivities(tela, FLAGS_CONGELADOS).isEmpty()) return null
    val icone = runCatching { DesenhoHome.iconeRedondo(resources, Images.systemIcon("home/HomeAllApps", pm, ai)) }.getOrNull() ?: return null
    return Item(p, ai.loadLabel(pm).toString(), icone)
}

/** Monta as prateleiras com o que está na memória (rápido, na thread da tela). */
internal fun MainActivity.montarTodos(foco: String?) {
    val tela = telaTodos ?: return
    val dados = todosEstado.dadosTodos ?: DadosTodos(emptySet(), emptyList())
    val visita = ModoVisita.ativo(this)
    val daVisita = if (visita) ModoVisita.apps(this) else emptySet()
    val ocultos = Organizacao.ocultos(this)
    val apps = instalados.filter { it.pacote !in daVisita }
    val visiveis = apps.filter { it.pacote !in ocultos }
    val escondidos = if (visita) emptyList() else apps.filter { it.pacote in ocultos }
    val freq = frequenciaApps()
    val porPacote = (apps + dados.congelados).associateBy { it.pacote }
    val entradas = visiveis.map { AppShelf.Entry(it.pacote, AppNames.name(this, it.pacote, it.nome), prateleira(it.pacote, dados), freq[it.pacote] ?: 0.0) }
    val (fileiras, unica) = AppShelf.rows(entradas)
    val secoes = ArrayList<AllAppsScreen.Section>()
    fun card(p: String, k: AllAppsScreen.Kind) = porPacote[p]?.let { AllAppsScreen.Card(p, AppNames.name(this, p, it.nome), k, it.icone) }
    // Ordem dentro de cada prateleira: por uso (como a AppShelf entrega) ou de A a Z (menu "Ordenar todos os apps").
    val nomes = entradas.associate { it.pkg to it.name }
    val ordem = AllAppsLayout.sort(this)
    fun arrumar(l: List<String>) = WorldOptions.Rules.arrange(l, ordem, nomes)
    val modo = telaTodos?.mode ?: AllAppsLayout.Mode.SHELVES
    val pastas = AppFolders.Rules.prune(AppFolders.all(this), porPacote.keys)
    val presentes = visiveis.map { it.pacote }.toSet()
    fun pastaCards() = pastas.map { AllAppsScreen.Card(it.id, it.name, AllAppsScreen.Kind.FOLDER, null) } +
        AllAppsScreen.Card("+", getString(R.string.aa_nova_pasta), AllAppsScreen.Kind.NEW_FOLDER, null)
    val favoritos = fixadosCruz().filter { it in presentes }
    // Uma pasta aberta (B ou C): só os apps dela, na ordem em que foram postos.
    todosEstado.pastaAberta?.let { id -> pastas.firstOrNull { it.id == id } }?.let { pasta ->
        tela.show(pasta.name, listOf(AllAppsScreen.Section(null, DesignTokens.WORLD_APPS,
            pasta.apps.filter { it in presentes }.mapNotNull { card(it, AllAppsScreen.Kind.APP) })), foco)
        return
    }
    if (modo == AllAppsLayout.Mode.LIBRARY) {
        // Biblioteca (C): o trilho escolhe o que a grade mostra; Congelados e Escondidos são filtros, não prateleiras.
        val filtros = AllAppsLayout.Filter.entries.filter { f -> when (f) {
            AllAppsLayout.Filter.FROZEN -> dados.congelados.isNotEmpty() && !visita
            AllAppsLayout.Filter.HIDDEN -> escondidos.isNotEmpty()
            else -> true
        } }
        if (todosEstado.filtroTodos !in filtros) todosEstado.filtroTodos = AllAppsLayout.Filter.ALL
        tela.showRail(filtros.map { it to nomeFiltro(it) }, todosEstado.filtroTodos)
        val agora = System.currentTimeMillis()
        val cards = when (todosEstado.filtroTodos) {
            AllAppsLayout.Filter.ALL -> arrumar(entradas.sortedByDescending { it.use }.map { it.pkg }).mapNotNull { card(it, AllAppsScreen.Kind.APP) }
            AllAppsLayout.Filter.FAVORITES -> favoritos.mapNotNull { card(it, AllAppsScreen.Kind.APP) }
            AllAppsLayout.Filter.FOLDERS -> pastaCards()
            AllAppsLayout.Filter.MOST_USED -> entradas.filter { it.use > 0 }.sortedByDescending { it.use }.take(24).mapNotNull { card(it.pkg, AllAppsScreen.Kind.APP) }
            AllAppsLayout.Filter.NEW -> AllAppsLayout.newest(presentes.associateWith { p ->
                runCatching { packageManager.getPackageInfo(p, 0).firstInstallTime }.getOrDefault(0L) }, agora).mapNotNull { card(it, AllAppsScreen.Kind.APP) }
            AllAppsLayout.Filter.FROZEN -> dados.congelados.map { AllAppsScreen.Card(it.pacote, it.nome, AllAppsScreen.Kind.FROZEN, it.icone) }
            AllAppsLayout.Filter.HIDDEN -> if (todosEstado.escondidosLiberados) escondidos.sortedBy { it.nome.lowercase() }.map { AllAppsScreen.Card(it.pacote, it.nome, AllAppsScreen.Kind.HIDDEN, it.icone) }
                else listOf(AllAppsScreen.Card(CARTAO_TRANCA, getString(R.string.aa_lock, escondidos.size), AllAppsScreen.Kind.LOCK, null))
        }
        tela.show(if (visiveis.isEmpty()) "" else getString(R.string.cruz_apps_n, visiveis.size), listOf(AllAppsScreen.Section(null, DesignTokens.WORLD_APPS, cards)), foco)
        return
    }
    if (modo == AllAppsLayout.Mode.FOLDERS) {
        // Pastas e canais (B): Favoritos (os fixados no topo da cruz) e as pastas antes das prateleiras.
        if (favoritos.isNotEmpty()) secoes += AllAppsScreen.Section(getString(R.string.aa_favoritos), DesignTokens.FOCUS,
            favoritos.mapNotNull { card(it, AllAppsScreen.Kind.APP) })
        secoes += AllAppsScreen.Section(getString(R.string.aa_pastas), DesignTokens.WORLD_APPS, pastaCards())
    }
    for (f in fileiras) secoes += AllAppsScreen.Section(if (unica) null else nomePrateleira(f.shelf), corPrateleira(f.shelf),
        arrumar(f.pkgs).mapNotNull { card(it, AllAppsScreen.Kind.APP) })
    if (dados.congelados.isNotEmpty() && !visita) secoes += AllAppsScreen.Section(getString(R.string.aa_frozen), COR_CONGELADOS,
        dados.congelados.map { AllAppsScreen.Card(it.pacote, it.nome, AllAppsScreen.Kind.FROZEN, it.icone) })
    if (escondidos.isNotEmpty()) secoes += AllAppsScreen.Section(getString(R.string.aa_hidden), COR_ESCONDIDOS,
        if (todosEstado.escondidosLiberados) escondidos.sortedBy { it.nome.lowercase() }.map { AllAppsScreen.Card(it.pacote, it.nome, AllAppsScreen.Kind.HIDDEN, it.icone) }
        else listOf(AllAppsScreen.Card(CARTAO_TRANCA, getString(R.string.aa_lock, escondidos.size), AllAppsScreen.Kind.LOCK, null)))
    val conta = buildString {
        if (visiveis.isNotEmpty()) append(getString(R.string.cruz_apps_n, visiveis.size))
        if (escondidos.isNotEmpty()) append(if (isEmpty()) "" else " · ").append(getString(R.string.aa_count_hidden, escondidos.size))
        if (dados.congelados.isNotEmpty() && !visita) append(if (isEmpty()) "" else " · ").append(getString(R.string.aa_count_frozen, dados.congelados.size))
    }
    tela.show(conta, secoes, foco)
    if (secoes.all { it.cards.isEmpty() }) bolinhaPerfil?.requestFocus()   // nada na tela: o foco não fica sem dono
}
