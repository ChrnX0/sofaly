package br.paulo.tvlauncher.home

import android.app.usage.UsageEvents
import br.paulo.tvlauncher.ClockAge

// Fora de Home.kt desde a fase 5 da refatoração G (09/12/2026), sem mudar comportamento.

/** Regra pura da trava contra laço de [Home.desviar], fora do Home (que cria um Handler e não carrega na JVM dos testes). */
object HomeDesvio {
    const val INTERVALO_MIN_MS = 1500L
    const val JANELA_LACO_MS = 30_000L
    const val MAX_DESVIOS_NA_JANELA = 6

    sealed class Desvio {
        object Agora : Desvio()
        data class Depois(val ms: Long) : Desvio()
        object Desiste : Desvio()
    }

    /**
     * Regra pura (HomeDesvioTest). [ultimo] = hora do último desvio (null = nenhum na janela); [naJanela] = quantos nos
     * últimos [JANELA_LACO_MS]. Mais de [MAX_DESVIOS_NA_JANELA] = algo reabre a dele sem parar: desiste (sem laço).
     * Desvio recente demais: não troca já (a nossa pode ainda estar subindo), confere quando passar o intervalo.
     */
    fun decidir(agora: Long, ultimo: Long?, naJanela: Int): Desvio = when {
        naJanela >= MAX_DESVIOS_NA_JANELA -> Desvio.Desiste
        ultimo != null && ClockAge.of(ultimo, agora) < INTERVALO_MIN_MS -> Desvio.Depois(INTERVALO_MIN_MS - (agora - ultimo))
        else -> Desvio.Agora
    }

    enum class AposAtualizar { TROCAR, ESPERAR, DEIXAR }
    /** Quantas vezes o AtualizadoReceiver confere (a cada 0,7 s): ~8 s, abaixo dos 10 s do goAsync. */
    const val TENTATIVAS_APOS_ATUALIZAR = 11

    /**
     * Regra pura (HomeDesvioTest): logo depois de instalar uma versão nova com a tela acesa, o que fazer com quem está na
     * frente. [servicoLigado] = a acessibilidade já religou; [naFrente] = pacote da janela ativa (null = ainda sem janela).
     * launcherx na frente = a HOME dele subiu porque a nossa morreu na instalação: troca. Outro app = alguém usando: deixa.
     * Sem serviço ou sem janela ainda: espera, até [TENTATIVAS_APOS_ATUALIZAR].
     */
    /** Intervalo entre as conferências do AtualizadoReceiver e do religar do serviço (Home.aoConectarServico). */
    const val ESPERA_CONFERIR_MS = 700L
    /** Quanto do começo do boot conta para o religar do serviço conferir a frente sem ninguém ter marcado. */
    const val JANELA_BOOT_MS = 180_000L

    /**
     * Regra pura (HomeDesvioTest): o serviço de teclas religou (ou o boot chegou) em [agoraMs] (elapsedRealtime). Só
     * confere a frente nos primeiros [JANELA_BOOT_MS] do boot ou antes de [conferirAte]; aí vale a mesma regra de
     * [depoisDeAtualizar]. Fora disso DEIXAR: o processo renascer por falta de memória não tira ninguém de onde está.
     */
    fun aoConectar(agoraMs: Long, conferirAte: Long, servicoLigado: Boolean, naFrente: String?, tentativa: Int): AposAtualizar =
        if (!confereAoConectar(agoraMs, conferirAte)) AposAtualizar.DEIXAR
        else depoisDeAtualizar(servicoLigado, naFrente, tentativa)

    /** Chave (prefs da devolução) com o elapsedRealtime do commit de uma instalação feita com a NOSSA HOME na frente. */
    const val HOME_ANTES_DE_INSTALAR = "home_antes_de_instalar"
    /** Até quanto depois do commit a marca vale: na Sala o MY_PACKAGE_REPLACED chegou ~7 s depois (10/12/2026). */
    const val MARCA_INSTALAR_VALE_MS = 30_000L

    /**
     * Regra pura (HomeDesvioTest): o AtualizadoReceiver pode pedir a nossa HOME na hora, sem esperar a acessibilidade
     * religar? Só com a tela acesa e se a instalação foi disparada com a nossa HOME na frente há no máximo
     * [MARCA_INSTALAR_VALE_MS] ([marcaMs] = elapsedRealtime do commit; 0 = sem marca). Quem estava na nossa HOME viu a do
     * Google subir porque a instalação matou o processo, não porque escolheu outro app. Marca do futuro (reboot no meio,
     * o relógio do boot recomeça) não vale.
     */
    fun trazerJaDepoisDeInstalar(agoraMs: Long, marcaMs: Long, acesa: Boolean): Boolean =
        acesa && marcaMs > 0 && agoraMs - marcaMs in 0..MARCA_INSTALAR_VALE_MS

    /** Quanto tempo um pedido da HOME vale antes de conferir de novo (o 1º quadro no boot leva até ~6 s depois do pedido). */
    const val PEDIDO_VALE_MS = 15_000L

    /** Regra pura (VigiaTeclasTest): a HOME foi pedida há menos de [PEDIDO_VALE_MS]. */
    fun pediuHaPouco(agoraMs: Long, pedidaEm: Long): Boolean = pedidaEm > 0 && agoraMs - pedidaEm in 0 until PEDIDO_VALE_MS

    /** Chave da prefs da devolução (HomeHandoverRules.PREFS): o BOOT_COUNT do último boot em que a HOME foi pedida cedo. */
    const val BOOT_CEDO = "boot_cedo"

    /**
     * Regra pura (VigiaTeclasTest): pedir a HOME no onCreate do processo (Home.pedirCedoNoBoot). Só no começo do boot, com
     * o BOOT_COUNT conhecido e diferente do último atendido (um processo que renasce no mesmo boot não tira ninguém de
     * onde está), com a HOME segurada e sendo dono. [segura] e [dono] perguntam a outros processos: só rodam se o resto passou.
     */
    fun pedirCedo(agoraMs: Long, bootCount: Int, ultimoBoot: Int, segura: () -> Boolean, dono: () -> Boolean): Boolean =
        agoraMs in 0 until JANELA_BOOT_MS && bootCount >= 0 && bootCount != ultimoBoot && segura() && dono()

    /** Dentro do começo do boot ou antes da marca: só aí o religar do serviço olha quem está na frente. */
    fun confereAoConectar(agoraMs: Long, conferirAte: Long): Boolean = agoraMs < JANELA_BOOT_MS || agoraMs < conferirAte

    /** Quanto para trás (e para a frente) os eventos de uso contam (Home.frentePeloUso). */
    const val USO_JANELA_MS = 10 * 60_000L

    /**
     * Intervalo da consulta de eventos de uso em volta de [agoraMs] (relógio de parede), para trás e para a frente.
     * No boot da Sala (08/12/2026) o resume do launcherx aparece nos eventos com hora 4-13 s depois do wm_set_resumed_activity:
     * o evento é registrado atrasado, não com relógio adiantado (v491338: usagestats 02:10:26, wm 02:10:13.169). A janela
     * para a frente não resolve isso (o evento ainda não existe na consulta) e não atrapalha: só vale a ordem (frenteDosEventos).
     * O sinal rápido do boot é o título da janela (Home.frentePeloTitulo).
     */
    fun janelaDeUso(agoraMs: Long): Pair<Long, Long> = (agoraMs - USO_JANELA_MS) to (agoraMs + USO_JANELA_MS)
    /** Eventos de tela que dizem quem está na frente (os outros tipos ficam fora da lista). */
    val TIPOS_DE_TELA = setOf(UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED)

    /**
     * Regra pura (VigiaTeclasTest): em ordem de tempo, a última tela retomada que não foi pausada nem parada depois.
     * null = nenhuma (ou a última retomada já saiu). Só serve para o "launcherx na frente"; o resto confere pela janela.
     */
    fun frenteDosEventos(eventos: List<Pair<String, Int>>): String? {
        var frente: String? = null
        for ((pacote, tipo) in eventos) when (tipo) {
            UsageEvents.Event.ACTIVITY_RESUMED -> frente = pacote
            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> if (pacote == frente) frente = null
        }
        return frente
    }

    /**
     * Regra pura (VigiaTeclasTest): o título da janela de app ativa diz launcherx só quando é o rótulo da HomeActivity
     * dele, não vazio e diferente do nosso (se um dia coincidirem, não dá para saber de quem é: confere pela janela).
     */
    /** Uma janela de getWindows(), só com o que a regra usa. */
    data class Janela(val ativa: Boolean, val app: Boolean, val titulo: String?)

    /**
     * Regra pura (VigiaTeclasTest): o título da janela de app ATIVA; sem nenhuma ativa, o da janela de app do topo
     * (getWindows vem em ordem de camada, a do topo primeiro). Reboot real da v491429 com a TV dormindo antes: o título
     * não acertou e a conferência caiu no caminho lento (0,56 s). Hipótese não verificada: logo depois de acordar a
     * janela do launcherx ainda não tem o foco, então nenhuma é "ativa". O segundo do par diz se veio do topo.
     */
    fun tituloDaFrente(janelas: List<Janela>): Pair<String?, Boolean> {
        janelas.firstOrNull { it.ativa && it.app }?.let { return it.titulo to false }
        if (janelas.any { it.ativa }) return null to false   // outra coisa ativa (teclado, diálogo do sistema): não chuta
        return janelas.firstOrNull { it.app }?.titulo to true
    }

    /**
     * [pacoteNosso]: o que devolver quando o título é o NOSSO rótulo. Boot da Sala (10/12/2026, v495361): a janela ativa
     * já era a nossa ("Sofaly"), o título devolvia nada, a conferência caía nos eventos de uso (atrasados, ainda diziam
     * launcherx) e trocava sem motivo: a HOME pausava e retomava e a 1ª fala tocava duas vezes. Rótulos iguais: nada.
     */
    fun frentePeloTitulo(tituloAtivo: String?, rotuloHomeDele: String?, rotuloNosso: String?, pacoteNosso: String? = null): String? {
        val t = tituloAtivo?.trim().orEmpty()
        val dele = rotuloHomeDele?.trim().orEmpty()
        val nosso = rotuloNosso?.trim().orEmpty()
        if (t.isEmpty() || dele.isEmpty() || dele == nosso) return null
        return when (t) {
            dele -> Home.LAUNCHERX
            nosso -> pacoteNosso
            else -> null
        }
    }

    fun depoisDeAtualizar(servicoLigado: Boolean, naFrente: String?, tentativa: Int): AposAtualizar = when {
        servicoLigado && naFrente == Home.LAUNCHERX -> AposAtualizar.TROCAR
        servicoLigado && naFrente != null -> AposAtualizar.DEIXAR
        tentativa + 1 >= TENTATIVAS_APOS_ATUALIZAR -> AposAtualizar.DEIXAR
        else -> AposAtualizar.ESPERAR
    }
}
