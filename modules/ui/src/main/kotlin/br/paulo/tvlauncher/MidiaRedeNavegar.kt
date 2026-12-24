package br.paulo.tvlauncher

import android.content.Context
import android.net.wifi.WifiManager
import android.view.View
import br.paulo.tvlauncher.MidiaRedeActivity.Acao
import br.paulo.tvlauncher.MidiaRedeActivity.Buscar
import br.paulo.tvlauncher.MidiaRedeActivity.Campo
import br.paulo.tvlauncher.MidiaRedeActivity.Companion.LISTA
import br.paulo.tvlauncher.MidiaRedeActivity.FotosNoProtetor
import br.paulo.tvlauncher.MidiaRedeActivity.LigarCatalogo
import br.paulo.tvlauncher.MidiaRedeActivity.Linha
import br.paulo.tvlauncher.MidiaRedeActivity.Nivel
import br.paulo.tvlauncher.MidiaRedeActivity.Origem
import br.paulo.tvlauncher.MidiaRedeActivity.Volume
import br.paulo.tvlauncher.backup.folder
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.input.LeitorNomes
import br.paulo.tvlauncher.network.Descoberta
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.InfoExternaCache
import br.paulo.tvlauncher.player.Jellyfin
import br.paulo.tvlauncher.player.NetworkMediaFetch
import br.paulo.tvlauncher.player.Plex
import br.paulo.tvlauncher.player.aparelho
import br.paulo.tvlauncher.player.formularioArquivos
import br.paulo.tvlauncher.player.formularioJellyfin
import br.paulo.tvlauncher.player.formularioLink
import br.paulo.tvlauncher.player.formularioSmb
import br.paulo.tvlauncher.player.formularioWebDav
import br.paulo.tvlauncher.player.loginBox
import br.paulo.tvlauncher.player.loginDrive
import br.paulo.tvlauncher.player.loginDropbox
import br.paulo.tvlauncher.player.loginOneDrive
import br.paulo.tvlauncher.player.loginPlex
import br.paulo.tvlauncher.resources.R

// Procurar na rede, entrar numa pasta, abrir o item com OK, buscar, pendrive e foto da [MidiaRedeActivity].
// Saiu de MidiaRedeActivity.kt (fase 5 da refatoração G) sem mudar comportamento: os campos continuam na classe.

internal fun MidiaRedeActivity.procurar() {
    if (procurando) return
    procurando = true
    if (pilha.size == 1) desenharRaiz()
    Fundo.rodar("midia-procurar") {
        // O Android descarta pacotes de grupo (multicast) no Wi-Fi para poupar bateria: o "lock" libera enquanto procura.
        // as?: aparelho só com cabo não tem WifiManager (caça 02/12); aí a busca segue sem a trava.
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val trava = wifi?.createMulticastLock("tvlauncher-midia")?.apply { setReferenceCounted(false) }
        runCatching { trava?.acquire() }
        var d: List<Upnp.Servidor> = emptyList(); var j: List<Jellyfin.Achado> = emptyList()
        var p: List<Plex.Achado> = emptyList(); var m: List<Descoberta.Maquina> = emptyList()
        // Os quatro jeitos de achar ao mesmo tempo: a busca inteira leva o tempo do mais lento (~3 s), não a soma.
        Fundo.juntos(9000,
            { d = Upnp.procurar().mapNotNull { Upnp.ficha(it) }.distinctBy { it.pastas }.sortedBy { it.nome.lowercase() } },
            { j = Jellyfin.procurarTodos() },
            { p = Plex.procurar() },
            { m = Descoberta.pastas(applicationContext) },
        )
        runCatching { trava?.release() }
        tela.post {
            procurando = false
            if (isDestroyed) return@post
            // O Plex também responde ao DLNA quando o "DLNA" dele está ligado: aí ele aparece uma vez só, como Plex.
            dlna = d.filter { s -> p.none { s.pastas.contains(it.endereco.substringAfter("://").substringBefore(':')) && s.nome.contains("Plex", true) } }
            jellyAchados = j; plexAchados = p; maquinas = m
            desenharRaiz()
        }
    }
}

internal fun MidiaRedeActivity.entrar(origem: Origem, id: String, nome: String) {
    if (ocupado) return
    ocupado = true
    val meu = ++pedido
    aviso.text = getString(R.string.rede_abrindo)
    val pastas = pilha.drop(2).map { it.titulo } + nome   // lido aqui (thread da tela); o resto vai para a rede
    rede.execute {
        val r = runCatching { NetworkMediaFetch.list(applicationContext, origem, id) { aparelho() } }
        // Rodada 15: ler os nomes e ordenar FORA da thread da tela (pasta DLNA com milhares de vídeos dava ANR).
        val lidosEOrdem = r.getOrNull()?.let { NetworkMediaFetch.readNames(origem, it, pastas) }
        val lidos = lidosEOrdem?.first ?: emptyMap()
        val ordem = lidosEOrdem?.second
        tela.post {
            if (isDestroyed || meu != pedido) return@post
            ocupado = false
            val entradas = r.getOrNull()
            if (entradas == null || ordem == null) { aviso.text = erroLegivel(r.exceptionOrNull()); return@post }
            pilha.last().foco = lista.selectedItemPosition
            val buscar = if (id == "" && (origem is Origem.Jelly || origem is Origem.PlexO))
                listOf(Linha(IconeMidia.Tipo.LUPA, getString(R.string.rede_buscar), null, null, Buscar(origem))) else emptyList()
            val catalogo = if (lidos.isNotEmpty() && InfoExternaCache.temFicha()) listOf(linhaCatalogo()) else emptyList()
            pilha += Nivel(nome, origem, buscar + catalogo + linhaFotos(origem, id, nome, entradas) + ordem.map { linhaEntrada(it, lidos[it]) }, lidos = lidos)
            anotarNaBiblioteca(origem, entradas, lidos)
            desenhar(if (entradas.isEmpty()) getString(R.string.rede_vazia) else resources.getQuantityString(R.plurals.rede_itens, entradas.size, entradas.size))
        }
    }
}

internal fun MidiaRedeActivity.linhaEntrada(e: Upnp.Entrada, lido: LeitorNomes.Lido? = null): Linha {
    val icone = when {
        e.pasta && (e.id == Jellyfin.CONTINUAR || e.id == Plex.CONTINUAR) -> IconeMidia.Tipo.CONTINUAR
        e.pasta && (e.id == Jellyfin.RECENTES || e.id == Plex.RECENTES) -> IconeMidia.Tipo.NOVOS
        else -> when (e.tipo) {
            Upnp.Tipo.PASTA -> IconeMidia.Tipo.PASTA
            Upnp.Tipo.VIDEO -> IconeMidia.Tipo.VIDEO
            Upnp.Tipo.AUDIO -> IconeMidia.Tipo.MUSICA
            Upnp.Tipo.FOTO -> IconeMidia.Tipo.FOTO
            Upnp.Tipo.OUTRO -> IconeMidia.Tipo.ARQUIVO
        }
    }
    // Vídeo lido (8.2): o título limpo em cima, o nome do arquivo embaixo (a pessoa ainda acha o arquivo dela).
    return if (lido != null) Linha(icone, rotulo(lido), e.titulo, null, e) else Linha(icone, tituloEntrada(e), null, null, e)
}

/** As pastas especiais vêm do servidor com nome fixo em português: aqui ganham o nome no idioma da TV (lista e título). */
internal fun MidiaRedeActivity.tituloEntrada(e: Upnp.Entrada): String = when {
    e.pasta && (e.id == Jellyfin.CONTINUAR || e.id == Plex.CONTINUAR) -> getString(R.string.rede_continuar)
    e.pasta && (e.id == Jellyfin.RECENTES || e.id == Plex.RECENTES) -> getString(R.string.rede_recentes)
    else -> e.titulo
}

internal fun MidiaRedeActivity.buscar(b: Buscar) {
    formulario(getString(R.string.rede_buscar), getString(R.string.rede_buscar_explica), listOf(Campo(getString(R.string.rede_buscar_campo))),
        getString(R.string.rede_buscar)) { v, fim ->
        val q = v[0].trim()
        if (q.length < 2) { fim(getString(R.string.rede_buscar_curto)); return@formulario }
        fim(null)
        entrar(b.origem, (if (b.origem is Origem.Jelly) Jellyfin.BUSCA else Plex.BUSCA) + q, "“$q”")
    }
}

internal fun MidiaRedeActivity.abrir(pos: Int) {
    val nivel = pilha.lastOrNull() ?: return
    val linha = nivel.itens.getOrNull(pos) as? Linha ?: return
    pararContagem()   // OK no próximo que estava contando: com a pergunta da versão aberta, ele tocava sozinho por baixo
    when (val e = linha.alvo) {
        is ContaMidia -> when (e.tipo) {
            ContaMidia.JELLYFIN, ContaMidia.EMBY -> entrar(Origem.Jelly(e), "", e.nome)
            ContaMidia.PLEX -> entrar(Origem.PlexO(e), "", e.nome)
            ContaMidia.WEBDAV -> entrar(Origem.Dav(e), "", e.nome)
            ContaMidia.LINK -> if (e.pasta == LISTA) entrar(Origem.Link(e), "", e.nome) else { nivel.foco = pos; VodActivity.abrirUrl(this, e.servidor, e.nome) }
            else -> entrar(Origem.Pasta(e), Pastas.inicio(e), e.nome)
        }
        is Volume -> entrar(Origem.Local(e.raiz), "", e.nome)
        is Plex.Achado -> loginPlex()
        is Jellyfin.Achado -> formularioJellyfin(e, e.emby)
        is Upnp.Servidor -> entrar(Origem.Dlna(e), "0", e.nome)
        is Descoberta.Maquina -> formularioSmb(e)
        Acao.PLEX -> loginPlex()
        Acao.JELLYFIN -> formularioJellyfin(null, false)
        Acao.EMBY -> formularioJellyfin(null, true)
        Acao.SMB -> formularioSmb(null)
        Acao.WEBDAV -> formularioWebDav()
        Acao.ARQUIVOS -> formularioArquivos()
        Acao.ONEDRIVE -> loginOneDrive()
        Acao.DROPBOX -> loginDropbox()
        Acao.BOX -> loginBox()
        Acao.GDRIVE -> loginDrive()
        Acao.LINK -> formularioLink()
        Acao.PROCURAR -> procurar()
        is FotosNoProtetor -> alternarFotos(pos, e)
        is Buscar -> buscar(e)
        LigarCatalogo -> alternarCatalogo(pos)
        is Upnp.Entrada -> when {
            e.pasta -> entrar(nivel.origem ?: return, e.id, tituloEntrada(e))
            e.tipo == Upnp.Tipo.FOTO -> mostrarFoto(nivel.origem, e)
            e.url != null -> tocarComVersao(pos, e, e.url!!)   // url é val de Upnp.Entrada (módulo :media): checado na linha
        }
    }
}

/** Mensagem para a pessoa, sem detalhe técnico (e sem nada da conta). */
internal fun MidiaRedeActivity.erroLegivel(e: Throwable?): String {
    val nome = generateSequence(e) { it.cause }.map { it.javaClass.simpleName + " " + (it.message ?: "") }.joinToString(" ")
    return when {
        nome.contains("NUVEM_ENTRAR_DE_NOVO") -> getString(R.string.rede_erro_nuvem_login)
        nome.contains("LOGON_FAILURE", true) || nome.contains("ACCESS_DENIED", true) ||
            nome.contains("SecurityException 401") -> getString(R.string.rede_erro_senha)
        nome.contains("BAD_NETWORK_NAME", true) -> getString(R.string.rede_erro_pasta)
        nome.contains("NFS_PORTA") -> getString(R.string.rede_erro_nfs_porta)
        nome.contains("NFS_IP") || nome.contains("NFS_RECUSADO") -> getString(R.string.rede_erro_nfs_ip)
        nome.contains("CHAVE_MUDOU") -> getString(R.string.rede_erro_chave_mudou)
        nome.contains("SEM_ACESSO_ARQUIVOS") -> getString(R.string.rede_erro_usb_acesso)
        nome.contains("certificado", true) || nome.contains("SSLHandshake", true) || nome.contains("CertPath", true) ->
            getString(R.string.rede_erro_certificado)
        nome.contains("UnknownHost", true) || nome.contains("ConnectException", true) || nome.contains("Timeout", true) ||
            nome.contains("NoRouteToHost", true) -> getString(R.string.rede_erro_servidor)
        else -> getString(R.string.rede_erro)
    }
}

/** Volumes removíveis montados agora (pendrive, disco no hub USB). Android 11+: a TV é 14. */
internal fun MidiaRedeActivity.volumesUsb(): List<Volume> {
    val sm = getSystemService(android.os.storage.StorageManager::class.java) ?: return emptyList()
    return runCatching {
        sm.storageVolumes.filter { it.isRemovable && it.state == android.os.Environment.MEDIA_MOUNTED }
            .mapNotNull { v -> v.folder?.let { Volume(v.getDescription(this).ifBlank { it.name }, it) } }
    }.getOrDefault(emptyList())
}

internal fun MidiaRedeActivity.mostrarFoto(origem: Origem?, e: Upnp.Entrada) {
    if (ocupado) return
    val meu = ++pedido
    aviso.text = getString(R.string.rede_abrindo)
    rede.execute {
        val bmp = runCatching { NetworkMediaFetch.photo(this, origem, e) { aparelho() } }.getOrNull()
        tela.post {
            if (isDestroyed || meu != pedido) return@post   // já saiu da pasta ou abriu outra coisa
            aviso.text = (pilha.lastOrNull()?.itens?.size ?: 0).let { resources.getQuantityString(R.plurals.rede_itens, it, it) }
            if (bmp == null) { aviso.text = getString(R.string.rede_erro); return@post }
            foto.setImageBitmap(bmp); foto.contentDescription = e.titulo; foto.visibility = View.VISIBLE // leitor de tela diz qual foto abriu
        }
    }
}
