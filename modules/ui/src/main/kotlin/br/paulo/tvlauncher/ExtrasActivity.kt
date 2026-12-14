package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.NoiteCasa
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NightVolume
import br.paulo.tvlauncher.observer.SofyHabitsTv
import br.paulo.tvlauncher.family.KidsBreak
import br.paulo.tvlauncher.family.KidsBreakTv
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.family.TempoTela
import br.paulo.tvlauncher.family.TempoTelaTv
import br.paulo.tvlauncher.network.AcordarPc
import br.paulo.tvlauncher.network.ConsumoRedeTv
import br.paulo.tvlauncher.network.DiarioDns
import br.paulo.tvlauncher.observer.Caches
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.privilege.ExtrasDO
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.FiltroNoturno
import br.paulo.tvlauncher.listen.TocandoAgoraTv

/**
 * Ajustes finos e ferramentas das ideias de 10/11/2026 ([Extras]). As chaves liga/desliga foram para as abas das
 * Configurações em 14/11/2026 (ideia 46, [ExtrasAbas]).
 *
 * Linhas de número (início e fim do filtro noturno, força): OK avança, ◀ ▶ ajustam para trás e para a frente.
 * Abre pelo adb (`--es o extras`, ver ComandosExtras, no :privilege) e, depois da costura final, por uma entrada nas Configurações.
 */
class ExtrasActivity : Activity() {
    companion object {
        /** Título da linha que recebe o foco ao abrir (vem da busca dos ajustes). */
        const val EXTRA_FOCO = "foco"
        /** Linhas do Extras que a busca dos ajustes acha (ConfigAdvancedTab as põe no índice; #38 do teste 100%). */
        val LINHAS_DA_BUSCA = listOf(R.string.pb_filtro, R.string.dormir_titulo, R.string.dormir_teto, R.string.noite_teto_casa, R.string.tela_titulo, R.string.kids_break_title,
            R.string.extras_caches, R.string.extras_consumo, R.string.extras_tocando, R.string.tec_titulo, R.string.extras_teclas,
            R.string.extras_calibracao, R.string.casa_titulo, R.string.extras_acordar_pc, R.string.extras_diario_ver,
            R.string.extras_diario_apagar, R.string.ver_conferir, R.string.cfg_licencas, R.string.elv_placar_titulo,
            R.string.cfg_diag, R.string.rel_titulo, R.string.rec_titulo, R.string.brand_about)
    }
    private lateinit var coluna: LinearLayout
    private lateinit var tela: ColumnsScreen

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        // Molde das telas de ajuste em três colunas (Paulo, 26/11/2026): seções à esquerda, ajustes com o valor à
        // direita no meio e, à direita, o que o ajuste faz agora. Antes: uma coluna só esticada nos 960 dp.
        tela = ColumnsScreen(this, getString(R.string.extras_titulo))
        montar()
        setContentView(tela.root)
        atualizarTextos()
        // Vindo da busca: foco (e rolagem) na linha procurada; seção (ex.: "Hora de dormir") = a 1ª linha dela.
        val foco = intent?.getStringExtra(EXTRA_FOCO)
        tela.start(foco?.let { f -> linhas.firstOrNull { it.rotulo().startsWith(f) }?.view ?: tela.firstRowOf(f) })
    }

    override fun onResume() { super.onResume(); atualizarTextos() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!tela.back()) @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Linha dos ajustes: a linha, o rótulo e o valor à direita, e de onde vem o texto de cada um. */
    private class Linha(val view: android.view.View, val label: TextView, val value: TextView, val rotulo: () -> String, val valor: () -> String?)
    private val linhas = mutableListOf<Linha>()

    private fun montar() {
        // As chaves liga/desliga moraram aqui até 14/11/2026; agora cada uma está na aba dela das Configurações (ideia 46,
        // ExtrasAbas). Aqui ficam os ajustes finos e as ferramentas.
        // Agrupado em seções (crítica de design 19/11/2026): antes eram 20 linhas iguais com "Hora de dormir:" repetido.
        // Noite da casa (Brainstorm 26/11, item 12): o horário que o Não perturbe e o filtro seguem por padrão.
        secao(R.string.noite_casa_titulo) { infoNoite() }
        numero(R.string.noite_casa_inicio, NoiteCasa.CHAVE_INICIO, { NoiteCasa.PADRAO_INICIO }, 30, 0, 24 * 60 - 30, hora = true)
        numero(R.string.noite_casa_fim, NoiteCasa.CHAVE_FIM, { NoiteCasa.PADRAO_FIM }, 30, 0, 24 * 60 - 30, hora = true)
        secao(R.string.pb_filtro) { infoFiltro() }
        // Horário do filtro: igual ao da noite = segue a noite (apaga o ajuste próprio).
        numero(R.string.extras_filtro_inicio, FiltroNoturno.CHAVE_INICIO, { NoiteCasa.inicio(this) }, 30, 0, 24 * 60 - 30, hora = true, segueNoite = true)
        numero(R.string.extras_filtro_fim, FiltroNoturno.CHAVE_FIM, { NoiteCasa.fim(this) }, 30, 0, 24 * 60 - 30, hora = true, segueNoite = true)
        numero(R.string.extras_filtro_forca, FiltroNoturno.CHAVE_FORCA, { FiltroNoturno.PADRAO_FORCA }, 5, 5, 100, hora = false)
        secao(R.string.dormir_titulo) { infoDormir() }
        // Hora de dormir por dia: a linha "dia" escolhe o que as duas de baixo editam (todos = o padrão; um dia = só ele).
        linhaDormir({ getString(R.string.dormir_dia) }, { textoDia() }, 1, protegida = false) { delta ->
            diaSel = Math.floorMod(diaSel + 1 + delta, 8) - 1   // -1 (todos), 0 (dom) .. 6 (sáb)
        }
        linhaDormir({ getString(R.string.dormir_inicio) }, { TimeText.minuteOfDay(janelaSel().inicio) }, 30) { d -> mudarJanela(d, 0) }
        linhaDormir({ getString(R.string.dormir_fim) }, { TimeText.minuteOfDay(janelaSel().fim) }, 30) { d -> mudarJanela(0, d) }
        linhaDormir({ getString(R.string.dormir_voltar_padrao) }, { null }, 0) { _ ->
            if (diaSel >= 0) HoraDormirTv.definirDias(this, HoraDormirTv.dias(this).toMutableList().also { it[diaSel] = null })
            // Com "todos" já é o padrão: diz isso em vez de não fazer nada (TodoBotaoFazAlgoTest, 25/11/2026).
            else aviso(getString(R.string.dormir_dia) + ": " + textoDia())
        }
        linhaDormir({ getString(R.string.dormir_teto) }, { "${Extras.numero(this, HoraDormir.CHAVE_TETO, HoraDormir.PADRAO_TETO)}%" }, 5) { d ->
            val v = Math.floorMod(Extras.numero(this, HoraDormir.CHAVE_TETO, HoraDormir.PADRAO_TETO) + d, 105)   // 0..100, dá a volta
            Extras.definirNumero(this, HoraDormir.CHAVE_TETO, v)
        }
        // Teto da noite para a casa toda (na Noite da casa, NightVolume no :core): antes só ligava aceitando a sugestão da Sofy.
        linhaDormir({ getString(R.string.noite_teto_casa) + " (" + SofyHabitsTv.nightRange(this) + ")" }, {
            Extras.numero(this, SofyHabitsTv.KEY_NIGHT_CEILING, 0).let { if (it > 0) "$it%" else getString(R.string.al_desligado) }
        }, 1) { d ->
            SofyHabitsTv.setCeilingByHand(this, NightVolume.proximo(Extras.numero(this, SofyHabitsTv.KEY_NIGHT_CEILING, 0), d))
        }
        secao(R.string.tela_titulo) { infoTela() }
        // Tempo de tela por dia (ideia 33): a cota (OK = +30 min; ← →) e "mais 30 min hoje". Mudar pede o PIN com a chave ligada.
        linhaTela({ getString(R.string.col_screen_daily) }, { TempoTela.texto(TempoTelaTv.cota(this) * 60_000L, getString(R.string.tela_h), getString(R.string.tela_min)) }) { d ->
            TempoTelaTv.definirCota(this, TempoTela.proximaCota(TempoTelaTv.cota(this), d * TempoTela.PASSO_COTA))
        }
        linhaTela({ getString(R.string.tela_mais, TempoTela.EXTRA_MIN) }, { null }, setas = false) { _ ->
            TempoTelaTv.darMais(this); aviso(getString(R.string.tela_mais_ok, TempoTela.EXTRA_MIN))
        }
        // Pausa no modo infantil (KidsBreak, 01/12/2026): usar X min (0 = desligada), descansar Y; e pular a de agora.
        secao(R.string.kids_break_title) { infoPausa() }
        linhaPausa({ getString(R.string.kids_break_watch) }, {
            KidsBreakTv.usoMin(this).let { if (it == 0) getString(R.string.al_desligado) else getString(R.string.kids_break_min, it) }
        }) { d -> KidsBreakTv.mudarUso(this, d) }
        linhaPausa({ getString(R.string.kids_break_rest) }, { getString(R.string.kids_break_min, KidsBreakTv.descansoMin(this)) }) { d ->
            KidsBreakTv.mudarDescanso(this, d)
        }
        linha({ getString(R.string.kids_break_skip) }) {
            if (!KidsBreak.descansando(KidsBreakTv.estado(this))) aviso(getString(R.string.kids_break_none))
            else KidsBreakTv.pular(this) { atualizarTextos() }
        }
        secao(R.string.cfg2_sec_ferramentas)
        // Vindas do 1º nível de Sistema (11/12/2026, vieses fase 2, proposta Forte), no alto da seção: são as que alguém
        // procura quando algo dá errado (diagnóstico, relato) ou quer saber da TV (receitas, sobre).
        linha({ getString(R.string.cfg_diag) }) { startActivity(Intent(this, DiagnosticoActivity::class.java)) }
        linha({ getString(R.string.rel_titulo) }) { startActivity(Intent(this, RelatarProblemaActivity::class.java)) }
        linha({ getString(R.string.rec_titulo) }) { startActivity(Intent(this, ReceitasActivity::class.java)) }
        linha({ getString(R.string.brand_about) }) { startActivity(Intent(this, AboutActivity::class.java)) }
        linha({ getString(R.string.extras_caches) }, { getString(R.string.extras_livre, Caches.livreTexto()) }) {
            emSegundoPlano { Caches.limpar(it).textoTv(it) }
        }
        linha({ getString(R.string.extras_consumo) }) { emSegundoPlano(dialogo = R.string.extras_consumo) { ConsumoRedeTv.texto(it, 7) } }   // o rótulo diz "7 dias": antes media 1
        linha({ getString(R.string.extras_tocando) }) { emSegundoPlano(dialogo = R.string.extras_tocando) { TocandoAgoraTv.texto(it) } }
        linha({ getString(R.string.tec_titulo) }) { startActivity(Intent(this, TeclasActivity::class.java)) }   // ideia 6
        linha({ getString(R.string.extras_teclas) }) { startActivity(Intent(this, TesteTeclasActivity::class.java)) }
        linha({ getString(R.string.extras_calibracao) }) { startActivity(Intent(this, CalibracaoActivity::class.java)) }
        linha({ getString(R.string.casa_titulo) }) { startActivity(Intent(this, CasaActivity::class.java)) }
        linha({ getString(R.string.extras_acordar_pc) }, { AcordarPc.macGuardado(this).ifEmpty { null } }) {
            acordarPc()
        }
        // Sem dono o diário nunca enche (DiarioDns.ajustar só roda com ele): a linha diz o porquê (caça 03/12/2026).
        linha({ getString(R.string.extras_diario_ver) }, { if (!TvOwner.isOwner(this)) getString(R.string.cl_vpn_precisa_dono) else DiarioDns.erro(this).ifEmpty { null } }) {
            verDiario()
        }
        linha({ getString(R.string.extras_diario_apagar) }) {
            Fundo.rodar { DiarioDns.apagarTudo(applicationContext) }
            aviso(getString(R.string.extras_diario_apagado))
        }
        // Vindas do 1º nível de Sistema (11/12/2026, vieses fase 2): quem procura acha aqui; Licenças também em "Sobre".
        if (ConferirTvActivity.ids(this).isNotEmpty()) linha({ getString(R.string.ver_conferir) }, {
            val ids = ConferirTvActivity.ids(this)
            getString(R.string.ver_conferir_det, br.paulo.tvlauncher.settings.RoteiroConferencia.conferidos(ConferirTvActivity.estado(this), ids), ids.size)
        }) { startActivity(Intent(this, ConferirTvActivity::class.java)) }
        linha({ getString(R.string.cfg_licencas) }) { startActivity(Intent(this, LicencasActivity::class.java)) }
        // Placar de promessas (elevação 2.1) também saiu do 1º nível de Sistema (11/12/2026, vieses fase 2).
        linha({ getString(R.string.elv_placar_titulo) }, { getString(R.string.elv_placar_det) }) {
            startActivity(TvScreens.intent(this, TvScreens.SCOREBOARD))
        }
        // OK confere de novo e diz o resultado (25/11/2026, TodoBotaoFazAlgoTest: a linha focava e o OK não fazia nada).
        // Sem dono não dá para saber se há atualização nem segurá-la para a madrugada: "nenhuma pendente" enganava
        // (caça 03/12/2026). A linha mostra a janela e que ela precisa do dono.
        linha({ otaSemDono()?.first ?: if (ExtrasDO.atualizacaoPendente(this) != null) getString(R.string.extras_ota_pendente) else getString(R.string.extras_ota_nenhuma) },
            { otaSemDono()?.second }) {
            aviso(otaSemDono()?.second ?: if (ExtrasDO.atualizacaoPendente(this) != null) getString(R.string.extras_ota_pendente) else getString(R.string.extras_ota_nenhuma))
        }
        // Vieses fase 2, proposta Forte (11/12/2026): nas Configurações estas linhas levam ao celular (QR no cartão do
        // painel); a tela da TV continua aqui, para quem não usa o painel ou prefere o controle. O rótulo diz isso
        // ("Direto na TV"): com "Pelo celular" a seção prometia o celular e as linhas abriam a TV (revisão de textos 11/12).
        secao(R.string.extras_sec_direto_tv)
        linha({ getString(R.string.bkn_titulo) }) { startActivity(TvScreens.intent(this, TvScreens.NIGHTLY_BACKUP)) }
        linha({ getString(R.string.cuidar_titulo) }) { startActivity(TvScreens.intent(this, TvScreens.CARE_FROM_AFAR)) }
        linha({ getString(R.string.famc_titulo) }) {
            // Como na linha das Configurações: link de fora de casa é Pro (quem já ligou entra para desligar) e o PIN dos pais vem antes.
            if (!br.paulo.tvlauncher.family.FamiliaConectada.ligado(this) &&
                !br.paulo.tvlauncher.settings.PlanosTv.pedir(this, br.paulo.tvlauncher.settings.Planos.Recurso.FAMILIA_LINK)) return@linha
            val abrir = { startActivity(TvScreens.intent(this, TvScreens.CONNECTED_FAMILY)) }
            if (PainelArmazem.temPin(this)) PerfilCriancaTv.pedirPinPais(this, getString(R.string.cl_pin_painel)) { if (it) abrir() } else abrir()
        }
        linha({ getString(R.string.casas_menu) }) {
            // Como na linha das Configurações: com PIN, ele vem antes (uma casa ligada pode mandar convites para esta TV).
            val abrir = { startActivity(Intent(this, CasasActivity::class.java)) }
            if (PainelArmazem.temPin(this)) PerfilCriancaTv.pedirPinPais(this, getString(R.string.cl_pin_painel)) { if (it) abrir() } else abrir()
        }
        linha({ getString(R.string.st_titulo) }) { startActivity(Intent(this, StorageActivity::class.java)) }
        linha({ getString(R.string.agf_titulo) }) {
            // Como na linha das Configurações: com PIN, ele vem antes da agenda.
            val abrir = { startActivity(Intent(this, AgendaFamiliaActivity::class.java)) }
            if (PainelArmazem.temPin(this)) PerfilCriancaTv.pedirPinPais(this, getString(R.string.cl_pin_painel)) { if (it) abrir() } else abrir()
        }
        // Rotinas (14/12/2026): em Automações vão ao celular com o painel no ar; aqui, a lista da TV (o PIN vem antes, se houver).
        linha({ getString(R.string.cfg_rotinas) }) {
            val abrir = { startActivity(Intent(this, RotinasActivity::class.java)) }
            if (PainelArmazem.temPin(this)) PerfilCriancaTv.pedirPinPais(this, getString(R.string.cl_pin_painel)) { if (it) abrir() } else abrir()
        }
        // Automações, DNS e Bloqueio de canais (14/12/2026): nas Configurações vão ao celular com o painel no ar; aqui, as
        // telas da TV. Com PIN, ele vem antes (como nas Configurações para o Bloqueio; Automações e DNS mudam a casa toda).
        fun comPin(titulo: Int, abrir: () -> Unit) =
            if (PainelArmazem.temPin(this)) PerfilCriancaTv.pedirPinPais(this, getString(titulo)) { if (it) abrir() } else abrir()
        linha({ getString(R.string.aut_titulo) }) { comPin(R.string.cl_pin_painel) { startActivity(Intent(this, AutomacoesActivity::class.java)) } }
        linha({ getString(R.string.cfg_dns) }) { comPin(R.string.cl_pin_painel) { startActivity(Intent(this, DnsActivity::class.java)) } }
        // Canais só vêm das contas de TV (PlayPolicy.Power.LIVE_TV_LISTS): na Play a lista viria sempre vazia.
        if (br.paulo.tvlauncher.PlayPolicy.allowed(br.paulo.tvlauncher.PlayPolicy.Power.LIVE_TV_LISTS, br.paulo.tvlauncher.BuildConfig.PLAY)) {
            linha({ getString(R.string.cl_escolher_bloqueados) }) {
                comPin(R.string.cl_pin_parental) { startActivity(Intent(this, BloqueioCanaisActivity::class.java)) }
            }
            linha({ getString(R.string.cfg_infantil_escolher) }) {
                comPin(R.string.cl_pin_parental) {
                    startActivity(Intent(this, BloqueioCanaisActivity::class.java).putExtra(BloqueioCanaisActivity.EXTRA_INFANTIS, true))
                }
            }
        }
        linha({ getString(R.string.plg_titulo) }) {
            // Como na linha das Configurações: com PIN, ele vem antes da lista de plugins.
            val abrir = { startActivity(Intent(this, PluginsActivity::class.java)) }
            if (PainelArmazem.temPin(this)) PerfilCriancaTv.pedirPinPais(this, getString(R.string.cl_pin_parental)) { if (it) abrir() } else abrir()
        }
        linha({ getString(R.string.ad_titulo) }) { startActivity(Intent(this, AddonsActivity::class.java)) }
        linha({ getString(R.string.smem_titulo) }) { startActivity(TvScreens.intent(this, TvScreens.SOFY_MEMORY)) }
        linha({ getString(R.string.sv_linha) }) { startActivity(Intent(this, ServicosFilmesActivity::class.java)) }
        // Ajudar outras casas (14/12/2026): com o painel no ar, a Sofy leva ao celular (o painel tem os dois consentimentos,
        // os relatórios de falhas e "O que vai hoje" inteiro); aqui, a tela da TV. O PIN vem antes: ela liga o que sai da casa.
        linha({ getString(R.string.hoh_title_short) }) {
            comPin(R.string.cl_pin_painel) {
                startActivity(Intent(this, HelpOtherHomesActivity::class.java).putExtra(HelpOtherHomesActivity.EXTRA_MODE, HelpOtherHomesActivity.MODE_SETTINGS))
            }
        }
        // Listas de apps (14/12/2026): nas Configurações vão ao celular; aqui, a mesma tela da TV em cada modo.
        for ((rotulo, modo) in listOf(R.string.oc_titulo to AppsEscolhaActivity.MODO_OCULTOS,
                R.string.cl_apps_visita to AppsEscolhaActivity.MODO_VISITA, R.string.hos_apps to AppsEscolhaActivity.MODO_HOSPEDE))
            linha({ getString(rotulo) }) { startActivity(Intent(this, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, modo)) }
    }

    /** Sem o Device Owner: o título da janela de atualização e o aviso de que ela precisa do dono; com ele, null. */
    private fun otaSemDono(): Pair<String, String>? = if (TvOwner.isOwner(this)) null
        else Extras.titleAndDetail(Extras.label(this, Extras.Chave.JANELA_OTA)).first to getString(R.string.cl_vpn_precisa_dono)


    /** Rótulo de seção do sistema de design (o mesmo das Configurações). */
    private fun secao(texto: Int, info: (() -> ColumnsScreen.Info?)? = null) { coluna = tela.section(getString(texto), info) }

    private fun linha(rotulo: () -> String, valor: () -> String? = { null }, ao: () -> Unit): android.view.View {
        // A linha das Configurações: rótulo à esquerda, valor à direita.
        val (v, label, value) = tela.valueRow()
        v.setOnClickListener { ao(); atualizarTextos() }
        coluna.addView(v, tela.lpRow())
        linhas += Linha(v, label, value, rotulo, valor)
        return v
    }

    private fun agoraMin(): Int = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }

    /** Noite da casa: o horário e quem segue ele (o filtro só enquanto não tiver horário próprio). */
    private fun infoNoite(): ColumnsScreen.Info {
        val ini = NoiteCasa.inicio(this); val fim = NoiteCasa.fim(this)
        val filtroSegue = FiltroNoturno.inicio(this) == ini && FiltroNoturno.fim(this) == fim
        // Só o texto que explica: o título e as horas já estão na lista e nas duas linhas ao lado (varredura de melhorias
        // 01/12/2026: o mesmo "23:00 – 07:00" aparecia três vezes).
        return ColumnsScreen.Info(body = getString(if (filtroSegue) R.string.noite_casa_corpo else R.string.noite_casa_corpo_filtro_proprio))
    }

    /** Coluna da direita do filtro noturno: ligado agora, ou a que horas liga; e o que ele faz. */
    private fun infoFiltro(): ColumnsScreen.Info {
        val ini = FiltroNoturno.inicio(this)
        val fim = FiltroNoturno.fim(this)
        val forca = Extras.numero(this, FiltroNoturno.CHAVE_FORCA, FiltroNoturno.PADRAO_FORCA)
        val agora = when {
            !Extras.ligado(this, Extras.Chave.FILTRO_NOTURNO) -> getString(R.string.col_filter_off)
            FiltroNoturno.dentro(agoraMin(), ini, fim) -> getString(R.string.col_filter_on)
            else -> getString(R.string.col_filter_at, TimeText.minuteOfDay(ini))
        }
        return ColumnsScreen.Info(getString(R.string.col_now), agora, getString(R.string.col_filter_body, TimeText.minuteOfDay(ini), TimeText.minuteOfDay(fim), forca))
    }

    /** Hora de dormir: o estado de hoje e o que vale na janela do dia em edição. */
    private fun infoDormir(): ColumnsScreen.Info {
        val hoje = HoraDormir.doDia(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) - 1, HoraDormirTv.dias(this), padraoDormir())
        val agora = when {
            !Extras.ligado(this, Extras.Chave.HORA_DORMIR) -> getString(R.string.col_sleep_off)
            HoraDormir.dentro(agoraMin(), hoje.inicio, hoje.fim) -> getString(R.string.col_sleep_now)
            else -> getString(R.string.col_sleep_at, TimeText.minuteOfDay(hoje.inicio))
        }
        val j = janelaSel()
        val teto = Extras.numero(this, HoraDormir.CHAVE_TETO, HoraDormir.PADRAO_TETO)
        return ColumnsScreen.Info(getString(R.string.col_now), agora, getString(R.string.col_sleep_body, TimeText.minuteOfDay(j.inicio), TimeText.minuteOfDay(j.fim), teto))
    }

    /** Tempo de tela: quanto falta hoje e o que acontece quando acaba. */
    private fun infoTela(): ColumnsScreen.Info {
        val agora = if (!Extras.ligado(this, Extras.Chave.TEMPO_TELA)) getString(R.string.col_screen_off)
            else getString(R.string.col_screen_left, TempoTela.texto(TempoTelaTv.restanteMs(this), getString(R.string.tela_h), getString(R.string.tela_min)))
        return ColumnsScreen.Info(getString(R.string.col_now), agora, getString(R.string.col_screen_body))
    }

    /** Pausa no modo infantil: desligada, fora do modo infantil, descansando ou quanto falta para a próxima. */
    private fun infoPausa(): ColumnsScreen.Info {
        val x = KidsBreakTv.usoMin(this)
        val e = KidsBreakTv.estado(this)
        val agora = when {
            x == 0 -> getString(R.string.kids_break_off)
            !KidsBreakTv.infantil(this) -> getString(R.string.kids_break_no_kids_mode)
            KidsBreak.descansando(e) -> getString(R.string.kids_break_resting, KidsBreak.minutosDescanso(e))
            else -> getString(R.string.kids_break_next, KidsBreak.minutosAtePausa(e, x))
        }
        return ColumnsScreen.Info(getString(R.string.col_now), agora, getString(R.string.kids_break_body))
    }

    private fun numero(rotulo: Int, chave: String, padrao: () -> Int, passo: Int, min: Int, max: Int, hora: Boolean,
                       segueNoite: Boolean = false) {
        fun valor() = Extras.numero(this, chave, padrao())
        fun mudar(delta: Int) {
            var v = valor() + delta
            if (v > max) v = min; if (v < min) v = max   // dá a volta
            val proprio = if (segueNoite) NoiteCasa.proprio(v, padrao()) else v
            if (proprio == null) Extras.apagar(this, chave) else Extras.definirNumero(this, chave, proprio)
            FiltroNoturno.avaliar()
            atualizarTextos()
        }
        val t = linha({ getString(rotulo) }, { if (hora) TimeText.minuteOfDay(valor()) else "${valor()}%" }) { mudar(passo) }
        t.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { mudar(-passo); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { mudar(passo); true }
                else -> false
            }
        }
    }

    /** Dia que as linhas de horário editam: -1 = todos (o padrão), 0 = domingo ... 6 = sábado. */
    private var diaSel = -1

    private fun padraoDormir() = HoraDormir.Janela(HoraDormirTv.inicio(this), HoraDormirTv.fim(this))
    private fun janelaSel(): HoraDormir.Janela =
        if (diaSel < 0) padraoDormir() else HoraDormir.doDia(diaSel, HoraDormirTv.dias(this), padraoDormir())

    private fun textoDia(): String {
        if (diaSel < 0) return getString(R.string.dormir_todos)
        val proprio = HoraDormirTv.dias(this)[diaSel] != null
        return HoraDormir.NOMES_DIAS[diaSel] + " (" + getString(if (proprio) R.string.dormir_proprio else R.string.dormir_segue) + ")"
    }

    /** Anda o início/fim do dia escolhido (ou do padrão) em [di]/[df] minutos, dando a volta no relógio. */
    private fun mudarJanela(di: Int, df: Int) {
        val j = janelaSel()
        val nova = HoraDormir.Janela(Math.floorMod(j.inicio + di, 24 * 60), Math.floorMod(j.fim + df, 24 * 60))
        if (diaSel < 0) {
            Extras.definirNumero(this, HoraDormir.CHAVE_INICIO, nova.inicio); Extras.definirNumero(this, HoraDormir.CHAVE_FIM, nova.fim)
        } else HoraDormirTv.definirDias(this, HoraDormirTv.dias(this).toMutableList().also { it[diaSel] = nova })
    }

    /**
     * Linha da hora de dormir: OK = [passo] para a frente; ← → = para trás/para a frente. Com a hora de dormir ligada,
     * mudar pede o PIN (senão a criança adianta o fim); escolher o dia ([protegida] = false) não muda nada e não pede.
     */
    private fun linhaDormir(texto: () -> String, valor: () -> String?, passo: Int, protegida: Boolean = true, aplicar: (Int) -> Unit) {
        fun mudar(delta: Int) {
            val fazer = { aplicar(delta); atualizarTextos() }
            if (protegida && Extras.ligado(this, Extras.Chave.HORA_DORMIR) && PainelArmazem.temPin(this))
                PinTv.pedir(this, getString(R.string.dormir_pin), familia = true) { certo -> if (certo) fazer() }
            else fazer()
        }
        val t = linha(texto, valor) { mudar(passo) }
        t.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { mudar(-passo); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { mudar(passo); true }
                else -> false
            }
        }
    }

    /** Linha do tempo de tela: com a chave ligada, mudar pede o PIN (das crianças ou do painel). [aplicar] recebe +1 ou -1. */
    private fun linhaTela(texto: () -> String, valor: () -> String?, setas: Boolean = true, aplicar: (Int) -> Unit) {
        fun mudar(d: Int) {
            val fazer = { aplicar(d); atualizarTextos() }
            if (Extras.ligado(this, Extras.Chave.TEMPO_TELA) && PainelArmazem.temPin(this))
                PinTv.pedir(this, getString(R.string.tela_pin), familia = true) { certo -> if (certo) fazer() }
            else fazer()
        }
        val t = linha(texto, valor) { mudar(1) }
        if (setas) t.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { mudar(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { mudar(1); true }
                else -> false
            }
        }
    }

    /**
     * Linha da pausa no modo infantil: OK = degrau seguinte; ← → = para trás/para a frente. Com a pausa ligada e PIN
     * definido, mudar pede o PIN dos pais (o das crianças não vale: senão a criança encurtaria a própria pausa).
     * Ligar (sair do "desligada") não pede: é a direção segura.
     */
    private fun linhaPausa(texto: () -> String, valor: () -> String?, aplicar: (Int) -> Unit) {
        fun mudar(d: Int) {
            val fazer = { aplicar(d); atualizarTextos() }
            if (KidsBreakTv.usoMin(this) > 0 && PainelArmazem.temPin(this))
                PerfilCriancaTv.pedirPinPais(this, getString(R.string.kids_break_pin_change)) { certo -> if (certo) fazer() }
            else fazer()
        }
        val t = linha(texto, valor) { mudar(1) }
        t.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { mudar(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { mudar(1); true }
                else -> false
            }
        }
    }

    /** Roda [tarefa] fora da thread da tela e mostra o resultado (aviso curto, ou caixa com [dialogo] de título). */
    private fun emSegundoPlano(dialogo: Int? = null, tarefa: (android.content.Context) -> String) {
        val app = applicationContext
        // "Um momento…" só se demorar: antes ficava na tela por cima da caixa do resultado (teste 100%, Sala, 23/11/2026).
        val pronto = java.util.concurrent.atomic.AtomicBoolean(false)
        val aguarde = Runnable { if (!pronto.get() && !isDestroyed) aviso(getString(R.string.extras_aguarde)) }
        window.decorView.postDelayed(aguarde, 700)
        Fundo.rodar {
            val r = tarefa(app)
            pronto.set(true)
            runOnUiThread {
                window.decorView.removeCallbacks(aguarde)
                if (isDestroyed) return@runOnUiThread
                if (dialogo == null) aviso(r)
                else CaixaTv(this).setTitle(dialogo).setMessage(r).setPositiveButton(android.R.string.ok, null).show()
                atualizarTextos()
            }
        }
    }



    private fun acordarPc() {
        if (AcordarPc.macGuardado(this).isEmpty()) {
            aviso(getString(R.string.extras_acordar_sem_mac)); return
        }
        val app = applicationContext
        Fundo.rodar {
            val ok = AcordarPc.acordar(app)
            runOnUiThread { aviso(getString(if (ok) R.string.extras_acordar_ok else R.string.extras_acordar_falhou)) }
        }
    }

    private fun verDiario() {
        val app = applicationContext
        Fundo.rodar {
            val texto = DiarioDns.resumo(app)
            runOnUiThread {
                // A tela pode ter fechado enquanto o diário carregava: mostrar a caixa numa tela destruída derruba o app.
                if (isFinishing || isDestroyed) return@runOnUiThread
                CaixaTv(this).setTitle(R.string.extras_diario_ver).setMessage(texto)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    /** Aviso padrão (a pílula do sistema de design) em vez do Toast do Android. */
    private fun aviso(texto: String) = AvisoTv.rapido(this, getString(R.string.extras_titulo), texto)

    private fun atualizarTextos() {
        for (l in linhas) {
            l.label.text = l.rotulo()
            val v = l.valor()
            l.value.text = v ?: ""
            l.value.visibility = if (v.isNullOrEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        }
        if (::tela.isInitialized) tela.refresh()
    }
}
