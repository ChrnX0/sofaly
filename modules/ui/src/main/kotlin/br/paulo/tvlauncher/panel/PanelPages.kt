package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Markup
import br.paulo.tvlauncher.panel.PainelWeb.Resposta

/** Painel web: as páginas e arquivos livres do https de casa (passo a passo do certificado, o certificado, o conector do Windows, a página da unidade) e as descrições UPnP/MTP que o Windows lê. Saíram do PainelWeb na refatoração G (02/12/2026). */

/** Página do passo a passo (assets/painel/certificado.html), com os dados do certificado já preenchidos. */
internal fun PainelWeb.paginaCertificado(agente: String?, idioma: String?): Resposta {
    val modelo = app.assets.open("painel/certificado.html").use { it.readBytes() }.toString(Charsets.UTF_8)
    val html = PainelTls.estado(app, ipsDaRede(), ligadoTls()).let { PaginaCertificado.preencher(modelo, it, it.optString("nome"), agente, idioma) }
    return Resposta(200, "text/html; charset=utf-8", html.toByteArray())
}

/**
 * O XML do aparelho UPnP. O duplo clique abre o painel, no mesmo host que o Windows usou para buscar o XML (o IP da
 * TV). Pelo http de propósito: o https da TV só abre sem aviso de segurança em quem já instalou o certificado dela.
 */
internal fun PainelWeb.descricaoUpnp(host: String?): Resposta {
    val pagina = "http://${host ?: (ipsDaRede().minOrNull() + ":" + Config.PAINEL_PORTA)}/"
    val xml = Ssdp.descricao(Ssdp.nomeVisivel(PainelVizinhos.nomeDaTv(app), app.getString(br.paulo.tvlauncher.resources.R.string.ssdp_painel)), Ssdp.uuid(PainelVizinhos.idDaTv(app)), pagina)
    return Resposta(200, "text/xml; charset=utf-8", xml.toByteArray())
}

/** A descrição do aparelho MTP (a TV em "Este Computador"); a página dele é o próprio painel. */
internal fun PainelWeb.descricaoMtp(host: String?): Resposta {
    val pagina = "http://${host ?: (ipsDaRede().minOrNull() + ":" + Config.PAINEL_PORTA)}/"
    val id = PainelVizinhos.idDaTv(app)
    val xml = Ssdp.descricaoMtp(Ssdp.nomeNaUnidade(PainelVizinhos.nomeDaTv(app)), Ssdp.uuidMtp(id), pagina, id)
    return Resposta(200, "text/xml; charset=utf-8", xml.toByteArray())
}

/** Página com o endereço da unidade de rede para mapear (o nome do certificado e, se estiver nele, o IP). */
internal fun PainelWeb.paginaUnidade(): Resposta {
    val modelo = app.assets.open("painel/unidade.html").use { it.readBytes() }.toString(Charsets.UTF_8)
    val est = PainelTls.estado(app, ipsDaRede(), ligadoTls())
    val ip = if (est.isNull("enderecoIp")) "" else est.optString("enderecoIp", "")
    var html = modelo.replace(Regex("<!--se:comip-->(.*?)<!--fim:comip-->", RegexOption.DOT_MATCHES_ALL)) { if (ip.isNotEmpty()) it.groupValues[1] else "" }
    html = html.replace("{{ENDERECO}}", Markup.escape("https://${PainelTls.nome(app)}:${PainelTls.PORTA}${DavLogica.PREFIXO}/"))
        .replace("{{ENDERECO_IP}}", Markup.escape(if (ip.isEmpty()) "" else ip.trimEnd('/') + DavLogica.PREFIXO + "/"))
    return Resposta(200, "text/html; charset=utf-8", html.toByteArray())
}

/**
 * O .cmd que deixa o Windows pronto e mapeia a unidade (ConectorWindows). Livre como o certificado: só leva o
 * endereço e o certificado público. Usa o IP quando ele está no certificado (nome sem ponto nem todo PC resolve).
 */
internal fun PainelWeb.conectorWindows(idioma: String?): Resposta {
    val pt = ConectorWindows.portugues(idioma)
    val pem = PainelTls.pemDaCa() ?: return erro(503, "o certificado ainda não foi gerado; tente em 1 minuto")
    val host = hostConector()
    val texto = ConectorWindows.script(host, PainelTls.PORTA, pem, Ssdp.nomeNaUnidade(PainelVizinhos.nomeDaTv(app)), pt) ?: return erro(503, "não consegui montar o conector")
    return Resposta(200, "application/octet-stream", texto.toByteArray(Charsets.US_ASCII),
        mapOf("Content-Disposition" to "attachment; filename=\"${ConectorWindows.arquivo(pt)}\"", "Cache-Control" to "no-store"))
}

/** O endereço da TV no conector: o IP quando ele está no certificado (nome sem ponto nem todo PC resolve). */
internal fun PainelWeb.hostConector(): String {
    val noCert = PainelTls.nomesNoCertificado()
    return ipsDaRede().firstOrNull { it in noCert } ?: PainelTls.nome(app)
}

internal fun PainelWeb.arquivoCertificado(): Resposta {
    val pem = PainelTls.pemDaCa() ?: return erro(503, "o certificado ainda não foi gerado; tente em 1 minuto")
    return Resposta(200, "application/x-x509-ca-cert", pem.toByteArray(),
        mapOf("Content-Disposition" to "attachment; filename=\"sofaly-panel.crt\""))
}
