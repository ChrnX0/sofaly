package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.util.Log

/**
 * Anúncio da unidade de rede por mDNS/DNS-SD (o mesmo mecanismo do PainelVizinhos): `_webdavs._tcp` com path=/dav/.
 * Apps e gerenciadores de arquivos que procuram servidores WebDAV na rede encontram a TV sem digitar o endereço. O
 * Windows não lista WebDAV em "Rede" (ver docs/unidade-de-rede.md): lá se mapeia pelo endereço. Só anunciado com a
 * porta https aberta e a chave ligada.
 */
object AnuncioDav {
    private const val TAG = "TvLauncher.Dav"
    const val TIPO = "_webdavs._tcp."
    private var nsd: android.net.nsd.NsdManager? = null
    private var registro: android.net.nsd.NsdManager.RegistrationListener? = null

    @Synchronized fun ligar(ctx: Context) {
        if (registro != null) return
        val app = ctx.applicationContext
        val m = app.getSystemService(android.net.nsd.NsdManager::class.java) ?: return
        nsd = m
        anunciar(app, m)
        MtpNaRede.ligar(app)     // e em "Este Computador", como um celular (MTP pela rede); anuncia o SSDP se a porta abriu
    }

    /** O dono trocou o nome da TV (quem vigia é o [PainelVizinhos]): o anúncio sai e volta com o novo. */
    @Synchronized fun nomeMudou(ctx: Context) {
        val m = nsd ?: return
        val velho = registro ?: return
        try { m.unregisterService(velho) } catch (_: Exception) {}   // limpeza: se o anúncio velho não chegou a entrar, não há o que tirar
        registro = null
        anunciar(ctx.applicationContext, m)
    }

    private fun anunciar(app: Context, m: android.net.nsd.NsdManager) {
        val info = android.net.nsd.NsdServiceInfo().apply {
            serviceName = PainelVizinhos.nomeDaTv(app).take(60)
            serviceType = TIPO
            port = PainelTls.PORTA
            setAttribute("path", "${DavLogica.PREFIXO}/")
        }
        val r = object : android.net.nsd.NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: android.net.nsd.NsdServiceInfo) { Log.i(TAG, "unidade de rede anunciada: ${i.serviceName}") }
            override fun onRegistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) { Log.w(TAG, "anúncio falhou: $e") }
            override fun onServiceUnregistered(i: android.net.nsd.NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
        }
        try { m.registerService(info, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, r); registro = r }
        catch (e: Exception) { Log.w(TAG, "mDNS indisponível: ${e.safeSummary()}") }
    }

    @Synchronized fun desligar() {
        AnuncioUpnp.mostrarMtp(false)   // o atalho "· painel" em Rede continua (é do painel, não da unidade)
        MtpNaRede.desligar()
        val m = nsd ?: return
        try { registro?.let { m.unregisterService(it) } } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
        registro = null
    }
}
