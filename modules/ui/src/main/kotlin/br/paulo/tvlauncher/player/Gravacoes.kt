package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.StoredFile
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.CanoAoVivo
import br.paulo.tvlauncher.player.ContaApagada
import br.paulo.tvlauncher.player.GravacaoInicio
import br.paulo.tvlauncher.player.GravacaoRegras
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.RecordingCloudCopy
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.txt

/**
 * Gravação da TV ao vivo, a parte Android (14/11/2026). Regras puras em GravacaoRegras, motor em Gravador, estudo em
 * docs/gravacao.md.
 *
 * Roda no processo ":player" (o mesmo do PlayerActivity): assim o player lê o mesmo [CanoAoVivo] e assiste o canal que
 * está gravando sem abrir uma 2ª conexão (a lista do dono só deixa 1). Serviço em primeiro plano (dataSync) com
 * WakeLock e WifiLock: a TV pode estar com a tela apagada. Uma gravação por vez.
 */
object Gravacoes {
    private const val TAG = "TvLauncher.Gravacao"
    private const val ARQUIVO = "gravacoes_agendadas.json"
    private const val ESTADO = "gravando.json"   // lido pela HOME (outro processo) para o "● Gravando" no card TV

    /**
     * Ações do GravacaoServico e do GravacaoReceiver (refatoração G, 02/12/2026: eram constantes deles). Os dois moram no
     * :app (manifesto) e este objeto no :ui (a cópia para a nuvem e o destino, que ele usa, moram lá), então aqui vão pelo
     * nome ([TvScreens.RECORDING_SERVICE] e [TvScreens.RECORDING_RECEIVER]). Mesmos textos de antes: alarmes já armados
     * na TV continuam valendo.
     */
    const val ACAO_AGORA = "br.paulo.tvlauncher.gravacao.AGORA"
    const val ACAO_AGENDADA = "br.paulo.tvlauncher.gravacao.AGENDADA"
    const val ACAO_COPIAR = "br.paulo.tvlauncher.gravacao.COPIAR"
    const val ACAO_HORA = "br.paulo.tvlauncher.gravacao.HORA"

    /** A gravação em andamento (neste processo). */
    class Sessao(
        val canalId: String, val canalNome: String, val programa: String, val inicio: Long, @Volatile var fim: Long,
        val agendadaId: String?, val destino: String,
    ) {
        val cano = CanoAoVivo()
        /** As agendadas que esta gravação cobre (a que a começou e as do mesmo canal que entraram no meio): saem juntas no fim. */
        val agendadas: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { agendadaId?.let { add(it) } }
        val parar = AtomicBoolean(false)
        @Volatile var canal: InputStream? = null
        @Volatile var bytes = 0L
    }

    @Volatile var atual: Sessao? = null
    /**
     * Entre o pedido e o [atual] existir (ler o cache de canais e abrir o destino leva segundos, numa thread de fundo):
     * sem esta marca, um segundo ▶ Gravar ou o alarme de uma agendada nesse intervalo abria OUTRA gravação (duas
     * conexões, o mesmo arquivo, e o fim da primeira soltava as travas da segunda).
     */
    val iniciando = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Copiando gravações para a nuvem (RecordingCloudCopy): o serviço fica de pé até terminar. */
    val copiando = java.util.concurrent.atomic.AtomicBoolean(false)
    fun ocupado() = atual != null || iniciando.get()
    private val ouvintes = ArrayList<() -> Unit>()
    private val principal = Handler(Looper.getMainLooper())

    fun ouvir(f: () -> Unit) = synchronized(ouvintes) { ouvintes += f }
    fun esquecer(f: () -> Unit) = synchronized(ouvintes) { ouvintes -= f }
    fun avisarOuvintes() {
        val l = synchronized(ouvintes) { ouvintes.toList() }
        principal.post { l.forEach { runCatching { it() } } }
    }

    fun gravando(canalId: String) = atual?.let { it.canalId == canalId && !it.parar.get() } == true

    /**
     * O canal que o player pediu para gravar, com o endereço da variante que está tocando (caça 02/12/2026). O player e
     * o serviço moram no mesmo processo (":player"): o canal passa pela memória, sem o endereço (com usuário e senha da
     * lista) num Intent e sem o serviço reler o cache inteiro de canais (ver GravacaoInicio).
     */
    private class Pedido(val canal: Canal, val em: Long)
    private val pedidos = java.util.concurrent.ConcurrentHashMap<String, Pedido>()
    /** Pedido com mais de 30 s (GravacaoInicio.pedidoValido) não serve: o serviço lê o canal pelo caminho normal. */
    fun tirarPedido(canalId: String): Canal? =
        pedidos.remove(canalId)?.takeIf { GravacaoInicio.pedidoValido(it.em, System.currentTimeMillis()) }?.canal
    /** O player desistiu de esperar (20 s): o canal, com usuário e senha no endereço, não fica na memória. */
    fun esquecerPedido(canalId: String) { pedidos.remove(canalId) }

    /** A lista que o player aberto já tem (agendada que começa com ele aberto): o PlayerActivity liga e desliga. */
    @Volatile var canaisNaTela: (() -> List<Canal>)? = null

    /** O canal [canalId] para gravar, sem ler o cache em disco se a memória já tem. Lê disco: fora da thread da tela. */
    fun canalParaGravar(ctx: Context, canalId: String, pedido: Canal?): Canal? =
        GravacaoInicio.achar(canalId, pedido, canaisNaTela) { PlayerCarga.canaisDoCache(ctx) }

    /**
     * A última gravação que não começou: (canal, motivo para a tela). O player que pediu avisa na hora e volta ao canal
     * direto, em vez de ficar parado esperando os 20 s (ou, antes, de cair junto com o processo).
     */
    @Volatile var naoComecou: Pair<String, String>? = null
    fun avisarQueNaoComecou(canalId: String, motivo: String) { naoComecou = canalId to motivo; avisarOuvintes() }

    // ---------------------------------------------------------------- comandos (qualquer tela)

    /** "Gravar agora": até [fim] (o fim do programa + folga, ou 1 h / 2 h). */
    fun gravarAgora(ctx: Context, c: Canal, programa: String, fim: Long, destino: String = "") {
        val i = TvScreens.intent(ctx, TvScreens.RECORDING_SERVICE).setAction(ACAO_AGORA)
            .putExtra("canal", c.id).putExtra("nome", c.nome).putExtra("programa", programa).putExtra("fim", fim)
            .putExtra("destino", destino)
        val agora = System.currentTimeMillis()
        pedidos.values.removeIf { !GravacaoInicio.pedidoValido(it.em, agora) }   // os que o serviço nunca pegou
        pedidos[c.id] = Pedido(c, agora)
        if (!iniciar(ctx, i)) { pedidos.remove(c.id); avisarQueNaoComecou(c.id, txt(R.string.grv_nao_comecou)) }
    }

    /**
     * O aviso de parar vale já (o Gravador confere a cada leitura); fechar o fluxo vai para o fundo. Fechar um HTTP que não
     * foi lido até o fim faz o okhttp do Android ler o resto do socket: na thread principal isso era
     * NetworkOnMainThreadException engolida e a conexão ficava aberta (caça 03/12/2026).
     */
    fun parar(ctx: Context) {
        val s = atual ?: return
        s.parar.set(true)
        val canal = s.canal ?: return
        Fundo.rodar("gravacao-parar") { runCatching { canal.close() } }
    }

    private fun iniciar(ctx: Context, i: Intent): Boolean = try {
        // Na Play o serviço não está no manifesto (app/src/play): sem conta de TV ao vivo não há o que gravar.
        if (!PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY)) return false
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        true
    } catch (e: Exception) { Log.w(TAG, "não iniciei o serviço: ${e.safeSummary()}"); false }

    // ---------------------------------------------------------------- agendamentos

    private fun arquivo(ctx: Context) = File(ctx.applicationContext.filesDir, ARQUIVO)

    fun agendadas(ctx: Context): List<GravacaoRegras.Agendada> = synchronized(this) {
        GravacaoRegras.deJson(arquivo(ctx).takeIf { it.exists() }?.readText())
    }

    private fun salvar(ctx: Context, lista: List<GravacaoRegras.Agendada>) = synchronized(this) {
        val f = arquivo(ctx)
        if (StoredFile.mayReplace(f)) PlayerCarga.gravarAtomico(f, GravacaoRegras.paraJson(lista))
    }

    /** Agenda; devolve as que conflitam (aí não agenda). Lista cheia: devolve null. */
    fun agendar(ctx: Context, c: Canal, p: Programa, semanal: Boolean, destino: String = ""): List<GravacaoRegras.Agendada>? = synchronized(this) {
        val lista = agendadas(ctx)
        if (lista.size >= GravacaoRegras.MAX_AGENDADAS) return null
        val nova = GravacaoRegras.Agendada(UUID.randomUUID().toString(), c.id, c.nome, p.titulo, p.inicio, p.fim, semanal, destino)
        val conflito = GravacaoRegras.conflitos(nova, lista)
        if (conflito.isNotEmpty()) return conflito
        salvar(ctx, lista + nova)
        armar(ctx)
        return emptyList()
    }

    fun agendada(ctx: Context, canalId: String, inicio: Long) = agendadas(ctx).firstOrNull { it.canal == canalId && it.inicio == inicio }

    fun cancelar(ctx: Context, id: String) = synchronized(this) {
        salvar(ctx, agendadas(ctx).filter { it.id != id })
        armar(ctx)
    }

    /** Quantas agendadas só existem na [conta] (as já gravadas são arquivos da pessoa e não entram). Lê disco. */
    fun perdidasCom(ctx: Context, conta: String, canais: () -> List<Canal>): Int {
        val dela = agendadas(ctx).filter { ContaApagada.daConta(it.canal, conta) }
        if (dela.isEmpty()) return 0
        val outros = canais()
        return dela.count { ContaApagada.substituto(conta, it.canalNome, outros) == null }
    }

    /** A [conta] foi apagada: cada agendada dela passa para o mesmo canal de outra conta, ou sai. */
    fun contaApagada(ctx: Context, conta: String, canais: () -> List<Canal>) = synchronized(this) {
        val lista = agendadas(ctx)
        if (lista.none { ContaApagada.daConta(it.canal, conta) }) return@synchronized
        salvar(ctx, ContaApagada.mover(lista, conta, canais(), { it.canal }, { it.canalNome }, { it.inicio }) { a, novo -> a.copy(canal = novo) })
        armar(ctx)
    }

    /** Depois de gravar: "toda semana" vai para a próxima; as outras saem da lista. */
    fun concluir(ctx: Context, id: String) = synchronized(this) {
        val agora = System.currentTimeMillis()
        salvar(ctx, agendadas(ctx).mapNotNull { a -> if (a.id != id) a else GravacaoRegras.concluida(a, agora) })
        armar(ctx)
    }

    private fun pendente(ctx: Context) = PendingIntent.getBroadcast(ctx, 47,
        TvScreens.intent(ctx, TvScreens.RECORDING_RECEIVER).setAction(ACAO_HORA),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * (Re)arma o alarme da próxima. Chamado ao agendar, ao terminar, no boot (BootReceiver). Se uma devia estar gravando
     * agora (a TV religou no meio), começa já. Limpa as que passaram (e avança as semanais).
     */
    fun armar(ctx: Context) {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        val antes = agendadas(app)
        val lista = antes.mapNotNull { GravacaoRegras.proxima(it, agora) }
        if (lista != antes) salvar(app, lista)
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        GravacaoRegras.gravandoAgora(lista, agora)?.let { a ->
            // Já grava o mesmo canal: o serviço só estica o fim. Outro canal: fica para quando a de agora acabar (o fim de
            // toda gravação chama isto de novo).
            val g = atual
            if (!ocupado() || (g != null && g.canalId == a.canal && a.id !in g.agendadas && !g.parar.get())) iniciar(app, TvScreens.intent(app, TvScreens.RECORDING_SERVICE).setAction(ACAO_AGENDADA).putExtra("id", a.id))
        }
        // Cópias para a nuvem que ficaram para depois (a TV desligou no meio, a internet caiu): tenta de novo.
        if (!ocupado() && !copiando.get() && runCatching { RecordingCloudCopy.fila(app).isNotEmpty() }.getOrDefault(false))
            iniciar(app, TvScreens.intent(app, TvScreens.RECORDING_SERVICE).setAction(ACAO_COPIAR))
        val prox = GravacaoRegras.proximaAComecar(lista, agora)
        if (prox == null) { am.cancel(pendente(app)); return }
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prox.comecaEm, pendente(app)) }
        catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prox.comecaEm, pendente(app)) }
    }

    /** Na hora de uma agendada com OUTRO canal gravando: (a agendada, a gravação que a segura), para avisar. Lê disco. */
    fun seguradaPorOutra(ctx: Context): Pair<GravacaoRegras.Agendada, Sessao>? {
        val g = atual ?: return null
        val a = GravacaoRegras.gravandoAgora(agendadas(ctx), System.currentTimeMillis()) ?: return null
        return if (a.canal == g.canalId || a.id in g.agendadas) null else a to g
    }

    // ---------------------------------------------------------------- estado para a HOME (outro processo)

    /** Grava no fundo, em fila (a ordem vale: o "nada grava" do fim não pode ser ultrapassado por um esticar antigo). */
    fun escreverEstado(ctx: Context, s: Sessao?) {
        val f = File(ctx.applicationContext.filesDir, ESTADO)
        val texto = s?.let { JSONObject().put("canal", it.canalNome).put("fim", it.fim).toString() }
        filaEstado.rodar {
            if (texto == null) f.delete() else runCatching { PlayerCarga.gravarAtomico(f, texto) }
        }
    }
    private val filaEstado = Fundo.Fila("gravacao-estado")

    /** Para a HOME: "Globo até 22:05", ou null se nada grava. Lê disco: fora da thread da tela. */
    fun resumoParaHome(ctx: Context): String? {
        val f = File(ctx.applicationContext.filesDir, ESTADO)
        if (!f.exists()) return null
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return null
        val fim = o.optLong("fim")
        if (fim < System.currentTimeMillis()) return null   // o processo morreu sem apagar
        return txt(R.string.grv_ate, o.optText("canal"), TimeText.clock(fim))
    }

}
