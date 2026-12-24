package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.panel.PainelDav.Ambiente
import br.paulo.tvlauncher.takeSafe
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID

/** Unidade de rede (PainelDav): o que grava na TV, e as travas e propriedades "de mentira". Saiu do PainelDav na fase 5 da G. */

private fun PainelDav.pai(rel: String) = rel.substringBeforeLast('/', "")

/** A pasta onde [rel] vai ficar; sem ela, 409 (a RFC manda assim: "crie a pasta antes"). */
private fun PainelDav.pastaPai(rel: String): File {
    val p = try { PainelArquivos.resolver(pai(rel)) } catch (e: PainelArquivos.Erro) { throw PainelArquivos.Erro(409, "a pasta de destino não existe") }
    if (!p.isDirectory) throw PainelArquivos.Erro(409, "o destino não é uma pasta")
    return p
}

/**
 * PUT: grava o arquivo. Como no envio pela aba Arquivos, vai primeiro para um ".parcial" escondido e só ganha o
 * nome no fim (conexão caiu no meio = nada pela metade com o nome certo). Vai direto para o disco, aos pedaços:
 * um filme de 4 GB não passa pela memória. Antes de receber, confere o espaço livre (sempre sobram 200 MB).
 */
internal fun PainelDav.enviar(amb: Ambiente, req: Requisicao, entrada: InputStream, saida: OutputStream, rel: String, ip: String) {
    if (rel.isEmpty()) return texto(saida, req, 405, "a raiz não é um arquivo")
    val pasta = pastaPai(rel)
    val alvo = PainelArquivos.resolver(rel, deveExistir = false)
    if (alvo.isDirectory) return texto(saida, req, 405, "já existe uma pasta com esse nome")
    // O Finder manda "chunked" (tamanho desconhecido) e avisa o total em X-Expected-Entity-Length.
    val esperado = if (req.chunked) req.cabecalho("x-expected-entity-length")?.toLongOrNull() ?: -1L else req.tamanho
    val livre = PainelArquivos.livre()
    if (esperado > livre) return texto(saida, req, 507, "não cabe: faltam ${(esperado - livre) shr 20} MB na TV")
    // "Expect: 100-continue": o cliente espera o nosso "pode mandar" antes do corpo (senha e espaço já conferidos).
    if (req.cabecalho("expect")?.contains("100-continue", ignoreCase = true) == true) {
        saida.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1)); saida.flush()
    }
    val fluxo: InputStream = if (req.chunked) DavLogica.LeitorChunked(entrada) else req.fluxoCorpo()
    val parcial = File.createTempFile(".${alvo.name.takeSafe(40)}.", ".parcial", pasta)
    var total = 0L
    var antigoApagado = false
    try {
        FileOutputStream(parcial).use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = fluxo.read(buf)
                if (n < 0) break
                total += n
                if (total > livre) throw PainelArquivos.Erro(507, "a memória da TV encheu durante o envio")
                // Relê o espaço a cada ~16 MB: dois envios em paralelo mediam o mesmo "livre" e juntos comiam a folga.
                if ((total - n) shr 24 != total shr 24 && PainelArquivos.livre() <= 0) throw PainelArquivos.Erro(507, "a memória da TV encheu durante o envio")
                out.write(buf, 0, n)
            }
            if (!req.chunked && total != req.tamanho) throw IOException("chegaram $total de ${req.tamanho} bytes")
            out.fd.sync()
        }
        if (alvo.isDirectory) throw PainelArquivos.Erro(405, "já existe uma pasta com esse nome")
        val existia = alvo.exists()
        // rename() já substitui de uma vez; apagar antes perdia o antigo se o rename falhasse.
        if (!parcial.renameTo(alvo)) {
            if (alvo.isDirectory) throw PainelArquivos.Erro(405, "já existe uma pasta com esse nome")
            if (existia && !alvo.delete()) throw PainelArquivos.Erro(409, "não consegui substituir o arquivo")
            antigoApagado = existia
            if (!parcial.renameTo(alvo)) throw PainelArquivos.Erro(500, "não consegui dar o nome final ao arquivo")
        }
        amb.avisar(alvo)
        // Arquivo vazio é o "reservar o nome" do Windows e do Finder antes do envio de verdade: não enche o diário.
        if (total > 0) amb.registrar(ip, "unidade de rede: enviar ${alvo.name.takeSafe(80)} (${total / 1024} KB)")
        PainelHttp.escrever(saida, if (existia) 204 else 201, null, ByteArray(0), CABECALHOS)
    } catch (e: Exception) {
        // O antigo já saiu e o novo não ganhou o nome: o .parcial é a única cópia que sobrou (revisor 26/11).
        if (!antigoApagado) parcial.delete()
        if (e is PainelArquivos.Erro) throw e
        throw if (e is IOException) e else IOException(e)
    }
}

internal fun PainelDav.apagar(amb: Ambiente, req: Requisicao, saida: OutputStream, rel: String, ip: String) {
    if (rel.isEmpty()) return texto(saida, req, 403, "a raiz não se apaga")
    val n = try { PainelArquivos.apagar(rel, amb::avisar) } catch (e: PainelArquivos.Erro) {
        throw if (e.codigo == 400) PainelArquivos.Erro(403, e.message ?: "não pode") else e
    }
    amb.registrar(ip, "unidade de rede: apagar ${rel.take(80)} ($n item(ns))")
    PainelHttp.escrever(saida, 204, null, ByteArray(0), CABECALHOS)
}

internal fun PainelDav.criarPasta(req: Requisicao, entrada: InputStream, saida: OutputStream, rel: String) {
    if (req.tamanho > 0 || req.chunked) { corpoXml(req, entrada); return texto(saida, req, 415, "MKCOL sem corpo") }
    if (rel.isEmpty()) return texto(saida, req, 405, "a raiz já existe")
    pastaPai(rel)
    val nova = PainelArquivos.resolver(rel, deveExistir = false)
    if (nova.exists()) return texto(saida, req, 405, "já existe")
    if (!nova.mkdir()) return texto(saida, req, 500, "o Android não deixou criar a pasta")
    PainelHttp.escrever(saida, 201, null, ByteArray(0), CABECALHOS)
}

/** Destino de MOVE/COPY já conferido: o caminho, se havia algo lá e se isso sai do lugar antes ([substituir]). */
private class Destino(val rel: String, val existia: Boolean, val tirarAntes: Boolean)

/** null = já existe e o cliente pediu para não sobrescrever (412). */
private fun PainelDav.prepararDestino(amb: Ambiente, req: Requisicao, origem: File, rel: String, movendo: Boolean): Destino? {
    val dest = DavLogica.destino(req.cabecalho("destination"), req.cabecalho("host")) ?: throw PainelArquivos.Erro(400, "destino inválido")
    if (dest.isEmpty() || dest == rel) throw PainelArquivos.Erro(403, "destino igual à origem")
    pastaPai(dest)
    val alvo = PainelArquivos.resolver(dest, deveExistir = false)
    if (origem.isDirectory && ChecagensPainel.dentroDe(alvo.canonicalPath, origem.canonicalPath))
        throw PainelArquivos.Erro(403, "não dá para pôr uma pasta dentro dela mesma")
    // Destino que CONTÉM a origem (MOVE Fotos/2024/a.jpg -> Fotos): com Overwrite: T apagava Fotos inteira, origem
    // junto, e só então o mover dava 404. Sem lixeira: perda definitiva.
    if (alvo.exists() && ChecagensPainel.dentroDe(origem.canonicalPath, alvo.canonicalPath))
        throw PainelArquivos.Erro(403, "o destino contém a origem")
    // Mesmo arquivo com outra caixa ("foto.JPG" -> "foto.jpg"). Só o mesmo arquivo de verdade (isSameFile): num disco
    // que diferencia caixa, "foto.jpg" é OUTRO arquivo e vale o Overwrite.
    val mesmo = alvo.exists() && runCatching { Files.isSameFile(alvo.toPath(), origem.toPath()) }.getOrDefault(false)
    // COPY de um arquivo para ele mesmo abria a leitura e depois a escrita do mesmo arquivo: zerava.
    if (mesmo && !movendo) throw PainelArquivos.Erro(403, "destino igual à origem")
    val existia = alvo.exists() && !mesmo
    if (existia) {
        if (!DavLogica.sobrescrever(req.cabecalho("overwrite"))) return null
        // MOVE de pasta do sistema seria recusado pelo mover(): confere antes de mexer no destino.
        if (movendo && !rel.contains('/') && origem.isDirectory && ChecagensPainel.pastaPadraoTopo(rel))
            throw PainelArquivos.Erro(403, "a pasta \"$rel\" é do sistema e fica onde está")
        if (!dest.contains('/') && alvo.isDirectory && ChecagensPainel.pastaPadraoTopo(dest))
            throw PainelArquivos.Erro(400, "a pasta \"$dest\" é do sistema: apague o que tem dentro dela")
    }
    // Arquivo sobre arquivo na cópia: nada sai antes; a cópia grava num temporário e o rename substitui no fim
    // (revisor 26/11: disco cheio no meio deixava o destino apagado e um arquivo truncado com o nome certo).
    return Destino(dest, existia, existia && (movendo || origem.isDirectory || alvo.isDirectory))
}

/**
 * Faz a troca ([fazer]) com o que havia no destino guardado de lado, na mesma pasta: só é apagado depois de dar certo e
 * volta para o lugar se falhar. Antes (até 24/12/2026) era apagado primeiro: o mover ou a cópia recusados em seguida
 * (nome reservado, o Android negou, disco cheio) deixavam a pessoa sem o arquivo antigo. Sem lixeira: perda definitiva.
 */
private fun PainelDav.substituir(amb: Ambiente, d: Destino, movendo: Boolean, fazer: () -> Unit) {
    if (!d.tirarAntes) return fazer()
    val alvo = PainelArquivos.resolver(d.rel)
    val guardado = generateSequence(0) { it + 1 }.map { File(alvo.parentFile, ".${alvo.name.takeSafe(40)}.trocando$it") }.first { !it.exists() }
    if (!alvo.renameTo(guardado)) throw PainelArquivos.Erro(500, "o Android não deixou substituir o que havia no destino")
    try { fazer() } catch (e: Exception) {
        // Cópia pela metade sai; no mover, o que está no lugar já é o arquivo da pessoa: fica.
        if (!movendo && alvo.exists()) runCatching { PainelArquivos.apagar(d.rel, amb::avisar) }
        if (!alvo.exists()) guardado.renameTo(alvo)
        throw e
    }
    PainelArquivos.apagar(pai(d.rel).let { if (it.isEmpty()) guardado.name else "$it/${guardado.name}" }, amb::avisar)
}

internal fun PainelDav.mover(amb: Ambiente, req: Requisicao, saida: OutputStream, rel: String, ip: String) {
    if (rel.isEmpty()) return texto(saida, req, 403, "a raiz não se move")
    val origem = PainelArquivos.resolver(rel)
    val d = prepararDestino(amb, req, origem, rel, movendo = true) ?: return texto(saida, req, 412, "já existe no destino")
    substituir(amb, d, movendo = true) { PainelArquivos.mover(rel, pai(d.rel), d.rel.substringAfterLast('/'), amb::avisar) }
    amb.registrar(ip, "unidade de rede: mover ${rel.take(60)} → ${d.rel.take(60)}")
    PainelHttp.escrever(saida, if (d.existia) 204 else 201, null, ByteArray(0), CABECALHOS)
}

internal fun PainelDav.copiar(amb: Ambiente, req: Requisicao, saida: OutputStream, rel: String, ip: String) {
    val origem = PainelArquivos.resolver(rel)
    val soAPasta = req.cabecalho("depth")?.trim() == "0"
    if (!(soAPasta && origem.isDirectory) && tamanhoTotal(origem) > PainelArquivos.livre()) return texto(saida, req, 507, "não cabe na TV")
    val d = prepararDestino(amb, req, origem, rel, movendo = false) ?: return texto(saida, req, 412, "já existe no destino")
    val alvo = PainelArquivos.resolver(d.rel, deveExistir = false)
    substituir(amb, d, movendo = false) { copiarTudo(origem, alvo, soAPasta = soAPasta) }
    amb.avisar(alvo)
    amb.registrar(ip, "unidade de rede: copiar ${rel.take(60)} → ${d.rel.take(60)}")
    PainelHttp.escrever(saida, if (d.existia) 204 else 201, null, ByteArray(0), CABECALHOS)
}

/** Bytes de um arquivo ou de uma pasta inteira (links simbólicos não contam nem são seguidos). */
private fun tamanhoTotal(f: File): Long =
    if (Files.isSymbolicLink(f.toPath())) 0L
    else if (f.isDirectory) (f.listFiles() ?: emptyArray()).sumOf { tamanhoTotal(it) } else f.length()

/** Copia sem seguir links simbólicos (um link poderia apontar para fora da memória interna). */
private fun copiarTudo(de: File, para: File, soAPasta: Boolean = false) {
    if (Files.isSymbolicLink(de.toPath())) return
    if (de.isDirectory) {
        if (!para.exists() && !para.mkdir()) throw PainelArquivos.Erro(500, "o Android não deixou criar a pasta")
        if (!soAPasta) (de.listFiles() ?: emptyArray()).forEach { copiarTudo(it, File(para, it.name)) }
    } else {
        val tmp = File.createTempFile(".${para.name.takeSafe(40)}.", ".parcial", para.parentFile)
        try {
            FileInputStream(de).use { i -> FileOutputStream(tmp).use { o -> i.copyTo(o, 64 * 1024); o.fd.sync() } }
            tmp.setLastModified(de.lastModified())
            if (!tmp.renameTo(para)) throw PainelArquivos.Erro(500, "não consegui dar o nome final ao arquivo")
        } catch (e: IOException) {
            // Disco cheio ou arquivo ilegível: com resposta. Sem ela a conexão caía muda e o computador culpava a rede.
            tmp.delete(); throw PainelArquivos.Erro(500, "a TV não conseguiu copiar \"${de.name}\"")
        } catch (e: Exception) { tmp.delete(); throw e }
    }
}

// ---------------------------------------------------------------- travas e propriedades (de mentira)

internal fun PainelDav.travar(req: Requisicao, entrada: InputStream, saida: OutputStream, rel: String) {
    val corpo = if (req.tamanho > 0 || req.chunked) corpoXml(req, entrada, LIMITE_XML_REGEX) else ""
    var f = PainelArquivos.resolver(rel, deveExistir = false)
    var codigo = 200
    if (!f.exists()) {
        // LOCK num nome que não existe cria um arquivo vazio (RFC 4918, 9.10.4): é como o Windows reserva o nome.
        pastaPai(rel)
        if (!f.createNewFile()) return texto(saida, req, 409, "não consegui criar o arquivo")
        f = PainelArquivos.resolver(rel)
        codigo = 201
    }
    // Renovação (sem corpo, com If: (<token>)): devolve o mesmo token.
    val token = DavLogica.tokenDoIf(req.cabecalho("if")) ?: "opaquelocktoken:${UUID.randomUUID()}"
    xml(saida, codigo, DavLogica.lockXml(token, rel, f.isDirectory, DavLogica.donoDoLock(corpo), LOCK_SEGUNDOS),
        mapOf("Lock-Token" to "<$token>"))
}

/** PROPPATCH: dizemos "ok" a tudo; só a data de modificação (que o Windows manda após copiar) vale de verdade. */
internal fun PainelDav.proppatch(req: Requisicao, entrada: InputStream, saida: OutputStream, rel: String) {
    val f = PainelArquivos.resolver(rel)
    val props = DavLogica.propsDoProppatch(corpoXml(req, entrada, LIMITE_XML_REGEX))
    DavLogica.dataPedida(props)?.let { f.setLastModified(it) }   // se o Android não deixar, fica a data da cópia
    xml(saida, 207, DavLogica.proppatchXml(rel, f.isDirectory, props))
}
