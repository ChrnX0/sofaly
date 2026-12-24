package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.confirmarDesinstalar
import br.paulo.tvlauncher.liberarArquivos
import br.paulo.tvlauncher.mudarArmazenamento
import br.paulo.tvlauncher.atualizarAposMudanca
import br.paulo.tvlauncher.nomeDe
import br.paulo.tvlauncher.trocarIconeCruz
import br.paulo.tvlauncher.moverAppCruz
import android.content.Intent
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.EntradasTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.PREFS_CRUZ_APPS
import br.paulo.tvlauncher.MainActivity.Opcao
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.TravaHome
import br.paulo.tvlauncher.panel.PainelPermissoes
import br.paulo.tvlauncher.player.OnDemandTv

/** O que se faz com um app da cruz: o menu de segurar OK, abrir (com a trava do cartão e o congelado sob demanda) e a
 *  contagem de aberturas que ordena a cruz. Saiu de HomeAllApps.kt em 08/12/2026 sem mudar nada. */

/** Segurar OK num app da cruz: as opções de hoje que fazem sentido fora da grade (ocultar, desinstalar). */
internal fun MainActivity.menuAppCruz(pacote: String) {
    if (TravaHome.precisaPin(this)) { TravaHome.comPin(this) { menuAppCruz(pacote) }; return }
    val fixados = fixadosCruz()
    val fixado = pacote in fixados
    val opcoes = mutableListOf(Opcao(getString(if (fixado) R.string.cruz_soltar else R.string.cruz_fixar)) {
        guardarFixadosCruz(if (fixado) fixados - pacote else fixados + pacote)
        atualizarAposMudanca(null)
    })
    // Cartões que o app publicou (AppChannels): a lista inteira, para abrir um direto (proposta B: "ver tudo do app").
    val cartoes = AppChannels.doApp(deFora.apps, pacote)
    if (cartoes.isNotEmpty()) opcoes.add(0, Opcao(getString(R.string.ac_ver_tudo)) {
        menuAberto = Estilo.lista(this, nomeDe(pacote), cartoes.map { cd -> listOf(cd.titulo, cd.canal).filter { it.isNotBlank() }.joinToString(" · ") }) { i ->
            if (!AppChannels.abrir(this, cartoes[i])) cruz?.naoAbriu()
        }
    })
    // Bloco 4 do clone (26/11/2026): Abrir e Atalhos no topo; nas Fileiras e na barra, Reordenar com ◀ ▶ (como no dele)
    val (primeiras, ultimas) = opcoesDoCard(pacote)
    opcoes.addAll(0, primeiras)
    if (!todosAbertos) opcoes += Opcao(getString(R.string.rw_reordenar)) { reordenarNoMundo(pacote) }
    else opcoes += opcoesDeOrdem(pacote)   // Subir/Descer quando o mundo está "Do meu jeito" (WorldOptions)
    opcoes += Opcao(getString(R.string.cruz_mover)) { moverAppCruz(pacote) }
    opcoes += Opcao(getString(R.string.wp_trocar_icone)) { trocarIconeCruz(pacote) }
    opcoes += Opcao(getString(R.string.wo_renomear_app)) {
        pedirNome(getString(R.string.wo_renomear_app), AppNames.custom(this, pacote) ?: nomeDe(pacote), AppNames.MAX) { novo ->
            AppNames.set(this, pacote, novo); atualizarAposMudanca("app:$pacote")
        }
    }
    opcoes += Opcao(getString(R.string.home_ocultar)) { Organizacao.ocultar(this, pacote); atualizarAposMudanca(null); avisarOculto() }
    // Congelar sob demanda (OnDemandTv): só existia no menu da HOME antiga; na cruz ficava sem caminho (21/11/2026).
    when {
        OnDemandTv.marked(this, pacote) -> opcoes += Opcao(getString(R.string.home_sob_demanda_tirar)) { mudarSobDemanda(pacote, false) }
        OnDemandTv.available() && OnDemandTv.eligible(this, pacote) -> opcoes += Opcao(getString(R.string.home_sob_demanda)) { mudarSobDemanda(pacote, true) }
    }
    when (AppStorage.opcaoMenu(this, pacote)) {
        true -> opcoes += Opcao(getString(R.string.home_instalar_externo)) { mudarArmazenamento(pacote, true) }
        false -> opcoes += Opcao(getString(R.string.home_instalar_dispositivo)) { mudarArmazenamento(pacote, false) }
        null -> {}
    }
    if (PainelPermissoes.arquivosBloqueados(this, pacote))
        opcoes += Opcao(getString(R.string.home_liberar_arquivos)) { liberarArquivos(pacote) }
    AppStorage.atualizarEmFundo(this)
    val desinstala = PainelApps.podeDesinstalar(this, pacote)
    opcoes += ultimas   // Abrir ao ligar, Detalhes
    if (!todosAbertos) opcaoDoMundo()?.let { opcoes += it }   // "Opções de <mundo>" (HomeWorldMenu)
    if (desinstala) opcoes += Opcao(getString(R.string.home_desinstalar)) { confirmarDesinstalar(pacote) }
    val titulo = AppNames.name(this, pacote, nomeDe(pacote)) + if (PainelApps.eSistema(this, pacote)) getString(R.string.home_app_sistema) else ""
    menuAberto = Estilo.lista(this, titulo, opcoes.map { it.rotulo }, separarUltimo = desinstala) { i -> opcoes[i].acao() }
}

/** Congelar sob demanda (OnDemandTv): congela fora da tela (sem dono o shell leva segundos) e redesenha a lista. */
internal fun MainActivity.mudarSobDemanda(pacote: String, ligar: Boolean) {
    val nome = nomeDe(pacote)
    Fundo.rodar("sob-demanda-menu") {
        val motivo = if (ligar) OnDemandTv.mark(this, pacote) else OnDemandTv.unmark(this, pacote)
        ui.post {
            if (isDestroyed) return@post
            AvisoTv.rapido(this, nome, when {
                motivo != null -> getString(R.string.sob_demanda_falhou)
                ligar -> getString(R.string.sob_demanda_ligado)
                else -> getString(R.string.sob_demanda_desligado)
            })
            atualizarAposMudanca(pacote)
        }
    }
}

/** O card "Ocultos" saiu da HOME (14/11/2026): ao ocultar, diz onde mostrar de volta. */
internal fun MainActivity.avisarOculto() = AvisoTv.rapido(this, getString(R.string.oc_aviso_titulo), getString(R.string.oc_aviso))

internal fun MainActivity.abrir(pacote: String) {
    // Controle parental do card (menu do card): app travado só abre com o PIN da TV
    if (CardMenu.isLocked(this, pacote)) { TravaCartaoTv.pedirEAbrir(this, pacote) { abrirSemTrava(pacote) }; return }
    abrirSemTrava(pacote)
}

private fun MainActivity.abrirSemTrava(pacote: String) {
    // Receita por app (Sofy, ideia 11): app que aperta a memória ganha a memória dos parados antes. Não atrasa a abertura.
    runCatching { br.paulo.tvlauncher.observer.AppProfileTv.beforeOpen(this, pacote) }
    if (todosAbertos) cruz?.marcarAberto("app:$pacote")   // voltando, o foco da cruz fica neste app (não em "Todos os apps")
    if (EntradasTv.eh(pacote)) { EntradasTv.abrir(this, pacote); return }   // entrada HDMI/AV (EntradasTv)
    // Congelado sob demanda (OnDemandTv): descongela, espera a tela dele e abre; volta a congelar depois de usado.
    if (OnDemandTv.marked(this, pacote)) { OnDemandTv.open(this, pacote) { if (!todosAbertos) cruz?.naoAbriu() }; contarAbertura(pacote); return }
    val intent = packageManager.getLeanbackLaunchIntentForPackage(pacote)
        ?: packageManager.getLaunchIntentForPackage(pacote)
        ?: run { if (!todosAbertos) cruz?.naoAbriu(); return }   // sem tela para abrir: a cruz avisa, não falha calada
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    // O Android recusa a tela de abrir que o app não exporta ou protege com permissão (SecurityException), e a que sumiu
    // numa atualização em curso (ActivityNotFoundException): a cruz avisa, em vez de a HOME cair (24/12/2026).
    try { startActivity(intent) }
    catch (e: SecurityException) { recusouAbrir(pacote, e); return }
    catch (e: android.content.ActivityNotFoundException) { recusouAbrir(pacote, e); return }
    br.paulo.tvlauncher.observer.SofyRepairTv.expectApp(this, pacote)   // Sofy: o app tem que aparecer
    contarAbertura(pacote)
}

private fun MainActivity.recusouAbrir(pacote: String, e: RuntimeException) {
    android.util.Log.w("TvLauncher.Apps", "não abriu $pacote: ${e.javaClass.simpleName}")
    if (todosAbertos) AvisoTv.rapido(this, nomeDe(pacote), getString(R.string.cruz_nao_abriu)) else cruz?.naoAbriu()
}

internal fun MainActivity.prefsApps() = getSharedPreferences(PREFS_CRUZ_APPS, android.content.Context.MODE_PRIVATE)

internal fun MainActivity.contarAbertura(pacote: String) {
    val p = prefsApps()
    val agora = System.currentTimeMillis()
    val (pontos, desde) = lerFrequencia(p.getString("f:$pacote", null))
    p.edit().putString("f:$pacote", "${CruzLogica.somarAbertura(pontos, desde, agora)};$agora").apply()
}

internal fun MainActivity.lerFrequencia(v: String?): Pair<Double, Long> {
    val partes = v?.split(';') ?: return 0.0 to 0L
    return (partes.getOrNull(0)?.toDoubleOrNull() ?: 0.0) to (partes.getOrNull(1)?.toLongOrNull() ?: 0L)
}

internal fun MainActivity.frequenciaApps(): Map<String, Double> {
    val agora = System.currentTimeMillis()
    return prefsApps().all.mapNotNull { (k, v) ->
        if (!k.startsWith("f:")) return@mapNotNull null
        val (pontos, desde) = lerFrequencia(v as? String)
        k.substring(2) to CruzLogica.frequenciaAgora(pontos, desde, agora)
    }.toMap()
}

internal fun MainActivity.fixadosCruz(): List<String> = prefsApps().getString("fixados", null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()

internal fun MainActivity.guardarFixadosCruz(l: List<String>) { prefsApps().edit().putString("fixados", l.joinToString(",")).apply() }
