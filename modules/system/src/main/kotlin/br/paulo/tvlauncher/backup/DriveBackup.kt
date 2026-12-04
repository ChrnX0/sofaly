package br.paulo.tvlauncher.backup

import br.paulo.tvlauncher.GoogleJson
import br.paulo.tvlauncher.Http
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.LoginGoogle
import br.paulo.tvlauncher.player.PlayerArmazem
import java.net.URLEncoder
import java.security.SecureRandom

/**
 * Destino "Google Drive" do backup noturno (13/11/2026, pedido do dono: "com a pasta visível no Drive").
 *
 * Como funciona, em português:
 *  1. A pessoa conecta a conta UMA vez: Configurações > Backup automático > Conta do Google Drive. É o mesmo login por
 *     código do [LoginGoogle] (google.com/device no celular), pedindo também a permissão `drive.file`.
 *  2. O Google devolve um "refresh token": uma chave que deixa a TV pedir acesso de novo sozinha, de madrugada, sem
 *     celular. Ela fica cifrada pelo Android Keystore nas prefs "backup_noturno", que ficam FORA de todo backup
 *     (BackupCompleto.FORA_DE_PROPOSITO): um arquivo de backup nunca leva acesso ao Drive de ninguém.
 *  3. Toda noite o backup (já trancado com a senha do dono pelo CofreBackup) sobe para a pasta "Sofaly-backup" do Drive (ou a "OneTV-backup" de antes, se é a que já existe),
 *     com a mesma regra de 7 cópias da TV, do NAS e do pendrive. O Google só guarda o arquivo cifrado.
 *
 * HTTP puro (Http.call), sem biblioteca do Google: as 5 chamadas do Drive cabem aqui.
 * O cliente OAuth (id e segredo) é o que o dono cadastrou no painel, aba Claude; nunca vem no código.
 */
object DriveBackup {
    private const val TAG = "TvLauncher.DriveBackup"
    private const val PREFS = "backup_noturno"   // as mesmas do BackupNoturno: já estão fora do backup completo
    private val aleatorio = SecureRandom()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- a conta

    fun conectado(ctx: Context): Boolean = prefs(ctx).contains("drive_token_dados")
    fun email(ctx: Context): String? = prefs(ctx).getString("drive_email", null)?.takeIf { conectado(ctx) }

    /** Guarda a conta que acabou de entrar (chamado pelo LoginGoogle). False se o Keystore falhou. */
    fun guardarConta(ctx: Context, email: String, refresh: String): Boolean = try {
        val (dados, iv) = PlayerArmazem.cifrar(refresh)
        prefs(ctx).edit().putString("drive_email", email).putString("drive_token_dados", dados)
            .putString("drive_token_iv", iv).remove("drive_pasta").remove("drive_pasta_gravacoes").remove("drive_pasta_gravacoes_sofaly").commit()
    } catch (e: Exception) { Log.w(TAG, "não consegui cifrar o token: ${e.javaClass.simpleName}"); false }

    /** Só para a troca de pacote: e-mail e refresh token abertos (o Keystore do app antigo não abre no novo). */
    fun contaParaMigracao(ctx: Context): Pair<String, String>? {
        val email = prefs(ctx).getString("drive_email", null) ?: return null
        return refresh(ctx)?.let { email to it }
    }

    private fun refresh(ctx: Context): String? {
        val p = prefs(ctx)
        val dados = p.getString("drive_token_dados", null) ?: return null
        val iv = p.getString("drive_token_iv", null) ?: return null
        return runCatching { PlayerArmazem.decifrar(dados, iv) }.getOrNull()
    }

    /** Desconecta: avisa o Google (o acesso some também do lado de lá) e apaga daqui. Rede: fora da thread da tela. */
    fun desconectar(ctx: Context) {
        refresh(ctx)?.let { runCatching { LoginGoogle.revogar(it) } }
        esquecer(ctx)
    }

    private fun esquecer(ctx: Context) {
        val p = prefs(ctx)
        p.edit().remove("drive_email").remove("drive_token_dados").remove("drive_token_iv").remove("drive_pasta").remove("drive_pasta_gravacoes").remove("drive_pasta_gravacoes_sofaly").apply {
            // Sem conta, o destino Drive não tem como funcionar: volta a "só na TV" (a tela mostra).
            if (p.getString("destino", null) == BackupNoturnoRegras.DRIVE) putString("destino", BackupNoturnoRegras.SO_TV)
        }.commit()
    }

    /** Um access token novo (vale ~1 h). Lança IllegalStateException com texto para a tela/registro. */
    fun acesso(ctx: Context): String {
        val r = refresh(ctx) ?: run {
            if (conectado(ctx)) esquecer(ctx)   // Keystore perdeu a chave: a conta guardada não abre mais
            throw IllegalStateException("conecte a conta do Google Drive de novo")
        }
        val resposta = LoginGoogle.renovar(ctx, r)
        return when (DriveRegras.renovacao(resposta.accessToken, resposta.error)) {
            DriveRegras.Renovacao.OK -> resposta.accessToken!!
            DriveRegras.Renovacao.ENTRAR_DE_NOVO -> {
                esquecer(ctx)
                throw IllegalStateException("o Google tirou o acesso ao Drive; conecte a conta de novo")
            }
            DriveRegras.Renovacao.TENTAR_DEPOIS -> throw IllegalStateException("o Google não respondeu (${resposta.error.orEmpty().take(40)})")
        }
    }

    // ---------------------------------------------------------------- o Drive

    /** Sobe a cópia [nome] e apaga as que passarem de 7. Chamado pelo BackupNoturno (thread da fila dele). */
    fun enviar(ctx: Context, nome: String, bytes: ByteArray) {
        val token = acesso(ctx)
        val pasta = pastaId(ctx, token)
        val fronteira = "sofaly" + ByteArray(12).also { aleatorio.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val (codigo, _) = pedir("POST", "${DriveRegras.UPLOAD}?uploadType=multipart&fields=id", token,
            DriveRegras.corpoMultipart(fronteira, nome, pasta, bytes), "multipart/related; boundary=$fronteira")
        if (codigo !in 200..299) throw IllegalStateException("o Drive recusou o envio ($codigo)")
        // A rotação vem depois do envio: se ela falhar, a cópia nova já está lá (sobra uma a mais, nunca uma a menos).
        for (id in DriveRegras.quaisApagar(listar(token, pasta)))
            runCatching { pedir("DELETE", "${DriveRegras.API}/$id", token) }
    }

    /** As cópias no Drive, da mais nova para a mais velha. */
    fun listar(ctx: Context): List<DriveRegras.Copia> {
        val token = acesso(ctx)
        return listar(token, pastaId(ctx, token))
    }

    /** O conteúdo de uma cópia (o envelope cifrado, para o BackupCompleto.importar). */
    fun baixar(ctx: Context, id: String): String {
        if (!DriveRegras.idValido(id)) throw IllegalArgumentException("cópia inválida")
        val (codigo, texto) = pedir("GET", "${DriveRegras.API}/$id?alt=media", acesso(ctx),
            limite = CofreBackup.LIMITE_BYTES * 2)
        if (codigo !in 200..299) throw IllegalStateException("o Drive não entregou a cópia ($codigo)")
        return texto
    }

    private fun listar(token: String, pasta: String): List<DriveRegras.Copia> {
        val (codigo, texto) = pedir("GET", "${DriveRegras.API}?pageSize=100&fields=files(id,name,size,modifiedTime)&q=" +
            enc(DriveRegras.consultaCopias(pasta)), token)
        if (codigo !in 200..299) throw IllegalStateException("o Drive não listou a pasta ($codigo)")
        return DriveRegras.copias(texto)
    }

    /**
     * O id da pasta "Sofaly-backup" (ou da "OneTV-backup" de antes da marca, se é a única que existe): o guardado, se ainda existe; senão procura (só as criadas pelo launcher aparecem);
     * senão cria. Se a pessoa apagar a pasta no Drive, a próxima noite cria outra.
     */
    private fun pastaId(ctx: Context, token: String): String = pasta(ctx, token, DriveRegras.PASTA, "drive_pasta", BackupNoturnoRegras.PASTA_LEGADA)

    /**
     * A pasta [nome] na raiz do Drive (criada pelo launcher), guardada em [chave]. Também a "Sofaly-gravacoes" das
     * gravações copiadas (RecordingCloudCopy, 20/11/2026). [legado] = o nome de antes da marca: se a pasta nova não existe e
     * a antiga sim, a antiga é adotada (as cópias já feitas continuam na lista e na rotação, sem duplicar a pasta).
     */
    fun pasta(ctx: Context, token: String, nome: String, chave: String, legado: String? = null): String {
        prefs(ctx).getString(chave, null)?.takeIf { DriveRegras.idValido(it) }?.let { id ->
            val (codigo, texto) = pedir("GET", "${DriveRegras.API}/$id?fields=id,trashed", token)
            val naLixeira = GoogleJson.naLixeira(texto)
            if (codigo in 200..299 && !naLixeira) return id
        }
        val (c1, t1) = pedir("GET", "${DriveRegras.API}?pageSize=10&fields=files(id)&q=" + enc(DriveRegras.consultaPasta(nome)), token)
        if (c1 !in 200..299) throw IllegalStateException("o Drive recusou (${c1}); a API do Drive está ligada no Google Cloud?")
        var achada = GoogleJson.primeiroId(t1)?.takeIf { DriveRegras.idValido(it) }
        if (achada == null && legado != null) {
            val (c0, t0) = pedir("GET", "${DriveRegras.API}?pageSize=10&fields=files(id)&q=" + enc(DriveRegras.consultaPasta(legado)), token)
            if (c0 in 200..299) achada = GoogleJson.primeiroId(t0)?.takeIf { DriveRegras.idValido(it) }
        }
        val id = achada ?: run {
            val meta = org.json.JSONObject().put("name", nome).put("mimeType", DriveRegras.TIPO_PASTA).toString()
            val (c2, t2) = pedir("POST", "${DriveRegras.API}?fields=id", token, meta.toByteArray(), "application/json; charset=UTF-8")
            if (c2 !in 200..299) throw IllegalStateException("não consegui criar a pasta no Drive ($c2)")
            GoogleJson.id(t2)?.takeIf { DriveRegras.idValido(it) } ?: throw IllegalStateException("o Drive não devolveu a pasta")
        }
        prefs(ctx).edit().putString(chave, id).apply()
        return id
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Uma chamada HTTPS ao Drive. Devolve (código, corpo). O token nunca vai para o log. */
    private fun pedir(metodo: String, url: String, token: String, corpo: ByteArray? = null, tipo: String? = null,
                      limite: Int = 256 * 1024): Pair<Int, String> {
        // Sem User-Agent nosso; o Content-Type só vai com corpo.
        return Http.call(Http.Request(url, method = metodo, body = corpo, fixedLength = true,
            contentType = if (corpo != null) tipo ?: "application/octet-stream" else null,
            headers = mapOf("Authorization" to "Bearer $token"), connectMs = 15_000, readMs = 60_000, userAgent = null)) { r ->
            r.code to (r.stream()?.use { ler(it, limite) } ?: "")
        }
    }

    /** Lê no máximo [limite] bytes: uma resposta maior que isso é recusada (nada de encher a memória da TV). */
    private fun ler(entrada: java.io.InputStream, limite: Int): String =
        (Http.readLimited(entrada, limite, cut = false) ?: throw IllegalStateException("resposta do Drive grande demais")).toString(Charsets.UTF_8)
}
