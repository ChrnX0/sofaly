package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.DeviceName
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.TvScreens
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.resources.R

/**
 * A conta AdGuard DNS do dono, do lado da TV (27/11/2026). Liga as peças que já existiam:
 * - DNS privado ([Dns]) com a rede de segurança ([DnsSeguro]): se o servidor novo não resolver nomes em ~27 s, volta ao
 *   que estava antes, sozinho.
 * - Diagnóstico: o resumo das últimas 24 h ([resumo]).
 * A lógica (pedidos, horário, a trava "só o servidor da TV") está em [AdGuardDns], testada no PC.
 * Tudo aqui faz rede: chamar FORA da thread da tela.
 */
object AdGuardTv {
    private const val TAG = "TvLauncher.AdGuard"
    /** Ação do alarme do fim da pausa (AdGuardPauseReceiver, no app). O texto é o de antes: alarmes já agendados batem nele. */
    const val ACAO_RETOMAR = "br.paulo.tvlauncher.ADGUARD_RETOMAR"
    private const val CACHE_RESUMO_MS = 5 * 60_000L
    @Volatile private var cacheResumo: Pair<Long, AdGuardDns.Resumo>? = null

    private fun api(ctx: Context): AdGuardDns.Api =
        AdGuardDns.Api(AdGuardStore.chave(ctx) ?: throw AdGuardDns.Falha(AdGuardDns.Erro.CHAVE_RECUSADA))

    private fun nomeTv(ctx: Context): String =
        DeviceName.or(ctx, "TV")

    /**
     * Cria (ou reencontra) o servidor e o aparelho da TV na conta e liga o DNS privado nele. Devolve false se o DNS
     * novo não resolveu nomes e a TV voltou ao DNS de antes (a ligação na conta fica feita).
     */
    @Synchronized
    fun ligar(ctx: Context): Boolean {
        val l = AdGuardDns.ligar(api(ctx), nomeTv(ctx), AdGuardStore.servidorId(ctx), AdGuardStore.aparelhoId(ctx))
        AdGuardStore.guardarLigacao(ctx, l)
        val antes = Dns.atual(ctx)
        AdGuardStore.guardarDnsAnterior(ctx, antes)
        esquecerPausa(ctx)   // ligar de novo no meio de uma pausa: o bloqueio volta agora, o alarme fica sem função
        val novo = Dns.Estado(Dns.Modo.HOST, l.hostDot)
        if (!Dns.aplicar(ctx, Dns.Modo.HOST, l.hostDot)) throw AdGuardDns.Falha(AdGuardDns.Erro.OUTRO)
        Dns.salvar(ctx, Dns.Servidor(ctx.getString(br.paulo.tvlauncher.resources.R.string.dns_adguard_pessoal), l.hostDot))
        val voltou = DnsSeguro.conferirDepoisDeTrocar(ctx, antes, novo)
        Log.i(TAG, "ligada à conta; DNS privado ${if (voltou) "não resolveu, voltei" else "ok"}")
        sincronizarFamilia(ctx, forcar = true)
        return !voltou
    }

    /** Desliga na TV: volta o DNS de antes e apaga a chave. A conta AdGuard não é alterada. */
    @Synchronized
    fun desligar(ctx: Context) {
        val host = AdGuardStore.hostDot(ctx)
        val antes = AdGuardStore.dnsAnterior(ctx) ?: Dns.Estado(Dns.Modo.AUTOMATICO, null)
        // Caído, o AdGuard já saiu do DNS (ficou o Automático) e a marca da queda o traria de volta depois de desligado.
        val caiu = host != null && Dns.servidorQueCaiu(ctx).equals(host, ignoreCase = true)
        val noAdGuard = host != null && Dns.atual(ctx).let { it.modo == Dns.Modo.HOST && it.host.equals(host, true) }
        if (caiu) Dns.esquecerQueCaiu(ctx)
        if (caiu || noAdGuard) Dns.aplicar(ctx, antes.modo, antes.host)
        esquecerPausa(ctx)   // pausado, o DNS já está no de antes; só o alarme precisa sair
        AdGuardStore.esquecer(ctx)
        cacheResumo = null
    }

    /**
     * As regras da Família de agora, no formato que vai para o DNS. SEM horário (28/11/2026, teste na Sala): o
     * screen_time_schedule do AdGuard não corta a internet, só diz QUANDO as regras dos pais valem, e é lido em UTC.
     * Mandar a hora de dormir ali desligava o controle dos pais durante o dia. A hora de dormir fica só na TV
     * (HoraDormirTv); no DNS as regras valem o dia todo.
     */
    fun regras(ctx: Context): AdGuardDns.RegrasFamilia =
        AdGuardDns.RegrasFamilia(AdGuardStore.familiaLigada(ctx), emptyList(), AdGuardStore.servicos(ctx),
            AdGuardStore.youtubeSeguro(ctx), AdGuardStore.buscaSegura(ctx), AdGuardStore.bloquearAdulto(ctx))

    private fun assinatura(r: AdGuardDns.RegrasFamilia) =
        "${r.ligado}|${r.janelasDormir}|${r.servicosBloqueados.sorted()}|${r.youtubeSeguro}|${r.buscaSegura}|${r.bloquearAdulto}"

    /**
     * Grava as regras da Família no servidor da TV, só se mudaram desde a última vez (ou [forcar]). Quem chama: o painel
     * ao salvar, a ligação e a rodada diária. Erro fica guardado para o painel mostrar; nunca derruba quem chamou.
     */
    fun sincronizarFamilia(ctx: Context, forcar: Boolean = false): AdGuardDns.Erro? {
        if (!AdGuardStore.ligada(ctx)) return null
        val r = regras(ctx)
        val a = assinatura(r)
        if (!forcar && a == AdGuardStore.assinatura(ctx)) return null
        return try {
            AdGuardDns.aplicarFamilia(api(ctx), AdGuardStore.servidorId(ctx)!!, r)
            AdGuardStore.guardarAssinatura(ctx, a); AdGuardStore.guardarSincronia(ctx, "ok"); null
        } catch (e: AdGuardDns.Falha) {
            AdGuardStore.guardarSincronia(ctx, e.erro.name); Log.w(TAG, "família não gravada: ${e.erro}"); e.erro
        }
    }

    /** Consultas e bloqueios das últimas 24 h no servidor da TV (5 min de cache). Null se não está ligada. */
    fun resumo(ctx: Context, forcar: Boolean = false): AdGuardDns.Resumo? {
        if (!AdGuardStore.ligada(ctx)) return null
        val c = cacheResumo
        if (!forcar && c != null && ClockAge.of(c.first) < CACHE_RESUMO_MS) return c.second
        val r = api(ctx).resumo24h(AdGuardStore.servidorId(ctx)!!)
        cacheResumo = System.currentTimeMillis() to r
        return r
    }

    fun servicos(ctx: Context): List<AdGuardDns.Servico> = api(ctx).servicos()

    // ---------------------------------------------------------------- pausa de 5 minutos (AdGuardPause, 01/12/2026)
    // ligar, desligar, pausar, retomar e conferirPausa são @Synchronized: o alarme, o painel e a tela de Diagnóstico
    // rodam em threads diferentes, e um "Esquecer" no meio de um retomar deixaria a TV no AdGuard sem chave guardada.

    /** Sem rede, quanto esperar para tentar devolver o bloqueio de novo. */
    private const val TENTAR_DE_NOVO_MS = 60_000L

    /** O DNS da TV está no servidor do AdGuard agora? Só então há o que pausar. */
    fun dnsAtivo(ctx: Context): Boolean {
        val host = AdGuardStore.hostDot(ctx) ?: return false
        return Dns.atual(ctx).let { it.modo == Dns.Modo.HOST && it.host.equals(host, ignoreCase = true) }
    }

    /**
     * Para onde a TV vai durante a pausa: o DNS de antes de ligar. Se esse "antes" for o próprio AdGuard (ligou duas
     * vezes), vai para o automático, para a pausa liberar de verdade.
     */
    private fun dnsDaPausa(ctx: Context): Dns.Estado {
        val host = AdGuardStore.hostDot(ctx)
        val a = AdGuardStore.dnsAnterior(ctx)
        return if (a == null || (a.modo == Dns.Modo.HOST && a.host.equals(host, ignoreCase = true))) Dns.Estado(Dns.Modo.AUTOMATICO, null) else a
    }

    /**
     * O DNS de agora ainda é o que a pausa pôs? Também vale o reserva ou o automático quando foi a rede de segurança
     * ([Dns.voltarAoAutomaticoSeQuebrado]) que trocou o servidor fixo da pausa por eles: isso não é escolha da pessoa
     * ([Dns.servidorQueCaiu] só devolve algo enquanto o sistema segue no estado que a queda pôs).
     */
    private fun aindaDaPausa(ctx: Context, atual: Dns.Estado, pausa: Dns.Estado): Boolean =
        DnsSeguro.igual(atual, pausa) || (Dns.servidorQueCaiu(ctx).let { caiu ->
            // A rede de segurança derrubou o servidor fixo da pausa, ou o próprio AdGuard no meio de uma tentativa de
            // volta (revisão do #794): nenhum dos dois é escolha da pessoa.
            (pausa.modo == Dns.Modo.HOST && caiu.equals(pausa.host, ignoreCase = true)) ||
                caiu.equals(AdGuardStore.hostDot(ctx), ignoreCase = true)
        })

    /**
     * A última volta que falhou foi por falta de rede (não por culpa do AdGuard)? O OK manual do Diagnóstico usa isso
     * para dizer a causa certa.
     */
    @Volatile var ultimaFalhaFoiRede = false
        private set

    /** Sem rede ativa (logo depois do boot, Wi-Fi caído): o teste de resolução falharia na hora, sem dizer nada do DNS. */
    private fun semRede(ctx: Context): Boolean =
        ctx.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork == null

    /** O alarme que devolve o bloqueio. Explícito (pelo nome da classe, mesmo componente de antes), para o receiver não exportado. */
    private fun pendente(ctx: Context): PendingIntent = PendingIntent.getBroadcast(ctx, 7303,
        Intent().setClassName(ctx, TvScreens.className(TvScreens.ADGUARD_PAUSE_RECEIVER)).setAction(ACAO_RETOMAR),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * Agenda o alarme para daqui a [emMs]. Relógio desde o boot (ELAPSED_REALTIME), não a hora do dia: se o NTP
     * acertar a hora para trás no meio da pausa, ela continua durando 5 minutos. Devolve false se não agendou.
     */
    private fun agendar(ctx: Context, emMs: Long): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        val quando = SystemClock.elapsedRealtime() + emMs
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, pendente(ctx))
            else am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, pendente(ctx))
            true
        } catch (e: Exception) { Log.w(TAG, "pausa: alarme não agendado (${e.safeSummary()}); volta quando o launcher reabrir ou no painel"); false }
    }

    /**
     * Pausa o bloqueio por [AdGuardPause.PAUSA_MS]: a TV volta ao DNS de antes e um alarme devolve o AdGuard. Porquê:
     * um app ou site que não abre por causa do DNS ganha uma saída de um OK. Só pausa se a conta está ligada E o DNS da
     * TV está no AdGuard agora. Devolve até quando, ou null se não pausou. FORA da thread da tela.
     */
    @Synchronized
    fun pausar(ctx: Context): Long? {
        if (!AdGuardStore.ligada(ctx) || !dnsAtivo(ctx)) return null
        val antes = dnsDaPausa(ctx)
        if (!Dns.aplicar(ctx, antes.modo, antes.host)) { Log.w(TAG, "pausa: não consegui trocar o DNS"); return null }
        // A marca "caiu_de" de uma queda antiga não pode valer para esta pausa (revisão do #799): o aindaDaPausa a usa
        // para aceitar o automático como obra da rede de segurança, e uma marca velha engolia a troca que a pessoa fez à
        // mão no Android. A partir daqui, só uma queda DESTA pausa (servidor da pausa ou o AdGuard numa volta) grava.
        Dns.esquecerQueCaiu(ctx)
        val ate = AdGuardPause.ate(System.currentTimeMillis())
        AdGuardStore.guardarPausa(ctx, ate, antes)
        agendar(ctx, ate - System.currentTimeMillis())
        // O "antes" é gravado uma vez só, ao ligar: pode ser um servidor fixo de semanas atrás que já não responde. Se
        // não resolver, a pausa usa o automático, e é ele que o retomar espera encontrar.
        if (antes.modo == Dns.Modo.HOST && !semRede(ctx) &&
            DnsSeguro.conferirDepoisDeTrocar(ctx, Dns.Estado(Dns.Modo.AUTOMATICO, null), antes))
            AdGuardStore.guardarPausa(ctx, ate, Dns.Estado(Dns.Modo.AUTOMATICO, null))
        Log.i(TAG, "bloqueio pausado por ${AdGuardPause.PAUSA_MS / 60_000} min")
        return ate
    }

    /**
     * Devolve o bloqueio (alarme, abertura do launcher, painel ou o OK na TV). Só regrava o AdGuard se a conta continua
     * ligada e o DNS ainda é o que a pausa pôs (se a pessoa trocou o DNS à mão nesse meio-tempo, a escolha dela fica).
     * Depois confere com [DnsSeguro], como o [ligar]: se o AdGuard não resolver, a TV volta ao DNS da pausa. Nunca deixa
     * a TV sem DNS. Devolve true se o AdGuard voltou. FORA da thread da tela.
     *
     * Nada aqui desiste da volta (revisão de 01/12/2026): com a Família ligada, desistir deixava a TV sem o filtro das
     * crianças, em silêncio. Sem rede, a pausa fica guardada e o alarme tenta de novo em 1 minuto. Com rede, mas o
     * AdGuard sem responder (ou o DNS não gravou, ou deu erro), a pausa fica guardada, a TV avisa na 1ª falha e o
     * alarme tenta de novo com espera crescente ([AdGuardPause.recuoMs]: 1, 2, 4... até 30 min). Antes de trocar o DNS,
     * confere se o nome do servidor do AdGuard resolve: se nem isso, nem troca (não derruba a internet da TV por ~27 s
     * à toa).
     */
    @Synchronized
    fun retomar(ctx: Context): Boolean {
        ultimaFalhaFoiRede = false
        if (AdGuardStore.pausaAte(ctx) == null) return false
        val host = AdGuardStore.hostDot(ctx)
        if (!AdGuardStore.ligada(ctx) || host == null) { esquecerPausa(ctx); return false }
        val pausa = AdGuardStore.dnsPostoNaPausa(ctx) ?: dnsDaPausa(ctx)
        val atual = Dns.atual(ctx)
        if (!aindaDaPausa(ctx, atual, pausa)) {
            esquecerPausa(ctx); Log.i(TAG, "retomar: o DNS mudou durante a pausa; deixo como está"); return false
        }
        if (semRede(ctx)) { Log.i(TAG, "retomar: sem rede; tento de novo em 1 min"); redeFora(ctx); return false }
        return try {
            if (!servidorTemNome(ctx, host)) {
                // Wi-Fi ligado sem internet também cai aqui: se nem um nome comum resolve, é a rede, não o AdGuard
                // (1 min, sem contar falha; senão a volta esperaria até 30 min depois de a internet voltar).
                if (Dns.testarResolucao(ctx) == null) {
                    Log.i(TAG, "retomar: a rede não resolve nomes; tento de novo em 1 min"); redeFora(ctx); return false
                }
                tentarDepois(ctx, "o nome do servidor do AdGuard não resolve"); return false
            }
            if (!Dns.aplicar(ctx, Dns.Modo.HOST, host)) { tentarDepois(ctx, "não consegui gravar o DNS"); return false }
            val voltou = DnsSeguro.conferirDepoisDeTrocar(ctx, atual, Dns.Estado(Dns.Modo.HOST, host))
            if (voltou && Dns.testarResolucao(ctx) == null) {
                Log.i(TAG, "retomar: nem o DNS de antes resolve (rede fora?); tento de novo em 1 min")
                redeFora(ctx)
                return false
            }
            if (voltou) { tentarDepois(ctx, "o AdGuard não resolveu; voltei ao DNS de antes"); return false }
            // "Não voltou" não basta (revisão do #794): o DnsSeguro também devolve false quando o DNS mudou no meio do
            // teste (a rede de segurança ao voltar para a HOME) ou quando a volta ao DNS de antes não gravou. Sucesso
            // = o DNS da TV É o AdGuard agora E resolve nomes.
            val agora = Dns.atual(ctx)
            if (!DnsSeguro.igual(agora, Dns.Estado(Dns.Modo.HOST, host))) {
                tentarDepois(ctx, "o DNS mudou durante o teste (${agora.modo})"); return false
            }
            if (Dns.testarResolucao(ctx) == null) {
                runCatching { Dns.aplicar(ctx, atual.modo, atual.host) }   // nunca deixa a TV num DNS que não resolve
                tentarDepois(ctx, "o AdGuard ficou gravado sem resolver; voltei ao DNS de antes"); return false
            }
            esquecerPausa(ctx)
            Dns.esquecerQueCaiu(ctx)   // a volta deu certo: nenhuma queda desta pausa vale mais
            Log.i(TAG, "bloqueio de volta")
            true
        } catch (e: Exception) {
            Log.w(TAG, "retomar falhou (${e.javaClass.simpleName}); deixo o DNS de antes")
            runCatching { Dns.aplicar(ctx, atual.modo, atual.host) }
            tentarDepois(ctx, "erro ${e.javaClass.simpleName}")
            false
        }
    }

    /** A volta falhou por falta de rede: tenta em 1 minuto, sem contar falha do AdGuard. */
    private fun redeFora(ctx: Context) {
        ultimaFalhaFoiRede = true
        agendar(ctx, TENTAR_DE_NOVO_MS)
    }

    /**
     * A volta do bloqueio falhou com a rede no ar: guarda a pausa, agenda a próxima tentativa com espera crescente e,
     * na 1ª falha, avisa na tela (quem pausou pode estar contando com o filtro de volta, e era isso que sumia calado).
     */
    private fun tentarDepois(ctx: Context, motivo: String) {
        val falhas = AdGuardStore.somarFalhaDaPausa(ctx)
        val espera = AdGuardPause.recuoMs(falhas)
        Log.w(TAG, "retomar: $motivo; tento de novo em ${espera / 60_000} min (falha ${falhas + 1})")
        if (!agendar(ctx, espera)) Log.w(TAG, "retomar: sem alarme; a próxima tentativa fica para quando o launcher reabrir")
        // Aviso que não se perde: vai para a central de avisos e, com a tela apagada, espera ela acender (o rapido era
        // descartado no modo jogo ou com a tela apagada, e só a 1ª falha avisa; revisão de 01/12/2026).
        if (falhas == 0) runCatching {
            TvNotice.show(ctx, "AdGuard DNS", ctx.getString(R.string.adg_volta_falhou), 8,
                sound = false, keepIfScreenOff = true)
        }
    }

    /** O nome do servidor DoT do AdGuard resolve pelo DNS de agora (sem cache)? Sem isso o DNS privado não sobe. */
    private fun servidorTemNome(ctx: Context, host: String): Boolean {
        val rede = ctx.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork ?: return false
        return Dns.resolverSemCache(rede, host) != null
    }

    /**
     * A cada processo novo do launcher (LauncherApp: boot, atualização ou parada forçada, que apagam os alarmes):
     * pausa vencida volta já; pausa que ainda vale ganha o alarme de novo. FORA da thread da tela.
     */
    @Synchronized
    fun conferirPausa(ctx: Context) {
        when (val e = AdGuardPause.estado(System.currentTimeMillis(), AdGuardStore.pausaAte(ctx))) {
            AdGuardPause.Estado.Ativa -> Unit
            AdGuardPause.Estado.Venceu -> retomar(ctx)
            is AdGuardPause.Estado.Pausada -> if (!agendar(ctx, e.faltaMs)) retomar(ctx)
        }
    }

    /** Apaga a pausa e o alarme, sem mexer no DNS (quem chama cuida dele). */
    private fun esquecerPausa(ctx: Context) {
        AdGuardStore.guardarPausa(ctx, null)
        runCatching { ctx.getSystemService(AlarmManager::class.java)?.cancel(pendente(ctx)) }
    }
}
