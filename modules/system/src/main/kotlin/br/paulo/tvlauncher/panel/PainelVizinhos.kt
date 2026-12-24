package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.DeviceName
import android.content.Context
import android.database.ContentObserver
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import br.paulo.tvlauncher.Config
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel das duas TVs (05/11/2026, fila longa do brainstorm). Cada TV com o painel ligado se anuncia na rede local
 * por mDNS (o mesmo "Bonjour" que impressoras usam), serviço [TIPO], com o nome amigável da TV e um ID curto. As
 * outras escutam e o painel mostra no topo "outras TVs da casa", com link para o painel de cada uma.
 *
 * Por que nome + ID: o nome ("Sala") pode repetir ou mudar; o ID não muda e separa duas TVs com o mesmo nome. A
 * mesma TV pode aparecer duas vezes (Wi-Fi e cabo, IPv4 e IPv6); [juntar] deduplica pelo ID.
 *
 * O ID é um resumo (SHA-256, 8 letras) do ANDROID_ID, não o ANDROID_ID em si: basta para distinguir as TVs da casa
 * e não entrega o identificador do aparelho para quem estiver na rede.
 *
 * Cada TV continua com o PRÓPRIO PIN e a própria sessão: o link só leva até a tela de entrar da outra.
 */
object PainelVizinhos {
    private const val TAG = "TvLauncher.Vizinhos"
    const val TIPO = "_tvlauncher._tcp."
    // Tetos: qualquer aparelho da rede pode se anunciar como "TV" (o mDNS não tem senha). Sem teto, um só anunciando
    // milhares de nomes enchia a memória do launcher. Uma casa tem poucas TVs: 16 sobra.
    const val MAX_ACHADAS = 16
    const val MAX_FILA = 32
    /** Prazo de uma consulta mDNS: numa rede boa a resposta vem em menos de um segundo. */
    private const val ESPERA_RESOLVER_MS = 10_000L

    /** Cabe mais uma entrada? Quem já está na lista ([jaTem]) sempre pode ser atualizado. */
    fun cabe(tamanho: Int, maximo: Int, jaTem: Boolean = false): Boolean = jaTem || tamanho < maximo

    class Tv(val nome: String, val id: String, val host: String, val porta: Int, val vistoEm: Long)

    private var nsd: NsdManager? = null
    private var registro: NsdManager.RegistrationListener? = null
    private var busca: NsdManager.DiscoveryListener? = null
    private val achadas = mutableMapOf<String, Tv>()   // chave = nome do serviço anunciado
    private val filaResolver = ArrayDeque<NsdServiceInfo>()
    /** A consulta no ar; null = a fila pode andar. */
    private var resolvendo: Consulta? = null
    private val relogio by lazy { Handler(Looper.getMainLooper()) }
    /** O nome que está no ar e quem avisa que o dono trocou nas configurações da TV. */
    private var nomeAnunciado = ""
    private var vigiaNome: ContentObserver? = null
    private var contexto: Context? = null   // o do app (não de uma tela): pode ficar guardado

    fun nomeDaTv(ctx: Context): String = DeviceName.or(ctx, "TV")

    fun idDaTv(ctx: Context): String = idCurto(Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "")

    fun idCurto(bruto: String): String =
        MessageDigest.getInstance("SHA-256").digest(bruto.toByteArray()).joinToString("") { "%02x".format(it) }.take(8)

    /** Uma entrada por ID (a mais recente), sem a própria TV, ordenadas por nome. */
    fun juntar(lista: Collection<Tv>, meuId: String): List<Tv> =
        lista.filter { it.id.isNotEmpty() && it.id != meuId }
            .groupBy { it.id }.values.map { g -> g.maxByOrNull { it.vistoEm }!! }
            .sortedBy { it.nome.lowercase() }

    @Synchronized fun ligar(ctx: Context) {
        if (registro != null) return
        val app = ctx.applicationContext
        val m = app.getSystemService(NsdManager::class.java) ?: return
        nsd = m
        val b = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { Log.w(TAG, "busca falhou: $e") }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceFound(i: NsdServiceInfo) { resolver(i) }
            override fun onServiceLost(i: NsdServiceInfo) { saiu(i.serviceName) }
        }
        try {
            anunciar(app, m)
            m.discoverServices(TIPO, NsdManager.PROTOCOL_DNS_SD, b); busca = b
        } catch (e: Exception) { Log.w(TAG, "mDNS indisponível: ${e.safeSummary()}") }
        vigiarNome(app)
    }

    private fun anunciar(app: Context, m: NsdManager) {
        val nome = nomeDaTv(app)
        val meu = NsdServiceInfo().apply {
            // O nome do serviço tem de ser único na rede: o Android acrescenta " (2)" se repetir; o ID vai junto.
            serviceName = "$nome ${idDaTv(app)}".take(60)
            serviceType = TIPO
            port = Config.PAINEL_PORTA
            setAttribute("nome", nome)
            setAttribute("id", idDaTv(app))
        }
        val r = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.i(TAG, "anunciado: ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w(TAG, "anúncio falhou: $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        m.registerService(meu, NsdManager.PROTOCOL_DNS_SD, r); registro = r; nomeAnunciado = nome
    }

    /**
     * O nome trocado nas configurações da TV vale na hora (24/12/2026): o anúncio só era refeito quando o launcher
     * reiniciava, e o celular e as outras TVs seguiam mostrando o nome velho.
     */
    private fun vigiarNome(app: Context) {
        if (vigiaNome != null) return
        val v = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { if (nomeMudou(app)) AnuncioDav.nomeMudou(app) }
        }
        try { app.contentResolver.registerContentObserver(Settings.Global.getUriFor("device_name"), false, v); vigiaNome = v }
        catch (e: Exception) { Log.w(TAG, "vigia do nome: ${e.safeSummary()}") }
        contexto = app
    }

    @Synchronized private fun nomeMudou(app: Context): Boolean {
        val m = nsd ?: return false
        val velho = registro ?: return false
        if (nomeDaTv(app) == nomeAnunciado) return false
        try { m.unregisterService(velho) } catch (_: Exception) {}   // limpeza: se o anúncio velho não chegou a entrar, não há o que tirar
        registro = null
        try { anunciar(app, m) } catch (e: Exception) { Log.w(TAG, "nome novo: ${e.safeSummary()}") }
        return true
    }

    @Synchronized fun desligar() {
        val m = nsd ?: return
        try { registro?.let { m.unregisterService(it) } } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
        try { busca?.let { m.stopServiceDiscovery(it) } } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
        registro = null; busca = null; achadas.clear(); filaResolver.clear()
        resolvendo?.parar(); resolvendo = null
        vigiaNome?.let { v -> try { contexto?.contentResolver?.unregisterContentObserver(v) } catch (_: Exception) {} }   // limpeza: se já estava solto, não muda nada
        vigiaNome = null
    }

    /** O NsdManager só resolve um serviço por vez (FAILURE_ALREADY_ACTIVE): fila. */
    @Synchronized private fun resolver(i: NsdServiceInfo) {
        if (!cabe(filaResolver.size, MAX_FILA)) return   // fila cheia: descarta (a TV de verdade se anuncia de novo)
        filaResolver.addLast(i)
        if (resolvendo == null) proximo()
    }

    /** A TV saiu da rede: sai da lista, da fila e, se a consulta no ar é a dela, a resposta atrasada não a traz de volta. */
    @Synchronized private fun saiu(servico: String) {
        achadas.remove(servico)
        filaResolver.removeAll { it.serviceName == servico }
        resolvendo?.takeIf { it.servico.serviceName == servico }?.let { it.sumiu = true; it.acabou() }
    }

    @Synchronized private fun proximo() {
        val m = nsd ?: return
        val c = Consulta(m, filaResolver.removeFirstOrNull() ?: return)
        resolvendo = c
        relogio.postDelayed(c.semResposta, ESPERA_RESOLVER_MS)
        @Suppress("DEPRECATION")   // a troca (registerServiceInfoCallback) só existe do Android 14 em diante
        try { m.resolveService(c.servico, c) } catch (e: Exception) { Log.w(TAG, "consulta: ${e.safeSummary()}"); relogio.post(c.semResposta) }
    }

    /**
     * Uma consulta. O Android pode nunca responder por uma TV desligada no meio, e a fila ficava parada: nenhuma outra TV
     * da casa aparecia até o launcher reiniciar (24/12/2026). Agora ela anda quando a TV some ou no fim do prazo; a
     * resposta atrasada ainda vale, mas não solta a fila outra vez.
     */
    private class Consulta(private val m: NsdManager, val servico: NsdServiceInfo) : NsdManager.ResolveListener {
        val semResposta = Runnable { acabou() }
        var sumiu = false

        /** Tira do Android a consulta que ficou sem resposta (antes do 14 não há como: ela só é ignorada). */
        fun parar() {
            relogio.removeCallbacks(semResposta)
            if (Build.VERSION.SDK_INT >= 34) try { m.stopServiceResolution(this) } catch (_: Exception) {} // já tinha acabado: nada a parar
        }

        fun acabou(respondeu: Boolean = false) {
            synchronized(PainelVizinhos) {
                if (resolvendo !== this) return
                if (respondeu) relogio.removeCallbacks(semResposta) else parar()
                resolvendo = null
                proximo()
            }
        }

        override fun onResolveFailed(s: NsdServiceInfo, e: Int) { acabou(respondeu = true) }

        override fun onServiceResolved(s: NsdServiceInfo) {
            fun attr(k: String) = s.attributes[k]?.toString(Charsets.UTF_8) ?: ""
            @Suppress("DEPRECATION") val host = s.host?.hostAddress ?: ""
            if (host.isNotEmpty()) synchronized(PainelVizinhos) {
                if (sumiu || busca == null) return@synchronized
                // Cheio: sai a vista há mais tempo (antes recusava a nova, e 16 anúncios falsos travavam a lista
                // para sempre, sem a TV de verdade conseguir entrar).
                if (!cabe(achadas.size, MAX_ACHADAS, s.serviceName in achadas))
                    achadas.entries.minByOrNull { it.value.vistoEm }?.key?.let { achadas.remove(it) }
                achadas[s.serviceName] = Tv(attr("nome").ifEmpty { s.serviceName }, attr("id"), host, s.port, System.currentTimeMillis())
            }
            acabou(respondeu = true)
        }
    }

    /** Para /api/tvs: esta TV e as outras achadas. */
    fun json(ctx: Context): JSONObject {
        val meuId = idDaTv(ctx)
        val outras = synchronized(this) { juntar(achadas.values.toList(), meuId) }
        val arr = JSONArray()
        for (t in outras) {
            // IPv6 vai entre colchetes na URL.
            val h = if (t.host.contains(':')) "[${t.host.substringBefore('%')}]" else t.host
            arr.put(JSONObject().put("nome", t.nome).put("id", t.id).put("url", "http://$h:${t.porta}/"))
        }
        return JSONObject().put("este", JSONObject().put("nome", nomeDaTv(ctx)).put("id", meuId)).put("outras", arr)
    }
}
