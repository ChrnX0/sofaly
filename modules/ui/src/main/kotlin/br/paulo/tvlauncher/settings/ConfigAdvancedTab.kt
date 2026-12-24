package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.nomeDebloat
import br.paulo.tvlauncher.perdeDebloat
import android.content.Intent
import android.widget.LinearLayout
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.settings.Desfazer
import br.paulo.tvlauncher.DesfazerRegras
import br.paulo.tvlauncher.ExtrasActivity
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.observer.LimpezaMedida
import br.paulo.tvlauncher.observer.Recursos
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.privilege.DebloatCatalog
import br.paulo.tvlauncher.privilege.FactoryBaseline
import br.paulo.tvlauncher.privilege.FactoryBaselineRules
import br.paulo.tvlauncher.privilege.ShellHealth
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.PermissionAsk
import br.paulo.tvlauncher.PEDIDO_RECURSOS
import br.paulo.tvlauncher.TvOwner


/** Aba Avançado das Configurações e a limpeza de apps de fábrica. Saiu da ConfigSystemTab.kt na fase 5 da refatoração G (09/12/2026). */

/**
 * Avançado (14/11/2026): o que quase nunca se mexe e exige saber o que é (rede, ferramentas, confirmações do Claude,
 * apps de fábrica, permissões e o shell). Fica na última aba, fora do caminho do dia a dia.
 */
internal fun ConfigLauncherActivity.abaAvancado(c: LinearLayout) {
    abaRede(c)
    secao(c, getString(R.string.cfg2_sec_ferramentas))
    // Extras (10/11/2026): as chaves das ideias da pesquisa ficam numa tela própria (ExtrasActivity).
    c.addView(linha(getString(R.string.extras_titulo), getString(R.string.extras_cfg_det), seta = true) {
        startActivity(Intent(this, ExtrasActivity::class.java))
    }, lp())
    // #38 do teste 100% (24/11/2026): as linhas do Extras moram em outra tela e não entravam na busca dos ajustes
    // ("internet por app" não achava nada). Entram no índice marcadas como do Extras; o resultado abre o Extras nelas.
    if (indexando >= 0) {
        val onde = getString(R.string.extras_titulo)
        ExtrasActivity.LINHAS_DA_BUSCA.forEach { indiceMontando += BuscaAjustes.Entrada(indexando, getString(it), onde, extras = true) }
    }
    extrasDaAba(c, ExtrasAbas.Aba.SISTEMA, comSecao = false)

    confirmacoes(c)
    emprestimoShell(c)

    // Apps ocultos pelo Device Owner (Config.APPS_OCULTAR/PrivilegioDO.ocultar): libera a memória sem desinstalar.
    // Chave ligada = app visível.
    if (Config.APPS_OCULTAR.isNotEmpty()) {
        secao(c, getString(R.string.cfg2_sec_ocultos_sistema))
        Config.APPS_OCULTAR.forEach { pacote ->
            val rotulo = try {
                // MATCH_UNINSTALLED_PACKAGES: oculto pelo dono, o app some do getApplicationInfo comum e a linha mostrava
                // "com.google.android.apps.tv.dreamx" em vez do nome (Sala, 17/11/2026).
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pacote,
                    android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString()
            } catch (e: Exception) { pacote }
            lateinit var linhaApp: LinhaCfg
            // O detalhe acompanha a chave: dizia "visível na TV" também com o app escondido (Sala, 17/11/2026).
            fun detalheApp(visivel: Boolean) = getString(if (visivel) R.string.cl_visivel else R.string.cl_escondido)
            val visivelAgora = !TvOwner.isHidden(this, pacote)
            linhaApp = linha(rotulo, detalheApp(visivelAgora), chave = visivelAgora) {
                // Fora da thread da tela: sem Device Owner o ocultar passa pelo shell e pode demorar (Congelar.kt).
                val app = applicationContext
                Fundo.rodar {
                    val ocultoAntes = TvOwner.isHidden(app, pacote)
                    val mudou = TvOwner.hide(app, pacote, !ocultoAntes)
                    val ocultoAgora = TvOwner.isHidden(app, pacote)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (mudou) { linhaApp.ligado(!ocultoAgora); linhaApp.detalhe(detalheApp(!ocultoAgora)) } else linhaApp.detalhe(getString(R.string.cfg_nao_mudou_do))
                    }
                }
            }
            c.addView(linhaApp, lp())
        }
    }

    // Limpeza de apps de fábrica (Debloat.kt, 05/11/2026): só os apps já testados nesta TV, com desfazer.
    // Chave ligada = app visível (como na seção de cima).
    secao(c, getString(R.string.cl_limpeza))
    // As linhas da limpeza leem o catálogo (194 KB de JSON), a lista da comunidade, todos os apps do sistema e as medidas
    // (caça 03/12/2026: travava a aba na thread da tela). Montadas fora dela, num lugar guardado logo abaixo do título; o
    // índice da busca (indexando) continua montando na hora, para achar as linhas.
    // No modo grupos o índice monta ao abrir a tela (para saber o grupo de cada linha): sem os dados já lidos, ele segue
    // sem as linhas de cada app e é refeito na próxima busca, quando a leitura de fundo tiver chegado.
    if (indexando >= 0) {
        limpezaLida?.let { linhasDaLimpeza(c, it) } ?: run { indiceSemLimpeza = true; lerLimpezaAoFundo() }
    } else {
        val lugar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(lugar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val app = applicationContext
        Fundo.rodar("limpeza-aba") {
            val d = dadosDaLimpeza(app)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                guardarLimpeza(d)
                linhasDaLimpeza(lugar, d)
                focarAlvoAdiado(lugar)   // a busca levou a uma destas linhas antes de elas chegarem
            }
        }
    }
    if (Debloat.ocultosPorAqui(this).isNotEmpty()) {
        lateinit var linhaDesfazer: LinhaCfg
        linhaDesfazer = linha(getString(R.string.cl_mostrar_todos), getString(R.string.cl_mostrar_todos_det), seta = true) {
            val app = applicationContext
            Fundo.rodar {
                val antes = Debloat.ocultosPorAqui(app)
                val n = Debloat.desfazerTudo(app)
                val voltaram = antes.filter { !TvOwner.isHidden(app, it) }
                Desfazer.registrar(app, DesfazerRegras.Categoria.LIMPEZA, getString(R.string.cl_mostrar_todos),
                    emptyList(), voltaram.map { DesfazerRegras.reversoDe(it, ocultou = false) })
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    // sem aviso de desfazer aqui: o foco fica na linha; a volta está no Diário e no próprio OK
                    linhaDesfazer.detalhe(getString(R.string.cl_apps_de_volta, n))
                    ui.postDelayed({ if (!isDestroyed) recarregarAba() }, 1200)
                }
            }
        }
        c.addView(linhaDesfazer, lp())
    }

    // "Como estava antes da Sofaly" (FactoryBaseline, 22/11/2026): só aparece depois da 1ª mudança (quando há foto).
    // O plano lê todos os apps (lento): a linha nasce "conferindo" e se preenche fora da thread da tela.
    // OK pede confirmação (2º OK) e restaura; depois aparece "Desfazer a restauração" (uma vez).
    FactoryBaseline.foto(this)?.let { foto ->
        val data = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(foto.quando))
        var plano: FactoryBaselineRules.Plano? = null
        var confirmar = false
        lateinit var linhaAntes: LinhaCfg
        linhaAntes = linha(getString(R.string.fb_titulo), getString(R.string.fb_conferindo), seta = true) {
            val p = plano ?: return@linha
            if (p.vazio) return@linha
            if (!confirmar) { confirmar = true; linhaAntes.detalhe(when {   // diz só o que vai acontecer: apps, DNS ou os dois
                    p.mostrar.isEmpty() -> getString(R.string.fb_confirmar_dns)
                    !p.dnsMudou -> getString(R.string.fb_confirmar_apps, p.mostrar.size)
                    else -> getString(R.string.fb_confirmar, p.mostrar.size)
                }); return@linha }
            confirmar = false
            linhaAntes.detalhe(getString(R.string.fb_restaurando))
            val app = applicationContext
            Fundo.rodar("factory-restore") {
                val r = FactoryBaseline.restaurar(app)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    linhaAntes.detalhe(if (r == null) getString(R.string.cl_nao_mudou)
                        else getString(R.string.fb_feito, r.voltaram, r.falharam))
                    ui.postDelayed({ if (!isDestroyed) recarregarAba() }, 1500)
                }
            }
        }
        c.addView(linhaAntes, lp())
        val app = applicationContext
        Fundo.rodar("factory-plan") {
            val p = FactoryBaseline.plano(app)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                plano = p
                linhaAntes.detalhe(when {
                    p == null || p.vazio -> getString(R.string.fb_nada, data)
                    p.dnsMudou -> getString(R.string.fb_resumo_dns, data, p.mostrar.size)
                    else -> getString(R.string.fb_resumo, data, p.mostrar.size)
                })
            }
        }
        if (FactoryBaseline.podeDesfazerRestauracao(this)) {
            lateinit var linhaVolta: LinhaCfg
            linhaVolta = linha(getString(R.string.fb_desfazer), getString(R.string.fb_desfazer_det), seta = true) {
                if (FactoryBaseline.desfazendo()) return@linha   // 2º OK durante o desfazer (leva minutos): ignora
                linhaVolta.detalhe(getString(R.string.fb_restaurando))
                Fundo.rodar("factory-undo") {
                    val r = FactoryBaseline.desfazerRestauracao(app)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        linhaVolta.detalhe(if (r == null) getString(R.string.cl_nao_mudou) else getString(R.string.fb_feito, r.voltaram, r.falharam))
                        ui.postDelayed({ if (!isDestroyed) recarregarAba() }, 1500)
                    }
                }
            }
            c.addView(linhaVolta, lp())
        }
    }

    // Permissões: o que o launcher usa para funcionar sem o computador por perto. OK num que falta tenta ligar sem PC.
    secao(c, getString(R.string.cfg_sec_ligado, Recursos.resumo(this)))
    for (r in Recursos.listar(this)) {
        val detalhe = if (r.ativo) getString(R.string.cfg_ligado) else r.sem + when (r.pedir) {
            null -> getString(R.string.cfg_so_pc)
            else -> ""
        }
        c.addView(if (r.ativo || r.pedir == null) info((if (r.ativo) "✓ " else "✗ ") + r.nome, detalhe)
            else linha("✗ " + r.nome, detalhe, seta = true) { ligarRecurso(r) }, lp())
    }
    if (TvOwner.isOwner(this))
        c.addView(info(getString(R.string.cfg_perm_fixas), Config.PERMISSOES_FIXAS.joinToString { it.substringAfterLast('.') }), lp())

    // Shell próprio (cliente ADB Wi-Fi embutido). Até 12/11/2026 esta seção era o "Shizuku do launcher" (servidor do
    // Shizuku embutido para outros apps); o servidor saiu e ficou só o shell que o próprio launcher usa.
    secao(c, getString(R.string.cfg_sec_shizuku))
    c.addView(info(getString(R.string.cfg_shell_estado), getString(
        if (ShellHealth.expected(this)) R.string.cfg_shell_pareado else R.string.cfg_shell_nunca)), lp())
    // Parear a depuração sem fio sem PC (PareamentoNaTv, no :app): precisa da acessibilidade, que lê o código na tela.
    lateinit var linhaParear: LinhaCfg
    linhaParear = linha(getString(R.string.cfg_parear), if (TvAccessibility.on)
        getString(R.string.cfg_parear_det) else getString(R.string.cfg_acess_off), seta = true) {
        if (!TvShell.startPairing(this)) linhaParear.detalhe(getString(R.string.cfg_acess_off))
    }
    c.addView(linhaParear, lp())

}

internal fun ConfigLauncherActivity.ligarRecurso(r: Recursos.Recurso) {
    val p = r.pedir
    if (p == Recursos.VIRAR_DONO) {
        virarDono()
    } else if (p == Recursos.PEDIR_PERMISSAO) {
        val faltam = Recursos.perigosasFaltando(this)
        // Negada de vez: abriu os detalhes do app; na volta a aba é refeita com o que mudou lá.
        if (faltam.isNotEmpty() && !PermissionAsk.ask(this, faltam, PEDIDO_RECURSOS)) reconstruirAoVoltar = true
    } else if (p is Intent) {
        // Algumas TVs não têm a tela de uso/sobreposição: cai nas Configurações gerais em vez de travar.
        reconstruirAoVoltar = true
        try { startActivity(p) } catch (e: Exception) {
            try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) { reconstruirAoVoltar = false }
        }
    }
}

/** Guarda a leitura da limpeza; se o índice da busca saiu sem ela, ele é refeito já, agora com as linhas de cada app. */
internal fun ConfigLauncherActivity.guardarLimpeza(d: DadosLimpeza) {
    limpezaLida = d
    if (indiceSemLimpeza) { indiceSemLimpeza = false; indice = null; indiceDosAjustes() }
}

private var lendoLimpeza = false

/** Lê a limpeza fora da thread da tela, uma vez, só para o índice (a aba aberta lê a sua). */
internal fun ConfigLauncherActivity.lerLimpezaAoFundo() {
    if (lendoLimpeza || limpezaLida != null) return
    lendoLimpeza = true
    val app = applicationContext
    Fundo.rodar("limpeza-indice") {
        val d = runCatching { dadosDaLimpeza(app) }.getOrNull()
        runOnUiThread {
            lendoLimpeza = false
            if (d != null && !isDestroyed) guardarLimpeza(d)
        }
    }
}

/** O que as linhas da limpeza mostram, lido fora da thread da tela ([dadosDaLimpeza]). */
internal class DadosLimpeza(
    val limpaveis: List<Debloat.Item>,
    val sugeridas: List<DebloatCatalog.Suggestion>,
    /** Pacotes (das duas listas) ocultos agora. */
    val ocultos: Set<String>,
    /** O nome do app de cada sugestão, quando o sistema dá um legível. */
    val nomes: Map<String, String>,
    val aparelhos: Int,
    val temAntes: Boolean,
    val frase: String?,
)

/** Disco, catálogo e PackageManager: chamar fora da thread da tela (a busca dos ajustes é a exceção, ver abaAvancado). */
internal fun dadosDaLimpeza(ctx: android.content.Context): DadosLimpeza {
    val limpaveis = Debloat.disponiveis(ctx)
    val sugeridas = DebloatCatalog.sugestoes(ctx)
    val pm = ctx.packageManager
    val nomes = sugeridas.mapNotNull { sug ->
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sug.pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString() }
            .getOrNull()?.takeIf { it.isNotBlank() && it != sug.pkg && !(' ' !in it && it.count { c -> c == '.' } >= 2) }   // rótulo que é nome de classe ("com.android...Application") vira legível
            ?.let { sug.pkg to it }
    }.toMap()
    val ocultos = (limpaveis.map { it.pacote } + sugeridas.map { it.pkg }).filter { TvOwner.isHidden(ctx, it) }.toSet()
    val medir = limpaveis.isNotEmpty() || sugeridas.isNotEmpty()
    val temAntes = medir && LimpezaMedida.antes(ctx) != null
    return DadosLimpeza(limpaveis, sugeridas, ocultos, nomes,
        aparelhos = if (sugeridas.isNotEmpty()) DebloatCatalog.catalogo(ctx).devices else 0,
        temAntes = temAntes, frase = if (temAntes) LimpezaMedida.ultimaFrase(ctx) else null)
}

/** As linhas da limpeza de apps de fábrica (Debloat.kt, 05/11/2026) em [c], com os dados já lidos. */
internal fun ConfigLauncherActivity.linhasDaLimpeza(c: LinearLayout, d: DadosLimpeza) {
    val limpaveis = d.limpaveis
    val sugeridas = d.sugeridas
    if (limpaveis.isEmpty() && sugeridas.isEmpty()) c.addView(info(getString(R.string.cl_nenhum_liberado), getString(R.string.cl_nenhum_liberado_det)), lp())
    limpaveis.forEach { item ->
        lateinit var linhaApp: LinhaCfg
        linhaApp = linha(nomeDebloat(item), getString(R.string.cl_ocultar_perde, perdeDebloat(item)), chave = item.pacote !in d.ocultos) {
            val app = applicationContext
            Fundo.rodar {   // fora da thread da tela (sem Device Owner vai pelo shell, ver Congelar.kt)
                val ocultar = !TvOwner.isHidden(app, item.pacote)
                val mudou = Debloat.definir(app, item.pacote, ocultar)
                val ocultoAgora = TvOwner.isHidden(app, item.pacote)
                // Elevação 2.11: a limpeza desfaz pela ação contrária (mostrar o que ocultou e vice-versa).
                if (mudou) Desfazer.registrarLimpeza(app, item.pacote, nomeDebloat(item), ocultar)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (mudou) linhaApp.ligado(!ocultoAgora)
                    else linhaApp.detalhe(getString(R.string.cl_nao_mudou))
                    // sem aviso de desfazer aqui: o foco fica na linha; a volta está no Diário e no próprio OK
                }
            }
        }
        c.addView(linhaApp, lp())
    }
    // Sugestões do catálogo mundial (DebloatCatalog, 22/11/2026): não testadas nesta TV, nunca marcadas de fábrica.
    // Uma chave por app (ligada = visível), o mesmo caminho da lista testada: Debloat.definir + Desfazer.
    if (sugeridas.isNotEmpty()) {
        secao(c, getString(R.string.cl_sugestoes))
        c.addView(info(getString(R.string.cl_sugestoes_aviso), getString(R.string.cl_sugestoes_aviso_det, d.aparelhos)), lp())
        val ingles = resources.configuration.locales[0].language == "en"
        sugeridas.forEach { sug ->
            val nome = d.nomes[sug.pkg] ?: DebloatCatalog.readableName(sug.pkg)
            val tipo = getString(when (sug.entry.kind) {
                DebloatCatalog.Kind.TELEMETRY -> R.string.cl_sug_telemetria
                DebloatCatalog.Kind.PRELOADED -> R.string.cl_sug_fabrica
                DebloatCatalog.Kind.OTHER -> R.string.cl_sug_outro
            })
            val det = (if (ingles) sug.entry.note else null)
                ?: getString(if (sug.sameBrand) R.string.cl_sug_marca else R.string.cl_sug_listas, tipo, sug.entry.lists)
            lateinit var linhaSug: LinhaCfg
            linhaSug = linha(nome, det, chave = sug.pkg !in d.ocultos) {
                val app = applicationContext
                Fundo.rodar {
                    val ocultar = !TvOwner.isHidden(app, sug.pkg)
                    val mudou = Debloat.definir(app, sug.pkg, ocultar)
                    val ocultoAgora = TvOwner.isHidden(app, sug.pkg)
                    if (mudou) Desfazer.registrarLimpeza(app, sug.pkg, nome, ocultar)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (mudou) linhaSug.ligado(!ocultoAgora) else linhaSug.detalhe(getString(R.string.cl_nao_mudou))
                    }
                }
            }
            c.addView(linhaSug, lp())
        }
    }
    // Antes e depois (elevação 14.3): memória livre e tempo de abrir os 3 apps mais usados, medidos a pedido.
    if (limpaveis.isNotEmpty() || sugeridas.isNotEmpty()) {
        val det = when {
            !d.temAntes -> getString(R.string.elv_lp_det_antes)
            else -> d.frase ?: getString(R.string.elv_lp_det_depois)
        }
        lateinit var linhaMedir: LinhaCfg
        linhaMedir = linha(getString(R.string.elv_lp_titulo), det, seta = true) {
            val app = applicationContext
            linhaMedir.detalhe(getString(R.string.elv_lp_medindo))
            Fundo.rodar("limpeza-medir") {
                val depois = LimpezaMedida.antes(app) != null
                val frase = if (depois) LimpezaMedida.medirDepois(app) else { LimpezaMedida.medirAntes(app); null }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    linhaMedir.detalhe(frase ?: getString(R.string.elv_lp_det_depois))
                }
            }
        }
        c.addView(linhaMedir, lp())
    }
}
