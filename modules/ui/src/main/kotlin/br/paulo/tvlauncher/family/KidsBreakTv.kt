package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvNotice
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras

/**
 * O lado Android da pausa no modo infantil ([KidsBreak], 01/12/2026): usar X min seguidos, descansar Y.
 *
 * Mesmo jeito do [TempoTelaTv] (tempo de tela por dia): com X ligado, um relógio de 1 min na thread principal do
 * processo do serviço de acessibilidade conta o uso (tela acesa, modo infantil, app que conta na frente). Faltando
 * 2 min, avisa; chegou a pausa, o app da frente volta para a HOME com o aviso e cada app que abrir também (menos os
 * liberados da hora de dormir), até o descanso acabar sozinho. O PIN dos pais (o do painel) pula a pausa em Extras.
 * Quem chama: o serviço de acessibilidade, a cada janela ([janela]), e a ExtrasActivity (linhas e [pular]).
 */
object KidsBreakTv {
    private const val PASSO_MS = KidsBreak.PASSO_MS
    private val principal by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var armado = false
    @Volatile private var ultimoAviso = 0L
    /** O modo infantil mora num arquivo do player (parental.json): lido no máximo a cada 30 s, não a cada janela. */
    @Volatile private var infantilCache = false
    @Volatile private var infantilLidoEm = 0L
    // O que a criança está vendo mora no [ViewingFront] (:system): o tempo de tela por dia usa a mesma frente (caça
    // 02/12/2026). Não usa a classe do [JanelaNaFrente] direto porque um diálogo, o teclado ou a voz por cima do player
    // ficavam como "a frente" depois de fechar (o player não manda evento novo) e a pausa parava de contar (revisão do #801).

    fun usoMin(ctx: Context) = KidsBreak.usoValido(Extras.numero(ctx, KidsBreak.CHAVE_USO, KidsBreak.PADRAO_USO))
    fun descansoMin(ctx: Context) = KidsBreak.descansoValido(Extras.numero(ctx, KidsBreak.CHAVE_DESCANSO, KidsBreak.PADRAO_DESCANSO))

    /** Muda X ([delta] = +1/-1 nos degraus). Ligar ou desligar recomeça a conta. */
    fun mudarUso(ctx: Context, delta: Int) {
        val antes = usoMin(ctx)
        val novo = KidsBreak.proximo(KidsBreak.USOS, antes, delta)
        Extras.definirNumero(ctx, KidsBreak.CHAVE_USO, novo)
        if (antes == 0 || novo == 0) gravar(ctx, KidsBreak.INICIO, pendente = false)
    }

    fun mudarDescanso(ctx: Context, delta: Int) =
        Extras.definirNumero(ctx, KidsBreak.CHAVE_DESCANSO, KidsBreak.proximo(KidsBreak.DESCANSOS, descansoMin(ctx), delta))

    fun estado(ctx: Context): KidsBreak.Estado = KidsBreak.ler(Extras.texto(ctx, KidsBreak.CHAVE_ESTADO)).first
    /**
     * Grava o estado com a marca de agora. A hora do sistema só vai junto quando é a certa ([relogioValido]): antes do
     * NTP ela fica perto da data da imagem do sistema, e um reinício depois disso contava esse buraco como descanso
     * (revisão do #806). Com um reinício esperando a hora certa ([pendente]), guarda a hora de ANTES do reinício, a que
     * vai dizer quanto a TV ficou desligada. [pendente] null = mantém o que estava gravado.
     */
    private fun gravar(ctx: Context, e: KidsBreak.Estado, apagada: Boolean = !telaAcesa(ctx), pendente: Boolean? = null,
                       espera: KidsBreak.Espera? = null) {
        val texto = Extras.texto(ctx, KidsBreak.CHAVE_ESTADO)
        val esperando = pendente ?: KidsBreak.reinicioPendente(texto)
        val vistoNaEspera = if (!esperando) KidsBreak.Espera() else espera ?: KidsBreak.lerEspera(texto)
        val antes = KidsBreak.lerTique(texto).first
        val melhor = KidsBreak.lerMelhor(texto)
        val parede = when {
            esperando -> antes
            relogioValido(ctx, melhor) -> System.currentTimeMillis()
            else -> 0L
        }
        Extras.definirTexto(ctx, KidsBreak.CHAVE_ESTADO,
            KidsBreak.escrever(e, SystemClock.elapsedRealtime(), parede, apagada, esperando, contaBoot(ctx), melhor, vistoNaEspera))
    }

    /**
     * A hora do sistema é automática e já passou do build deste APK e da última hora certa gravada ([ultimaParede]):
     * [KidsBreak.relogioValido].
     */
    private fun relogioValido(ctx: Context, ultimaParede: Long = KidsBreak.lerMelhor(Extras.texto(ctx, KidsBreak.CHAVE_ESTADO))): Boolean =
        KidsBreak.relogioValido(System.currentTimeMillis(), br.paulo.tvlauncher.BuildConfig.VERSION_CODE, horaAutomatica(ctx), ultimaParede)

    /** Quantos boots o Android já contou (0 = não informa). */
    private fun contaBoot(ctx: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0)
    }.getOrDefault(0)

    /** Quando este processo armou o relógio (elapsedRealtime), para o 1º passo depois do boot. 0 = não armou. */
    @Volatile private var armadoEm = 0L

    /**
     * A hora do sistema vem da rede? Só aí ela mede quanto a TV ficou desligada: com a hora manual, a criança adiantava
     * o relógio e reiniciava para "descansar" (revisão do 2º turno do #801). Lida das Configurações (não precisa de dono).
     */
    private fun horaAutomatica(ctx: Context): Boolean = runCatching {
        android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.AUTO_TIME, 1) == 1
    }.getOrDefault(false)

    private fun telaAcesa(ctx: Context) = ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: false

    /** Nossos pacotes (o novo e o da ponte). */
    private val NOSSOS = setOf(br.paulo.tvlauncher.AppIdentity.NEW_PACKAGE, br.paulo.tvlauncher.AppIdentity.LEGACY_PACKAGE)

    /** Os teclados instalados (outros além do Gboard e do teclado do Google TV), lidos uma vez por processo. */
    @Volatile private var teclados: Set<String>? = null
    private fun teclados(ctx: Context): Set<String> = teclados ?: runCatching {
        ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.inputMethodList?.map { it.packageName }?.toSet()
    }.getOrNull().orEmpty().also { teclados = it }

    fun infantil(ctx: Context): Boolean {
        val agora = SystemClock.elapsedRealtime()
        if (infantilLidoEm == 0L || ClockAge.of(infantilLidoEm, agora) > 30_000L) {
            infantilCache = runCatching { PlayerArmazem.parental(ctx).infantil }.getOrDefault(infantilCache)
            infantilLidoEm = agora
        }
        return infantilCache
    }

    /** Está na pausa agora (X ligado, modo infantil e descansando)? */
    fun descansandoAgora(ctx: Context): Boolean = usoMin(ctx) > 0 && KidsBreak.descansando(estado(ctx)) && infantil(ctx)

    /** Conta na pausa? Regra própria ([KidsBreak.conta]): o nosso player e os jogos contam; a HOME e os ajustes não. */
    private fun conta(ctx: Context, pacote: String?, classe: String?): Boolean = KidsBreak.conta(pacote, classe,
        NOSSOS, br.paulo.tvlauncher.alarm.HoraDormir.ESSENCIAIS, HoraDormirTv.permitidos(ctx))

    /**
     * A janela das Configurações que está na frente é translúcida (o app de baixo segue tocando)? Gravada no onResume da
     * ConfigLauncherActivity pela janela que AQUELA instância montou no onCreate, não pela preferência de agora: trocar o
     * estilo com a tela aberta não muda a janela já montada (revisão do #812). null = nenhuma abriu neste processo.
     * Mora aqui (refatoração G, 02/12/2026; era da ConfigLauncherActivity): só a pausa infantil lê.
     */
    @Volatile var translucidaNaFrente: Boolean? = null

    /**
     * As nossas telas que ficam por cima sem mudar a frente; as Configurações só quando abrem como painel translúcido
     * (no Android 10 o SidePanel.janela não consegue torná-las opacas: setTranslucent só existe do 11 em diante).
     */
    private fun sobrepostos(ctx: Context): Set<String> =
        KidsBreak.sobrepostos(translucidaNaFrente ?: (android.os.Build.VERSION.SDK_INT < 30 ||
            runCatching { br.paulo.tvlauncher.home.ScreenStyle.panel(ctx) }.getOrDefault(true)))

    /**
     * Uma janela de [pacote] ([classe] = a Activity) apareceu: anota a frente das regras da família ([ViewingFront]) se
     * ela muda o que se vê. O serviço chama ANTES da hora de dormir, do tempo de tela e da pausa (caça 02/12/2026).
     */
    fun frente(servico: AccessibilityService, pacote: CharSequence?, classe: CharSequence?) {
        val p = pacote?.toString() ?: return
        val c = classe?.toString()
        if (KidsBreak.mudaAFrente(p, c, NOSSOS, teclados(servico), sobrepostos(servico))) ViewingFront.set(p, c)
    }

    /** Uma janela apareceu (a frente já anotada por [frente]): arma o relógio e, na pausa, fecha o app que conta. */
    fun janela(servico: AccessibilityService) {
        if (usoMin(servico) == 0) return
        armar(servico)
        if (!descansandoAgora(servico)) return
        // Põe a conta em dia antes de fechar: depois do sono profundo (o postDelayed para junto) ou de o processo
        // voltar, o relógio de 1 min ainda não andou e o descanso gravado está velho; sem isto, a TV prenderia a
        // criança na HOME até 1 min depois do fim. O tique usa o tempo desde a marca, então chamar fora de hora é exato.
        val marca = KidsBreak.ler(Extras.texto(servico, KidsBreak.CHAVE_ESTADO)).second
        // Depois de reiniciar a TV o passo é 0, mas o tempo desligada já pode ter encerrado o descanso: tique também.
        val texto = Extras.texto(servico, KidsBreak.CHAVE_ESTADO)
        if (KidsBreak.passoDesde(marca, SystemClock.elapsedRealtime()) > 5_000L || reiniciou(servico, texto, marca) ||
            KidsBreak.reinicioPendente(texto)) {
            tique(servico.applicationContext)
            if (!descansandoAgora(servico)) return
        }
        val (pacote, classe) = ViewingFront.atual()
        fecharNaPausa(servico, pacote, classe)
    }

    private fun fecharNaPausa(servico: AccessibilityService, pacote: String?, classe: String?) {
        if (!conta(servico, pacote, classe)) return
        servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        val agora = SystemClock.elapsedRealtime()
        if (ClockAge.of(ultimoAviso, agora) > 10_000) {
            ultimoAviso = agora
            avisar(servico, servico.getString(R.string.kids_break_now, KidsBreak.minutosDescanso(estado(servico))))
        }
    }

    private fun avisar(ctx: Context, texto: String) =
        TvNotice.show(ctx, ctx.getString(R.string.kids_break_title), texto, 8, sound = false, keepIfScreenOff = false,
            priority = NaoPerturbe.Tipo.REGRA)

    /**
     * O serviço de acessibilidade (re)conectou: o processo acabou de subir. Arma já, sem esperar uma janela nova: com o
     * processo morto por falta de memória e o YouTube tocando, nenhuma janela chegava e a criança via 2 h sem tique
     * (revisão do #806). A frente, até a 1ª janela, é a do [JanelaNaFrente]. Semeia a frente mesmo com a pausa
     * desligada: o tempo de tela por dia (TempoTelaTv.aoConectar, chamado logo depois) lê a mesma (caça 02/12/2026).
     */
    fun aoConectar(servico: AccessibilityService) {
        semearFrente(servico)
        if (usoMin(servico) > 0) armar(servico)
    }

    /**
     * Sem janela vista neste processo ainda, a frente vem das janelas que estão na tela agora (o serviço pode lê-las:
     * flagRetrieveInteractiveWindows): o app que estava tocando quando o processo morreu volta a contar já no 1º tique
     * (revisão do 3º turno). A classe não vem (a janela não diz a Activity): para outros apps não precisa; a nossa vem da tarefa.
     */
    private fun semearFrente(servico: AccessibilityService) {
        if (ViewingFront.pacote != null || JanelaNaFrente.pacote != null) return
        // O nosso player vive no processo ":player" e segue tocando quando só este morreu: a tela dele é a da nossa tarefa
        // do alto (o Android só conta as nossas tarefas). Sem a classe, contava como a HOME e as regras não o fechavam.
        val nossaTela by lazy {
            runCatching {
                @Suppress("DEPRECATION")
                servico.getSystemService(android.app.ActivityManager::class.java)?.getRunningTasks(1)?.firstOrNull()?.topActivity
            }.getOrNull()
        }
        fun classe(p: String?) = if (p in NOSSOS) nossaTela?.takeIf { it.packageName == p }?.className else null
        fun muda(p: String?) = KidsBreak.mudaAFrente(p, classe(p), NOSSOS, teclados(servico), sobrepostos(servico))
        val p = runCatching {
            servico.windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                .firstNotNullOfOrNull { w -> w.root?.packageName?.toString()?.takeIf { muda(it) } }
                ?: servico.rootInActiveWindow?.packageName?.toString()
        }.getOrNull() ?: return
        if (muda(p)) ViewingFront.set(p, classe(p))
    }

    /** A TV reiniciou desde o tique gravado: o elapsedRealtime voltou ou a conta de boots mudou. */
    private fun reiniciou(ctx: Context, texto: String?, marca: Long): Boolean =
        KidsBreak.reiniciou(marca, SystemClock.elapsedRealtime()) ||
            KidsBreak.reiniciouPelaConta(KidsBreak.lerBoot(texto), contaBoot(ctx))

    private fun armar(ctx: Context) {
        if (armado) return
        armado = true
        armadoEm = SystemClock.elapsedRealtime()
        val app = ctx.applicationContext
        // Processo novo (atualização, REINICIAR, falta de memória): a marca gravada é de antes da parada. Sem isto, o 1º
        // tique via um passo de dezenas de minutos e contava tudo como "a TV dormiu" = descanso, zerando o uso e pulando a
        // pausa (revisão do #797). Com a tela acesa, o processo parado não foi descanso: só renova a marca.
        // Mas a TV pode ter dormido a noite inteira com o processo parado (atualização de madrugada): os eventos de tela
        // do Android dizem quanto ela ficou apagada seguido ([KidsBreak.depoisDeParar], revisão do #801). Sem os eventos
        // (permissão de uso negada), fica o jeito antigo: com a tela acesa só renova a marca.
        val texto = Extras.texto(app, KidsBreak.CHAVE_ESTADO)
        val (antes, marca) = KidsBreak.ler(texto)
        val agora = SystemClock.elapsedRealtime()
        if (!reiniciou(app, texto, marca) && !KidsBreak.reinicioPendente(texto) && !KidsBreak.descansando(antes) &&
            KidsBreak.passoDesde(marca, agora) > KidsBreak.RENOVAR_MARCA_MS) {
            val (parede, apagadaAntes) = KidsBreak.lerTique(texto)
            val trechos = if (parede > 0L) trechosApagados(app, parede, apagadaAntes, antes.paradoMs) else null
            when {
                trechos != null -> gravar(app, KidsBreak.depoisDeParar(antes, trechos.first, descansoMin(app), trechos.second))
                telaAcesa(app) -> gravar(app, antes)
            }
        } else if (!reiniciou(app, texto, marca) && KidsBreak.reinicioPendente(texto) && !KidsBreak.descansando(antes) &&
            KidsBreak.passoDesde(marca, agora) > KidsBreak.RENOVAR_MARCA_MS) {
            // Processo novo no meio da espera da hora certa: o tempo parado não pode virar "tela apagada" na espera
            // ([KidsBreak.tiqueEspera]) e zerar a conta (revisão do #812). Sem hora certa não há eventos de tela que
            // digam o que houve: só renova a marca, guardando o que a espera já viu. No descanso não: lá o tempo parado
            // conta como descanso, como fora da espera.
            gravar(app, antes)
        }
        principal.postDelayed(object : Runnable {
            override fun run() {
                if (usoMin(app) == 0) { armado = false; return }
                tique(app)
                principal.postDelayed(this, PASSO_MS)
            }
        }, PASSO_MS)
    }

    /**
     * O maior trecho seguido de tela apagada desde [parede] (hora do sistema do último tique) e o que segue aberto agora,
     * pelos eventos de tela do Android (UsageStats: SCREEN_INTERACTIVE / SCREEN_NON_INTERACTIVE). null = sem como saber:
     * sem a permissão de uso (o queryEvents devolve vazio, não null, por isso a conferência antes) ou com a hora manual.
     */
    private fun trechosApagados(ctx: Context, parede: Long, apagadaAntes: Boolean, jaApagadaMs: Long): Pair<Long, Long>? = runCatching {
        if (!Uso.liberado(ctx) || !relogioValido(ctx)) return@runCatching null
        val agora = System.currentTimeMillis()
        if (agora <= parede) return@runCatching null
        val ev = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
            ?.queryEvents(parede, agora) ?: return@runCatching null
        val lista = ArrayList<Pair<Long, Boolean>>()
        val e = android.app.usage.UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                android.app.usage.UsageEvents.Event.SCREEN_INTERACTIVE -> lista += e.timeStamp to true
                android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE -> lista += e.timeStamp to false
            }
        }
        KidsBreak.trechosApagados(lista, parede, agora, apagadaAntes, jaApagadaMs)
    }.getOrNull()

    private fun tique(app: Context) {
        val texto = Extras.texto(app, KidsBreak.CHAVE_ESTADO)
        val (lido, marca) = KidsBreak.ler(texto)
        val agoraMs = SystemClock.elapsedRealtime()
        val reiniciou = reiniciou(app, texto, marca)
        val paredeAntes = KidsBreak.lerTique(texto).first
        // A TV reiniciou: o tempo desligada (pela hora do sistema) conta como descanso; menos de Y min (o "Reiniciar"
        // das Configurações) não zera o uso ([KidsBreak.depoisDeReiniciar], revisões do #797 e do #801). Sem a hora certa
        // ainda (antes do NTP), espera: o reinício fica pendente e se resolve no 1º tique com a hora certa (#806).
        val (antes, pendente) = KidsBreak.aoReiniciar(lido, reiniciou, KidsBreak.reinicioPendente(texto),
            paredeAntes, System.currentTimeMillis() - agoraMs, horaAutomatica(app), relogioValido(app, KidsBreak.lerMelhor(texto)),
            descansoMin(app), desdeBootMs = agoraMs, espera = KidsBreak.lerEspera(texto))
        val acesa = telaAcesa(app)
        // O tempo desde o último tique gravado (elapsedRealtime: não volta e ignora o relógio da TV). Depois de um
        // sono profundo vem grande (a TV dormiu = descansou); depois de reiniciar a TV, o tempo desde o boot.
        val passo = if (reiniciou) KidsBreak.passoDepoisDoBoot(agoraMs, armadoEm) else KidsBreak.passoDesde(marca, agoraMs)
        // A frente da pausa (sem os sobrepostos); antes da 1ª janela deste processo, a do JanelaNaFrente ou a da tela.
        if (ViewingFront.pacote == null && JanelaNaFrente.pacote == null) TvAccessibility.service?.let { semearFrente(it) }
        val (pacote, classe) = ViewingFront.atual()
        val infantil = infantil(app)
        val usando = acesa && infantil && conta(app, pacote, classe)
        // Esperando a hora certa fora do descanso: a conta não anda (o uso da véspera não pode dar a pausa antes de a
        // noite desligada contar como descanso; revisão do 3º turno). O uso de agora fica guardado à parte e entra na
        // conta quando o reinício se resolver (revisão do #812). O descanso, esse, segue correndo.
        if (pendente && !KidsBreak.descansando(antes)) {
            val visto = KidsBreak.tiqueEspera(if (reiniciou) KidsBreak.Espera() else KidsBreak.lerEspera(texto),
                passo, acesa, usando, descansoMin(app))
            gravar(app, antes, apagada = !acesa, pendente = true, espera = visto); return
        }
        // O reinício encerrou o descanso (a TV ficou desligada mais que o que faltava): avisa que acabou.
        val liberouNoReinicio = KidsBreak.descansando(lido) && !KidsBreak.descansando(antes)
        val p = KidsBreak.tique(antes, passo, acesa, usando, usoMin(app), descansoMin(app))
        gravar(app, p.estado, apagada = !acesa, pendente = pendente)
        if (!infantil) return   // fora do modo infantil a conta segue (a tela apagada ainda zera), mas sem avisos
        when (p.evento) {
            KidsBreak.Evento.AVISAR -> avisar(app, app.getString(R.string.kids_break_2min))
            KidsBreak.Evento.DESCANSAR -> {
                ultimoAviso = SystemClock.elapsedRealtime()
                avisar(app, app.getString(R.string.kids_break_now, KidsBreak.minutosDescanso(p.estado)))
                val servico = TvAccessibility.service
                if (servico != null && conta(app, pacote, classe))
                    servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            }
            KidsBreak.Evento.LIBERAR -> avisar(app, app.getString(R.string.kids_break_over))
            KidsBreak.Evento.NADA -> if (liberouNoReinicio) avisar(app, app.getString(R.string.kids_break_over))
        }
    }

    /**
     * Pula a pausa de agora com o PIN dos pais (o do painel; o das crianças não vale), com as mesmas tentativas das
     * Configurações. Sem PIN definido não há o que pedir (como as outras regras da família): pula direto.
     * [aoFim] recebe true se pulou.
     */
    fun pular(act: Activity, aoFim: (Boolean) -> Unit) {
        if (!KidsBreak.descansando(estado(act))) { aoFim(false); return }
        val fazer = {
            gravar(act, KidsBreak.pular(), pendente = false)
            TvNotice.quick(act, act.getString(R.string.kids_break_title), act.getString(R.string.kids_break_skipped), 5)
            aoFim(true)
        }
        if (!PainelArmazem.temPin(act)) { fazer(); return }
        PerfilCriancaTv.pedirPinPais(act, act.getString(R.string.kids_break_pin)) { certo -> if (certo) fazer() else aoFim(false) }
    }
}
