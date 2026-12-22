package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.family.HospedeRegras
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.REGISTRO_TV
import br.paulo.tvlauncher.settings.VigiaDesfazer

/**
 * Uma linha por app de TV, com OK para mudar (14/11/2026). Dois usos, mesma tela:
 *  - [MODO_OCULTOS]: o que aparece na tela inicial. Substitui o card "Ocultos (N)" que ficava na HOME (o dono achou
 *    estranho um card escrito "oculto" na tela inicial). Os ocultos vêm primeiro.
 *  - [MODO_VISITA]: os apps que somem no modo visita (antes era uma lista longa aberta dentro das Configurações).
 *  - [MODO_DELEGAR]: a pessoa passa a um app os escopos de gestão do Device Owner (e tira); só com o Sofaly como dono.
 *  - [MODO_JOGOS]: quais apps moram no card Jogos (14/11/2026): para o app de jogo que o launcher não reconheceu sozinho,
 *    ou para tirar um que não é jogo. Os do card vêm primeiro.
 *  - [MODO_SIMPLES]: os até 6 cartões da Tela fácil, na ordem em que a pessoa escolhe (21/12/2026; antes só no painel).
 *  - [MODO_DORMIR]: os apps que seguem abrindo na hora de dormir (21/12/2026; antes só no painel).
 * A lista de apps (PackageManager) é lida fora da thread da tela.
 */
class AppsEscolhaActivity : Activity() {
    companion object {
        const val EXTRA_MODO = "modo"
        const val MODO_OCULTOS = "ocultos"
        const val MODO_VISITA = "visita"
        const val MODO_JOGOS = "jogos"
        /** Modo hóspede (degrau 2): os apps que a limpeza da saída apaga (ModoHospede). */
        const val MODO_HOSPEDE = "hospede"
        /** Play completa (07/12/2026): delegar escopos do Device Owner a um app (DelegacaoDono); entra pelo PIN. */
        const val MODO_DELEGAR = "delegar"
        /** Tela fácil: os apps dos cartões grandes ([ModoSimples]). */
        const val MODO_SIMPLES = "simples"
        /** Hora de dormir: os apps liberados. Quem abre (Extras) já pediu o PIN quando a trava está ligada. */
        const val MODO_DORMIR = "dormir"
        /** Até quando (SystemClock.elapsedRealtime) o PIN que abriu a lista de delegação ainda vale; só para DELEGAR (tirar é sempre livre). */
        const val EXTRA_PIN_ATE = "pin_ate"
        const val PIN_DELEGAR_MS = 2 * 60_000L
    }

    private lateinit var coluna: LinearLayout
    private var modo = MODO_OCULTOS
    private val linhas = mutableListOf<Pair<TextView, () -> String>>()
    private var ajustarCelular: android.view.View? = null
    @Volatile private var hospede: MutableSet<String> = HashSet()   // MODO_HOSPEDE: lido uma vez fora da tela
    @Volatile private var simples: List<String> = emptyList()   // MODO_SIMPLES: os escolhidos, na ordem dos cartões
    @Volatile private var dormir: Set<String> = emptySet()   // MODO_DORMIR: lido uma vez fora da tela

    override fun onResume() {
        super.onResume()
        if (window?.decorView?.findFocus() == null) focarPrimeiro()
    }

    private fun focarPrimeiro() {
        (linhas.firstOrNull()?.first ?: ajustarCelular)?.requestFocus()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro (VigiaAtualizacao)
        VigiaDesfazer.ligar(this, getString(R.string.desf_rot_apps))   // elevação 2.11
        modo = intent.getStringExtra(EXTRA_MODO) ?: MODO_OCULTOS
        val visita = modo == MODO_VISITA
        val (raiz, col) = when (modo) {
            MODO_JOGOS -> Estilo.telaLista(this, getString(R.string.jogos_escolher), getString(R.string.jogos_escolher_sub))
            MODO_HOSPEDE -> Estilo.telaLista(this, getString(R.string.hos_apps), getString(R.string.hos_apps_sub))
            MODO_DELEGAR -> Estilo.telaLista(this, getString(R.string.dd_titulo), getString(R.string.dd_sub))
            MODO_SIMPLES -> Estilo.telaLista(this, getString(R.string.tvr_simples), getString(R.string.tvr_simples_sub))
            MODO_DORMIR -> Estilo.telaLista(this, getString(R.string.tvp_dormir_apps), getString(R.string.dormir_titulo))
            else -> Estilo.telaLista(this, getString(if (visita) R.string.cl_apps_visita else R.string.oc_titulo),
                getString(if (visita) R.string.cfg2_apps_visita_sub else R.string.oc_subtitulo))
        }
        coluna = col
        setContentView(raiz)
        coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.cl_carregando_apps)))
        Fundo.rodar("apps-escolha") {
            val apps = carregar()
            runOnUiThread { if (!isDestroyed) montar(apps) }
        }
    }

    /** Os mesmos apps que a HOME mostra (regra em HomeApps): os do usuário e os de sistema em SEMPRE_MOSTRAR. */
    private fun carregar(): List<Pair<String, String>> = if (modo == MODO_SIMPLES) carregarSimples() else try {
        val pm = packageManager
        br.paulo.tvlauncher.home.HomeApps.launcherActivities(this)
            .filter {
                val pkg = it.activityInfo.packageName
                !br.paulo.tvlauncher.home.HomeApps.isOurs(this, pkg) &&
                    // Hóspede (degrau 3): apps de fábrica também (a Netflix vem de fábrica), menos os protegidos.
                    (if (modo == MODO_HOSPEDE) br.paulo.tvlauncher.home.HomeApps.installedByUser(it) || pkg !in HospedeRegras.PROTEGIDOS
                     else br.paulo.tvlauncher.home.HomeApps.shows(it))
            }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
            .also { if (modo == MODO_HOSPEDE) hospede = (ModoHospede.escolhidos(this) ?: ModoHospede.paraLimpar(this).toSet()).toMutableSet() }
            .also { l -> if (modo == MODO_JOGOS) l.forEach { JogosTv.ehJogo(this, it.first) } }   // deixa a resposta em cache, fora da tela
            .let { if (modo == MODO_DORMIR) comOsDaHoraDeDormir(it) else it }
    } catch (_: Exception) { emptyList() }

    /**
     * Na hora de dormir o Sofaly entra na lista (o nosso player fecha, a não ser que os pais liberem: HoraDormir.barra), e
     * também o que já está liberado e não aparece mais, para sempre dar para tirar.
     */
    private fun comOsDaHoraDeDormir(apps: List<Pair<String, String>>): List<Pair<String, String>> {
        dormir = br.paulo.tvlauncher.alarm.HoraDormirTv.permitidos(this).toSet()
        val faltam = (listOf(packageName) + dormir).distinct().filter { p -> apps.none { it.first == p } }.map { p ->
            p to runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }
        return (apps + faltam).sortedBy { it.second.lowercase() }
    }

    /** Os mesmos apps que o painel oferece (de TV e de celular), com os escolhidos primeiro, na ordem dos cartões. */
    private fun carregarSimples(): List<Pair<String, String>> {
        val instalados = ModoSimples.instalados(this)
        simples = ModoSimples.escolhidos(this).filter { it in instalados }   // um desinstalado não ocupa vaga
        return instalados.toList().sortedBy { it.second.lowercase() }
            .sortedBy { a -> simples.indexOf(a.first).let { if (it < 0) ModoSimples.MAX else it } }
    }

    private fun marcado(pacote: String): Boolean = when (modo) {
        MODO_SIMPLES -> pacote in simples
        MODO_DORMIR -> pacote in dormir
        MODO_VISITA -> ModoVisita.escondeNaVisita(this, pacote)
        MODO_HOSPEDE -> pacote in hospede
        MODO_DELEGAR -> br.paulo.tvlauncher.privilege.DelegacaoDono.delegado(this, pacote)
        MODO_JOGOS -> JogosTv.ehJogo(this, pacote)
        else -> pacote in Organizacao.ocultos(this)
    }

    private fun alternar(pacote: String) {
        if (modo == MODO_DELEGAR) {
            val d = br.paulo.tvlauncher.privilege.DelegacaoDono
            // Delegar pede o PIN a cada abertura da lista: passado o prazo, fecha e a pessoa volta ao PIN. Tirar nunca pede.
            if (!marcado(pacote) && android.os.SystemClock.elapsedRealtime() > intent.getLongExtra(EXTRA_PIN_ATE, 0L)) { finish(); return }
            val r = if (marcado(pacote)) d.revogar(this, pacote) else d.delegar(this, pacote)
            if (r != br.paulo.tvlauncher.privilege.DelegacaoDono.Resultado.FEITO) android.widget.Toast.makeText(this, getString(
                if (r == br.paulo.tvlauncher.privilege.DelegacaoDono.Resultado.SEM_DONO) R.string.dd_sem_dono else R.string.dd_falhou), android.widget.Toast.LENGTH_LONG).show()
        }
        else if (modo == MODO_SIMPLES) {
            if (!marcado(pacote) && simples.size >= ModoSimples.MAX) { TvNotice.quick(this, getString(R.string.tvr_simples), getString(R.string.tvm_cheia)); return }
            simples = if (marcado(pacote)) simples - pacote else simples + pacote
            ModoSimples.definirEscolhidos(this, simples)
        }
        else if (modo == MODO_DORMIR) {
            dormir = if (pacote in dormir) dormir - pacote else dormir + pacote
            Extras.definirTexto(this, HoraDormir.CHAVE_PERMITIDOS, dormir.joinToString(","))
            Fundo.rodar { PainelArmazem.registrar(applicationContext, REGISTRO_TV, "hora de dormir: horário/apps", "ok") }
        }
        else if (modo == MODO_JOGOS) JogosTv.escolher(this, pacote, if (marcado(pacote)) Jogos.FORA else Jogos.grupo(pacote, emptyMap()).name)
        else if (modo == MODO_VISITA) ModoVisita.alternar(this, pacote)
        else if (modo == MODO_HOSPEDE) { if (ModoHospede.alternarApp(this, pacote)) hospede.add(pacote) else hospede.remove(pacote) }
        else if (pacote in Organizacao.ocultos(this)) Organizacao.mostrar(this, pacote) else Organizacao.ocultar(this, pacote)
    }

    private fun montar(apps: List<Pair<String, String>>) {
        coluna.removeAllViews()
        linhas.clear()
        ajustarCelular = null
        // Ocultos primeiro: quem abre esta tela quase sempre quer achar um que sumiu.
        val ordem = if (modo == MODO_OCULTOS || modo == MODO_JOGOS || modo == MODO_DELEGAR) apps.sortedByDescending { marcado(it.first) } else apps
        for ((pacote, nome) in ordem) {
            val texto = {
                if (modo == MODO_SIMPLES) (if (marcado(pacote)) "$nome: " + getString(R.string.tvr_cartao, simples.indexOf(pacote) + 1) else nome)
                else if (modo == MODO_DORMIR) (if (marcado(pacote)) "$nome: " + getString(R.string.cl_liberado) else nome)
                else "$nome: " + getString(when {
                    modo == MODO_JOGOS -> if (marcado(pacote)) R.string.jogos_no_card else R.string.jogos_na_linha
                    modo == MODO_VISITA -> if (marcado(pacote)) R.string.cfg2_some_visita else R.string.cfg2_fica_visita
                    // Modo hóspede (Revisão 04/12/2026, item 174): caía nos rótulos de esconder ("Netflix: escondido").
                    modo == MODO_HOSPEDE -> if (marcado(pacote)) R.string.hos_app_limpa else R.string.hos_app_fica
                    modo == MODO_DELEGAR -> if (marcado(pacote)) R.string.dd_delegado else R.string.dd_livre
                    marcado(pacote) -> R.string.oc_oculto
                    else -> R.string.oc_aparece
                })
            }
            val t = Estilo.linhaTexto(this, texto()).apply {
                setOnClickListener {
                    alternar(pacote); this.text = texto()
                    if (modo == MODO_SIMPLES) linhas.forEach { (l, t) -> l.text = t() }   // tirar um muda o número dos seguintes
                }
            }
            coluna.addView(t, Estilo.lpLinha(this))
            linhas += t to texto
        }
        if (apps.isEmpty()) coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.oc_nenhum)))
        // Também pelo celular (TV primeiro, celular dentro; Paulo 15/12/2026): o painel abre nos apps escondidos, então só neste modo.
        if (modo == MODO_OCULTOS) {
            ajustarCelular = AjustarNoCelular.linha(this, DestinoPainel.APPS_ESCOLHA, getString(R.string.oc_titulo)).also {
                coluna.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            }
        }
        focarPrimeiro()
    }
}
