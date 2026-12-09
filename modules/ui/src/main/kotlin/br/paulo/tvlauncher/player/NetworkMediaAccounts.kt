package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.backup.Nuvem
import br.paulo.tvlauncher.backup.RetornoNuvem
import br.paulo.tvlauncher.network.Descoberta
import br.paulo.tvlauncher.panel.PainelVizinhos
import br.paulo.tvlauncher.network.HomeLan
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.panel.Sftp
import br.paulo.tvlauncher.panel.Smb
import br.paulo.tvlauncher.panel.WebDav
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.FontesMidia
import br.paulo.tvlauncher.player.Jellyfin
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.MidiaContas
import br.paulo.tvlauncher.player.Plex
import java.util.concurrent.atomic.AtomicBoolean
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MidiaRedeActivity
import br.paulo.tvlauncher.abrirPainel
import br.paulo.tvlauncher.campoTexto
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

/**
 * Mostra o código de 4 letras (e um QR com o código já preenchido) e espera a pessoa confirmar no plex.tv.
 * Depois busca os servidores da conta, testa o endereço de cada um e guarda uma conta por servidor.
 */
internal fun MidiaRedeActivity.loginPlex() {
    cancelarPlex?.set(true)
    val cancelar = AtomicBoolean(false).also { cancelarPlex = it }
    lateinit var codigoTv: TextView
    lateinit var estado: TextView
    lateinit var qr: ImageView
    lateinit var deNovo: TextView
    abrirPainel(720) { p ->
        p.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(R.string.rede_plex_titulo)).apply { textSize = 22f })
        val corpo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(0, dp(Estilo.E2), 0, 0) }
        val esquerda = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        esquerda.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rede_plex_explica)).apply { setLineSpacing(0f, 1.25f); textSize = 18f })
        codigoTv = Estilo.texto(this, Estilo.Papel.DISPLAY, "····").apply { letterSpacing = 0.25f; setPaddingRelative(0, dp(Estilo.E2), 0, dp(Estilo.E1)) }
        esquerda.addView(codigoTv)
        estado = Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rede_plex_pedindo))
        esquerda.addView(estado)
        corpo.addView(esquerda, LinearLayout.LayoutParams(0, -2, 1f))
        qr = ImageView(this).apply { visibility = View.INVISIBLE; background = Estilo.fundo(this@loginPlex, Color.WHITE, Estilo.RAIO_PEQUENO) ; setPaddingRelative(dp(6), dp(6), dp(6), dp(6)) }
        corpo.addView(qr, LinearLayout.LayoutParams(dp(168), dp(168)).apply { marginStart = dp(Estilo.E3) })
        p.addView(corpo)
        deNovo = Estilo.botao(this, getString(R.string.rede_plex_outro), primario = true).apply { visibility = View.GONE; setOnClickListener { loginPlex() } }
        val fechar = Estilo.botao(this, getString(R.string.rede_cancelar), primario = false).apply { setOnClickListener { fecharPainel() } }
        p.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPaddingRelative(0, dp(Estilo.E3), 0, 0)
            addView(fechar); addView(deNovo, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
        })
        fechar.requestFocus()
    }
    val id = aparelho()
    Fundo.rodar("plex-login") {
        fun naTela(f: () -> Unit) = tela.post { if (!isDestroyed && !cancelar.get()) f() }
        val cod = runCatching { Plex.pedirCodigo(id) }.getOrElse { e -> naTela { estado.text = erroLegivel(e); deNovo.visibility = View.VISIBLE }; return@rodar }
        val bmp = runCatching { QrCodigo.bitmap(Plex.paginaDoCodigo(id, cod.codigo), dp(156)) }.getOrNull()
        naTela {
            codigoTv.text = cod.codigo
            estado.text = getString(R.string.rede_plex_esperando)
            if (bmp != null) { qr.setImageBitmap(bmp); qr.visibility = View.VISIBLE }
        }
        // Pergunta a cada 2 s até o código vencer (o plex.tv dá ~15 min; paramos em 10).
        val fim = System.currentTimeMillis() + minOf(cod.expiraEmS, 600) * 1000L
        var token: String? = null
        while (!cancelar.get() && System.currentTimeMillis() < fim) {
            Thread.sleep(2000)
            token = runCatching { Plex.conferirCodigo(id, cod.id) }.getOrNull()
            if (token != null) break
        }
        if (cancelar.get()) return@rodar
        if (token == null) { naTela { estado.text = getString(R.string.rede_plex_venceu); codigoTv.alpha = 0.3f; deNovo.visibility = View.VISIBLE; deNovo.requestFocus() }; return@rodar }
        naTela { estado.text = getString(R.string.rede_plex_buscando) }
        val r = runCatching {
            val servidores = Plex.servidores(id, token)
            val atuais = MidiaArmazem.contas(this)
            servidores.mapNotNull { s ->
                val end = Plex.escolherEndereco(s, id) ?: return@mapNotNull null
                val velha = atuais.firstOrNull { it.tipo == ContaMidia.PLEX && it.usuarioId == s.id }
                MidiaArmazem.salvar(this, Plex.conta(s, end).copy(id = velha?.id.orEmpty()))
            } to servidores.size
        }
        naTela {
            val (salvas, total) = r.getOrElse { e -> estado.text = erroLegivel(e); deNovo.visibility = View.VISIBLE; return@naTela }
            when {
                total == 0 -> { estado.text = getString(R.string.rede_plex_sem_servidor); deNovo.visibility = View.VISIBLE }
                salvas.isEmpty() -> { estado.text = getString(R.string.rede_plex_inacessivel); deNovo.visibility = View.VISIBLE }
                else -> {
                    fecharPainel()
                    desenharRaiz(if (salvas.size == 1) getString(R.string.rede_salva, salvas[0].nome) else getString(R.string.rede_plex_varios, salvas.size), salvas.firstOrNull()?.id)
                    if (salvas.size == 1) entrar(MidiaRedeActivity.Origem.PlexO(salvas[0]), "", salvas[0].nome)
                }
            }
        }
    }
}

internal fun MidiaRedeActivity.nuvemPrefs() = getSharedPreferences("nuvem", Context.MODE_PRIVATE)

/** Guarda a conta da nuvem (troca a do mesmo usuário no mesmo serviço) e já abre a pasta. Chamar fora da tela. */
internal fun MidiaRedeActivity.salvarNuvem(tipo: String, servico: String, usuario: String, appId: String, renovacao: String, estado: TextView, segredo: String = "") {
    val velha = MidiaArmazem.contas(this).firstOrNull { it.tipo == tipo && it.usuario == usuario }
    val salva = MidiaArmazem.salvar(this, ContaMidia(velha?.id.orEmpty(), tipo, servico, servico, "", usuario, segredo, "", renovacao, appId))
    salva?.let { Nuvem.esquecer(it.id) }
    tela.post {
        if (isDestroyed) return@post
        if (salva == null) { estado.text = getString(R.string.rede_erro_cheio); return@post }
        fecharPainel()
        desenharRaiz(getString(R.string.rede_salva, salva.nome), salva.id)
        entrar(MidiaRedeActivity.Origem.Pasta(salva), "", salva.nome)
    }
}

/** Passo 1 do OneDrive: o id do app que o dono registrou na Microsoft (fica lembrado para a próxima conta). */
internal fun MidiaRedeActivity.loginOneDrive() {
    formulario(getString(R.string.rede_od_titulo), getString(R.string.rede_od_explica),
        listOf(MidiaRedeActivity.Campo(getString(R.string.rede_od_id), inicial = nuvemPrefs().getString("onedrive_id", "").orEmpty())),
        getString(R.string.rede_nuvem_seguir)) { v, fim ->
        val id = v[0].trim()
        if (!Nuvem.idMicrosoftValido(id)) { fim(getString(R.string.rede_od_id_erro)); return@formulario }
        nuvemPrefs().edit().putString("onedrive_id", id).apply()
        fim(null)
        codigoOneDrive(id)
    }
}

/** Passo 2: código na tela (o mesmo jeito do login do Google da TV), a pessoa digita em microsoft.com/link. */
internal fun MidiaRedeActivity.codigoOneDrive(appId: String) {
    cancelarPlex?.set(true)
    val cancelar = AtomicBoolean(false).also { cancelarPlex = it }
    lateinit var codigoTv: TextView
    lateinit var estado: TextView
    abrirPainel(720) { p ->
        p.addView(Estilo.texto(this, Estilo.Papel.TITULO, "OneDrive").apply { textSize = 22f })
        val corpo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(0, dp(Estilo.E2), 0, 0) }
        val esquerda = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        esquerda.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rede_od_codigo_explica)).apply { setLineSpacing(0f, 1.25f); textSize = 18f })
        codigoTv = Estilo.texto(this, Estilo.Papel.DISPLAY, "····").apply { letterSpacing = 0.2f; setPaddingRelative(0, dp(Estilo.E2), 0, dp(Estilo.E1)) }
        esquerda.addView(codigoTv)
        estado = Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rede_nuvem_pedindo))
        esquerda.addView(estado)
        corpo.addView(esquerda, LinearLayout.LayoutParams(0, -2, 1f))
        runCatching { QrCodigo.bitmap(Nuvem.MS_PAGINA, dp(156)) }.getOrNull()?.let { bmp ->
            corpo.addView(ImageView(this).apply { setImageBitmap(bmp); background = Estilo.fundo(this@codigoOneDrive, Color.WHITE, Estilo.RAIO_PEQUENO); setPaddingRelative(dp(6), dp(6), dp(6), dp(6)) },
                LinearLayout.LayoutParams(dp(168), dp(168)).apply { marginStart = dp(Estilo.E3) })
        }
        p.addView(corpo)
        val fechar = Estilo.botao(this, getString(R.string.rede_cancelar), primario = false).apply { setOnClickListener { fecharPainel() } }
        p.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPaddingRelative(0, dp(Estilo.E3), 0, 0); addView(fechar) })
        fechar.requestFocus()
    }
    Fundo.rodar("onedrive-login") {
        fun naTela(f: () -> Unit) = tela.post { if (!isDestroyed && !cancelar.get()) f() }
        val r = runCatching { Nuvem.postarForm("${Nuvem.MS_LOGIN}/devicecode", mapOf("client_id" to appId, "scope" to Nuvem.MS_ESCOPOS)) }
        val cod = r.mapCatching { if (it.codigo != 200) throw IllegalStateException("app") else Nuvem.lerCodigoTv(it.corpo) }
            .getOrElse { e -> naTela { estado.text = if (r.isSuccess) getString(R.string.rede_od_erro_app) else erroLegivel(e) }; return@rodar }
        naTela { codigoTv.text = cod.usuario; estado.text = getString(R.string.rede_nuvem_esperando) }
        var intervalo = cod.intervaloS
        val fim = System.currentTimeMillis() + minOf(cod.expiraEmS, 900) * 1000L
        while (!cancelar.get() && System.currentTimeMillis() < fim) {
            Thread.sleep(intervalo * 1000L)
            val t = runCatching { Nuvem.postarForm("${Nuvem.MS_LOGIN}/token", mapOf("client_id" to appId, "device_code" to cod.dispositivo,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")) }.getOrNull() ?: continue
            if (t.codigo != 200) {
                when (runCatching { org.json.JSONObject(t.corpo).optString("error") }.getOrDefault("")) {
                    "authorization_pending" -> continue
                    "slow_down" -> { intervalo += 5; continue }
                    else -> { naTela { estado.text = getString(R.string.rede_nuvem_recusado); codigoTv.alpha = 0.3f }; return@rodar }
                }
            }
            val tokens = runCatching { Nuvem.lerTokens(t.corpo) }.getOrNull()
            if (tokens?.renovacao == null) { naTela { estado.text = getString(R.string.rede_od_erro_app) }; return@rodar }
            naTela { estado.text = getString(R.string.rede_nuvem_salvando) }
            // Nome que aparece na lista: o dono do OneDrive (Files.Read basta para ler /me/drive).
            val nome = runCatching {
                org.json.JSONObject(Nuvem.conferir(Nuvem.get("${Nuvem.GRAPH}/me/drive?\$select=owner", tokens.acesso)))
                    .optJSONObject("owner")?.optJSONObject("user")?.optString("displayName")
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "OneDrive"
            if (!cancelar.get()) salvarNuvem(ContaMidia.ONEDRIVE, "OneDrive", nome, appId, tokens.renovacao!!, estado)
            return@rodar
        }
        naTela { estado.text = getString(R.string.rede_plex_venceu); codigoTv.alpha = 0.3f }
    }
}

/** Passo 1 do Dropbox: a "App key" do app que o dono criou no App Console. */
internal fun MidiaRedeActivity.loginDropbox() {
    formulario("Dropbox", getString(R.string.rede_dbx_explica),
        listOf(MidiaRedeActivity.Campo(getString(R.string.rede_dbx_chave), inicial = nuvemPrefs().getString("dropbox_chave", "").orEmpty())),
        getString(R.string.rede_nuvem_seguir)) { v, fim ->
        val chave = v[0].trim()
        if (!Nuvem.chaveDropboxValida(chave)) { fim(getString(R.string.rede_dbx_chave_erro)); return@formulario }
        nuvemPrefs().edit().putString("dropbox_chave", chave).apply()
        fim(null)
        codigoDropbox(chave)
    }
}

/** Passo 2: QR para o celular autorizar; o Dropbox mostra um código, que a pessoa digita aqui (PKCE, sem segredo). */
internal fun MidiaRedeActivity.codigoDropbox(chave: String) {
    cancelarPlex?.set(true)
    val cancelar = AtomicBoolean(false).also { cancelarPlex = it }
    val verificador = Nuvem.novoVerificador()
    val pagina = Nuvem.paginaDropbox(chave, Nuvem.desafio(verificador))
    lateinit var campo: EditText
    lateinit var estado: TextView
    lateinit var ok: TextView
    abrirPainel(760) { p ->
        p.addView(Estilo.texto(this, Estilo.Papel.TITULO, "Dropbox").apply { textSize = 22f })
        val corpo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(0, dp(Estilo.E2), 0, 0) }
        val esquerda = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        esquerda.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rede_dbx_codigo_explica)).apply { setLineSpacing(0f, 1.25f); textSize = 18f })
        campo = campoTexto(MidiaRedeActivity.Campo(getString(R.string.rede_dbx_codigo)))
        esquerda.addView(campo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E2) })
        estado = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply { setPaddingRelative(0, dp(Estilo.E1), 0, 0) }
        esquerda.addView(estado)
        corpo.addView(esquerda, LinearLayout.LayoutParams(0, -2, 1f))
        runCatching { QrCodigo.bitmap(pagina, dp(156)) }.getOrNull()?.let { bmp ->
            corpo.addView(ImageView(this).apply { setImageBitmap(bmp); background = Estilo.fundo(this@codigoDropbox, Color.WHITE, Estilo.RAIO_PEQUENO); setPaddingRelative(dp(6), dp(6), dp(6), dp(6)) },
                LinearLayout.LayoutParams(dp(168), dp(168)).apply { marginStart = dp(Estilo.E3) })
        }
        p.addView(corpo)
        val fechar = Estilo.botao(this, getString(R.string.rede_cancelar), primario = false).apply { setOnClickListener { fecharPainel() } }
        ok = Estilo.botao(this, getString(R.string.rede_nuvem_entrar), primario = true)
        p.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPaddingRelative(0, dp(Estilo.E3), 0, 0)
            addView(fechar); addView(ok, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
        })
        ok.id = View.generateViewId(); campo.nextFocusDownId = ok.id
        campo.requestFocus()
    }
    ok.setOnClickListener {
        val codigo = campo.text.toString().trim()
        if (codigo.length < 8 || codigo.any { it.isWhitespace() }) { estado.text = getString(R.string.rede_dbx_codigo_erro); return@setOnClickListener }
        if (!ok.isEnabled) return@setOnClickListener
        ok.isEnabled = false; estado.text = getString(R.string.rede_nuvem_salvando)
        Fundo.rodar("dropbox-login") {
            fun naTela(f: () -> Unit) = tela.post { if (!isDestroyed && !cancelar.get()) f() }
            val tokens = runCatching {
                val r = Nuvem.postarForm(Nuvem.DBX_TOKEN, mapOf("code" to codigo, "grant_type" to "authorization_code",
                    "client_id" to chave, "code_verifier" to verificador))
                if (r.codigo != 200) throw IllegalStateException("recusado")
                Nuvem.lerTokens(r.corpo)
            }.getOrNull()
            if (tokens?.renovacao == null) { naTela { estado.text = getString(R.string.rede_nuvem_recusado); ok.isEnabled = true }; return@rodar }
            val nome = runCatching {
                org.json.JSONObject(Nuvem.conferir(Nuvem.postarJson("${Nuvem.DBX_API}/2/users/get_current_account", tokens.acesso, "null")))
                    .let { o -> o.optJSONObject("name")?.optString("display_name")?.takeIf { it.isNotBlank() } ?: o.optString("email") }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Dropbox"
            if (!cancelar.get()) salvarNuvem(ContaMidia.DROPBOX, "Dropbox", nome, chave, tokens.renovacao!!, estado)
        }
    }
}

/** Passo 1 do Box: Client ID e Client Secret do app que o dono criou no Developer Console (o ID fica lembrado). */
internal fun MidiaRedeActivity.loginBox() {
    formulario("Box", getString(R.string.rede_box_explica, Nuvem.RETORNO),
        listOf(MidiaRedeActivity.Campo(getString(R.string.rede_box_id), inicial = nuvemPrefs().getString("box_id", "").orEmpty()),
            MidiaRedeActivity.Campo(getString(R.string.rede_box_segredo), senha = true)),
        getString(R.string.rede_nuvem_seguir)) { v, fim ->
        val id = v[0].trim(); val segredo = v[1].trim()
        if (!Nuvem.credencialBoxValida(id) || !Nuvem.credencialBoxValida(segredo)) { fim(getString(R.string.rede_box_erro)); return@formulario }
        val ip = HomeLan.ips().minOrNull() ?: run { fim(getString(R.string.rede_volta_sem_rede)); return@formulario }
        nuvemPrefs().edit().putString("box_id", id).apply()
        fim(null)
        val numero = RetornoNuvem.novoNumero()
        codigoVolta("Box", Nuvem.paginaBox(id, Nuvem.estadoRetorno(numero, ip, RetornoNuvem.PORTA)), numero, getString(R.string.rede_volta_explica, "Box"),
            trocar = { codigo -> Nuvem.postarForm(Nuvem.BOX_TOKEN, mapOf("grant_type" to "authorization_code", "code" to codigo,
                "client_id" to id, "client_secret" to segredo)) },
            nome = { acesso -> org.json.JSONObject(Nuvem.conferir(Nuvem.get("${Nuvem.BOX_API}/users/me?fields=name,login", acesso)))
                .let { o -> o.optString("name").takeIf { it.isNotBlank() } ?: o.optString("login") } },
            tipo = ContaMidia.BOX, appId = id, segredo = segredo)
    }
}

/**
 * Google Drive (por último, pedido do dono): o login de TV do Google só deixa ver arquivos que o próprio app criou
 * (drive.file); para ler os vídeos que já estão no Drive é drive.readonly, que só sai pelo login no navegador.
 * Então é igual ao Box: um cliente "Aplicativo da Web" no Google Cloud do dono, e o celular volta sozinho para a TV.
 */
internal fun MidiaRedeActivity.loginDrive() {
    formulario("Google Drive", getString(R.string.rede_gd_explica, Nuvem.RETORNO),
        listOf(MidiaRedeActivity.Campo(getString(R.string.rede_gd_id), inicial = nuvemPrefs().getString("gdrive_id", "").orEmpty()),
            MidiaRedeActivity.Campo(getString(R.string.rede_gd_segredo), senha = true)),
        getString(R.string.rede_nuvem_seguir)) { v, fim ->
        val id = v[0].trim(); val segredo = v[1].trim()
        if (!Nuvem.clienteGoogleValido(id) || !Nuvem.segredoGoogleValido(segredo)) { fim(getString(R.string.rede_gd_erro)); return@formulario }
        val ip = HomeLan.ips().minOrNull() ?: run { fim(getString(R.string.rede_volta_sem_rede)); return@formulario }
        nuvemPrefs().edit().putString("gdrive_id", id).apply()
        fim(null)
        val numero = RetornoNuvem.novoNumero()
        val verificador = Nuvem.novoVerificador()
        codigoVolta("Google Drive", Nuvem.paginaDrive(id, Nuvem.desafio(verificador), Nuvem.estadoRetorno(numero, ip, RetornoNuvem.PORTA)), numero,
            getString(R.string.rede_volta_explica, "Google") + " " + getString(R.string.rede_gd_aviso),
            trocar = { codigo -> Nuvem.postarForm(Nuvem.GOOGLE_TOKEN, mapOf("grant_type" to "authorization_code", "code" to codigo,
                "client_id" to id, "client_secret" to segredo, "redirect_uri" to Nuvem.RETORNO, "code_verifier" to verificador)) },
            nome = { acesso -> org.json.JSONObject(Nuvem.conferir(Nuvem.get("${Nuvem.DRIVE_API}/about?fields=user(displayName,emailAddress)", acesso)))
                .optJSONObject("user")?.let { u -> u.optString("displayName").takeIf { it.isNotBlank() } ?: u.optString("emailAddress") }.orEmpty() },
            tipo = ContaMidia.GDRIVE, appId = id, segredo = segredo)
    }
}

/**
 * Passo 2 do Box e do Drive: QR para o celular (na mesma rede da TV) entrar e permitir; o serviço devolve o celular
 * à TV pela página volta.html (RetornoNuvem) e a TV troca o código pelo token sozinha. Nada para digitar.
 */
internal fun MidiaRedeActivity.codigoVolta(servico: String, pagina: String, numero: String, explica: String, trocar: (String) -> Nuvem.Resposta,
                        nome: (String) -> String, tipo: String, appId: String, segredo: String) {
    cancelarPlex?.set(true)
    val cancelar = AtomicBoolean(false).also { cancelarPlex = it }
    lateinit var estado: TextView
    abrirPainel(720) { p ->
        p.addView(Estilo.texto(this, Estilo.Papel.TITULO, servico).apply { textSize = 22f })
        val corpo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(0, dp(Estilo.E2), 0, 0) }
        val esquerda = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        esquerda.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, explica).apply { setLineSpacing(0f, 1.25f); textSize = 18f })
        estado = Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rede_nuvem_esperando)).apply { setPaddingRelative(0, dp(Estilo.E2), 0, 0) }
        esquerda.addView(estado)
        corpo.addView(esquerda, LinearLayout.LayoutParams(0, -2, 1f))
        runCatching { QrCodigo.bitmap(pagina, dp(156)) }.getOrNull()?.let { bmp ->
            corpo.addView(ImageView(this).apply { setImageBitmap(bmp); background = Estilo.fundo(this@codigoVolta, Color.WHITE, Estilo.RAIO_PEQUENO); setPaddingRelative(dp(6), dp(6), dp(6), dp(6)) },
                LinearLayout.LayoutParams(dp(168), dp(168)).apply { marginStart = dp(Estilo.E3) })
        }
        p.addView(corpo)
        // Fechar o painel (Cancelar ou Voltar) liga cancelarPlex: o porto fecha em até 1 s.
        val fechar = Estilo.botao(this, getString(R.string.rede_cancelar), primario = false).apply { setOnClickListener { fecharPainel() } }
        p.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPaddingRelative(0, dp(Estilo.E3), 0, 0); addView(fechar) })
        fechar.requestFocus()
    }
    Fundo.rodar("nuvem-volta") {
        fun naTela(f: () -> Unit) = tela.post { if (!isDestroyed && !cancelar.get()) f() }
        var ocupado = false
        val chegou = RetornoNuvem.esperar(numero, System.currentTimeMillis() + 10 * 60_000L, cancelar) { ocupado = true }
            ?: run {
                naTela { estado.text = if (ocupado) getString(R.string.rede_volta_porta, RetornoNuvem.PORTA) else getString(R.string.rede_plex_venceu) }
                return@rodar
            }
        val codigo = (chegou as? RetornoNuvem.Chegada.Codigo)?.codigo
            ?: run { naTela { estado.text = getString(R.string.rede_nuvem_recusado) }; return@rodar }
        naTela { estado.text = getString(R.string.rede_nuvem_salvando) }
        val tokens = runCatching {
            val r = trocar(codigo)
            if (r.codigo != 200) throw IllegalStateException("recusado")
            Nuvem.lerTokens(r.corpo)
        }.getOrNull()
        if (tokens?.renovacao == null) { naTela { estado.text = getString(R.string.rede_nuvem_recusado) }; return@rodar }
        val quem = runCatching { nome(tokens.acesso) }.getOrNull()?.takeIf { it.isNotBlank() } ?: servico
        if (!cancelar.get()) salvarNuvem(tipo, servico, quem, appId, tokens.renovacao!!, estado, segredo)
    }
}
