package br.paulo.tvlauncher.home

import android.util.Log
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.observer.DesempenhoTv
import br.paulo.tvlauncher.screensaver.WallpaperPluginView
import br.paulo.tvlauncher.mostrarCapaAtalho
import br.paulo.tvlauncher.mostrarCapaDoApp
import br.paulo.tvlauncher.tipoDaCapa

/**
 * Movimento dos ícones da cruz (MovimentoAdaptativo). Saiu da MainActivity na refatoração de 21/11/2026. O pacote, a
 * vitrine, o "Continuar" e as linhas da TV de um item moram em HomeItemInfo.kt; a montagem da cruz (atualizarCruz,
 * itensDePlugin), em HomeCrossRefresh.kt desde 08/12/2026.
 */

internal fun MainActivity.semAnimacoes() =
    runCatching { android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

/** Na volta da HOME: o nível que vale (aparelho, rebaixado, forçado pelo adb) e o juiz dos quadros. */
internal fun MainActivity.ligarMovimento() {
    val c = cruz ?: return
    c.nivel = MovimentoAdaptativo.atual(this, semAnimacoes())
    DesempenhoTv.limiteMs = MovimentoAdaptativo.limiteQuadroMs(runCatching { windowManager.defaultDisplay.refreshRate }.getOrDefault(60f))
    DesempenhoTv.aoPesado = if (c.nivel > MovimentoAdaptativo.Nivel.ECONOMICO) ({ ui.post { rebaixarMovimento() } }) else null
}

internal fun MainActivity.rebaixarMovimento() {
    val c = cruz ?: return
    if (!homeNaFrente) return
    val novo = MovimentoAdaptativo.descer(c.nivel)
    if (novo == c.nivel) { DesempenhoTv.aoPesado = null; return }
    Log.i("TvLauncher.Movimento", "quadros lentos demais: ${c.nivel} -> $novo")
    MovimentoAdaptativo.rebaixar(this, novo)
    c.nivel = novo
    if (novo <= MovimentoAdaptativo.Nivel.ECONOMICO) DesempenhoTv.aoPesado = null
}

internal fun MainActivity.espelho(acao: () -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun afterTextChanged(s: android.text.Editable?) = acao()
}

/**
 * Arte do item em foco (LayoutHome.arteCruz): a mesma capa à direita da tela antiga (CapaFoco, meia resolução,
 * escurecida), agora seguindo o item da cruz. TV, Séries, Filmes, Na rede e Jogos usam a arte do card (Séries e
 * Filmes: a cena do último título); um app, o banner dele; o resto, o degradê da cor do grupo.
 */
internal fun MainActivity.arteDoItem(item: HomeCruz.Item) {
    // Plugin de fundo que pediu o foco (a arte do item vem dele): nome e pacote do item, nada mais.
    // Cartão de canal de outro app (TvContract): é um PROGRAMA, vai como "programa focado" (com o pôster); o resto, cartão.
    val programa = item.id.removePrefix(PREFIXO_CONTINUAR).takeIf { it.startsWith("card:") }?.removePrefix("card:")?.toLongOrNull()
        ?.let { n -> deFora.apps.firstOrNull { it.id == n } }
    if (programa != null) (fundo as? WallpaperPluginView)?.focarPrograma(programa.titulo, null, programa.poster)
    else (fundo as? WallpaperPluginView)?.focar(item.nome, pacoteDoItem(item.id))
    if (capa.desligada) return
    val id = item.id.removePrefix(PREFIXO_CONTINUAR)   // o Continuar de cada mundo mostra a arte do que ele retoma
    val atalho = tipoDaCapa(id)   // TV, Séries, Filmes, Na rede, Jogos (a mesma regra da arte que chega depois)
    when {
        atalho != null -> mostrarCapaAtalho(atalho)
        id.startsWith("app:") -> mostrarCapaDoApp(id.removePrefix("app:"), null)
        id.startsWith("c:jogo:") -> mostrarCapaDoApp(id.removePrefix("c:jogo:"), null)
        id.startsWith("c:midia:") -> mostrarCapaDoApp(id.removePrefix("c:midia:"), null)
        else -> {
            capasDaHome.pedida = null
            val cor = when (cruz?.categoriaAtual()?.cat) {
                // Grafite (as cores de mundo, turquesa e violeta, saíram: 27/11/2026, só a paleta).
                CruzLogica.Categoria.OUVIR, CruzLogica.Categoria.JOGAR, CruzLogica.Categoria.APLICATIVOS -> Estilo.GRAFITE_QUADRO
                else -> 0xFF8A4A2A.toInt()
            }
            capa.mostrar(null, intArrayOf(Estilo.matiz(cor, 0.6f), Estilo.matiz(cor, 0.35f)))
        }
    }
}
