package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.nomeDebloat
import br.paulo.tvlauncher.perdeDebloat
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.AboutActivity
import br.paulo.tvlauncher.AjudaActivity
import br.paulo.tvlauncher.Atualizador
import br.paulo.tvlauncher.backup.BackupNoturno
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConferirTvActivity
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.ConfigLauncherActivity.LinhaCfg
import br.paulo.tvlauncher.settings.Desfazer
import br.paulo.tvlauncher.DesfazerRegras
import br.paulo.tvlauncher.DiagnosticoActivity
import br.paulo.tvlauncher.ExtrasActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.LicencasActivity
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.ReceitasActivity
import br.paulo.tvlauncher.RelatarProblemaActivity
import br.paulo.tvlauncher.StorageActivity
import br.paulo.tvlauncher.settings.TelaMudancas
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.VigiaAtualizacao
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.family.UsoLocal
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.observer.LimpezaMedida
import br.paulo.tvlauncher.observer.Recursos
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.privilege.DebloatCatalog
import br.paulo.tvlauncher.privilege.FactoryBaseline
import br.paulo.tvlauncher.privilege.FactoryBaselineRules
import br.paulo.tvlauncher.privilege.ShellHealth
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.PEDIDO_RECURSOS
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.privilege.ShellProprio
import br.paulo.tvlauncher.privilege.VirarDono


/** Aba Sistema das Configurações. Saiu da ConfigLauncherActivity na refatoração de 21/11/2026. */

internal fun ConfigLauncherActivity.abaSistema(c: LinearLayout) {
    // Degrau 2 (UsoTv): Simples / Completo / Para quem cuida. OK troca; as abas técnicas aparecem ou somem na hora.
    // Título "Menu das Configurações" (Revisão 03/12/2026): só muda este menu; ao lado de "Para quem é esta TV?" (as
    // receitas, que mudam a tela e as funções) as duas linhas pareciam a mesma escolha.
    // O subtítulo diz o que a escolha ATUAL faz (item 595 do checklist, 03/12/2026: dizia sempre "Essencial esconde...").
    fun detalheUso(u: UsoTv) = getString(when (u) {
        UsoTv.SIMPLES -> R.string.uso_det
        UsoTv.COMPLETO -> R.string.uso_completo_det
        UsoTv.CUIDA -> R.string.uso_det_cuida
    })
    lateinit var linhaUso: LinhaCfg
    linhaUso = linha(getString(R.string.uso_titulo), detalheUso(UsoTv.atual(this)), valor = nomeUso(UsoTv.atual(this))) {
        val novo = UsoTv.proximo(UsoTv.atual(this))
        UsoTv.escolher(this, novo)
        linhaUso.valor(nomeUso(novo))
        linhaUso.detalhe(detalheUso(novo))
        mostrarAbasDoUso()
    }
    c.addView(linhaUso, lp())
    // Língua do app (24/11/2026, AppLanguage.kt): a da TV ou uma das 27; Android 13+.
    if (AppLanguage.supported()) {
        fun nomeLingua(tag: String) = if (tag.isEmpty()) getString(R.string.app_language_same_as_tv)
            else (AppLanguage.match(AppLanguage.options(this), tag)?.name
                ?: java.util.Locale.forLanguageTag(tag).let { it.getDisplayName(it) }.ifBlank { tag })
        c.addView(linha(getString(R.string.app_language_title), getString(R.string.app_language_detail),
            valor = nomeLingua(AppLanguage.current(this))) { escolherLingua() }, lp())
    }
    // Degrau 4: receitas prontas ("Para quem é esta TV?"), com Desfazer (ReceitasTv.kt).
    c.addView(linha(getString(R.string.rec_titulo), getString(R.string.rec_cfg_det), seta = true) {
        startActivity(Intent(this, ReceitasActivity::class.java))
    }, lp())
    // Placar de promessas (elevação 2.1): os 7 pilares com número medido nesta TV, alvo e data.
    c.addView(linha(getString(R.string.elv_placar_titulo), getString(R.string.elv_placar_det), seta = true) {
        startActivity(TvScreens.intent(this, TvScreens.SCOREBOARD))
    }, lp())
    // Diagnóstico de 1 botão (04/11/2026): o 1º da aba, para ser o OK mais rápido quando "o app parou".
    c.addView(linha(getString(R.string.cfg_diag), getString(R.string.cfg_diag_det), seta = true) {
        startActivity(Intent(this, DiagnosticoActivity::class.java))
    }, lp())
    // Degrau 3: "Nada sai da sua casa", o compromisso de privacidade em uma tela (o mesmo texto do site).
    c.addView(linha(getString(R.string.nsc_titulo), getString(R.string.nsc_det), seta = true) {
        CaixaTv(this).setTitle(getString(R.string.nsc_titulo)).setMessage(getString(R.string.nsc_texto))
            .setPositiveButton("OK", null).show()
    }, lp())
    // Degrau 3: relatar um problema pelo celular (QR com os dados técnicos, RelatarProblema.kt).
    c.addView(linha(getString(R.string.rel_titulo), getString(R.string.rel_linha_det), seta = true) {
        startActivity(Intent(this, RelatarProblemaActivity::class.java))
    }, lp())
    // O que a Sofy sabe, com Esquecer (Brainstorm item 28).
    c.addView(linha(getString(R.string.smem_titulo), getString(R.string.smem_linha_det), seta = true) {
        startActivity(TvScreens.intent(this, TvScreens.SOFY_MEMORY))
    }, lp())
    // Backup noturno cifrado (BackupNoturno.kt): as opções ficam numa tela própria; ao voltar, o resumo se atualiza.
    c.addView(linha(getString(R.string.bkn_titulo), BackupNoturno.resumo(this), seta = true) {
        reconstruirAoVoltar = true
        startActivity(TvScreens.intent(this, TvScreens.NIGHTLY_BACKUP))
    }, lp())

    // Pen drive e armazenamento (20/11/2026, StorageActivity): comum, misto ou memória da TV, e quais apps vão para ele.
    c.addView(linha(getString(R.string.st_titulo), getString(R.string.st_linha_det), seta = true) {
        startActivity(Intent(this, StorageActivity::class.java))
    }, lp())

    // Uso local das funções (ideia 67): o que é usado e o que ninguém abre. Fica só na TV.
    c.addView(linha(getString(R.string.l51_uso_titulo), getString(R.string.l51_uso_det), seta = true) {
        UsoLocal.mostrar(this)
    }, lp())

    // Atualização (Atualizador.kt): o launcher confere o GitHub a cada 6 h e instala sozinho com a tela apagada.
    // "Procurar" só confere; "Instalar a versão N" só aparece quando há um Release que ESTA TV aceita (mesma chave).
    secao(c, getString(R.string.cfg_sec_atualizacao))
    lateinit var linhaAtualiza: LinhaCfg
    lateinit var linhaInstalar: LinhaCfg
    fun mostrarInstalar() {
        val n = Atualizador.pendente(this)
        linhaInstalar.visibility = if (n == null) View.GONE else View.VISIBLE
        if (n != null) linhaInstalar.montarLinha(getString(R.string.cfg_instalar, n), getString(R.string.cfg_instalar_det))
    }
    linhaAtualiza = linha(getString(R.string.cfg_atualizar), getString(R.string.cfg_atualizar_det, versaoInstalada().toString(), Atualizador.estado(this).substringBefore(" · OK")), seta = true) {
        linhaAtualiza.detalhe(getString(R.string.cfg_procurando))
        Atualizador.verificar(this, instalar = false) { r -> runOnUiThread { if (!isDestroyed) { linhaAtualiza.detalhe(r); mostrarInstalar() } } }
    }
    linhaInstalar = linha(getString(R.string.cfg_instalar, 0L), getString(R.string.cfg_instalar_det), seta = true) {
        linhaInstalar.detalhe(getString(R.string.cfg_instalando))
        // Baixa e confere de novo antes de instalar (o arquivo da procura não fica guardado). Device Owner: sem pergunta.
        Atualizador.verificar(this, instalar = true) { r -> runOnUiThread { if (!isDestroyed) linhaInstalar.detalhe(r) } }
    }
    c.addView(linhaAtualiza, lp())
    c.addView(linhaInstalar, lp())
    mostrarInstalar()
    // Esta versão (14/11/2026, ideias 45 e 63): o que mudou e o roteiro de conferência com o controle.
    val novidades = Novidades.itens(this)
    if (novidades.isNotEmpty()) c.addView(linha(getString(R.string.ver_novidades),
        getString(R.string.ver_novidades_det, novidades.size, versaoInstalada().toString()), seta = true) { Novidades.mostrar(this) }, lp())
    // Elevação 2.11: as mudanças dos últimos 7 dias, com OK para desfazer cada uma (Desfazer.kt).
    c.addView(linha(getString(R.string.desf_tela), getString(R.string.desf_tela_det), seta = true) {
        TelaMudancas.abrir(this) { recarregarAba() }
    }, lp())
    // Devolver a tela inicial ao Google e voltar (HomeHandoverRules): o dono continua, só a fixa da HOME sai. Sem Google, sem botão.
    // Aqui na aba Sistema (caça de defeitos, 02/12/2026): é o caminho que o aviso antes de virar dono ensina (dono_desfazer,
    // "Configurações > Sistema") e o que o #1014 pediu; estava na Avançado, escondida nos usos Simples e Para quem cuida
    // (UsoTv.ABAS_TECNICAS).
    if (br.paulo.tvlauncher.home.Home.devolvida(this) || br.paulo.tvlauncher.home.Home.launcherxAtivo(this)) {
        lateinit var linhaHome: LinhaCfg
        val devolvida = br.paulo.tvlauncher.home.Home.devolvida(this)
        linhaHome = linha(getString(if (devolvida) R.string.home_retomar else R.string.home_devolver),
            getString(R.string.home_devolver_det), seta = true) {
            if (br.paulo.tvlauncher.home.Home.devolvida(this)) br.paulo.tvlauncher.home.Home.retomar(this)
            else br.paulo.tvlauncher.home.Home.devolver(this)
            ui.postDelayed({ if (!isDestroyed) recarregarAba() }, 500)
        }
        c.addView(linhaHome, lp())
    }
    // Elevação 19.7: TV nova em 2 min (esta TV recebe tudo de outra) e, depois, a fila dos apps que faltam.
    c.addView(linha(getString(R.string.mtv_titulo), getString(R.string.mtv_cfg_det), seta = true) {
        reconstruirAoVoltar = true
        startActivity(TvScreens.intent(this, TvScreens.RECEIVE_TV))
    }, lp())
    MudarDeTv.faltam(this).takeIf { it > 0 }?.let { n ->
        c.addView(linha(getString(R.string.mtv_fila_titulo), getString(R.string.mtv_fila_cfg_det, n), seta = true) {
            reconstruirAoVoltar = true
            startActivity(TvScreens.intent(this, TvScreens.APP_QUEUE))
        }, lp())
    }
    val idsRoteiro = ConferirTvActivity.ids(this)
    if (idsRoteiro.isNotEmpty()) c.addView(linha(getString(R.string.ver_conferir), getString(R.string.ver_conferir_det,
        RoteiroConferencia.conferidos(ConferirTvActivity.estado(this), idsRoteiro), idsRoteiro.size), seta = true) {
        reconstruirAoVoltar = true
        startActivity(Intent(this, ConferirTvActivity::class.java))
    }, lp())
    // Atualização vigiada (VigiaAtualizacao.kt): só aparece se uma versão caiu logo depois de instalar.
    VigiaAtualizacao.textoPausa(this)?.let { pausa ->
        lateinit var linhaSeguro: LinhaCfg
        linhaSeguro = linha(getString(R.string.cfg_vig_liberar), pausa, seta = true) {
            VigiaAtualizacao.liberar(this)
            linhaSeguro.visibility = View.GONE
        }
        c.addView(linhaSeguro, lp())
    }

    // Sobre: números úteis para saber se algo por trás dos panos está ok, sem precisar do logcat.
    secao(c, getString(R.string.cl_sobre))
    val versao = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { null }
    val cartao = cartao()
    c.addView(cartao, lp())
    cartao.addView(valor(getString(R.string.cfg_versao), "${versao ?: getString(R.string.cfg_desconhecida)} (${versaoInstalada()})"))
    cartao.addView(valor(getString(R.string.cfg_depuracao), if (Config.DEPURACAO_SEM_FIO_SEMPRE_LIGADA) getString(R.string.cfg_depuracao_on) else getString(R.string.cfg_depuracao_android)))
    // Fora da thread da tela (revisão 04/11): na 1ª vez isto GERA a chave RSA-2048 (segundos num ARMv7).
    val linhaChave = valor(getString(R.string.cfg_chave), getString(R.string.cfg_calculando))
    cartao.addView(linhaChave)
    trabalho.execute {
        val fp = try { ShellProprio.impressaoDigital(this) } catch (e: Exception) { getString(R.string.cfg_erro, br.paulo.tvlauncher.ErroClaro.texto(this, e)) }
        ui.post { if (!isDestroyed) (linhaChave.getChildAt(1) as? TextView)?.text = fp }
    }
    // Sobre a Sofaly (18/11/2026): logo, slogan e versão numa tela própria; e a logo ao ligar a TV (SplashRules).
    c.addView(linha(getString(R.string.brand_about), getString(R.string.brand_about_det), seta = true) {
        startActivity(Intent(this, AboutActivity::class.java))
    }, lp())
    lateinit var linhaAbertura: LinhaCfg
    linhaAbertura = linha(getString(R.string.brand_splash), getString(R.string.brand_splash_det), chave = SplashOverlay.enabled(this)) {
        val v = !SplashOverlay.enabled(this); SplashOverlay.setEnabled(this, v); linhaAbertura.ligado(v)
    }
    c.addView(linhaAbertura, lp())
    // Licenças (05/11/2026): o texto fica em assets/licencas.txt, o mesmo que o repositório mostra.
    c.addView(linha(getString(R.string.cfg_licencas), getString(R.string.cfg_licencas_det), seta = true) {
        startActivity(Intent(this, LicencasActivity::class.java))
    }, lp())
}

/** Ajuda (14/11/2026): um assunto do manual por linha; OK abre o texto inteiro (AjudaActivity), com ◀ ▶ entre eles. */
internal fun ConfigLauncherActivity.abaAjuda(c: LinearLayout) {
    Manual.topicos(BuildConfig.PLAY).forEachIndexed { i, id ->
        c.addView(linha(AjudaActivity.texto(this, id, Manual.Parte.TITULO), AjudaActivity.texto(this, id, Manual.Parte.RESUMO), seta = true) {
            startActivity(Intent(this, AjudaActivity::class.java).putExtra(AjudaActivity.EXTRA_TOPICO, i))
        }, lp())
    }
}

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
    if (indexando >= 0) linhasDaLimpeza(c, dadosDaLimpeza(this))
    else {
        val lugar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(lugar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val app = applicationContext
        Fundo.rodar("limpeza-aba") {
            val d = dadosDaLimpeza(app)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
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
        if (faltam.isNotEmpty()) requestPermissions(faltam, PEDIDO_RECURSOS)
    } else if (p is Intent) {
        // Algumas TVs não têm a tela de uso/sobreposição: cai nas Configurações gerais em vez de travar.
        reconstruirAoVoltar = true
        try { startActivity(p) } catch (e: Exception) {
            try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (_: Exception) { reconstruirAoVoltar = false }
        }
    }
}

/**
 * Virar Device Owner pela TV (VirarDono.kt). Primeiro descobre se há usuários extras (sairiam, com os dados deles) e
 * pede confirmação dizendo exatamente o que vai acontecer. Tudo fora da thread da tela.
 */
internal fun ConfigLauncherActivity.virarDono() = VirarDono.perguntar(this, ::aviso) { if (it.ok) recarregarAba() }

/**
 * Lista das línguas (AppLanguage.kt). 1ª opção = a da TV. Escolher a que já está marcada 3 vezes seguidas libera o
 * klingon (modo nerd): aparece "Qapla'!" e a lista volta com tlhIngan Hol no fim.
 */
internal fun ConfigLauncherActivity.escolherLingua() {
    val atual = AppLanguage.current(this)
    val opcoes = AppLanguage.options(this)
    val tags = listOf("") + opcoes.map { it.tag }
    val nomes: List<CharSequence> = listOf(getString(R.string.app_language_same_as_tv)) + opcoes.map { it.name }
    // Língua gravada fora da lista (adb, backup do Android, klingon ainda não liberado nesta TV): nenhuma marcada, e
    // escolher "A mesma da TV" troca de verdade em vez de contar para o segredo.
    val marcada = if (atual.isEmpty()) 0 else AppLanguage.match(opcoes, atual)?.let { o -> tags.indexOf(o.tag) } ?: -1
    Estilo.lista(this, getString(R.string.app_language_title), nomes, if (marcada >= 0) listOf(marcada) else emptyList()) { i ->
        if (i == marcada) {
            if (AppLanguage.countRepeat(this, pickedCurrent = true)) {
                aviso(getString(R.string.app_language_klingon_unlocked))
                escolherLingua()
            }
        } else {
            AppLanguage.countRepeat(this, pickedCurrent = false)
            AppLanguage.set(this, tags[i])   // o sistema recria esta tela já na língua nova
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
