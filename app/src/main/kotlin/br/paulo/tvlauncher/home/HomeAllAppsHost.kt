package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.confirmarDesinstalar
import br.paulo.tvlauncher.atualizarAposMudanca
import br.paulo.tvlauncher.nomeDe
import br.paulo.tvlauncher.trocarIconeCruz
import android.content.Intent
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.EntradasTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.DIAS_PARADO
import br.paulo.tvlauncher.home.HomeConstants.fichasHome
import br.paulo.tvlauncher.MainActivity.Opcao
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.TravaHome
import br.paulo.tvlauncher.panel.PainelControle

/** O que a tela "Todos os apps" pede à HOME para cada card: o host (abrir, segurar, filtrar, foco, banner), o banner, a ficha, o menu de segurar OK e liberar os escondidos. Saiu de HomeAllApps.kt em 08/12/2026 sem mudar nada. */

/** Banner de TV de um app, também de um congelado (o Android só mostra esses com as flags abaixo). Fora da tela. */
internal fun MainActivity.bannerTodos(p: String): Drawable? {
    val pm = packageManager
    val flags = android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES or android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS
    val ai = pm.getApplicationInfo(p, flags)
    val tela = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(p), flags)
        .firstOrNull()?.activityInfo
    val b = tela?.let { Images.systemBanner("home/HomeAllAppsHost", pm, it) } ?: Images.systemBanner("home/HomeAllAppsHost", pm, ai) ?: return null
    return runCatching { android.graphics.drawable.BitmapDrawable(resources, CapaFoco.bitmapReduzido(b)) }.getOrNull()
}

/** O painel do app em foco: o que ele é (ficha), quando abriu, quanto ocupa, o risco e a dica do Observador. */
internal fun MainActivity.infoTodos(card: AllAppsScreen.Card): AllAppsScreen.Info {
    val p = card.pkg
    val agora = System.currentTimeMillis()
    val linhas = ArrayList<String>()
    val portugues = resources.configuration.locales[0].language == "pt"
    fichasHome?.get(p)?.let { f -> (if (portugues) f.pt else f.en)?.let { linhas += it } }
    val ultimo = maxOf(ultimoUso[p] ?: 0L, lerFrequencia(prefsApps().getString("f:$p", null)).second)
    val dias = if (ultimo > 0) ((agora - ultimo) / 86_400_000L).toInt() else -1
    if (card.kind != AllAppsScreen.Kind.FROZEN) linhas += when {
        dias < 0 -> getString(R.string.aa_used_never)
        dias == 0 -> getString(R.string.aa_used_today)
        else -> getString(R.string.aa_used_days, dias)
    }
    PainelControle.espaco(this, p)?.let { e ->
        val total = e.optLong("app") + e.optLong("dados") + e.optLong("cache")
        if (total > 0) linhas += getString(R.string.aa_size, android.text.format.Formatter.formatShortFileSize(this, total))
    }
    val risco = PainelApps.risco(this, p)
    when (risco) {
        "seguro" -> linhas += getString(R.string.aa_risk_safe)
        "cuidado" -> linhas += getString(R.string.aa_risk_care)
        "essencial" -> linhas += getString(R.string.aa_risk_essential)
    }
    // Dica (Observador): app seguro, instalado há mais de 60 dias, sem abrir há 60 dias. Congelar dá para desfazer.
    val instalado = runCatching { packageManager.getPackageInfo(p, 0).firstInstallTime }.getOrDefault(agora)
    val parado = if (ultimo > 0) dias else ((agora - instalado) / 86_400_000L).toInt()
    val dica = if (card.kind == AllAppsScreen.Kind.APP && risco == "seguro" && podeCongelar() &&
        ClockAge.of(instalado, agora) > DIAS_PARADO * 86_400_000L && parado >= DIAS_PARADO) getString(R.string.aa_tip_idle, parado) else null
    // Pastas e canais (B): o que o app tem agora (os canais de prévia que ele publica: YouTube, Prime, Max...).
    if (telaTodos?.mode == AllAppsLayout.Mode.FOLDERS) {
        val canais = AppChannels.doApp(deFora.apps, p).take(3)
        if (canais.isNotEmpty()) {
            linhas += getString(R.string.aa_canais, card.name)
            canais.mapNotNull { cd -> listOf(cd.titulo, cd.canal).firstOrNull { it.isNotBlank() } }.forEach { linhas += "· $it" }
        }
    }
    return AllAppsScreen.Info(card.name, linhas, dica, "")   // sem linha de teclas (Paulo, 26/11/2026)
}

internal fun MainActivity.liberarEscondidos() = comPinDoDono(getString(R.string.aa_pin_title)) {
    todosEstado.escondidosLiberados = true
    val primeiro = Organizacao.ocultos(this).mapNotNull { p -> instalados.firstOrNull { it.pacote == p } }.minByOrNull { it.nome.lowercase() }
    montarTodos(primeiro?.pacote)
}

internal fun MainActivity.menuTodos(card: AllAppsScreen.Card) {
    if (TravaHome.precisaPin(this)) { TravaHome.comPin(this) { menuTodos(card) }; return }
    val p = card.pkg
    val opcoes = mutableListOf(Opcao(getString(R.string.aa_open)) { abrir(p) })
    opcoes += Opcao(getString(R.string.cruz_mover)) { moverPrateleira(p) }
    opcoes += if (card.kind == AllAppsScreen.Kind.HIDDEN) Opcao(getString(R.string.home_mostrar)) { Organizacao.mostrar(this, p); atualizarAposMudanca(null); montarTodos(p) }
    else Opcao(getString(R.string.home_ocultar)) { Organizacao.ocultar(this, p); atualizarAposMudanca(null); montarTodos(null); avisarOculto() }
    if (MenuApp.oferecerCongelar(podeCongelar(), EntradasTv.eh(p))) opcoes += Opcao(getString(R.string.aa_freeze)) { congelarTodos(p) }
    opcoes += Opcao(getString(R.string.wp_trocar_icone)) { trocarIconeCruz(p) }
    opcoes += Opcao(getString(R.string.wo_renomear_app)) {
        pedirNome(getString(R.string.wo_renomear_app), AppNames.custom(this, p) ?: nomeDe(p), AppNames.MAX) { novo ->
            AppNames.set(this, p, novo); atualizarAposMudanca(null); montarTodos(p)
        }
    }
    if (card.kind == AllAppsScreen.Kind.APP) opcoes += Opcao(getString(R.string.aa_por_na_pasta)) { porNaPasta(p) }
    todosEstado.pastaAberta?.let { id -> opcoes += Opcao(getString(R.string.aa_tirar_da_pasta)) {
        AppFolders.change(this) { AppFolders.Rules.toggle(it, id, p) }; montarTodos(null)
    } }
    opcoes += Opcao(getString(R.string.aa_ordenar)) { ordenarTodos() }
    val desinstala = PainelApps.podeDesinstalar(this, p)
    if (desinstala) opcoes += Opcao(getString(R.string.home_desinstalar)) { comPinDoDono(getString(R.string.home_desinstalar)) { confirmarDesinstalar(p) } }
    val titulo = AppNames.name(this, p, nomeDe(p)) + if (PainelApps.eSistema(this, p)) getString(R.string.home_app_sistema) else ""
    menuAberto = Estilo.lista(this, titulo, opcoes.map { it.rotulo }, separarUltimo = desinstala) { i -> opcoes[i].acao() }
}

/**
 * O que a tela "Todos os apps" pede à HOME: abrir, segurar, filtrar, mostrar a ficha e o banner de cada card.
 * Refatoração G (04/12/2026): era um object dentro da MainActivity; criado no mesmo momento (campo hostTodos).
 */
internal fun novoHostTodos(a: MainActivity): AllAppsScreen.Host = with(a) { object : AllAppsScreen.Host {
    override fun open(card: AllAppsScreen.Card) = when (card.kind) {
        AllAppsScreen.Kind.LOCK -> liberarEscondidos()
        AllAppsScreen.Kind.FROZEN -> abrirCongelado(card)
        AllAppsScreen.Kind.FOLDER -> abrirPasta(card.pkg)
        AllAppsScreen.Kind.NEW_FOLDER -> novaPasta(null)
        else -> abrir(card.pkg)
    }

    override fun hold(card: AllAppsScreen.Card) = when (card.kind) {
        AllAppsScreen.Kind.LOCK -> liberarEscondidos()
        AllAppsScreen.Kind.FROZEN -> abrirCongelado(card)
        AllAppsScreen.Kind.FOLDER -> menuPasta(card.pkg)
        AllAppsScreen.Kind.NEW_FOLDER -> novaPasta(null)
        else -> menuTodos(card)
    }

    override fun filter(f: br.paulo.tvlauncher.home.AllAppsLayout.Filter) {
        if (f == br.paulo.tvlauncher.home.AllAppsLayout.Filter.HIDDEN && !todosEstado.escondidosLiberados) { todosEstado.filtroTodos = f; liberarEscondidos(); return }
        todosEstado.filtroTodos = f; todosEstado.pastaAberta = null; montarTodos(null)
    }

    override fun focused(card: AllAppsScreen.Card) {
        if (card.kind == AllAppsScreen.Kind.LOCK) {
            telaTodos?.showInfo(card, AllAppsScreen.Info(card.name, emptyList(), null, ""))
            return
        }
        if (card.kind == AllAppsScreen.Kind.FOLDER || card.kind == AllAppsScreen.Kind.NEW_FOLDER) {
            val n = br.paulo.tvlauncher.home.AppFolders.all(a).firstOrNull { it.id == card.pkg }?.apps?.size
            telaTodos?.showInfo(card, AllAppsScreen.Info(card.name, listOfNotNull(n?.let { getString(R.string.cruz_apps_n, it) }), null, ""))
            return
        }
        Fundo.rodar("TodosInfo") {
            val info = runCatching { infoTodos(card) }.getOrNull() ?: return@rodar
            ui.post { if (!isDestroyed) telaTodos?.showInfo(card, info) }
        }
    }

    override fun loadBanner(card: AllAppsScreen.Card, done: (Drawable?) -> Unit) {
        bannersTodos[card.pkg]?.let { done(it); return }
        capasDaHome.porPacote[card.pkg]?.first?.let { b -> android.graphics.drawable.BitmapDrawable(resources, b).also { bannersTodos[card.pkg] = it; done(it) }; return }
        Fundo.rodar("TodosBanner") {
            val d = runCatching { bannerTodos(card.pkg) }.getOrNull()
            if (d != null) bannersTodos[card.pkg] = d
            ui.post { if (!isDestroyed) done(d) }
        }
    }
} }
