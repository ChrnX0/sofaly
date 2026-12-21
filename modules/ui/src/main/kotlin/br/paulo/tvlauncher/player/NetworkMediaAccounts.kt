package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.network.Descoberta
import br.paulo.tvlauncher.panel.PainelVizinhos
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.panel.Sftp
import br.paulo.tvlauncher.panel.Smb
import br.paulo.tvlauncher.panel.WebDav
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.FontesMidia
import br.paulo.tvlauncher.player.Jellyfin
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.MidiaContas
import br.paulo.tvlauncher.player.Plex
import br.paulo.tvlauncher.MidiaRedeActivity
import br.paulo.tvlauncher.entrar
import br.paulo.tvlauncher.erroLegivel
import br.paulo.tvlauncher.formulario
import br.paulo.tvlauncher.panel.entrar

/*
 * Contas da tela Rede que saíram da MidiaRedeActivity (Refatoração G, frente F, 02/12/2026): os formulários de
 * adicionar (pasta compartilhada, FTP/FTPS/SFTP/NFS, Jellyfin/Emby, WebDAV, link) e os logins (Plex por código,
 * OneDrive, Dropbox, Box e Google Drive). Os painéis e o estado continuam na activity.
 */

internal fun MidiaRedeActivity.formularioSmb(achada: Descoberta.Maquina?) {
    val inicial = achada?.let { "\\\\${it.nome}\\" } ?: ""
    formulario(achada?.nome ?: getString(R.string.rede_smb_titulo), getString(R.string.rede_smb_explica), listOf(
        MidiaRedeActivity.Campo(getString(R.string.rede_smb_endereco), endereco = true, inicial = inicial),
        MidiaRedeActivity.Campo(getString(R.string.rede_smb_usuario)),
        MidiaRedeActivity.Campo(getString(R.string.rede_smb_senha), senha = true),
        MidiaRedeActivity.Campo(getString(R.string.rede_nome_opcional)),
    ), getString(R.string.rede_testar_salvar)) { v, fim ->
        var lido = MidiaContas.lerEnderecoSmb(v[0])
        // Achado na rede: se o nome NetBIOS não resolver, o IP resolve; quem escreveu "\\NOME\Filmes" ganha o IP por baixo.
        if (lido != null && achada != null && lido.first.equals(achada.nome, true)) lido = Triple(achada.ip, lido.second, lido.third)
        if (lido == null) { fim(getString(R.string.rede_smb_endereco_erro)); return@formulario }
        val (servidor, compartilhamento, sub) = lido
        // "DOMINIO\usuario" (rede de empresa); o comum é só "usuario".
        val u = v[1].trim()
        val (dom, us) = if (u.contains('\\')) u.substringBefore('\\') to u.substringAfter('\\') else "" to u
        val conta = ContaMidia("", ContaMidia.SMB,
            v[3].trim().ifEmpty { if (sub.isEmpty()) compartilhamento else sub.substringAfterLast('/') },
            servidor, MidiaContas.juntar(compartilhamento, sub), us, v[2], dom)
        testarESalvar(conta, fim) { Smb.listar(it, Smb.inicio(it)) }
    }
}

/** Antes de guardar, abre a pasta: senha errada ou nome errado aparecem na hora, não depois. */
internal fun MidiaRedeActivity.testarESalvar(c: ContaMidia, fim: (String?) -> Unit, testar: (ContaMidia) -> Unit) {
    rede.execute {
        val r = runCatching { testar(c) }
        val salva = if (r.isSuccess) MidiaArmazem.salvar(this, c) else null
        tela.post {
            if (isDestroyed) return@post
            when {
                r.isFailure -> fim(erroLegivel(r.exceptionOrNull()))
                salva == null -> fim(getString(R.string.rede_erro_cheio))
                else -> { fim(null); desenharRaiz(getString(R.string.rede_salva, salva.nome), salva.id) }
            }
        }
    }
}

/** Um formulário só para os quatro: o começo do endereço (ftp://, ftps://, sftp://, nfs://) diz o protocolo. */
internal fun MidiaRedeActivity.formularioArquivos() {
    formulario(getString(R.string.rede_acao_arquivos), getString(R.string.rede_arq_explica), listOf(
        MidiaRedeActivity.Campo(getString(R.string.rede_arq_endereco), endereco = true),
        MidiaRedeActivity.Campo(getString(R.string.rede_arq_usuario)),
        MidiaRedeActivity.Campo(getString(R.string.rede_senha), senha = true),
        MidiaRedeActivity.Campo(getString(R.string.rede_nome_opcional)),
    ), getString(R.string.rede_testar_salvar)) { v, fim ->
        val e = MidiaContas.lerEnderecoArquivos(v[0])
        if (e == null) { fim(getString(R.string.rede_arq_endereco_erro)); return@formulario }
        val u = v[1].trim()
        if (e.tipo == ContaMidia.SFTP && u.isEmpty()) { fim(getString(R.string.rede_jf_usuario_falta)); return@formulario }
        val nome = v[3].trim().ifEmpty { e.pasta.substringAfterLast('/').ifEmpty { e.servidor.substringBefore(':') } }
        val conta = ContaMidia("", e.tipo, nome, e.servidor, e.pasta, u, if (e.tipo == ContaMidia.NFS) "" else v[2])
        if (e.tipo == ContaMidia.SFTP) testarESalvarComo(conta, fim) { Sftp.conhecer(it) }
        else testarESalvar(conta, fim) { Pastas.listar(it.copy(id = "teste"), Pastas.inicio(it)) }
    }
}

/** Como [testarESalvar], mas o teste devolve a conta completada (SFTP: impressão da chave e pasta inicial). */
internal fun MidiaRedeActivity.testarESalvarComo(c: ContaMidia, fim: (String?) -> Unit, testar: (ContaMidia) -> ContaMidia) {
    rede.execute {
        val r = runCatching { testar(c) }
        val salva = r.getOrNull()?.let { MidiaArmazem.salvar(this, it) }
        tela.post {
            if (isDestroyed) return@post
            when {
                r.isFailure -> fim(erroLegivel(r.exceptionOrNull()))
                salva == null -> fim(getString(R.string.rede_erro_cheio))
                else -> { fim(null); desenharRaiz(getString(R.string.rede_salva, salva.nome), salva.id) }
            }
        }
    }
}

/** Identificador deste aparelho para Jellyfin/Emby/Plex (resumo do ANDROID_ID, o mesmo do painel). */
internal fun MidiaRedeActivity.aparelho(): String = runCatching { PainelVizinhos.idDaTv(this) }.getOrDefault("tv")

internal fun MidiaRedeActivity.formularioJellyfin(achado: Jellyfin.Achado?, emby: Boolean) {
    val marca = if (emby) "Emby" else "Jellyfin"
    val campos = ArrayList<MidiaRedeActivity.Campo>()
    if (achado == null) campos += MidiaRedeActivity.Campo(getString(R.string.rede_jf_endereco), endereco = true)
    campos += MidiaRedeActivity.Campo(getString(R.string.rede_jf_usuario)); campos += MidiaRedeActivity.Campo(getString(R.string.rede_senha), senha = true)
    formulario(achado?.nome ?: marca, getString(R.string.rede_jf_explica, marca), campos, getString(R.string.rede_entrar)) { v, fim ->
        val servidor = achado?.endereco ?: MidiaContas.lerEnderecoJellyfin(v[0])
        if (servidor == null) { fim(getString(R.string.rede_endereco_erro)); return@formulario }
        val off = if (achado == null) 1 else 0
        val u = v[off].trim(); val s = v[off + 1]
        if (u.isEmpty()) { fim(getString(R.string.rede_jf_usuario_falta)); return@formulario }
        rede.execute {
            val r = runCatching { Jellyfin.entrar(servidor, u, s, aparelho(), achado?.nome, if (emby) ContaMidia.EMBY else ContaMidia.JELLYFIN) }
            val salva = r.getOrNull()?.let { MidiaArmazem.salvar(this, it) }
            tela.post {
                if (isDestroyed) return@post
                when {
                    r.isFailure -> fim(erroLegivel(r.exceptionOrNull()))
                    salva == null -> fim(getString(R.string.rede_erro_cheio))
                    else -> { fim(null); desenharRaiz(getString(R.string.rede_salva, salva.nome), salva.id) }
                }
            }
        }
    }
}

internal fun MidiaRedeActivity.formularioWebDav() {
    formulario(getString(R.string.rede_acao_webdav), getString(R.string.rede_dav_explica), listOf(
        MidiaRedeActivity.Campo(getString(R.string.rede_dav_endereco), endereco = true),
        MidiaRedeActivity.Campo(getString(R.string.rede_jf_usuario)),
        MidiaRedeActivity.Campo(getString(R.string.rede_senha), senha = true),
        MidiaRedeActivity.Campo(getString(R.string.rede_nome_opcional)),
    ), getString(R.string.rede_testar_salvar)) { v, fim ->
        val base = MidiaContas.lerEnderecoWebDav(v[0])
        if (base == null) { fim(getString(R.string.rede_endereco_erro)); return@formulario }
        val nome = v[3].trim().ifEmpty { base.substringAfter("://").substringBefore('/') }
        testarESalvar(ContaMidia("", ContaMidia.WEBDAV, nome, base, usuario = v[1].trim(), senha = v[2]), fim) {
            WebDav.listar(it.copy(id = "teste"), "")
        }
    }
}

internal fun MidiaRedeActivity.formularioLink() {
    // Versão da Play (PlayPolicy.Power.LIVE_TV_LISTS): só o link de um vídeo; o texto não oferece lista M3U.
    val listas = FontesMidia.listasPermitidas(BuildConfig.PLAY)
    formulario(getString(R.string.rede_acao_link), getString(if (listas) R.string.rede_link_explica else R.string.rede_link_explica_play), listOf(
        MidiaRedeActivity.Campo(getString(R.string.rede_link_endereco), endereco = true),
        MidiaRedeActivity.Campo(getString(R.string.rede_nome_opcional)),
    ), getString(R.string.rede_salvar)) { v, fim ->
        val url = MidiaContas.lerLink(v[0])
        if (url == null) { fim(getString(R.string.rede_link_erro)); return@formulario }
        rede.execute {
            val lista = FontesMidia.linkEhLista(url)
            if (lista && !listas) { tela.post { if (!isDestroyed) fim(getString(R.string.rede_link_lista_play)) }; return@execute }
            val c = ContaMidia("", ContaMidia.LINK, v[1].trim().ifEmpty { MidiaContas.nomeDoLink(url) }, url, pasta = if (lista) MidiaRedeActivity.LISTA else "")
            val salva = MidiaArmazem.salvar(this, c)
            tela.post {
                if (isDestroyed) return@post
                if (salva == null) fim(getString(R.string.rede_erro_cheio))
                else { fim(null); desenharRaiz(getString(R.string.rede_salva, salva.nome), salva.id) }
            }
        }
    }
}

// Logins das nuvens (Plex, OneDrive, Dropbox, Box, Google Drive): NetworkMediaCloud.kt (Refatoração G, fase 5).
