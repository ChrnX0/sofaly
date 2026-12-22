package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.cast.CastConnection
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastMessage
import br.paulo.tvlauncher.cast.CastPins
import br.paulo.tvlauncher.cast.CastSender
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.settings.Extras

/**
 * Liga o botão "Transmitir para a TV" ao envio de verdade: procura os aparelhos, guarda o certificado de cada um
 * (pino) e mantém UMA transmissão ativa por vez.
 * Porquê: [CastSender] é lógica pura; alguém precisa dar a ele a conexão real, o armazenamento dos pinos e um lugar onde
 * a transmissão sobreviva ao fechar o menu (parar depois, pelo mesmo botão).
 * Para quê: o player mostra "Parar transmissão" enquanto transmite e avisa o resultado com o nome da TV.
 * Como: [procurar] roda [CastFinder] em fundo; [enviar] abre a conexão com a cadeia Cast exigida (cast-1, testada no
 * Chromecast da Sala) e repassa cada mudança de estado; [parar] encerra o app na TV.
 * Liga com: [CastFinder] (acha), [br.paulo.tvlauncher.cast.CastPlan] (decide se vale), PlayerOptions (o menu).
 */
object CastToTv {
    @Volatile private var ativa: CastSender? = null
    @Volatile private var app: Context? = null
    @Volatile var destino: CastDevice? = null
        private set

    /** Há transmissão em curso (ainda não acabou nem falhou). */
    val transmitindo: Boolean
        get() = ativa?.state.let { it != null && it !is CastSession.State.Failed && it != CastSession.State.Ended && it != CastSession.State.Finished }

    /** Pinos em SharedPreferences (modo privado); o dono só troca o pino na TV. */
    private class PrefsPins(ctx: Context) : CastPins {
        private val p = ctx.applicationContext.getSharedPreferences("cast_pins", Context.MODE_PRIVATE)
        override fun get(deviceId: String): String? = p.getString(deviceId, null)
        override fun put(deviceId: String, fingerprint: String) { p.edit().putString(deviceId, fingerprint).apply() }
        override fun remove(deviceId: String) { p.edit().remove(deviceId).apply() }
    }

    /** Procura em fundo (3 s) e devolve em [pronto] na thread de fundo; quem chama volta à tela com `runOnUiThread`. */
    fun procurar(ctx: Context, pronto: (List<CastDevice>) -> Unit) {
        val app = ctx.applicationContext
        // Só para teste (adb EXTRAS --es o cast_propria --ez ligado true): a TV se oferece a si mesma.
        val teste = Extras.numero(app, "cast_propria", 0) == 1
        val proprios = if (teste) emptySet() else meusIps()
        Fundo.rodar("cast-procurar") {
            // Erro na busca vira "nenhum aparelho": sem isto o [pronto] nunca rodava e a tela ficava em "Procurando…" para sempre.
            val lista = try {
                val todos = CastFinder.scan(app)
                android.util.Log.i("TvLauncher.Cast", "achou ${todos.size}: " + todos.joinToString { "${it.name}@${it.host}" } + " | ignorando próprios=$proprios")
                val l = todos.filter { it.host !in proprios && it.hasVideoOut }.toMutableList()
                // O mDNS do Android não devolve o que o próprio aparelho anuncia (Sala, 03/12/2026: achou 0): no teste, a porta 8009 da TV é o destino.
                if (teste && l.none { it.host in meusIps() }) l += propriaPorPorta().take(1)
                l
            } catch (e: Exception) {
                android.util.Log.w("TvLauncher.Cast", "procurar: ${e.safeSummary()}")
                mutableListOf()
            }
            pronto(lista)
        }
    }

    /** Só para teste: um destino por IP desta TV que atende na porta Cast (8009). O pino do certificado vale pelo id. */
    private fun propriaPorPorta(): List<CastDevice> = meusIps().filter { ip ->
        runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(ip, 8009), 800); true } }.getOrDefault(false)
    }.map { CastDevice("propria-$it", "Esta TV (teste)", null, it, 8009, null) }

    /** Os IPv4 desta TV: um Chromecast com Google TV que roda o Sofaly aparece no mDNS e não deve ser oferecido a si mesmo. */
    fun meusIps(): Set<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet4Address>().mapNotNull { it.hostAddress }.toSet()
    }.getOrDefault(emptySet())

    /**
     * Para a anterior (se houver), conecta e envia; [aoMudar] roda em thread de fundo a cada estado novo. É @Synchronized: dois celulares mandando ao mesmo tempo pelo painel chegam em
     * threads diferentes do servidor, e sem a trava os dois paravam "a anterior" (nenhuma) e ambos viravam [ativa]: o primeiro
     * ficava tocando na TV sem ninguém que pudesse pará-lo (04/12/2026).
     */
    @Synchronized fun enviar(ctx: Context, d: CastDevice, enviado: CastSession.Job, aoMudar: (CastSession.State, identidadeMudou: Boolean) -> Unit) {
        pararEnvio()   // não fecha CastFiles: o arquivo deste envio já foi publicado antes de chamar
        CastOutroProcesso.pararOutro(ctx)   // a transmissão do outro processo (painel x "que toca agora") também para: uma só por vez
        // Usuário e senha da lista nunca vão ao aparelho de destino (ele grava a URL no log): a TV repassa por um endereço curto.
        val job = CastFiles.semCredencial(enviado) ?: run {
            // Sem rede da casa o arquivo já publicado para este envio (porta e ficha) ficava aberto sem transmissão.
            CastFiles.fechar(); aoMudar(CastSession.State.Failed("SEM_REDE_DA_CASA"), false); return
        }
        app = ctx.applicationContext
        br.paulo.tvlauncher.CastServico.segurar(ctx.applicationContext, d.name)   // o :player congela sem isto e a sessão cai
        val pins = PrefsPins(ctx)
        lateinit var sender: CastSender
        try {
        sender = CastSender(job, { onMsg: (CastMessage) -> Unit, onClosed: (String) -> Unit ->
            val c = CastConnection(d.host, d.port, d.id, pins, onMsg, onClosed, requireCastChain = true)
            object : CastSender.Dial {
                override fun connect() = c.connect()
                override fun send(m: CastMessage) = c.send(m)
                override fun close() = c.close()
            }
        }, { st ->
            if (ativa === sender) {
                if (st is CastSession.State.Failed || st == CastSession.State.Ended || st == CastSession.State.Finished) { CastFiles.fechar(); soltarServico() }
                aoMudar(st, sender.identityChanged)
            }
        })   // a parada pelo menu ou uma transmissão trocada não avisa mais a tela
        ativa = sender; destino = d
        sender.start()
        } catch (e: Exception) {
            // Criar ou iniciar o envio falhou: sem isto o serviço de primeiro plano ficava preso e a tela sem resposta nenhuma.
            android.util.Log.w("TvLauncher.Cast", "enviar: ${e.safeSummary()}")
            ativa = null; CastFiles.fechar(); soltarServico()
            aoMudar(CastSession.State.Failed(br.paulo.tvlauncher.ErroMotivo.fraseEmPt(e)), false)
        }
    }

    /** Esquece a transmissão ANTES de parar: o fim que o stop publica (às vezes na hora, nesta thread) não volta à tela como "acabou lá". */
    @Synchronized fun parar() { pararEnvio(); CastFiles.fechar(); soltarServico() }
    private fun soltarServico() { app?.let { br.paulo.tvlauncher.CastServico.soltar(it) } }
    private fun pararEnvio() {
        val a = ativa; ativa = null
        // Diário do parar (a Revisão não achou nenhuma linha quando a rádio seguiu tocando, 03/12/2026): havia envio? em que estado?
        android.util.Log.i("TvLauncher.Cast", "parar: envio=${a != null} estado=${a?.state}")
        a?.stop()
        if (a != null) android.util.Log.i("TvLauncher.Cast", "parar: STOP enviado, erro=${a.stopError}")
    }
    fun pausar() { ativa?.pause() }
    fun continuar() { ativa?.play() }
}
