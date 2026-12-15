package br.paulo.tvlauncher.backup

import android.content.Context
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.settings.Extras
import java.io.IOException

/**
 * Cofre na nuvem da Sofaly (api.sofaly.tv/v1/vault, 15/12/2026).
 *
 * Porquê: se a TV morre ou é trocada, o backup noturno no pen drive ou na pasta de rede some junto, e quase ninguém tem os dois.
 * Para quê: a pessoa guarda UMA cópia fora de casa e a traz de volta em qualquer TV Sofaly, só com a senha que ela mesma criou.
 * Como: o mesmo envelope que o backup já produz ([BackupCompleto.exportar], PBKDF2 + AES-GCM, tipo "tv-launcher-backup-cifrado")
 * sobe como está; o servidor só guarda o texto cifrado (1 MiB, 90 dias sem escrita, 12 operações por dia) e nunca vê a senha.
 *
 * Quatro regras (Paulo, 15/12/2026): (1) vem DESLIGADO e só a pessoa liga, na TV; (2) a senha e a chave nunca saem da TV, só
 * o envelope já cifrado; (3) a política de privacidade descreve exatamente isto; (4) ligar, enviar, restaurar e apagar
 * funcionam só pela TV (VaultActivity), sem depender do painel. O consentimento fica fora do backup (BackupCompleto.
 * CONSENTIMENTOS_DA_TV), como o do Sentry: restaurar o backup de outra TV não liga o cofre sozinho.
 */
object VaultTv {
    /** Chave do consentimento em [Extras] (número: 0 = desligado, VERSION = ligado). */
    const val KEY = "vault_cloud"
    const val VERSION = 1

    /** O :system não enxerga o :listen (PodcastBusca.SERVIDOR); o endereço fica aqui. */
    const val SERVIDOR = "https://api.sofaly.tv"

    /** O mesmo teto do servidor (vault.js MAX_BYTES): passou disso, nem tenta enviar. */
    const val LIMITE_BYTES = 1024 * 1024

    fun on(ctx: Context): Boolean = Extras.numero(ctx, KEY, 0) == VERSION
    fun set(ctx: Context, on: Boolean) = Extras.definirNumero(ctx, KEY, if (on) VERSION else 0)

    /** O que o servidor (ou a rede) respondeu, já sem código HTTP: a tela só escolhe o texto. */
    enum class Res { OK, VAZIO, GRANDE, LIMITE_DO_DIA, INDISPONIVEL, RECUSADO, SEM_REDE }

    /** Quando o cofre foi escrito pela última vez, e o tamanho ([Res.OK]); [Res.VAZIO] se ainda não há cópia. */
    class Estado(val res: Res, val bytes: Long = 0, val em: Long = 0)

    /** Lógica pura (testada na JVM): código HTTP do servidor -> resultado. 2xx = OK; 404 só faz sentido ao ler. */
    fun resultadoDe(codigo: Int): Res = when (codigo) {
        in 200..299 -> Res.OK
        404 -> Res.VAZIO
        413 -> Res.GRANDE
        429 -> Res.LIMITE_DO_DIA
        503 -> Res.INDISPONIVEL
        else -> Res.RECUSADO   // 400/401/5xx fora do 503: o pedido não foi aceito; a tela não promete nada
    }

    /** O envelope cabe no cofre? (conta bytes UTF-8, que é o que vai pela rede). */
    fun cabe(envelope: String): Boolean = envelope.toByteArray(Charsets.UTF_8).size <= LIMITE_BYTES

    /** O corpo do ?meta=1 do servidor: {"exists":true,"bytes":123,"at":1700000000000}. Pura. */
    fun lerMeta(json: String): Estado = try {
        val o = org.json.JSONObject(json)
        if (!o.optBoolean("exists", false)) Estado(Res.VAZIO)
        else Estado(Res.OK, o.optLong("bytes", 0), o.optLong("at", 0))
    } catch (_: Exception) { Estado(Res.RECUSADO) }

    /**
     * Nenhuma chamada deixa a exceção escapar: quem chama (VaultActivity) liga `rodando = true` antes e só o volta a
     * false depois da resposta, então um erro que não fosse de rede travava a tela. Sem rede = [Res.SEM_REDE];
     * qualquer outro erro (resposta que não dá para ler, bug) = [Res.RECUSADO], como em [lerMeta]. Pura (testada na JVM).
     */
    fun proteger(chamada: () -> Pair<Res, String?>): Pair<Res, String?> = try {
        chamada()
    } catch (_: IOException) { Res.SEM_REDE to null
    } catch (_: Exception) { Res.RECUSADO to null }

    private fun chamar(metodo: String, caminho: String, corpo: ByteArray? = null): Pair<Res, String?> = proteger {
        Http.call(Http.Request(
            "$SERVIDOR$caminho", method = metodo, body = corpo, fixedLength = corpo != null,
            contentType = if (corpo != null) "application/json" else null,
            connectMs = 10_000, readMs = 60_000, signRelay = true,
        )) { r ->
            val res = resultadoDe(r.code)
            // O envelope volta como texto (limite do servidor + folga); outra resposta não interessa.
            res to (if (res == Res.OK && metodo == "GET") r.text(LIMITE_BYTES + 1024) else if (res == Res.OK) r.text(4096) else null)
        }
    }

    /** Sobe [envelope] (já cifrado pela TV). Só chame com o cofre ligado e depois de [cabe]. */
    fun enviar(envelope: String): Res =
        if (!cabe(envelope)) Res.GRANDE else chamar("PUT", "/v1/vault", envelope.toByteArray(Charsets.UTF_8)).first

    /** O que há guardado, sem baixar o envelope. */
    fun estado(): Estado {
        val (res, corpo) = chamar("GET", "/v1/vault?meta=1")
        return if (res == Res.OK && corpo != null) lerMeta(corpo) else Estado(res)
    }

    /** Baixa o envelope cifrado; quem chama abre com [BackupCompleto.importar] e a senha da pessoa. */
    fun baixar(): Pair<Res, String?> = chamar("GET", "/v1/vault")

    /** Apaga a cópia do servidor. Funciona mesmo se a Sofaly desligar o cofre por manutenção. */
    fun apagar(): Res = chamar("DELETE", "/v1/vault").first
}
