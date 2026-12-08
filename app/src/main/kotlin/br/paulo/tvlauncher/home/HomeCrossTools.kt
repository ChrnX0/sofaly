package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.AlarmesActivity
import br.paulo.tvlauncher.BrowserActivity
import br.paulo.tvlauncher.CasaActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.FineTuneActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.PainelRapidoActivity
import br.paulo.tvlauncher.abrirCatalogo
import br.paulo.tvlauncher.abrirPrevisao
import br.paulo.tvlauncher.icCruz
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.trocarIconeSofaly

/**
 * Duas peças da atualizarCruz (HomeCrossRefresh.kt) que não dependem do resto dela: os itens do mundo Ferramentas e o menu de
 * segurar OK nos itens do Sofaly (trocar o ícone, opções do mundo). Saiu de HomeMotion.kt em 08/12/2026 sem mudar nada.
 */

/** Os itens do mundo Ferramentas, na ordem em que aparecem. */
internal fun MainActivity.ferramentasDaCruz(): List<HomeCruz.Item> {
    // Ferramentas (21/11/2026, Paulo: entra no lugar do Continuar, "vamos ver o q colocar aqui"): o que a casa usa
    // para cuidar da TV e do dia. Começa com o que já existe; a lista é dele para mudar.
    val hora = android.text.format.DateFormat.getTimeFormat(this)
    val ferramentas = ArrayList<HomeCruz.Item>()
    ferramentas += itemDormir()
    ferramentas += HomeCruz.Item("t:despertador", getString(R.string.pr_despertador),
        runCatching { br.paulo.tvlauncher.alarm.Despertador.proximo(this) }.getOrNull()?.let { (_, em) -> getString(R.string.tl_proximo, hora.format(java.util.Date(em))) }
            ?: getString(R.string.al_nenhum),
        icCruz("t:despertador", IconeCruz.Tipo.DESPERTADOR), { abrirCatalogo(AlarmesActivity::class.java) })
    ferramentas += HomeCruz.Item("t:clima", getString(R.string.cl_clima),
        CruzLogica.linhas(climaViews.txtTemp.text?.toString()?.takeIf { it.isNotBlank() && it != "…" }, getString(R.string.tl_clima_sub)),
        icCruz("t:clima", IconeCruz.Tipo.CLIMA), { abrirPrevisao() })
    if (br.paulo.tvlauncher.network.CasaHA.configurado(this)) ferramentas += HomeCruz.Item("t:casa", getString(R.string.casa_titulo),
        getString(R.string.tl_casa_sub), icCruz("t:casa", IconeCruz.Tipo.CASA), { abrirCatalogo(CasaActivity::class.java) })
    ferramentas += HomeCruz.Item("t:navegador", getString(R.string.browser_tool_title), getString(R.string.browser_tool_sub),
        icCruz("t:navegador", IconeCruz.Tipo.NAVEGADOR), { abrirCatalogo(BrowserActivity::class.java) })
    ferramentas += HomeCruz.Item("t:ajuste", getString(R.string.ft_titulo), getString(R.string.ft_abrir_det),
        icCruz("t:ajuste", IconeCruz.Tipo.AJUSTE), { FineTuneActivity.abrir(this) })
    ferramentas += HomeCruz.Item("t:painel", getString(R.string.aj_painel_titulo), getString(R.string.tl_painel_sub),
        icCruz("t:painel", IconeCruz.Tipo.PAINEL), { PainelRapidoActivity.abrir(this) })
    ferramentas += HomeCruz.Item("t:config", getString(R.string.cfg_titulo), getString(R.string.tl_config_sub),
        icCruz("t:config", IconeCruz.Tipo.CONFIG), { abrirCatalogo(ConfigLauncherActivity::class.java) })
    return ferramentas
}

/** Põe o menu de segurar OK nos itens do Sofaly que não têm menu próprio. */
internal fun MainActivity.comMenuDoSofaly(cats: List<HomeCruz.Categoria>): List<HomeCruz.Categoria> {
    // Trocar ícone item a item (21/11/2026): segurar OK num item do Sofaly que não tem menu próprio troca o desenho dele
    // (MainActivity.trocarIconeSofaly). Itens de app e de mídia continuam com o menu deles. O ícone do mundo não se troca
    // mais: a barra única desenha o mundo sempre com o WorldMotion/WorldGlyph (varredura de 03/12/2026).
    val geral = br.paulo.tvlauncher.home.StripHome.options(this)
    return cats.map { cat ->
        // Na pele do vidro escuro (traço) e no Azulejo o card nosso não usa o desenho escolhido (StripLayer): "Trocar ícone" não
        // mudaria nada, então não aparece.
        val doMundo = br.paulo.tvlauncher.home.StripHome.doMundo(geral, WorldOptions.of(this, cat.cat).cards)
        val trocaVale = doMundo.iconStyleApplies
        HomeCruz.Categoria(cat.cat, cat.nome, cat.icone, cat.itens.map { item ->
            val ic = item.icone as? IconeCruz
            if (item.opcoes != null || ic == null) item else item.comOpcoes {
                // Itens do Sofaly: trocar o desenho e as opções do mundo (HomeWorldMenu, 22/11/2026).
                if (!trocaVale) { menuDoMundo(cat.cat, cat.nome); return@comOpcoes }
                val l = listOf<CharSequence>(getString(R.string.wp_trocar_icone), getString(R.string.wo_opcoes, cat.nome))
                menuAberto = Estilo.lista(this, item.nome, l) { i ->
                    if (i == 0) trocarIconeSofaly(ic.tipo, item.nome, doMundo) else menuDoMundo(cat.cat, cat.nome)
                }
            }
        }, soIcone = cat.soIcone)
    }
}
