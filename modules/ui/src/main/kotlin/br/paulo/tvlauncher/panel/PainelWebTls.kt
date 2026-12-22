package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.network.HomeLan
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress

// https na rede de casa (13/11/2026). Saiu do PainelWeb.kt na fase 5 da refatoração G (09/12/2026), sem mudar
// comportamento: as funções viraram extensões do objeto e os synchronized(this) seguem no mesmo monitor (PainelWeb).

/**
 * Abre a porta https ([PainelTls.PORTA]) junto com a http. O certificado é carregado (ou feito, na primeira vez)
 * numa thread própria: gerar chave leva alguns milissegundos e ler o Keystore também não é coisa da thread da tela.
 * Sem certificado (Keystore com defeito), o painel segue só em http.
 */
internal fun PainelWeb.iniciarTls(minha: Int) {
    Fundo.rodar("Painel-https") {
        // O IP entra no certificado: espera a rede aparecer (até ~5 min) se o painel ligou antes do Wi-Fi.
        var rede = redes().entries.minByOrNull { it.key }
        var tentativas = 0
        while (rede == null && tentativas++ < 10) {
            try { Thread.sleep(30_000) } catch (_: InterruptedException) { return@rodar }
            if (geracao != minha) return@rodar
            HomeLan.forget()
            rede = redes().entries.minByOrNull { it.key }
        }
        val e = PainelTls.garantir(app, rede?.key, rede?.value ?: 24) ?: return@rodar
        cuidarCertificadoPublico(minha)
        abrirTls(minha, e)
    }
}

/**
 * Item 26 (opção A): pede e renova o certificado público `*.<id>.lan.sofaly.tv` enquanto o painel está ligado,
 * agora e a cada [PublicCertificate.CICLO_MS]. Laço sem fim, por isso Thread própria (regra do Fundo). O certificado
 * novo vale no próximo aperto de mão: a porta não precisa reabrir.
 */
private fun PainelWeb.cuidarCertificadoPublico(minha: Int) {
    Thread({
        while (geracao == minha) {
            runCatching { PublicCertificate.cuidar(app) }.onFailure { Log.w(TAG, "certificado público: ${it.safeSummary()}") }
            try { Thread.sleep(PublicCertificate.CICLO_MS) } catch (_: InterruptedException) { return@Thread }
        }
    }, "Painel-cert-publico").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
}

/** Abre a porta https com este certificado e fica no accept() até parar() ou uma renovação fechar a porta. */
internal fun PainelWeb.abrirTls(minha: Int, e: CertificadoX509.Emissao) {
    var s: javax.net.ssl.SSLServerSocket? = null
    for (vez in 1..3) {   // logo depois de renovar, a porta velha pode demorar um instante para soltar
        val novo = PainelTls.contexto(app, e).serverSocketFactory.createServerSocket() as javax.net.ssl.SSLServerSocket
        try {
            novo.reuseAddress = true
            novo.enabledProtocols = PainelTls.protocolos(novo.supportedProtocols)
            novo.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)), PainelTls.PORTA), 16)
            s = novo
            break
        } catch (ex: IOException) {
            try { novo.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
            if (vez == 3) { Log.w(TAG, "não consegui abrir a porta https ${PainelTls.PORTA}: ${ex.safeSummary()}"); return }
            try { Thread.sleep(500) } catch (_: InterruptedException) { return }
        }
    }
    val porta = s ?: return
    synchronized(this) {
        if (geracao != minha || servidor == null) { try { porta.close() } catch (_: IOException) {}; return }   // limpeza: se já estava fechado/solto, não muda nada
        servidorTls = porta
    }
    Log.i(TAG, "painel https ligado na porta ${PainelTls.PORTA}")
    if (PainelDav.ligado(app)) AnuncioDav.ligar(app)
    aceitar(porta, https = true)
    synchronized(this) { if (servidorTls === porta) servidorTls = null }
    try { porta.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
}

internal fun PainelWeb.ligadoTls(): Boolean = servidorTls?.isClosed == false

/**
 * A chave "Unidade de rede" mudou (TV ou painel): liga ou desliga o anúncio na rede. O servidor em si não precisa
 * de nada: cada pedido confere a chave (PainelDav.ligado).
 */
fun PainelWeb.unidadeRedeMudou(ctx: Context) {
    app = ctx.applicationContext
    if (ligadoTls() && PainelDav.ligado(app)) AnuncioDav.ligar(app) else AnuncioDav.desligar()
}

/** O endereço da unidade de rede para mostrar na TV e no painel (o nome do certificado), ou null com https fechado. */
fun PainelWeb.enderecoUnidade(ctx: Context): String? =
    if (!ligadoTls()) null else "https://${PainelTls.nome(ctx)}:${PainelTls.PORTA}${DavLogica.PREFIXO}/"

/** Nomes aceitos no Host da porta https: os do certificado e os IPs da TV (sempre com :8444). */
private fun PainelWeb.nomesTls(): Set<String> = ipsDaRede().let { ips ->
    PainelTls.nomesNoCertificado() + ips + PublicCertRules.nomes(PublicCertificate.id(app), ips)   // item 26: <ip>.<id>.lan.sofaly.tv
}

/** O Host vale para a porta por onde o pedido chegou? */
internal fun PainelWeb.hostOk(host: String?, https: Boolean): Boolean =
    if (https) ChecagensPainel.viaHttps(host, nomesTls(), PainelTls.PORTA)
    else ChecagensPainel.hostPermitido(host, nomesPermitidos(), Config.PAINEL_PORTA) || ChecagensPainel.viaHttps(host, nomesHttps())
