package br.paulo.tvlauncher.player

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.optText
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Onde ficam as contas de mídia da rede (SMB e Jellyfin): files/player/midia.json, CIFRADO com a mesma chave do
 * Android Keystore das contas de TV (PlayerArmazem). Senha e token nunca vão para o log, o Intent ou o endereço do vídeo.
 * Fica fora do backup completo; na troca de pacote vai em claro e é trancada de novo no app novo (MigrationSecrets.export).
 */
object MidiaArmazem {
    private const val TAG = "TvLauncher.Midia"
    private fun arquivo(ctx: Context) = File(PlayerArmazem.pasta(ctx), "midia.json")

    /**
     * As contas guardadas. Um arquivo que a chave deste app nunca vai abrir já vai para o lado na LEITURA (item 596 do
     * checklist, 03/12/2026: a Sala, migrada antes da cópia em claro, registrava "contas de mídia ilegíveis" a cada
     * leitura, para sempre). Fica guardado como midia.json.ilegivel; soluço do Keystore continua sem apagar nada.
     */
    fun contas(ctx: Context): List<ContaMidia> = contasOuNull(ctx).orEmpty()

    /**
     * Null = há contas guardadas e não deu para ler agora. Tela e painel usam esta: lista vazia parecia conta removida.
     */
    @Synchronized
    fun contasOuNull(ctx: Context): List<ContaMidia>? = runCatching { lerParaGravar(ctx) }.getOrNull()

    /**
     * Como [contas], mas lança se o arquivo existe e não deu para ler/decifrar (soluço do Keystore). Quem vai GRAVAR usa
     * esta: antes, uma renovação do Box num soluço gravava só a conta dela e apagava SMB, Plex, Jellyfin e as outras nuvens.
     */
    private fun lerOuFalhar(ctx: Context): List<ContaMidia> {
        val f = arquivo(ctx)
        if (!f.exists()) return emptyList()
        val o = JSONObject(f.readText())
        val claro = try { PlayerArmazem.decifrar(o.optText("dados"), o.optText("iv")) }
            catch (e: Exception) { Log.w(TAG, "contas de mídia ilegíveis: ${e.javaClass.simpleName}"); throw e }
        return MidiaContas.deJson(claro)
    }

    /**
     * Para GRAVAR: como [lerOuFalhar], mas um arquivo que a chave DESTE app nunca vai abrir (a tag GCM não confere: veio
     * de outra instalação, como o midia.json copiado na troca de pacote antes de 03/12/2026) é posto de lado como
     * midia.json.ilegivel e a lista recomeça vazia. Sem isto salvar e apagar falhavam para sempre e a pessoa não conseguia
     * cadastrar nem tirar conta nenhuma. Outros erros (soluço do Keystore) continuam lançando: não apagam nada.
     */
    private fun lerParaGravar(ctx: Context): List<ContaMidia> = try { lerOuFalhar(ctx) } catch (e: Exception) {
        if (!chaveDeOutraInstalacao(e)) throw e
        val f = arquivo(ctx)
        val deLado = File(f.parentFile, "midia.json.ilegivel")
        deLado.delete()
        if (!f.renameTo(deLado)) throw e
        Log.w(TAG, "contas de mídia de outra instalação postas de lado (midia.json.ilegivel)")
        emptyList()
    }

    /** A tag GCM não conferiu: o arquivo foi cifrado por outra chave (outra instalação) e nunca vai abrir aqui. Pura. */
    fun chaveDeOutraInstalacao(e: Throwable): Boolean = e is javax.crypto.AEADBadTagException

    fun conta(ctx: Context, id: String): ContaMidia? = contas(ctx).firstOrNull { it.id == id }

    /** Troca de pacote (PackageMigration): as contas em claro, para o app novo trancar com o Keystore dele. Null = nenhuma. */
    fun paraMigracao(ctx: Context): String? =
        runCatching { lerOuFalhar(ctx) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { MidiaContas.paraJson(it) }

    /** No app novo: grava por cima do midia.json copiado (cifrado pelo Keystore do antigo, não abre aqui). */
    @Synchronized
    fun deMigracao(ctx: Context, json: String): Boolean {
        val contas = MidiaContas.deJson(json)
        return contas.isNotEmpty() && gravar(ctx, contas)
    }

    @Synchronized
    private fun gravar(ctx: Context, contas: List<ContaMidia>): Boolean = runCatching {
        val (dados, iv) = PlayerArmazem.cifrar(MidiaContas.paraJson(contas))
        PlayerCarga.gravarAtomico(arquivo(ctx), JSONObject().put("dados", dados).put("iv", iv).toString())
    }.onFailure { Log.w(TAG, "não gravou as contas de mídia: ${it.javaClass.simpleName}") }.getOrDefault(false)

    /**
     * Acrescenta (id novo) ou troca (mesmo id) uma conta. Ler e gravar sob a mesma trava: a tela editando uma conta e o
     * Box trocando o token ao mesmo tempo apagavam a escrita um do outro (e o token novo do Box se perdia).
     */
    @Synchronized
    fun salvar(ctx: Context, c: ContaMidia): ContaMidia? {
        val nova = if (c.id.isEmpty()) c.copy(id = UUID.randomUUID().toString().take(8)) else c
        val atuais = runCatching { lerParaGravar(ctx) }.getOrElse { return null }.filter { it.id != nova.id }
        if (atuais.size >= MidiaContas.MAX) return null
        return if (gravar(ctx, atuais + nova)) nova else null
    }

    @Synchronized
    fun apagar(ctx: Context, id: String): Boolean = gravar(ctx, runCatching { lerParaGravar(ctx) }.getOrElse { return false }.filter { it.id != id })
}
