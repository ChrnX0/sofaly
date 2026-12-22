package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.MeuTimeAdiante
import br.paulo.tvlauncher.games.ProximoJogo
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.ContaApagada
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import java.io.RandomAccessFile

/**
 * Lembretes da grade na TV (12/11/2026, ideia 1). A regra fica em [Lembretes]; aqui o que mexe no Android:
 *  - a lista mora num arquivo (files/lembretes.json), e não em SharedPreferences, porque o guia em grade roda no processo
 *    ":player" e a HOME no principal: os dois escrevem, e cada escrita tranca o arquivo ([editar], trava entre processos);
 *  - um alarme do Android acorda o LembreteReceiver 2 min antes do próximo programa;
 *  - na hora: com a tela acesa, a LembreteActivity pergunta "Assistir?". Com a tela apagada, só o lembrete marcado
 *    À MÃO acorda a TV (quem marcou quer ver); o do "Meu time" não acende a TV de madrugada sozinho.
 * Os dois moram no :app (manifesto) e são chamados pelo nome ([TvScreens.REMINDER_RECEIVER], [TvScreens.REMINDER_SCREEN];
 * refatoração G, 02/12/2026): mesmo componente e mesmo código 41 do alarme, então o alarme já armado na TV segue valendo.
 */
object LembretesTv {
    private const val TAG = "TvLauncher.Lembrete"
    const val CHAVE_PALAVRAS = "lembrete_palavras"   // nas prefs "extras" (só o processo principal lê)
    const val ACAO_AVISAR = "br.paulo.tvlauncher.LEMBRETE_AVISAR"
    const val ACAO_VARRER = "br.paulo.tvlauncher.LEMBRETE_VARRER"

    private fun arquivo(ctx: Context) = File(ctx.filesDir, "lembretes.json")
    private fun trava(ctx: Context) = File(ctx.filesDir, "lembretes.lock")

    /** Para mostrar: sem arquivo OU sem conseguir ler = vazia. Quem decide algo pela lista vazia usa [listarOuNull]. */
    fun listar(ctx: Context): List<Lembretes.Lembrete> = listarOuNull(ctx).orEmpty()

    /** Null = o arquivo existe e não deu para ler agora. */
    fun listarOuNull(ctx: Context): List<Lembretes.Lembrete>? {
        val f = arquivo(ctx)
        val texto = StoredFile.read(f)
        return if (texto == null && f.exists()) null else Lembretes.deJson(texto)
    }

    /**
     * Lê, aplica [mudar] e grava, trancando o arquivo contra o outro processo. Devolve a lista nova, ou null se não leu
     * ou não gravou (então o arquivo fica como estava).
     */
    fun editar(ctx: Context, mudar: (List<Lembretes.Lembrete>) -> List<Lembretes.Lembrete>): List<Lembretes.Lembrete>? {
        val app = ctx.applicationContext
        return synchronized(this) {
            RandomAccessFile(trava(app), "rw").use { raf ->
                raf.channel.lock().use {
                    val f = arquivo(app)
                    val antes = listarOuNull(app)
                    if (antes == null || !StoredFile.mayReplace(f)) return@use null
                    val nova = mudar(antes)
                    nova.takeIf { PlayerCarga.gravarAtomico(f, Lembretes.paraJson(it)) }
                }
            }
        }
    }

    fun palavras(ctx: Context): List<String> = Lembretes.lerPalavras(Extras.texto(ctx, CHAVE_PALAVRAS))

    fun definirPalavras(ctx: Context, texto: String) {
        Extras.definirTexto(ctx, CHAVE_PALAVRAS, Lembretes.lerPalavras(texto).joinToString(", "))
        copiarPalavras(ctx, palavras(ctx))
        varrerDepois(ctx)
    }

    // Cópia das palavras em arquivo (ideia 16): o guia é baixado no ":player", que não vê as prefs do processo principal
    // atualizadas. O principal grava a cópia ao salvar e a cada varredura; o player só lê.
    private fun arquivoPalavras(ctx: Context) = File(ctx.applicationContext.filesDir, "meutime_palavras.txt")

    private fun copiarPalavras(ctx: Context, lista: List<String>) {
        val texto = lista.joinToString(", ")
        if (runCatching { arquivoPalavras(ctx).readText() }.getOrNull() != texto) PlayerCarga.gravarAtomico(arquivoPalavras(ctx), texto)
    }

    /** As palavras do "Meu time" para quem baixa o guia (qualquer processo). Sem a cópia ainda: as prefs deste processo. */
    fun palavrasParaGuia(ctx: Context): List<String> =
        runCatching { Lembretes.lerPalavras(arquivoPalavras(ctx).readText()) }.getOrNull() ?: palavras(ctx)

    /**
     * OK num programa futuro do guia em grade: marca ou desmarca. Chamar FORA da thread da tela (disco).
     * Devolve true se ficou marcado, false se desmarcou, null se não deu para salvar.
     */
    fun alternar(ctx: Context, canal: Canal, p: Programa): Boolean? {
        var marcou = false
        val salvo = editar(ctx) { l ->
            val (nova, sim) = Lembretes.alternar(Lembretes.limpar(l, System.currentTimeMillis()),
                Lembretes.Lembrete(canal.id, canal.nome, p.titulo, p.inicio, p.fim))
            marcou = sim; nova
        }
        agendar(ctx)
        return if (salvo == null) null else marcou
    }

    /**
     * Guia (ideia 85): "Me avise" ([Lembretes.MODO_AVISAR]), "Troque sozinho na hora" ([Lembretes.MODO_TROCAR]) ou
     * nada. FORA da thread da tela (disco). False = não deu para salvar.
     */
    fun definir(ctx: Context, canal: Canal, p: Programa, modo: Int): Boolean {
        val salvo = editar(ctx) { l -> Lembretes.definir(Lembretes.limpar(l, System.currentTimeMillis()),
            Lembretes.Lembrete(canal.id, canal.nome, p.titulo, p.inicio, p.fim), modo) }
        agendar(ctx)
        return salvo != null
    }

    /** Apaga um lembrete (painel, MCP). */
    fun apagar(ctx: Context, chave: String): Boolean {
        var achou = false
        val salvo = editar(ctx) { l -> achou = l.any { it.chave == chave }; l.filterNot { it.chave == chave } }
        agendar(ctx)
        return achou && salvo != null
    }

    /** Os marcados à mão que só existem na [conta]: a confirmação de apagar diz quantos vão junto. Lê disco. */
    fun perdidosCom(ctx: Context, conta: String, canais: () -> List<Canal>): Int {
        val dela = listar(ctx).filter { it.manual && it.fim > System.currentTimeMillis() && ContaApagada.daConta(it.canalId, conta) }
        if (dela.isEmpty()) return 0
        val outros = canais()
        return dela.count { ContaApagada.substituto(conta, it.canalNome, outros) == null }
    }

    /** A [conta] foi apagada. Os automáticos se refazem na varredura seguinte, já sem ela. */
    fun contaApagada(ctx: Context, conta: String, canais: () -> List<Canal>) {
        if (listar(ctx).none { ContaApagada.daConta(it.canalId, conta) }) return
        val outros = canais()
        editar(ctx) { l -> ContaApagada.mover(l, conta, outros, { it.canalId }, { it.canalNome }, { it.inicio }) { x, novo -> x.copy(canalId = novo) } }
        agendar(ctx)
        varrerDepois(ctx)
    }

    /**
     * Pede ao processo principal para refazer os lembretes automáticos (pode ser chamado do ":player", que não enxerga as
     * palavras salvas: as SharedPreferences não se atualizam entre processos).
     */
    fun varrerDepois(ctx: Context) {
        runCatching {
            ctx.sendBroadcast(TvScreens.intent(ctx, TvScreens.REMINDER_RECEIVER).setAction(ACAO_VARRER))
        }
    }

    /**
     * Lê o guia guardado e refaz os automáticos (as palavras do "Meu time"). Disco: FORA da thread da tela.
     * Canal bloqueado pelo controle parental não gera lembrete.
     */
    fun varrer(ctx: Context): Int {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        val palavras = palavras(app)
        copiarPalavras(app, palavras)
        val candidatos = ArrayList<Lembretes.Candidato>()
        if (palavras.isNotEmpty()) {
            val regras = runCatching { PlayerArmazem.parental(app) }.getOrNull()
            val porGuia = PlayerCarga.canaisDoCache(app)
                .filter { it.guiaId.isNotEmpty() && (regras == null || !ControleParental.bloqueado(it, regras)) }
                .groupBy { it.guiaId }
            PlayerCarga.varrerGuia(app, agora, agora + Lembretes.HORIZONTE_MS) { p ->
                // Só guarda o que casa (o guia pode ter dezenas de milhares de programas).
                if (palavras.none { Lembretes.casa(p.titulo, it) }) return@varrerGuia
                porGuia[p.guiaId]?.minByOrNull { it.numero }?.let { c ->
                    candidatos += Lembretes.Candidato(c.id, c.nome, c.numero, p)
                }
            }
            // Ideia 16: as partidas além das ~14 h do guia (até 7 dias), guardadas à parte no último download.
            // O mesmo jogo vindo do guia e da lista vira um lembrete só (Lembretes.gerar junta por título e início).
            for (pa in MeuTimeAdiante.validas(PlayerCarga.partidasAdiante(app), palavras, agora)) {
                porGuia[pa.guiaId]?.minByOrNull { it.numero }?.let { c ->
                    candidatos += Lembretes.Candidato(c.id, c.nome, c.numero, Programa(pa.guiaId, pa.inicio, pa.fim, pa.titulo))
                }
            }
        }
        val nova = editar(app) { l -> Lembretes.gerar(l, candidatos.asSequence(), palavras, agora) }
        agendar(app)
        Log.i(TAG, "varredura: ${palavras.size} palavras, ${candidatos.size} programas, ${nova?.size ?: "sem salvar"} lembretes")
        return nova.orEmpty().count { !it.manual }
    }

    private fun pendente(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 41, TvScreens.intent(ctx, TvScreens.REMINDER_RECEIVER).setAction(ACAO_AVISAR),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** (Re)agenda o próximo aviso. Sem nada por avisar, cancela. Idempotente. */
    fun agendar(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        // Sem conseguir ler não se sabe se há lembrete: o alarme já armado (e o plano no servidor) ficam como estão.
        val lista = listarOuNull(ctx) ?: return
        val quando = Lembretes.proximoAviso(lista, System.currentTimeMillis())
        LembretesPush.sincronizarDepois(ctx)   // 15/12: o servidor avisa o celular mesmo com a TV desligada (desligado por padrão)
        if (quando == null) { am.cancel(pendente(ctx)); return }
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(ctx))
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(ctx))
        }
    }

    /** O alarme tocou: avisa os devidos e agenda o próximo. */
    fun avisar(ctx: Context) {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        val devidos = Lembretes.devidos(listar(app), agora)
        if (devidos.isNotEmpty()) {
            Gatilhos.disparar(app, Gatilhos.Evento.PROGRAMA_COMECOU)   // elevação 10.6 / 5.10: programa marcado no guia começou
            // A Sofy fica sabendo (ideia 24): "auto" = veio do Meu time / palavra; sem título (histórico de quem assiste).
            runCatching { br.paulo.tvlauncher.observer.SofyBusTv.emit(app, br.paulo.tvlauncher.observer.SofyBus.Source.PLAYER, "reminder",
                detail = if (devidos.any { !it.manual }) "auto" else "manual") }
            editar(app) { l -> Lembretes.marcarAvisados(Lembretes.limpar(l, agora), devidos.mapTo(HashSet()) { it.chave }) }
            val acesa = app.getSystemService(PowerManager::class.java)?.isInteractive != false
            // Dois ao mesmo tempo (raro): mostra o que começa primeiro; o outro vira aviso curto.
            val primeiro = devidos.minByOrNull { it.inicio }!!
            // "Troque sozinho na hora" só troca com a tela acesa: não liga a TV de ninguém para mudar de canal.
            if (primeiro.trocar && !acesa) Log.i(TAG, "tela apagada: não troquei para ${primeiro.canalNome}")
            else if (acesa || primeiro.manual) abrirPergunta(app, primeiro, acordar = !acesa)
            else Log.i(TAG, "tela apagada: ${primeiro.titulo} (automático) não acorda a TV")
            devidos.filter { it !== primeiro }.forEach {
                if (acesa) TvNotice.quick(app, txt(R.string.lb_comeca_as, TimeText.clock(it.inicio)), "${it.titulo} · ${it.canalNome}", 12)
            }
            // Se o servidor já cobre um aviso (LembretesPush), ele manda ao celular: a TV não manda de novo.
            Lembretes.paraOCelular(devidos) { LembretesPush.cobre(app, it) }.forEach {
                Avisos.enviar(app, Avisos.Tipo.LEMBRETE, txt(R.string.lb_comeca_as, TimeText.clock(it.inicio)), "${it.titulo} · ${it.canalNome}", marca = LembretesPush.idDe(it.chave))
            }
            // Espera mais que o normal: o servidor dispara na mesma hora e um plano novo não pode tirar o aviso antes.
            LembretesPush.sincronizarDepois(app, 90_000)
        }
        agendar(app)
    }

    private fun abrirPergunta(app: Context, l: Lembretes.Lembrete, acordar: Boolean) {
        // Com o despertador tocando, a pergunta espera ele ser parado (abrir por cima o mandava para a soneca).
        try {
            br.paulo.tvlauncher.alarm.RingingAlarm.startOrQueue(app, TvScreens.intent(app, TvScreens.REMINDER_SCREEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("canal", l.canalId).putExtra("nome", l.canalNome).putExtra("titulo", l.titulo)
                .putExtra("inicio", l.inicio).putExtra("acordar", acordar).putExtra("trocar", l.trocar))
        } catch (e: Exception) {
            Log.w(TAG, "não abri a pergunta: ${e.safeSummary()}")
            TvNotice.quick(app, txt(R.string.lb_comeca_as, TimeText.clock(l.inicio)), "${l.titulo} · ${l.canalNome}", 15)
        }
    }


    /**
     * Ideia 12: o próximo jogo do "Meu time" nas próximas 24 h, já curto ("Flamengo × Palmeiras · 21:30", "· amanhã 15:00" se
     * começa amanhã; hora no 12/24 h da TV), para a cápsula de avisos da HOME e o protetor. Null = nada a mostrar (ou modo
     * visita). Lê disco: FORA da thread da tela.
     */
    fun proximoJogo(ctx: Context, agora: Long = System.currentTimeMillis()): String? {
        if (ModoVisita.ativo(ctx)) return null
        val palavras = palavras(ctx)
        if (palavras.isEmpty()) return null
        val itens = listar(ctx).map { ProximoJogo.Item(it.titulo, it.inicio, it.fim, it.palavra) }
        return ProximoJogo.escolher(itens, palavras, agora)?.let {
            ProximoJogo.texto(it, agora, java.util.TimeZone.getDefault(), ctx.getString(R.string.home_alarme_amanha)) { ms -> TimeText.clock(ms) }
        }
    }

    /** Para o painel e o MCP. */
    fun json(ctx: Context): org.json.JSONObject = org.json.JSONObject()
        .put("palavras", Extras.texto(ctx, CHAVE_PALAVRAS))
        .put("lembretes", org.json.JSONArray().apply {
            for (l in Lembretes.limpar(listar(ctx), System.currentTimeMillis())) put(org.json.JSONObject()
                .put("chave", l.chave).put("canal", l.canalNome).put("titulo", l.titulo).put("inicio", l.inicio)
                .put("hora", TimeText.clock(l.inicio)).put("palavra", l.palavra).put("avisado", l.avisado))
        })
}
