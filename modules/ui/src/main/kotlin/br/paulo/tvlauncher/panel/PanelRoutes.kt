package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.DeviceName
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.ConectarClaudeActivity
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.backup.BackupAutomatico
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.backup.MudarDeTvRegras
import br.paulo.tvlauncher.family.FotoPerfil
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.Recado
import br.paulo.tvlauncher.mcp.ChaveAcesso
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.observer.SofyMotion
import br.paulo.tvlauncher.observer.SofyTv
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Congelar
import br.paulo.tvlauncher.privilege.PrimeiraPoderes
import br.paulo.tvlauncher.privilege.SaudeAcesso
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.VideosProtetor
import br.paulo.tvlauncher.settings.AltoContraste
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.txt
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** As rotas do painel web: o que cada endereço faz, depois das barreiras (Host/Origin, sessão, PIN) do PainelWeb.atender (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões do objeto PainelWeb, no mesmo pacote. */

/**
 * Botão "Gerar certificado novo" do painel (pede o PIN de novo): CA nova, e reabre a porta https com ela.
 * Com {"nome": "tv-sala"} no corpo, troca antes o nome da TV no certificado (o que está no DNS do roteador).
 */
internal fun PainelWeb.renovarCertificado(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val novoNome = corpoJson(req)?.optText("nome", "")?.trim()?.lowercase().orEmpty()
    if (novoNome.isNotEmpty()) {
        if (!ChecagensPainel.nomeCertificadoValido(novoNome))
            return erro(400, "nome inválido: uma palavra só, com letras, números e hífen (ex.: tv-sala)")
        PainelTls.definirNome(app, novoNome)
    }
    val rede = redes().entries.minByOrNull { it.key }
    val e = PainelTls.emitir(app, rede?.key, rede?.value ?: 24)
    PainelArmazem.registrar(app, ip, "gerar certificado https novo", if (e == null) "falhou" else "ok")
    if (e == null) return erro(500, "a TV não conseguiu gerar o certificado")
    val minha = synchronized(this) { geracao }
    // Fecha a porta velha (as conexões já abertas, inclusive esta, continuam até responder) e abre com o novo.
    try { servidorTls?.close() } catch (_: IOException) {}   // limpeza: se já estava fechado/solto, não muda nada
    Thread({ abrirTls(minha, e) }, "Painel-https").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    return json(200, PainelTls.estado(app, ipsDaRede(), true))
}

/**
 * As checagens de [rotear] que não dependem do corpo, feitas ANTES de lê-lo: nome (Host), e nos POST a origem e o
 * X-Painel; nos corpos maiores que o comum, também a sessão. null = pode ler o corpo. [rotear] confere tudo de
 * novo (fica um caminho só para as regras); aqui é só para não gastar thread e memória com quem vai ser recusado.
 */
internal fun PainelWeb.antesDoCorpo(req: Requisicao, https: Boolean): Resposta? {
    val host = req.cabecalho("host")
    if (!hostOk(host, https)) return erro(421, "nome desconhecido")
    // Cena e recado por link vêm de fora do painel, sem Origin (o token vai no caminho): corpo pequeno, comum.
    if (req.caminho.startsWith("/cena/") || req.caminho.startsWith("/recado/")) return null
    if (req.metodo == "POST" &&
        (!ChecagensPainel.origemPermitida(req.cabecalho("origin"), host) || req.cabecalho("x-painel") != "1"))
        return erro(403, "pedido de fora do painel")
    // Elevação 19.7: a TV antiga manda o envelope sem sessão (ela não tem o PIN desta). O segredo do QR é conferido
    // AQUI, antes de ler o corpo: chute errado não gasta memória, e depois de 5 erros a porta fecha.
    if (req.caminho == "/api/mudar/receber" && req.metodo == "POST") {
        if (!MudarDeTv.recebendo()) return erro(410, "esta TV não está esperando (abra 'Trazer de outra TV' nela)")
        return when (MudarDeTv.conferirSegredo(req.cabecalho("x-mudar"))) {
            MudarDeTvRegras.Conferencia.OK -> null
            MudarDeTvRegras.Conferencia.ERRADO -> erro(403, "código errado")
            MudarDeTvRegras.Conferencia.VENCIDO -> erro(410, "o código venceu; gere outro na TV nova")
        }
    }
    if (req.tamanho > LIMITE_CORPO &&
        !sessoes.existe(tokenDe(req, https))) return erro(401, "entre com o PIN")
    return null
}

internal fun PainelWeb.rotear(req: Requisicao, ip: String, https: Boolean): Resposta {
    val host = req.cabecalho("host")
    if (!hostOk(host, https)) return erro(421, "nome desconhecido")
    // Cena por link (Atalhos do iPhone, Home Assistant): vem de fora do painel, sem Origin; a senha é o token.
    if (req.caminho.startsWith("/cena/")) return PainelExtras.cena(app, req.metodo, req.caminho.removePrefix("/cena/"), ip).let { json(it.first, it.second) }
    // Recado por link (Home Assistant, formato TvOverlay/PiPup): também de fora, com o token no caminho.
    if (req.caminho.startsWith("/recado/")) return PainelExtras.recadoPorLink(app, req.metodo, req.caminho.removePrefix("/recado/"),
        if (req.metodo == "POST") req.corpoTexto() else null, ip).let { json(it.first, it.second) }
    if (req.metodo == "POST") {
        if (!ChecagensPainel.origemPermitida(req.cabecalho("origin"), host) || req.cabecalho("x-painel") != "1")
            return erro(403, "pedido de fora do painel")
    } else if (req.metodo != "GET") {
        return erro(405, "método não suportado")
    }

    // Página e arquivos dela: livres (a página de login é ela mesma).
    if (req.metodo == "GET") estatico(req.caminho)?.let { return it }
    // https na rede de casa (PainelTls): passo a passo, o arquivo para instalar e o estado. Livres como a página:
    // o certificado é público por natureza e é preciso baixá-lo ANTES de conseguir entrar pelo https.
    if (req.metodo == "GET") when (req.caminho) {
        "/certificado" -> return paginaCertificado(req.cabecalho("user-agent"), req.cabecalho("accept-language"))
        // A TV na tela "Rede" do Windows (Ssdp/AnuncioUpnp): a descrição do aparelho e a página que o duplo clique
        // abre. Livres como a do certificado (não dizem nada além do endereço). Desde 18/11/2026 sempre que o
        // painel está ligado (o atalho "· painel" não depende mais da unidade de rede).
        Ssdp.CAMINHO_DESCRICAO -> return descricaoUpnp(host)
        "/unidade" -> if (PainelDav.ligado(app)) return paginaUnidade()
        Ssdp.CAMINHO_MTP -> if (PainelDav.ligado(app)) return descricaoMtp(host)
        // o ícone da marca que as descrições acima apontam (só os nomes da lista: nada de caminho vindo de fora)
        in Ssdp.ARQUIVOS_ICONE.keys.map { Ssdp.CAMINHO_ICONES + it } -> return Resposta(200, "image/png",
            app.assets.open("upnp/" + req.caminho.removePrefix(Ssdp.CAMINHO_ICONES)).use { it.readBytes() }, mapOf("Cache-Control" to "max-age=86400"))
        // o ícone do atalho "Abrir o painel da TV.url" (PanelShortcut)
        PanelShortcut.ICON_PATH -> return Resposta(200, "image/x-icon",
            app.assets.open("upnp/sofaly.ico").use { it.readBytes() }, mapOf("Cache-Control" to "max-age=86400"))
        Ssdp.CAMINHO_MTP_SERVICO -> if (PainelDav.ligado(app)) return Resposta(200, "text/xml; charset=utf-8", Ssdp.SERVICO_MTP.toByteArray())
        // O .cmd roda como administrador e instala um certificado no Windows: só sai pela porta https (15/11/2026).
        // Pelo http, alguém no meio do caminho trocaria o certificado de dentro dele; lá, manda para o https.
        ConectorWindows.CAMINHO -> if (PainelDav.ligado(app)) return if (https) conectorWindows(req.cabecalho("accept-language")) else
            Resposta(302, "text/plain; charset=utf-8", ByteArray(0),
                mapOf("Location" to "https://${hostConector()}:${PainelTls.PORTA}${ConectorWindows.CAMINHO}", "Cache-Control" to "no-store"))
        // A arte do fundo da TV (26/11/2026, Paulo: arte com véu em tudo, painel e celular inclusive): a mesma foto da
        // HOME, atrás do painel. Livre como a página (é uma das 3 fotos de fábrica); "do tema" = 404 e fica o grafite.
        "/arte.jpg" -> return br.paulo.tvlauncher.home.StripBackground.fotoAgora(app)?.asset?.let { a ->   // "Com o tempo": a foto da cena
            Resposta(200, "image/jpeg", app.assets.open(a).use { it.readBytes() }, mapOf("Cache-Control" to "max-age=300"))
        } ?: erro(404, "sem arte")
        "/certificado.crt" -> return arquivoCertificado()
        "/certificado.css" -> return Resposta(200, "text/css; charset=utf-8",
            app.assets.open("painel/certificado.css").use { it.readBytes() })
        "/api/certificado" -> return json(200, PainelTls.estado(app, ipsDaRede(), ligadoTls()))
    }

    val token = tokenDe(req, https)
    when (req.caminho) {
        "/api/estado" -> return estado(token)
        "/api/eventos" -> if (req.metodo == "GET") return eventos(token)
        "/api/entrar" -> if (req.metodo == "POST") return entrar(req, ip)
        "/api/entrar-qr" -> if (req.metodo == "POST") return entrarPeloQr(req, ip)
        // Item 9 (Brainstorm 26/11): o app do celular troca a chave de aparelho por uma sessão (sem PIN, sem elevação).
        "/api/aparelho/entrar" -> if (req.metodo == "POST") return entrarComAparelho(req, ip, https)
        "/api/convite/entrar" -> if (req.metodo == "POST") return entrarPorConvite(req, ip)   // elevação 18.1
        // Elevação 19.7 (TV nova): a chave pública e o envelope, livres de sessão mas só com a tela aberta na TV.
        // O segredo do envelope já foi conferido em antesDoCorpo.
        "/api/mudar/chave" -> if (req.metodo == "GET") return MudarDeTv.chavePublica()?.takeIf { MudarDeTv.recebendo() }
            ?.let { json(200, JSONObject().put("publica", it)) } ?: erro(410, "esta TV não está esperando")
        "/api/mudar/receber" -> if (req.metodo == "POST") return receberDeOutraTv(req, ip)
        "/api/primeira" -> if (req.metodo == "POST") return primeiraConfig(req, ip)   // ideia 97: cria o PIN
        // Ideia 99: digital do celular (passkey), só pelo https do Tailscale. Estado e desafio são livres como a
        // página de entrar; a entrada confere a assinatura.
        "/api/chave/estado" -> if (req.metodo == "GET") return json(200, JSONObject()
            .put("disponivel", chaveDisponivel(host)).put("temChaves", PainelArmazem.chaves(app).isNotEmpty()))
        "/api/chave/desafio" -> if (req.metodo == "POST") {
            if (!chaveDisponivel(host)) return erro(403, "a digital só funciona pelo endereço do Tailscale (https)")
            return json(200, JSONObject().put("desafio", desafiosChave.novo()).put("rpId", ChaveAcesso.rpId(host!!)))
        }
        "/api/chave/entrar" -> if (req.metodo == "POST") return entrarComChave(req, host, ip)
        "/api/sair" -> if (req.metodo == "POST") { sessoes.encerrar(token); return json(200, JSONObject().put("ok", true), cookieApagado()) }
    }
    if (!req.caminho.startsWith("/api/")) return erro(404, "não existe")
    // As outras TVs da casa: a página pede sozinha junto com o estado (a cada 30 s). existe() e não valida(),
    // pelo mesmo motivo do /api/estado: consulta automática não pode manter a sessão viva para sempre.
    if (req.caminho == "/api/tvs" && req.metodo == "GET")
        return if (sessoes.existe(token)) json(200, PainelVizinhos.json(app)) else erro(401, "entre com o PIN")
    if (!sessoes.valida(token)) return erro(401, "entre com o PIN")
    // Elevação 18.1: a trava do papel (família, convidado) vale para TODA rota daqui para baixo, antes de qualquer
    // leitura ou ação. O que não está na lista do papel é negado (PapeisPainel.permite).
    val papel = sessoes.papel(token) ?: return erro(401, "entre com o PIN")
    if (!PapeisPainel.permite(papel, req.metodo, req.caminho))
        return erro(403, "seu acesso a esta TV não inclui isto") { put("papel", papel.chave) }
    // App escondido não existe para família e convidado (HiddenApps.kt): a trava fica aqui, antes de qualquer rota de app.
    val hidden = if (papel == PapeisPainel.Papel.DONO) { _: String -> false } else HiddenApps.rule(app)
    HiddenApps.appIn(req.caminho, if (req.caminho == "/api/today/open") corpoJson(req)?.optText("id") else null)?.let {
        if (!HiddenApps.canSee(papel, it, hidden)) return erro(404, "app não encontrado")
    }
    when (req.caminho) {
        "/api/papeis" -> if (req.metodo == "GET") return json(200, JSONObject().put("convites",
            JSONArray().apply { convites().forEach { put(PapeisPainel.publico(it)) } }))
        "/api/papeis/convite" -> if (req.metodo == "POST") return criarConvite(req, token, ip, https, host)
        "/api/papeis/revogar" -> if (req.metodo == "POST") return revogarConvite(req, token, ip)
        "/api/aparelhos" -> if (req.metodo == "GET") return listarAparelhos()
        "/api/aparelho/emitir" -> if (req.metodo == "POST") {
            if (!sessoes.elevada(token)) return precisaPin()
            return emitirAparelho(req, ip, https)
        }
        // Pede o PIN (revisor 26/11): é a única ação sobre o acesso permanente; sem isso uma sessão aberta com a chave
        // de um celular revogava todos os outros.
        "/api/aparelhos/revogar" -> if (req.metodo == "POST") {
            if (!sessoes.elevada(token)) return precisaPin()
            return revogarAparelho(req, ip)
        }
    }
    // Cuidar de longe (ideias 77-79, PainelCuidar.kt). A foto do pedido de ajuda é imagem: sai daqui mesmo.
    if (req.caminho == "/api/cuidar/foto" && req.metodo == "GET") {
        val f = CuidarDeLongeTv.fotoAjuda(app) ?: return erro(404, "sem foto de pedido de ajuda nas últimas 24 h")
        return Resposta(200, "image/jpeg", f.readBytes(), mapOf("Cache-Control" to "no-store"))
    }
    if (req.caminho == "/api/cuidar" || req.caminho.startsWith("/api/cuidar/")) {
        PainelCuidar.rotear(app, req.metodo, req.caminho.removePrefix("/api/cuidar"),
            if (req.metodo == "POST") corpoJson(req) else null, sessoes.elevada(token), ip)
            ?.let { return json(it.first, it.second) }
    }
    if (req.caminho == "/api/today" || req.caminho == "/api/today/open") {   // 15/12/2026: "Hoje na TV" do celular (TodayOnTv.kt)
        TodayOnTv.rotear(app, req.metodo, req.caminho.removePrefix("/api/today"),
            if (req.metodo == "POST") corpoJson(req) else null, papel == PapeisPainel.Papel.CONVIDADO, ip)
            ?.let {
                if (papel != PapeisPainel.Papel.DONO && req.metodo == "GET") HiddenApps.trimIsland(it.second, playingIsHidden(papel, hidden))
                return json(it.first, it.second)
            }
    }
    if (req.caminho == "/api/addons" || req.caminho.startsWith("/api/addons/")) {   // 16/11/2026: PainelAddons.kt
        PainelAddons.rotear(app, req.metodo, req.caminho.removePrefix("/api/addons"),
            if (req.metodo == "POST") corpoJson(req) else null, sessoes.elevada(token), ip)
            ?.let { return json(it.first, it.second) }
    }
    if (req.caminho == "/api/plugins" || req.caminho.startsWith("/api/plugins/")) {   // 24/11/2026: PanelPlugins.kt
        PanelPlugins.rotear(app, req.metodo, req.caminho.removePrefix("/api/plugins"),
            if (req.metodo == "POST") corpoJson(req) else null, sessoes.elevada(token), ip)
            ?.let { return json(it.first, it.second) }
    }
    // Microfone e câmera do celular (24/11/2026, PanelStream.kt): WebSocket na mesma porta https, depois da sessão.
    if (req.caminho == PanelStream.ROTA && req.metodo == "GET") {
        val pedido = PanelStream.handshake(req.cabecalho("upgrade"), req.cabecalho("sec-websocket-key"), req.cabecalho("origin"),
            req.cabecalho("host"), req.consulta["k"]) ?: return erro(400, "WebSocket inválido")
        val entrada = req.fluxoBruto() ?: return erro(400, "sem conexão")
        return Resposta(101, null, ByteArray(0), leituraMs = PanelStream.IDLE_MS,
            fluxo = { PanelStream.serve(app, pedido, entrada, it) })
    }
    if (req.caminho == "/api/companion" || req.caminho.startsWith("/api/companion/")) {   // 24/11/2026: PanelCompanion.kt
        PanelCompanion.rotear(app, req.metodo, req.caminho.removePrefix("/api/companion"),
            if (req.metodo == "POST") corpoJson(req) else null)
            ?.let { return json(it.first, it.second) }
    }
    if (req.caminho == "/api/storage" || req.caminho.startsWith("/api/storage/")) {   // 20/11/2026: PainelStorage.kt
        PainelStorage.rotear(app, req.metodo, req.caminho.removePrefix("/api/storage"),
            if (req.metodo == "POST") corpoJson(req) else null, sessoes.elevada(token), ip)
            ?.let { return json(it.first, it.second) }
    }
    if (req.caminho.startsWith("/api/cast/")) {   // 03/12/2026: PanelCast.kt (transmitir foto/vídeo do descanso para outra TV)
        PanelCast.rotear(app, req.metodo, req.caminho.removePrefix("/api/cast/"), req.consulta, ip)?.let { return json(it.first, it.second) }
    }
    if (req.caminho.startsWith("/api/extras/")) {   // ideias de 10/11/2026: PainelExtras.kt
        if (req.caminho == "/api/extras/video" && req.metodo == "GET")
            return Resposta(200, null, ByteArray(0), fluxo = { PainelExtras.video(app, it) })
        // Ícones da cruz (21/11/2026, PanelIcons.kt): conjunto, troca item a item e a prévia de cada desenho.
        when {
            // Capa do que está tocando (15/12/2026): o cartão "Tocando agora" do celular; o JSON diz se há ("capa").
            req.caminho == "/api/extras/tocando" && papel != PapeisPainel.Papel.DONO && playingIsHidden(papel, hidden) ->
                return if (req.metodo == "GET") json(200, HiddenApps.playing(papel, br.paulo.tvlauncher.listen.TocandoAgoraTv.json(app), hidden))
                    else erro(409, "nada tocando (ou a chave está desligada)")
            req.caminho == "/api/extras/tocando/capa" && req.metodo == "GET" ->
                return if (papel != PapeisPainel.Papel.DONO && playingIsHidden(papel, hidden)) erro(404, "sem capa") else br.paulo.tvlauncher.listen.TocandoAgoraTv.capa(app)?.let { Resposta(200, "image/jpeg", it) } ?: erro(404, "sem capa")
            req.caminho == "/api/extras/icons/image" && req.metodo == "GET" ->
                return PanelIcons.image(app, req.consulta["style"], req.consulta["type"])
                    ?.let { Resposta(200, "image/webp", it) } ?: erro(404, "não existe")
            req.caminho == "/api/extras/icons" && req.metodo == "GET" -> return json(200, PanelIcons.state(app).put("ok", true))
            req.caminho == "/api/extras/icons" && req.metodo == "POST" -> {
                val r = corpoJson(req)?.let { PanelIcons.change(app, it) } ?: return erro(400, "conjunto ou ícone desconhecido")
                PainelArmazem.registrar(app, ip, "ícones da cruz: ${corpoJson(req)}", "ok")
                return json(200, r.put("ok", true))
            }
        }
        PainelExtras.rotear(app, req.metodo, req.caminho.removePrefix("/api/extras/"),
            if (req.metodo == "POST") corpoJson(req) else null, req.consulta, sessoes.elevada(token), ip)
            ?.let { return json(it.first, it.second) }
    }

    when (req.caminho) {
        "/api/confirmar" -> if (req.metodo == "POST") return confirmar(req, token, ip)
        // Estudo do painel (PR 5): "Escondidos" dos Apps só abre com o PIN conferido há pouco, igual à TV.
        "/api/elevada" -> if (req.metodo == "GET") return if (sessoes.elevada(token)) json(200, JSONObject().put("ok", true)) else precisaPin()
        "/api/apps" -> if (req.metodo == "GET")
            return json(200, JSONObject().put("apps", HiddenApps.list(papel, PainelApps.listar(app), hidden)))
        "/api/backup" -> if (req.metodo == "GET") return baixarBackup(ip)
        "/api/backup/anterior" -> if (req.metodo == "GET") return backupAnterior()
        "/api/backup/restaurar" -> if (req.metodo == "POST") return restaurar(req, token, ip)
        // Backup completo e cifrado (BackupCompleto.kt): leva segredos, então baixar também pede o PIN de novo.
        "/api/backup/completo" -> if (req.metodo == "POST") return backupCompleto(req, token, ip)
        "/api/backup/recuperacao" -> return recuperacao(req, token, ip)
        "/api/mudar/enviar" -> if (req.metodo == "POST") return enviarParaTvNova(req, token, ip)   // elevação 19.7
        "/api/backup/completo/restaurar" -> if (req.metodo == "POST") return restaurarCompleto(req, token, ip)
        // Backup automático (BackupAutomatico.kt): as cópias diárias guardadas na TV.
        "/api/backup/automaticos" -> if (req.metodo == "GET") return copiasAutomaticas()
        "/api/backup/automatico" -> if (req.metodo == "GET") return baixarCopiaAutomatica(req, ip)
        // Backup noturno cifrado (BackupNoturno.kt): o mesmo que a TV configura em Configurações > Backup noturno.
        "/api/backup/noturno" -> if (req.metodo == "GET") return json(200, backupNoturnoEstado())
        "/api/backup/noturno/config" -> if (req.metodo == "POST") return backupNoturnoConfig(req, token, ip)
        "/api/backup/noturno/agora" -> if (req.metodo == "POST") return backupNoturnoAgora(ip)
        // As cópias guardadas na TV: baixar (GET, PIN de novo) e restaurar (POST com a senha do backup, PIN de novo).
        "/api/backup/noturno/copia" -> if (req.metodo == "GET") return backupNoturnoCopia(req, token, ip)
        "/api/backup/noturno/restaurar" -> if (req.metodo == "POST") return backupNoturnoRestaurar(req, token, ip)
        // Conta do Google Drive pelo painel (14/11/2026, pedido do dono: o painel e as Configurações da TV têm de ter
        // as mesmas opções). Mesmo login por código da tela da TV (FotoPerfilActivity com EXTRA_DRIVE).
        "/api/backup/drive/conectar" -> if (req.metodo == "POST") return driveConectar(token, ip)
        "/api/backup/drive/login" -> if (req.metodo == "GET") return json(200, driveLoginEstado())
        "/api/backup/drive/qr" -> if (req.metodo == "GET") return driveQr()
        "/api/backup/drive/cancelar" -> if (req.metodo == "POST") return driveCancelar()
        "/api/backup/drive/desconectar" -> if (req.metodo == "POST") return driveDesconectar(token, ip)
        "/api/backup/drive/copias" -> if (req.metodo == "GET") return driveCopias()
        "/api/backup/drive/restaurar" -> if (req.metodo == "POST") return driveRestaurar(req, token, ip)
        "/api/backup/automatico/restaurar" -> if (req.metodo == "POST") return restaurarCopiaAutomatica(req, token, ip)
        // Aba Saúde (PainelSaude.kt). ?rapido=1 pula o shell (só os números que o app lê sozinho, na hora).
        // "acesso" (lote 10/11/2026): shell próprio, túnel do Claude e a última manutenção da noite (SaudeAcesso).
        // Barato (lê memória e prefs), então vai também no ?rapido=1.
        "/api/saude" -> if (req.metodo == "GET") return json(200, PainelSaude.estado(app, req.consulta["rapido"] != "1")
            .put("acesso", SaudeAcesso.json(app)))
        // Observador (ObserverTv, 20/11/2026): leituras, o que o juiz vê agora, recados e registro. Só leitura.
        // ?lang=xx (20/11/2026): os recados da Sofy já com a frase na língua do navegador, para a faixa da Início.
        "/api/observer" -> if (req.metodo == "GET") return json(200, (ObserverStore.reportJson(app, 20) ?: JSONObject())
            .also { SofyTv.resolveNotes(app, it, req.consulta["lang"]) })
        // Sofy (20/11/2026): os movimentos (mesma fonte da TV, SofyMotion) e a chave "Sofy fala". O POST só liga/desliga a voz.
        "/api/sofy" -> when (req.metodo) {
            "GET" -> return sofyEstado()
            "POST" -> return sofyMudar(req, ip)
        }
        // A IA do dono (25/11/2026, SofyAi): provedor, endereço e modelo; a chave só entra, nunca volta. Junto, os casos
        // que a Sofy consertou sozinha (SofyRepairTv). {"test":true} = pergunta de teste à IA.
        "/api/sofy/ai" -> when (req.metodo) {
            "GET" -> return sofyAiEstado()
            "POST" -> return sofyAiMudar(req, ip)
        }
        // O que a Sofy aprendeu da casa (as 5 memórias da tela da TV): ler e esquecer (PIN).
        "/api/sofy/memory" -> if (req.metodo == "GET") return sofyMemoryState()
        "/api/sofy/memory/forget" -> if (req.metodo == "POST") return sofyMemoryForget(req, token, ip)
        "/api/saude/liberar" -> if (req.metodo == "POST") return liberarMemoria(ip)
        // Fotos do protetor de tela (FotosProtetor.kt): pasta privada do launcher, só imagens.
        "/api/fotos" -> if (req.metodo == "GET") return fotosProtetor()
        "/api/fotos/ver" -> if (req.metodo == "GET") return verFotoProtetor(req)
        "/api/fotos/enviar" -> if (req.metodo == "POST") return enviarFotoProtetor(req, ip)
        "/api/fotos/apagar" -> if (req.metodo == "POST") return apagarFotoProtetor(req, ip)
        // Vídeos do protetor de tela (VideosProtetor.kt): mesma pasta privada, só o dono do painel (arquivo grande).
        "/api/videos" -> if (req.metodo == "GET") return videosProtetor()
        "/api/videos/enviar" -> if (req.metodo == "POST") return enviarVideoProtetor(req, ip)
        "/api/videos/apagar" -> if (req.metodo == "POST") return apagarVideoProtetor(req, ip)
        // Shell emprestado (PainelShizuku.kt, cartão na aba Extras). Permitir dá shell ao app: PIN de novo; revogar não.
        "/api/shizuku" -> if (req.metodo == "GET") return json(200, PanelHost.shellLending(app))
        "/api/shizuku/app" -> if (req.metodo == "POST") return emprestarShell(req, token, ip)
        "/api/dono" -> if (req.metodo == "GET") return json(200, PanelHost.ownerLending(app))
        "/api/dono/app" -> if (req.metodo == "POST") return emprestarDono(req, token, ip)
        "/api/registro" -> if (req.metodo == "GET") return json(200, JSONObject().put("itens", PainelArmazem.registro(app)))
        "/api/apps/instalar" -> if (req.metodo == "POST") return instalar(req, token, ip)
        "/api/arquivos" -> if (req.metodo == "GET") { semAcesso()?.let { return it }; return json(200, PainelArquivos.listar(req.consulta["caminho"])) }
        "/api/arquivos/baixar" -> if (req.metodo == "GET") return baixarArquivo(req, ip)
        "/api/arquivos/enviar" -> if (req.metodo == "POST") return enviarArquivo(req, token, ip)
        "/api/arquivos/pasta" -> if (req.metodo == "POST") return criarPasta(req, ip)
        "/api/arquivos/apagar" -> if (req.metodo == "POST") return apagarArquivo(req, token, ip)
        "/api/arquivos/mover" -> if (req.metodo == "POST") return moverArquivo(req, ip)
        "/api/arquivos/tocar" -> if (req.metodo == "POST") return tocarArquivo(req, ip)
        "/api/tela/foto" -> if (req.metodo == "GET") return fotoTela()
        "/api/tela/tecla" -> if (req.metodo == "POST") return tecla(req)
        "/api/tela/texto" -> if (req.metodo == "POST") return texto(req, ip)
        // Decisão A (26/11/2026): o celular pareado troca as chaves do relay aqui, em casa, para controlar a TV de fora.
        // Só o dono (rota fora das listas do PapeisPainel).
        "/api/relay/parear" -> if (req.metodo == "POST") return parearRelay(req, token, ip)
        "/api/tv/reiniciar" -> if (req.metodo == "POST") return reiniciarTv(token, ip)
        "/api/certificado/renovar" -> if (req.metodo == "POST") return renovarCertificado(req, token, ip)
        "/api/recado" -> if (req.metodo == "POST") return recado(req, ip)
        "/api/compartilhar" -> if (req.metodo == "POST") return compartilhar(req, ip)   // ideia 55
        "/api/rede/historico" -> if (req.metodo == "GET")
            return json(200, HistoricoRede.json(app, req.consulta["horas"]?.toIntOrNull() ?: 24))
        // Aba Configurações (PainelConfig.kt): as opções das Configurações da TV que só existiam lá.
        // Serviços de filmes e séries (PainelServicos.kt): os mesmos logins da tela da TV, para quem está no celular.
        "/api/servicos" -> when (req.metodo) {
            "GET" -> return json(200, PainelServicos.estado(app))
            "POST" -> return servicosMudar(req, token, ip)
        }
        "/api/servicos/qr" -> if (req.metodo == "GET") return servicosQr(req)
        // Assistente da primeira configuração (ideia 97), depois do PIN criado: o que a TV já tem, e abrir na TV
        // a tela de idioma do Android (o launcher segue o idioma do sistema, nunca um fixo).
        "/api/chave/lista" -> if (req.metodo == "GET") return json(200, chavesEstado(host))
        "/api/chave/cadastrar" -> if (req.metodo == "POST") return cadastrarChave(req, token, host, ip)
        "/api/chave/apagar" -> if (req.metodo == "POST") return apagarChave(req, token, ip)
        "/api/primeira/tv" -> if (req.metodo == "GET") return json(200, primeiraEstado())
        "/api/primeira/idioma-tv" -> if (req.metodo == "POST") return abrirIdiomaNaTv(ip)
        // Degrau 2, item 6: o celular guia o "modo completo" (teclas, opções do desenvolvedor, parear, dono).
        "/api/primeira/poderes" -> when (req.metodo) {
            "GET" -> return json(200, PrimeiraPoderes.json(estadoPoderes()))
            "POST" -> return fazerPoderNaTv(req, ip)
        }
        "/api/config" -> when (req.metodo) {
            "GET" -> return json(200, PainelConfig.estado(app))
            "POST" -> {
                val o = corpoJson(req) ?: return erro(400, "JSON inválido")
                return when (val r = PainelConfig.mudar(app, o, sessoes.elevada(token)) { PainelArmazem.registrar(app, ip, it, "ok") }) {
                    is PainelConfig.Resultado.Ok -> {
                        if (o.optText("campo") == "pinPainel") pinTrocadoPeloPainel(token)
                        json(200, r.estado)
                    }
                    is PainelConfig.Resultado.Erro -> erro(400, r.mensagem)
                    PainelConfig.Resultado.PrecisaPin -> precisaPin()
                }
            }
        }
        "/api/tv/autodesligar" -> when (req.metodo) {
            "GET" -> return autoDesligar()
            "POST" -> {
                val min = corpoJson(req)?.optInt("minutos", -1) ?: return erro(400, "JSON inválido")
                if (!AutoDesligar.definir(app, min)) return erro(400, "opção inválida")
                PainelArmazem.registrar(app, ip, "desligar sozinha: " + (if (min == 0) "nunca" else "$min min"), "ok")
                return autoDesligar()
            }
        }
        "/api/clima" -> when (req.metodo) {
            "GET" -> return json(200, estadoClima())
            "POST" -> return mudarClima(req, ip)
        }
        "/api/uso" -> if (req.metodo == "GET") return json(200, JSONObject().put("minutos", HiddenApps.usage(papel, PainelControle.usoHoje(app), hidden)))
        "/api/mcp" -> if (req.metodo == "GET") return json(200, mcpEstado())
        "/api/mcp/config" -> if (req.metodo == "POST") return mcpConfig(req, token, ip)
        "/api/mcp/qr" -> if (req.metodo == "GET") {
            val texto = ConectarClaudeActivity.Passo.agora(app).qr ?: return erro(404, "sem código agora")
            return Resposta(200, "image/png", QrCodigo.png(texto))
        }
        // QR do endereço público do MCP (aba "Conectar uma IA"): abrir no celular e colar no app da IA.
        "/api/mcp/qr-endereco" -> if (req.metodo == "GET") {
            val nome = TunelTailscale.nome(app) ?: return erro(404, "o endereço ainda não existe (ligue em Acesso remoto › Claude pela internet (MCP))")
            return Resposta(200, "image/png", QrCodigo.png("https://$nome/mcp"))
        }
        // Foto da bolinha do perfil (FotoPerfil.kt, 13/11/2026). O perfil tem de ser um dos perfis desta TV (contas
        // Google e, desde 01/12/2026, perfis locais: Perfil.perfis): o nome do arquivo sai dele, então nada que venha
        // do navegador vira caminho de arquivo (PanelProfiles.perfilConhecido + FotoPerfil.nomeArquivo com os conhecidos).
        // A chave do JSON continua "conta" (o app.js já lê assim); "local" marca o perfil sem conta Google.
        "/api/perfil" -> if (req.metodo == "GET") return listarPerfis()
        // Nome do perfil (17/11/2026): o que a TV mostra na bolinha e nos avisos, no lugar do usuário do e-mail.
        "/api/perfil/nome" -> if (req.metodo == "POST") return perfilNome(req, ip)
        "/api/perfil/foto" -> return perfilFoto(req, ip)
        "/api/perfil/foto/apagar" -> if (req.metodo == "POST") return perfilFotoApagar(req, ip)
        // Perfis sem conta Google (plano de 01/12/2026, PR 7). Rotas novas em inglês (regra de 18/11/2026).
        "/api/profile/create" -> if (req.metodo == "POST") return perfilCriar(req, token, ip)
        "/api/profile/delete" -> if (req.metodo == "POST") return perfilApagar(req, token, ip)
        // Player universal, passo 4 (06/11/2026): contas de TV ao vivo. Listar mostra só nome, tipo e servidor (nunca
        // usuário, senha nem o link inteiro, que no Xtream e em muitas listas leva a senha). Cadastrar e apagar pedem o PIN.
        "/api/tv/contas" -> when (req.metodo) {
            "GET" -> return json(200, tvContas())
            "POST" -> return tvAdicionar(req, token, ip)
        }
        "/api/tv/contas/apagar" -> if (req.metodo == "POST") return tvApagar(req, token, ip)
        "/api/tv/carregar" -> if (req.metodo == "POST") return tvCarregar(ip)
        "/api/roteador" -> if (req.metodo == "GET") return json(200, roteadorEstado())
        "/api/roteador/config" -> if (req.metodo == "POST") return roteadorConfig(req, ip)
        "/api/roteador/certificado" -> if (req.metodo == "POST") return roteadorCertificado(ip)
        "/api/roteador/confiar" -> if (req.metodo == "POST") return roteadorConfiar(req, ip)
        "/api/roteador/aparelhos" -> if (req.metodo == "GET") return roteadorAparelhos(req)
        "/api/roteador/esquecer" -> if (req.metodo == "POST") return roteadorEsquecer(ip)
        "/api/roteador/wifi-tv" -> if (req.metodo == "GET") return roteadorWifiTv()
        "/api/roteador/reconectar" -> return if (req.metodo == "POST") roteadorReconectar(ip) else json(200, estadoReconectar())
        "/api/parental/categories" -> if (req.metodo == "GET") return json(200, parentalCategorias())
        "/api/parental/channels" -> if (req.metodo == "GET") return parentalCanais(req)
        "/api/parental/toggle" -> if (req.metodo == "POST") return parentalAlternar(req, token, ip)
        "/api/dns" -> when (req.metodo) {
            "GET" -> return json(200, dnsEstado())
            "POST" -> return dnsEscolher(req, token, ip)
        }
        "/api/dns/test" -> if (req.metodo == "POST") return dnsTestar()
        "/api/dns/remove" -> if (req.metodo == "POST") return dnsRemover(req, token, ip)
        "/api/routines" -> when (req.metodo) {
            "GET" -> return json(200, rotinasEstado())
            "POST" -> return rotinasSalvar(req, token, ip)
        }
        "/api/routines/delete" -> if (req.metodo == "POST") return rotinasApagar(req, token, ip)
        "/api/alarms" -> when (req.metodo) {
            "GET" -> return json(200, PanelAlarms.state(app))
            "POST" -> {
                if (!sessoes.elevada(token)) return precisaPin()
                val o = corpoJson(req) ?: return erro(400, "JSON inválido")
                return try {
                    val r = PanelAlarms.save(app, o)
                    PainelArmazem.registrar(app, ip, "alarme salvo", "ok")
                    json(200, r)
                } catch (e: IllegalArgumentException) {
                    erro(400, e.message ?: "dados inválidos")
                }
            }
        }
        "/api/alarms/delete" -> if (req.metodo == "POST") {
            if (!sessoes.elevada(token)) return precisaPin()
            val o = corpoJson(req) ?: return erro(400, "JSON inválido")
            return try {
                val r = PanelAlarms.delete(app, o)
                PainelArmazem.registrar(app, ip, "alarme apagado", "ok")
                json(200, r)
            } catch (e: IllegalArgumentException) {
                erro(400, e.message ?: "dados inválidos")
            }
        }
        "/api/remote-keys" -> when (req.metodo) {
            "GET" -> return json(200, PanelRemoteKeys.state(app))
            "POST" -> {
                if (!sessoes.elevada(token)) return precisaPin()
                val o = corpoJson(req) ?: return erro(400, "JSON inválido")
                return try {
                    val r = PanelRemoteKeys.save(app, o)
                    PainelArmazem.registrar(app, ip, "botão do controle salvo", "ok")
                    json(200, r)
                } catch (e: IllegalArgumentException) {
                    erro(400, e.message ?: "dados inválidos")
                }
            }
        }
        "/api/family-link" -> if (req.metodo == "GET") return json(200, PanelConnectedFamily.state(app))
        "/api/family-link/qr" -> if (req.metodo == "GET") return familyLinkQr()
        "/api/family-link/toggle" -> if (req.metodo == "POST") return PanelConnectedFamily.toggle(app, corpoJson(req), sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/family-link/rotate" -> if (req.metodo == "POST") return PanelConnectedFamily.rotate(app, sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/family-link/expiry" -> if (req.metodo == "POST") return PanelConnectedFamily.expiry(app, corpoJson(req), sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/family-link/videos" -> if (req.metodo == "POST") return PanelConnectedFamily.acceptVideos(app, corpoJson(req), sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/family-link/videos/play" -> if (req.metodo == "POST") return PanelConnectedFamily.playVideo(app, corpoJson(req), ip).let { json(it.first, it.second) }
        "/api/family-link/videos/delete" -> if (req.metodo == "POST") return PanelConnectedFamily.deleteVideo(app, corpoJson(req), sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/family-link/tvs" -> if (req.metodo == "POST") return PanelConnectedFamily.setTvs(app, corpoJson(req), sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/app-choices" -> if (req.metodo == "GET") return PanelAppChoices.state(app, req.consulta["mode"]).let { json(it.first, it.second) }
        "/api/app-choices/toggle" -> if (req.metodo == "POST") return PanelAppChoices.toggle(app, corpoJson(req), sessoes.elevada(token), ip).let { json(it.first, it.second) }
        "/api/houses" -> if (req.metodo == "GET") return housesState()
        "/api/houses/code" -> if (req.metodo == "POST") return housesCode(token, ip)
        "/api/houses/use" -> if (req.metodo == "POST") return housesUse(req, token, ip)
        "/api/houses/confirm" -> if (req.metodo == "POST") return housesConfirm(token, ip)
        "/api/houses/refuse" -> if (req.metodo == "POST") return housesRefuse(ip)
        "/api/houses/remove" -> if (req.metodo == "POST") return housesRemove(req, token, ip)
        "/api/help-homes" -> if (req.metodo == "GET") return helpHomesEstado()
        "/api/help-homes/forget" -> if (req.metodo == "POST") return helpHomesEsquecer(token, ip)
        "/api/adguard" -> if (req.metodo == "GET") return json(200, adguardEstado())
        "/api/adguard/key" -> if (req.metodo == "POST") return adguardChave(req, ip)
        "/api/adguard/connect" -> if (req.metodo == "POST") return adguardLigar(ip)
        "/api/adguard/family" -> if (req.metodo == "POST") return adguardFamilia(req, token, ip)
        "/api/adguard/services" -> if (req.metodo == "GET") return adguardServicos()
        "/api/adguard/stats" -> if (req.metodo == "GET") return adguardResumo(req)
        "/api/adguard/forget" -> if (req.metodo == "POST") return adguardEsquecer(token, ip)
        "/api/adguard/pause" -> if (req.metodo == "POST") return adguardPausar(token, ip)
        "/api/adguard/resume" -> if (req.metodo == "POST") return adguardRetomar(ip)
    }

    // /api/apps/<pacote>/<ação>
    val partes = req.caminho.removePrefix("/api/apps/").split('/')
    if (req.caminho.startsWith("/api/apps/") && partes.size == 2) {
        val pacote = partes[0]
        if (!ChecagensPainel.pacoteValido(pacote)) return erro(400, "pacote inválido")
        when (partes[1]) {
            "icone" -> if (req.metodo == "GET") return icone(req, pacote)
            "ocultar" -> if (req.metodo == "POST") return ocultar(req, pacote, ip, token)
            "desinstalar" -> if (req.metodo == "POST") return desinstalar(pacote, token, ip)
            "ficha" -> if (req.metodo == "GET") return PainelFicha.ficha(app, pacote)
                ?.apply { put("espaco", PainelControle.espaco(app, pacote) ?: JSONObject.NULL) }
                ?.let { json(200, it) } ?: erro(404, "app não encontrado")
            "abrir" -> if (req.metodo == "POST") return acaoApp(ip, "abrir", pacote) { PainelControle.abrir(app, pacote) }
            // Estudo do painel (PR 5): a prateleira Congelados dos Apps e a aba Sofy desfazem um congelamento.
            // Descongelar devolve o app como estava (Congelar.kt: pm enable, dados guardados). Pede o PIN como "mostrar
            // de novo" no ocultar: sem Device Owner, esconder É congelar (PrivilegioDO.ocultar), e uma sessão do QR
            // (talvez uma criança) desfazia sem PIN o que o dono escondeu (revisão de segurança 02/12/2026).
            "descongelar" -> if (req.metodo == "POST") {
                if (!sessoes.elevada(token)) return precisaPin()
                return acaoApp(ip, "descongelar", pacote) {
                    if (Congelar.definir(app, pacote, false)) null else "a TV não conseguiu descongelar (o acesso avançado está ligado?)"
                }
            }
            "parar" -> if (req.metodo == "POST") {
                confirmarNaTv(Confirmacoes.Acao.REMOVER, txt(R.string.cf_parar_app, pacote), ip)?.let { return it }
                return acaoApp(ip, "parar", pacote) { PainelControle.parar(app, pacote) }
            }
            "limpar" -> if (req.metodo == "POST") {
                if (!sessoes.elevada(token)) return precisaPin()
                confirmarNaTv(Confirmacoes.Acao.REMOVER, txt(R.string.cf_limpar_app, pacote), ip)?.let { return it }
                return acaoApp(ip, "limpar dados de", pacote) { br.paulo.tvlauncher.privilege.AppDataClear.clear(app, pacote) }
            }
            "permissoes" -> if (req.metodo == "GET") return PainelPermissoes.listar(app, pacote)?.let { json(200, it) } ?: erro(404, "app não encontrado")
            "permissao" -> if (req.metodo == "POST") return mudarPermissao(req, pacote, token, ip)
            "especial" -> if (req.metodo == "POST") return mudarEspecial(req, pacote, token, ip)
        }
    }
    return erro(404, "não existe")
}

/** O que o dono desta sessão pode ver pelo nome (o que está na tela): para família e convidado, nada escondido. */
internal fun PainelWeb.visibleTo(token: String?): (String) -> Boolean {
    val role = sessoes.papel(token) ?: PapeisPainel.Papel.CONVIDADO
    if (role == PapeisPainel.Papel.DONO) return { true }
    val hidden = HiddenApps.rule(app)
    return { HiddenApps.canSee(role, it, hidden) }
}

/** O que está tocando é de um app que este papel não vê? */
private fun PainelWeb.playingIsHidden(role: PapeisPainel.Papel, hidden: (String) -> Boolean): Boolean {
    // Não pelo json(): com a chave da HOME desligada ele não traz pacote, e a ilha do descanso ainda mostra a mídia.
    val pkg = br.paulo.tvlauncher.listen.TocandoAgoraTv.currentPackage(app) ?: return false
    return !HiddenApps.canSee(role, pkg, hidden)
}

internal fun PainelWeb.estado(token: String?): Resposta {
    // existe() e não valida(): a página consulta isto sozinha a cada 30 s, e isso não pode manter a sessão
    // viva para sempre (a sessão tem de cair com 30 min sem ninguém mexer).
    val logado = sessoes.existe(token)
    val o = JSONObject().put("logado", logado)
    if (logado) {
        o.put("aparelho", DeviceName.or(app, "TV"))
        o.put("naTela", PainelApps.naTela(app, visibleTo(token)))
        o.put("elevada", sessoes.elevada(token))
        // Alto contraste da TV vale também no painel (e no app do celular, que mostra o painel): estudo global, ideia 3.
        o.put("altoContraste", AltoContraste.ligado(app))
        // Tema do sistema (28/11/2026: vale também no painel) e a cor exclusiva de cada ícone do painel.
        o.put("visual", br.paulo.tvlauncher.settings.SystemLook.ler(app).name.lowercase())
        o.put("coresIcones", JSONObject().also { c -> br.paulo.tvlauncher.settings.IconPalette.ICONES_PAINEL.forEach { id ->
            c.put(id, String.format("#%06X", br.paulo.tvlauncher.settings.IconPalette.corDoPainel(id) and 0xFFFFFF)) } })
        // Ideia 15 (estudo global 20/11): o teclado da TV está aberto? O controle do celular (app) pergunta isto a cada
        // poucos segundos e, quando é true, abre o próprio teclado: digitar senha e busca no celular, não com a cruz.
        o.put("pedeTexto", TvAccessibility.keyboardOnScreen)
        val papel = sessoes.papel(token) ?: PapeisPainel.Papel.DONO
        o.put("papel", papel.chave).put("paginas", JSONArray(PapeisPainel.paginas(papel)))
    }
    return json(200, o)
}

// ---------------------------------------------------------------- eventos ao vivo (10/11/2026)

internal const val MAX_EVENTOS = 2                   // janelas do painel recebendo ao mesmo tempo; a 3ª cai no polling
internal const val EVENTOS_DURACAO_MS = 5 * 60_000L  // depois disso fecha; o navegador (EventSource) reconecta sozinho
internal const val EVENTOS_PASSO_MS = 1_500L
