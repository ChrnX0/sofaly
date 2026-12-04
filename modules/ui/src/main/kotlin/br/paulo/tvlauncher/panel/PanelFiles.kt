package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.takeSafe
import br.paulo.tvlauncher.VodActivity
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONObject

/** Painel web: os arquivos da TV (listar, baixar, ver, enviar, pasta, tocar, mover, apagar). Saiu do PainelWeb na refatoração G (02/12/2026). */

/** Sem o "acesso a todos os arquivos", tenta se conceder pelo shell; se não der, a resposta de erro pronta. */
internal fun PainelWeb.semAcesso(): Resposta? =
    if (PainelArquivos.garantirAcesso(app)) null
    else erro(503, "o launcher ainda não tem acesso à memória interna, e o shell dele não respondeu para conceder. " +
        "Confira se a depuração sem fio está ligada na TV e tente de novo.")

internal fun PainelWeb.baixarArquivo(req: Requisicao, ip: String): Resposta {
    semAcesso()?.let { return it }
    val f = PainelArquivos.paraBaixar(req.consulta["caminho"])
    if (req.consulta["ver"] == "1") {
        // Prévia dentro do painel: só tipos da lista fechada, e com CSP "sandbox" por cima (mesmo que um arquivo
        // mentisse a extensão, o navegador o trataria como de outra origem, sem cookie nem script).
        val tipo = PainelHttp.tipoPrevia(f.name) ?: return erro(415, "esse tipo de arquivo não tem prévia: baixe para abrir")
        // Registra a prévia como um download (é o arquivo saindo da TV), uma vez: os pedaços seguintes de um vídeo
        // (Range que não começa no 0) não enchem o registro.
        val range = req.cabecalho("range")
        if (range == null || range.replace(" ", "").startsWith("bytes=0-")) PainelArmazem.registrar(app, ip, "ver ${f.name.takeSafe(80)}", "ok")
        return Resposta(200, tipo, ByteArray(0), mapOf(
            "Content-Disposition" to PainelHttp.nomeParaBaixar(f.name).replaceFirst("attachment", "inline"),
            "Content-Security-Policy" to "sandbox; default-src 'none'; img-src 'self'; media-src 'self'; style-src 'unsafe-inline'"),
            arquivo = f, range = range)
    }
    PainelArmazem.registrar(app, ip, "baixar ${f.name.takeSafe(80)}", "ok")
    return Resposta(200, "application/octet-stream", ByteArray(0),
        mapOf("Content-Disposition" to PainelHttp.nomeParaBaixar(f.name)), arquivo = f)
}

internal fun PainelWeb.enviarArquivo(req: Requisicao, token: String?, ip: String): Resposta {
    // Substituir apaga o arquivo antigo: pede o PIN de novo, como apagar (revisão 09/11/2026). Antes de ler o corpo.
    if (req.consulta["substituir"] == "1" && !sessoes.elevada(token)) return precisaPin()
    semAcesso()?.let { return it }
    val nome = req.consulta["nome"]
    val f = PainelArquivos.receber(app, req.consulta["pasta"], nome, req.tamanho,
        req.consulta["substituir"] == "1", req.fluxoCorpo())
    PainelArmazem.registrar(app, ip, "enviar ${f.name.takeSafe(80)} (${req.tamanho / 1024} KB)", "ok")
    return json(200, JSONObject().put("ok", true).put("livre", PainelArquivos.livre()))
}

internal fun PainelWeb.criarPasta(req: Requisicao, ip: String): Resposta {
    semAcesso()?.let { return it }
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    PainelArquivos.criarPasta(o.optString("pasta"), o.optString("nome"))
    PainelArmazem.registrar(app, ip, "nova pasta ${o.optString("nome").take(80)}", "ok")
    return json(200, JSONObject().put("ok", true))
}

/**
 * Ideia 17 (estudo global 20/11): toca na TV um vídeo ou música que está nos arquivos dela (o painel manda logo
 * depois de enviar o que a pessoa arrastou). Por quê: mostrar o vídeo da viagem era copiar para a TV e procurar o
 * arquivo com a cruz. Como: só arquivo de vídeo/áudio da lista de prévia, aberto no nosso player (VodActivity),
 * pelo mesmo caminho file:///storage/ que a TV já aceita para pendrive (Pastas.arquivoLocalPermitido).
 */
internal fun PainelWeb.tocarArquivo(req: Requisicao, ip: String): Resposta {
    semAcesso()?.let { return it }
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val f = PainelArquivos.paraBaixar(o.optString("caminho"))
    val tipo = PainelHttp.tipoPrevia(f.name) ?: return erro(415, "esse tipo de arquivo não toca na TV")
    if (!tipo.startsWith("video/") && !tipo.startsWith("audio/")) return erro(415, "só vídeo ou música tocam na TV; foto vai como recado")
    val url = android.net.Uri.fromFile(f).toString()
    if (!Pastas.arquivoLocalPermitido(url)) return erro(403, "esse lugar não pode ser tocado")
    AutoDesligar.atividade()
    VodActivity.abrirUrlEm(app, url, f.nameWithoutExtension, -1L)   // -1 = continua de onde parou (revisor 26/11)
    PainelArmazem.registrar(app, ip, "tocar na TV ${f.name.takeSafe(80)}", "ok")
    return json(200, JSONObject().put("ok", true))
}

/** Renomear e mover são a mesma coisa (um rename): não apagam nada, então não pedem o PIN de novo. */
internal fun PainelWeb.moverArquivo(req: Requisicao, ip: String): Resposta {
    semAcesso()?.let { return it }
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val de = o.optString("caminho")
    val novo = PainelArquivos.mover(app, de, o.optString("pasta"), o.optString("nome"))
    PainelArmazem.registrar(app, ip, "mover ${de.take(100)} -> ${novo.take(100)}", "ok")
    return json(200, JSONObject().put("ok", true).put("caminho", novo))
}

internal fun PainelWeb.apagarArquivo(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    semAcesso()?.let { return it }
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val caminho = o.optString("caminho")
    val n = PainelArquivos.apagar(app, caminho)
    PainelArmazem.registrar(app, ip, "apagar ${caminho.take(120)}", "ok, $n item(ns)")
    return json(200, JSONObject().put("ok", true).put("apagados", n))
}
