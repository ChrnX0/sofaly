package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.atualizarAposMudanca
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.MainActivity.Opcao
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.TravaHome

/** Pastas e ordem da tela "Todos os apps": nome dos filtros, abrir, criar, pôr na pasta, o menu da pasta e ordenar. Saiu de HomeAllApps.kt em 08/12/2026 sem mudar nada. */

// ---------------------------------------------------------------- pastas e ordem (22/11/2026, AppFolders/AllAppsLayout)

internal fun MainActivity.nomeFiltro(f: AllAppsLayout.Filter): String = getString(when (f) {
    AllAppsLayout.Filter.ALL -> R.string.aa_f_tudo
    AllAppsLayout.Filter.FAVORITES -> R.string.aa_favoritos
    AllAppsLayout.Filter.FOLDERS -> R.string.aa_pastas
    AllAppsLayout.Filter.MOST_USED -> R.string.aa_f_uso
    AllAppsLayout.Filter.NEW -> R.string.aa_f_novos
    AllAppsLayout.Filter.FROZEN -> R.string.aa_frozen
    AllAppsLayout.Filter.HIDDEN -> R.string.aa_hidden
})

internal fun MainActivity.abrirPasta(id: String) { todosEstado.pastaAberta = id; montarTodos(null) }

/** Pergunta o nome e cria a pasta; com [app], o app já entra nela. */
internal fun MainActivity.novaPasta(app: String?) {
    pedirNome(getString(R.string.aa_nova_pasta), "", AppFolders.Rules.MAX_NAME, dica = null) { nome ->
        AppFolders.change(this) { AppFolders.Rules.create(it, nome, listOfNotNull(app)) }
        montarTodos(app)
    }
}

/** "Pôr na pasta…": cada pasta com a marca de quem já tem o app (OK põe ou tira) e "Nova pasta" no fim. */
internal fun MainActivity.porNaPasta(p: String) {
    val pastas = AppFolders.all(this)
    val nomes = pastas.map { it.name as CharSequence } + getString(R.string.aa_nova_pasta)
    val marcadas = pastas.withIndex().filter { p in it.value.apps }.map { it.index }
    menuAberto = Estilo.lista(this, getString(R.string.aa_por_na_pasta), nomes, marcadas = marcadas) { i ->
        if (i == pastas.size) novaPasta(p)
        else { AppFolders.change(this) { AppFolders.Rules.toggle(it, pastas[i].id, p) }; montarTodos(p); atualizarAposMudanca(null) }
    }
}

/** OK segurado numa pasta: renomear, mostrar na tela inicial (mundo Aplicativos) e apagar (os apps continuam instalados). */
internal fun MainActivity.menuPasta(id: String) {
    if (TravaHome.precisaPin(this)) { TravaHome.comPin(this) { menuPasta(id) }; return }
    val pasta = AppFolders.all(this).firstOrNull { it.id == id } ?: return
    val naCruz = pasta.pinnedTo != null
    val opcoes = listOf(
        Opcao(getString(R.string.aa_renomear_pasta)) {
            pedirNome(getString(R.string.aa_renomear_pasta), pasta.name, AppFolders.Rules.MAX_NAME, dica = null) { nome ->
                AppFolders.change(this) { AppFolders.Rules.rename(it, id, nome) }; atualizarAposMudanca(null); montarTodos(id)
            }
        },
        Opcao(getString(if (naCruz) R.string.aa_soltar_cruz else R.string.aa_fixar_cruz)) {
            AppFolders.change(this) { AppFolders.Rules.pin(it, id, if (naCruz) null else CruzLogica.Categoria.APLICATIVOS.id) }
            atualizarAposMudanca(null); montarTodos(id)
        },
        Opcao(getString(R.string.aa_apagar_pasta)) {
            AppFolders.change(this) { AppFolders.Rules.delete(it, id) }; atualizarAposMudanca(null); montarTodos(null)
        },
    )
    menuAberto = Estilo.lista(this, pasta.name, opcoes.map { it.rotulo }, separarUltimo = true) { i -> opcoes[i].acao() }
}

/** "Ordenar todos os apps": dentro de cada prateleira, por uso (como era) ou de A a Z. */
internal fun MainActivity.ordenarTodos() {
    val modos = listOf(WorldOptions.Sort.USAGE, WorldOptions.Sort.AZ)
    val atual = modos.indexOf(AllAppsLayout.sort(this))
    menuAberto = Estilo.lista(this, getString(R.string.aa_ordenar), listOf(getString(R.string.wo_por_uso), getString(R.string.wo_az)),
        marcadas = listOf(atual)) { i -> AllAppsLayout.setSort(this, modos[i]); montarTodos(null) }
}

/** Abre "Todos os apps" já dentro de uma pasta (item da pasta na cruz). */
internal fun MainActivity.abrirTodosNaPasta(id: String) { abrirTodos(); todosEstado.pastaAberta = id; montarTodos(null) }
