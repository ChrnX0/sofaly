package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.explicaAcao
import br.paulo.tvlauncher.rotuloModo
import br.paulo.tvlauncher.tituloAcao
import android.content.Intent
import android.widget.LinearLayout
import br.paulo.tvlauncher.BloqueioCanaisActivity
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.ConfigLauncherActivity.Companion.PIN_VALE_MS
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.ConfirmacoesTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.Classificacao
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.family.PinCounter
import br.paulo.tvlauncher.family.PinFamilia
import br.paulo.tvlauncher.family.TentativasPin
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.player.IdadesTmdb
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.RegrasDono
import br.paulo.tvlauncher.privilege.RegrasEmprestimo
import br.paulo.tvlauncher.web.BrowserKids

/** Aba Controle parental das Configurações. Saiu da ConfigLauncherActivity na refatoração de 21/11/2026. */

internal fun ConfigLauncherActivity.abaParental(c: LinearLayout) {
    if (!PainelArmazem.temPin(this)) {
        // Aviso, não "rótulo: valor": o valor() espremia a explicação numa coluna estreita (foto do teste de telas, 27/11/2026).
        c.addView(info(getString(R.string.cl_precisa_pin), getString(R.string.cl_precisa_pin_det)), lp())
        c.addView(linha(getString(R.string.cl_definir_pin), getString(R.string.cl_definir_pin_det, PinSeguro.MIN_DIGITOS, PinSeguro.MAX_DIGITOS), seta = true) {
            definirNovoPin(null) { recarregarAba() }
        }, lp())
        extrasDaAba(c, ExtrasAbas.Aba.PARENTAL)
        return
    }
    val r = PlayerArmazem.parental(this)
    fun resumo(r: ControleParental.Regras) = when {
        r.vazio -> getString(R.string.cl_nenhum_canal)
        else -> getString(R.string.cl_resumo_bloqueio, r.canais.size, r.grupos.size)
    }
    lateinit var chave: LinhaCfg
    chave = linha(getString(R.string.cl_aba_parental), if (r.ligado) getString(R.string.cl_ligado_resumo, resumo(r)) else getString(R.string.cl_desligado_resumo, resumo(r)), chave = r.ligado) {
        pedirPinParental {
            val atual = PlayerArmazem.parental(this)
            val nova = atual.copy(ligado = !atual.ligado)
            if (PlayerArmazem.definirParental(this, nova)) {
                chave.ligado(nova.ligado)
                chave.detalhe(if (nova.ligado) getString(R.string.cl_ligado_resumo, resumo(nova)) else getString(R.string.cl_desligado_resumo, resumo(nova)))
            } else chave.detalhe(getString(R.string.cl_nao_gravei_tente))
        }
    }
    c.addView(chave, lp())
    // Canais e categorias só vêm das contas de TV (PlayPolicy.Power.LIVE_TV_LISTS): na Play a escolha abriria uma lista
    // sempre vazia que manda adicionar uma conta que lá não existe.
    val temCanais = PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY)
    // 14/12/2026 (Paulo): o celular é só facilitador; a linha abre a tela da TV, o painel faz o mesmo (linhaCelular).
    if (temCanais) c.addView(linhaCelular(getString(R.string.cl_escolher_bloqueados), getString(R.string.cl_escolher_bloqueados_det), DestinoPainel.BLOQUEIO_CANAIS) {
        pedirPinParental {
            reconstruirAoVoltar = true
            startActivity(Intent(this, BloqueioCanaisActivity::class.java))
        }
    }, lp())
    if (temCanais && !r.vazio) {
        c.addView(linha(getString(R.string.cl_liberar_todos), getString(R.string.cl_liberar_todos_det), seta = true) {
            pedirPinParental {
                CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(getString(R.string.cl_liberar_todos_q))
                    .setMessage(getString(R.string.cl_liberar_todos_msg))
                    .setPositiveButton(getString(R.string.cl_liberar)) { _, _ ->
                        // copy: o modo infantil e as categorias infantis ficam como estão
                        if (PlayerArmazem.definirParental(this, PlayerArmazem.parental(this).copy(canais = emptySet(), grupos = emptySet()))) recarregarAba()
                        else aviso(getString(R.string.cl_nao_gravei_tente))   // como as outras linhas desta aba
                    }
                    .setNegativeButton(getString(R.string.cl_cancelar), null)
                    .show()
            }
        }, lp())
    }
    // Modo infantil (10/11/2026): só as categorias marcadas como infantis aparecem na TV ao vivo, Filmes e Séries.
    // Ligar e desligar pedem o PIN; o resto, com o modo ligado, só aparece com o PIN no player (como os bloqueados).
    lateinit var chaveInf: LinhaCfg
    fun detalheInf(r: ControleParental.Regras) = getString(if (r.infantil) R.string.cfg_infantil_ligado else R.string.cfg_infantil_desligado, r.infantis.size)
    chaveInf = linha(getString(R.string.cfg_infantil), detalheInf(r), chave = r.infantil) {
        pedirPinParental {
            val atual = PlayerArmazem.parental(this)
            val nova = atual.copy(infantil = !atual.infantil)
            if (PlayerArmazem.definirParental(this, nova)) { chaveInf.ligado(nova.infantil); chaveInf.detalhe(detalheInf(nova)) }
            else chaveInf.detalhe(getString(R.string.cl_nao_gravei_tente))
        }
    }
    c.addView(chaveInf, lp())
    if (temCanais) c.addView(linhaCelular(getString(R.string.cfg_infantil_escolher), getString(R.string.cfg_infantil_escolher_det), DestinoPainel.BLOQUEIO_CANAIS) {
        pedirPinParental {
            reconstruirAoVoltar = true
            startActivity(Intent(this, BloqueioCanaisActivity::class.java).putExtra(BloqueioCanaisActivity.EXTRA_INFANTIS, true))
        }
    }, lp())
    // Ideia 91: idade máxima no modo infantil. Escolher pede o PIN. O texto conta de onde vem a idade (ageDetail).
    fun nomeIdade(i: Int) = when (i) { Classificacao.DESLIGADA -> getString(R.string.idade_so_categorias); 0 -> getString(R.string.idade_livre); else -> getString(R.string.idade_anos, i) }
    lateinit var linhaIdade: LinhaCfg
    linhaIdade = linha(getString(R.string.idade_titulo), getString(ageDetail(IdadesTmdb.ratingSource())), valor = nomeIdade(r.idadeMax)) {
        pedirPinParental {
            val atual = PlayerArmazem.parental(this)
            Estilo.lista(this, getString(R.string.idade_titulo), Classificacao.OPCOES.map { nomeIdade(it) },
                listOf(Classificacao.OPCOES.indexOf(atual.idadeMax))) { i ->
                val nova = PlayerArmazem.parental(this).copy(idadeMax = Classificacao.OPCOES[i])
                if (PlayerArmazem.definirParental(this, nova)) linhaIdade.valor(nomeIdade(nova.idadeMax))
                else linhaIdade.detalhe(getString(R.string.cl_nao_gravei_tente))
            }
        }
    }
    c.addView(linhaIdade, lp())
    // Sites liberados no navegador do modo infantil (caça 03/12/2026): o navegador só sabia liberar (PIN na hora); aqui os
    // pais veem a lista e tiram o que liberaram por engano. Abrir pede o PIN, como as outras mudanças do controle.
    c.addView(linha(getString(R.string.browser_kids_sites), getString(R.string.browser_kids_sites_det),
        valor = PlayerArmazem.kidsSites(this).size.toString(), seta = true) {
        pedirPinParental { kidsSitesList() }
    }, lp())
    // PIN das crianças (ideia 34): destrava na frente da criança sem entregar o PIN que administra a TV.
    c.addView(linha(getString(R.string.fam_pin), getString(R.string.fam_pin_det),
        valor = getString(if (PainelArmazem.temPinFamilia(this)) R.string.cl_definido else R.string.cl_nao_definido)) {
        pedirPinParental(getString(R.string.cl_pin_painel)) { pinFamilia() }
    }, lp())
    extrasDaAba(c, ExtrasAbas.Aba.PARENTAL)
    secao(c, getString(R.string.cl_como_funciona))
    c.addView(cartao().apply {
        addView(valor(getString(R.string.cl_cf_bloqueado), getString(R.string.cl_cf_bloqueado_det)))
        addView(valor(getString(R.string.cl_cf_assistir), getString(R.string.cl_cf_assistir_det)))
        addView(valor(getString(R.string.cl_cf_tranca), getString(R.string.cl_cf_tranca_det)))
        addView(valor(getString(R.string.cl_cf_pin), getString(R.string.cl_cf_pin_det)))
    }, lp())
}

/**
 * A lista dos sites liberados no navegador do modo infantil; escolher um pergunta e tira da lista. Quem chama já conferiu
 * o PIN dos pais. Lê e grava o arquivo do player (PlayerArmazem.kidsSites): o navegador aberto relê quando ele muda.
 */
internal fun ConfigLauncherActivity.kidsSitesList() {
    val sites = PlayerArmazem.kidsSites(this).sorted()
    if (sites.isEmpty()) { aviso(getString(R.string.browser_kids_sites_empty)); return }
    Estilo.lista(this, getString(R.string.browser_kids_sites), sites) { i ->
        val site = sites[i]
        CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.browser_kids_remove_q, site))
            .setPositiveButton(getString(R.string.browser_kids_remove)) { _, _ ->
                val ok = PlayerArmazem.setKidsSites(this, BrowserKids.remove(PlayerArmazem.kidsSites(this), site))
                if (!ok) aviso(getString(R.string.cl_nao_gravei_tente))
                recarregarAba()
                if (ok && PlayerArmazem.kidsSites(this).isNotEmpty()) kidsSitesList()
            }
            .setNegativeButton(getString(R.string.cl_cancelar), null)
            .show()
    }
}

/** Definir, trocar ou apagar o PIN das crianças (ideia 34). Quem chama já conferiu o PIN do painel. */
internal fun ConfigLauncherActivity.pinFamilia() {
    val definir = {
        pedirPin(getString(R.string.cl_novo_pin, PinSeguro.MIN_DIGITOS, PinSeguro.MAX_DIGITOS)) { pin ->
            pedirPin(getString(R.string.cl_pin_de_novo)) { pin2 ->
                if (pin2 != pin) { aviso(getString(R.string.cl_pin_nao_bateu)); return@pedirPin }
                aviso(getString(R.string.cl_gravando))
                leitura.execute {
                    // Igual ao do painel não vale (PinFamilia.conferirNovo). PBKDF2: fora da thread da tela.
                    val r = PinFamilia.conferirNovo(pin, PinSeguro.valido(pin) && PainelArmazem.conferirPin(this, pin))
                    if (r == PinFamilia.Novo.OK) PainelArmazem.definirPinFamilia(this, pin)
                    ui.post {
                        if (isDestroyed) return@post
                        aviso(when (r) {
                            PinFamilia.Novo.OK -> getString(R.string.fam_pin_ok)
                            PinFamilia.Novo.IGUAL_AO_PAINEL -> getString(R.string.fam_pin_igual)
                            PinFamilia.Novo.INVALIDO -> getString(R.string.cl_pin_invalido, PinSeguro.MIN_DIGITOS, PinSeguro.MAX_DIGITOS)
                        })
                        recarregarAba()
                    }
                }
            }
        }
    }
    if (!PainelArmazem.temPinFamilia(this)) { definir(); return }
    Estilo.lista(this, getString(R.string.fam_pin), listOf(getString(R.string.fam_trocar), getString(R.string.fam_apagar))) { i ->
        if (i == 0) definir()
        else leitura.execute { PainelArmazem.apagarPinFamilia(this); ui.post { if (!isDestroyed) { aviso(getString(R.string.fam_apagado)); recarregarAba() } } }
    }
}

/**
 * PIN em TODA vez (08/12/2026, delegar poderes do Device Owner): não usa os 2 min de [pinValidoAte] e, sem PIN cadastrado,
 * obriga a criar um antes (definirNovoPin liga o painel junto, como em Configurações). Só segue com [acao] depois de acertar.
 */
internal fun ConfigLauncherActivity.pedirPinSempre(titulo: String, acao: () -> Unit) {
    if (!PainelArmazem.temPin(this)) { definirNovoPin(null) { pinValidoAte = 0L; acao() }; return }
    pinValidoAte = 0L
    pedirPinParental(titulo) { pinValidoAte = 0L; acao() }
}

/** Ação que exige o PIN quando o controle parental está valendo (ex.: apagar ou cadastrar conta). */
internal fun ConfigLauncherActivity.exigirPinSeParental(acao: () -> Unit) {
    // O parental.json é lido fora da thread da tela (DiscoNasTelasTest, 04/12/2026). Erro de leitura = pede o PIN.
    Fundo.rodar("config-parental") {
        val ativo = runCatching { PlayerArmazem.parental(this).ativo }.getOrDefault(true)
        runOnUiThread { if (!isDestroyed) { if (ativo) pedirPinParental(acao = acao) else acao() } }
    }
}

/**
 * Pede o PIN do painel e roda [acao] se acertar. Acertou: vale 2 min nesta tela (não pede a cada OK). Do 5º erro
 * em diante, espera crescente (TentativasPin), guardada mesmo saindo da tela. A conferência (PBKDF2) roda fora da thread da tela.
 */
internal fun ConfigLauncherActivity.pedirPinParental(titulo: String = getString(R.string.cl_pin_parental), acao: () -> Unit) {
    if (!PainelArmazem.temPin(this)) { acao(); return }
    if (System.currentTimeMillis() < pinValidoAte) { acao(); return }
    val espera = PinCounter.waitMs(this, br.paulo.tvlauncher.Prefs.CONFIG_PIN)
    if (espera > 0) { aviso(getString(R.string.player_pin_espere, TentativasPin.minutos(espera))); return }
    pedirPin(titulo) { pin ->
        leitura.execute {
            val pinCerto = PainelArmazem.conferirPin(this, pin)
            // Só o PIN dos pais vale aqui. Grava antes de voltar à tela: sair logo depois de errar não apaga o erro.
            // null = a espera começou depois que a caixa abriu: nenhum PIN vale (nem o certo), e o aviso diz quanto falta.
            val certo = PinCounter.checked(this, br.paulo.tvlauncher.Prefs.CONFIG_PIN, parents = pinCerto, family = false) != null && pinCerto
            ui.post {
                if (isDestroyed) return@post
                if (certo) { pinValidoAte = System.currentTimeMillis() + PIN_VALE_MS; acao() }
                else {
                    val falta = PinCounter.waitMs(this, br.paulo.tvlauncher.Prefs.CONFIG_PIN)
                    aviso(if (falta > 0) getString(R.string.player_pin_espere, TentativasPin.minutos(falta)) else getString(R.string.player_pin_errado))
                }
            }
        }
    }
}

/**
 * Confirmações (Confirmacoes.kt / ConfirmacoesTv.kt, 09/11/2026): o que pergunta na TV antes de agir. "Liberar tudo" é
 * para quem usa de longe; quem não sabe que isto existe fica com os padrões protegidos. Liberar mais pede o PIN;
 * ficar mais seguro, não.
 */
internal fun ConfigLauncherActivity.confirmacoes(c: LinearLayout) {
    secao(c, getString(R.string.cl_sec_confirmacoes))
    val r = ConfirmacoesTv.regras(this)
    fun mudar(novas: Confirmacoes.Regras) {
        val gravar = { ConfirmacoesTv.definir(this, novas); recarregarAba() }
        if (Confirmacoes.pedePin(ConfirmacoesTv.regras(this), novas)) pedirPinParental(getString(R.string.cl_pin_liberar), gravar) else gravar()
    }
    c.addView(linha(getString(R.string.cl_liberar_tudo),
        getString(R.string.cl_liberar_tudo_det),
        chave = r.liberarTudo) { mudar(r.copy(liberarTudo = !r.liberarTudo)) }, lp())
    for (a in Confirmacoes.Acao.entries) {
        val atual = Confirmacoes.modo(r, a)
        c.addView(linha(tituloAcao(a), explicaAcao(a), valor = if (r.liberarTudo) getString(R.string.cl_liberado) else rotuloModo(atual)) {
            if (r.liberarTudo) aviso(getString(R.string.cl_desligue_liberar))
            else mudar(r.copy(modos = r.modos + (a to Confirmacoes.proximo(a, atual))))
        }, lp())
    }
    c.addView(info(getString(R.string.cl_perguntar_tv), getString(R.string.cl_perguntar_tv_det)), lp())
}

/**
 * Emprestar o shell a outros apps (15/11/2026, "poder máximo"; ver ShizukuEmbutido). Desligado de fábrica. Ligar pede
 * o PIN (liberar mais); desligar não. Cada app ainda pede na TV, com PIN, na primeira vez.
 */
internal fun ConfigLauncherActivity.emprestimoShell(c: LinearLayout) {
    // Play completa (07/12/2026): delegar escopos do Device Owner a um app, pelo mecanismo oficial (DelegacaoDono), depois do
    // PIN. Fica de fora do LEND_POWERS (servidor Dhizuku embutido) logo abaixo.
    if (PlayPolicy.allowed(PlayPolicy.Power.DELEGATE_OWNER_SCOPES, BuildConfig.PLAY)) {
        c.addView(linha(getString(R.string.dd_titulo), getString(R.string.dd_titulo_det)) {
            pedirPinSempre(getString(R.string.cl_pin_liberar)) {
                startActivity(Intent(this, br.paulo.tvlauncher.AppsEscolhaActivity::class.java)
                    .putExtra(br.paulo.tvlauncher.AppsEscolhaActivity.EXTRA_MODO, br.paulo.tvlauncher.AppsEscolhaActivity.MODO_DELEGAR)
                    .putExtra(br.paulo.tvlauncher.AppsEscolhaActivity.EXTRA_PIN_ATE, android.os.SystemClock.elapsedRealtime() + br.paulo.tvlauncher.AppsEscolhaActivity.PIN_DELEGAR_MS))
            }
        }, lp())
    }
    // Play completa (07/12/2026): ligar o app Shizuku OFICIAL pelo nosso shell, depois do PIN (OfficialShizuku). Quem
    // autoriza cada app é o Shizuku; aqui só se dá a partida. Fica de fora do LEND_POWERS logo abaixo.
    if (PlayPolicy.allowed(PlayPolicy.Power.OFFICIAL_SHIZUKU_START, BuildConfig.PLAY)) {
        c.addView(linha(getString(R.string.osh_titulo), getString(R.string.osh_titulo_det)) {
            pedirPinParental(getString(R.string.cl_pin_liberar)) {
                val app = applicationContext
                Fundo.rodar("shizuku-oficial") {
                    val r = br.paulo.tvlauncher.privilege.OfficialShizuku.iniciar(app)
                    runOnUiThread {
                        if (!isDestroyed) android.widget.Toast.makeText(this, getString(when (r) {
                            br.paulo.tvlauncher.privilege.OfficialShizuku.Resultado.SEM_APP -> R.string.osh_sem_app
                            br.paulo.tvlauncher.privilege.OfficialShizuku.Resultado.SEM_SCRIPT -> R.string.osh_sem_script
                            br.paulo.tvlauncher.privilege.OfficialShizuku.Resultado.SEM_SHELL -> R.string.osh_sem_shell
                            br.paulo.tvlauncher.privilege.OfficialShizuku.Resultado.INICIADO -> R.string.osh_iniciado
                            br.paulo.tvlauncher.privilege.OfficialShizuku.Resultado.ANDROID_ANTIGO -> R.string.osh_android_antigo
                        }), android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, lp())
    }
    // Versão da Play enxuta (PlayPolicy.Power.LEND_POWERS): emprestar o shell e o dono não existe lá; sem as linhas, a
    // tela não oferece (nem vende como plano pago) o que os servidores parados nunca vão fazer.
    if (!PlayPolicy.allowed(PlayPolicy.Power.LEND_POWERS, BuildConfig.PLAY)) return
    secao(c, getString(R.string.emp_secao))
    val modo = SettingsHost.shellLendingMode(this)
    val rotulo = when (modo) {
        RegrasEmprestimo.Modo.DESLIGADO -> getString(R.string.emp_modo_desligado)
        RegrasEmprestimo.Modo.SOB_DEMANDA -> getString(R.string.emp_modo_sob_demanda)
        RegrasEmprestimo.Modo.SEMPRE -> getString(R.string.emp_modo_sempre)
    }
    c.addView(linha(getString(R.string.emp_titulo), getString(R.string.emp_titulo_det), valor = rotulo) {
        val proximo = RegrasEmprestimo.Modo.values()[(modo.ordinal + 1) % RegrasEmprestimo.Modo.values().size]
        val gravar = { SettingsHost.setShellLendingMode(this, proximo); recarregarAba() }
        if (modo == RegrasEmprestimo.Modo.DESLIGADO) pedirPinParental(getString(R.string.cl_pin_liberar), gravar) else gravar()
    }, lp())
    when (SettingsHost.shellLendingStopped(this)) {
        RegrasEmprestimo.Parado.SHIZUKU_OFICIAL -> c.addView(info(getString(R.string.emp_titulo), getString(R.string.emp_oficial)), lp())
        RegrasEmprestimo.Parado.PLANO -> c.addView(info(getString(R.string.emp_titulo), getString(R.string.emp_plano)), lp())
        else -> {}
    }
    // Quem usa, app por app (LendingOnTv.kt, 21/12/2026; antes só no painel).
    if (modo != RegrasEmprestimo.Modo.DESLIGADO) c.addView(linha(getString(R.string.tvp_shizuku), "", seta = true) { appsDoShellNaTv() }, lp())
    // Device Owner emprestado (Dhizuku, DonoEmprestado.kt). Ligar pede o PIN; desligar vale na hora para todos os apps.
    val donoLigado = SettingsHost.ownerLendingOn(this)
    c.addView(linha(getString(R.string.emd_titulo), getString(R.string.emd_titulo_det),
        valor = getString(if (donoLigado) R.string.emd_ligado else R.string.emp_modo_desligado)) {
        val gravar = { SettingsHost.setOwnerLending(this, !donoLigado); recarregarAba() }
        if (!donoLigado) pedirPinParental(getString(R.string.cl_pin_liberar), gravar) else gravar()
    }, lp())
    if (donoLigado) when (SettingsHost.ownerLendingStopped(this)) {
        RegrasDono.Parado.SEM_DONO -> c.addView(info(getString(R.string.emd_titulo), getString(R.string.emd_sem_dono)), lp())
        RegrasDono.Parado.PLANO -> c.addView(info(getString(R.string.emd_titulo), getString(R.string.emp_plano)), lp())
        else -> {}
    }
    if (donoLigado) c.addView(linha(getString(R.string.tvp_dhizuku), "", seta = true) { appsDoDonoNaTv() }, lp())
}

/**
 * O texto da linha "Idade máxima" para a fonte que classifica de verdade (caça 03/12/2026): sem o contrato do TMDB a
 * idade é a classificação americana do Trakt; sem chave nenhuma, nada é classificado e só as categorias infantis valem.
 */
fun ageDetail(source: IdadesTmdb.RatingSource): Int = when (source) {
    IdadesTmdb.RatingSource.TMDB -> R.string.idade_det
    IdadesTmdb.RatingSource.TRAKT -> R.string.idade_det_trakt
    IdadesTmdb.RatingSource.NONE -> R.string.idade_det_sem_fonte
}
