package br.paulo.tvlauncher.settings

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
import br.paulo.tvlauncher.DiagnosticoActivity
import br.paulo.tvlauncher.Estilo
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
