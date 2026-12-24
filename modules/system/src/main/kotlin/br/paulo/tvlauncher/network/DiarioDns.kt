package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.redactSecrets
import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.StoredFile
import br.paulo.tvlauncher.AppIdentity
import android.app.admin.DevicePolicyManager
import android.app.admin.DnsEvent
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Diário de DNS por app (10/11/2026, ideia C da pesquisa): quais nomes cada app da TV consultou, por dia, sem VPN e sem
 * root. Usa o "registro de rede" do Device Owner. Li em https://developer.android.com/work/dpc/logging: o DO liga com
 * setNetworkLoggingEnabled; o sistema junta até 1.200 eventos por lote e avisa o AdminReceiver
 * (onNetworkLogsAvailable); cada DnsEvent traz o nome consultado, os IPs, o pacote do app e a hora. É preciso buscar o
 * lote logo, porque o sistema apaga os antigos.
 *
 * Usuários não afiliados (07/12/2026, Sala: "sem registros" em 01, 03, 06 e 07/12 com o registro LIGADO). Li no AOSP
 * android14 (DevicePolicyManagerService): setNetworkLoggingEnabled não recusa, mas maybePauseDeviceWideLoggingLocked
 * PAUSA o registro de um Device Owner enquanto houver usuário não afiliado (todo usuário fora do sistema sem um
 * profile owner com o mesmo id de afiliação); pausado, o NetworkLoggingHandler fecha lotes sem avisar o
 * AdminReceiver, e retrieveNetworkLogs dá SecurityException (checkAllUsersAreAffiliatedWithDevice). A Sala tem o
 * usuário 11. Antes o diário ficava vazio calado; agora [ajustar] guarda o motivo ([pausadoPorUsuarios]) e a tela de
 * extras, o painel e o adb mostram.
 *
 * Privacidade (dados da família): fica só na TV, em files/diario_dns/AAAA-MM-DD.json, um arquivo por dia, e os com mais
 * de [DIAS] dias são apagados. Só nome + contagem + último horário; nunca o conteúdo do que foi acessado. Não entra no
 * backup (o BackupConfig só copia preferências).
 */
object DiarioDns {
    private const val TAG = "TvLauncher.DiarioDns"
    const val DIAS = 7
    private const val PASTA = "diario_dns"
    private const val CHAVE_ERRO = "diario_dns_erro"

    private fun dpm(ctx: Context) = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private fun admin(ctx: Context) = AppIdentity.admin(ctx)

    /** Liga ou desliga o registro de rede conforme a chave em [Extras]. Idempotente. */
    fun ajustar(ctx: Context) {
        val querer = Extras.ligado(ctx, Extras.Chave.DIARIO_DNS)
        try {
            if (dpm(ctx).isNetworkLoggingEnabled(admin(ctx)) != querer) {
                dpm(ctx).setNetworkLoggingEnabled(admin(ctx), querer)
                Log.i(TAG, "registro de rede => $querer")
            }
            val outros = if (querer) runCatching { dpm(ctx).getSecondaryUsers(admin(ctx)).size }.getOrDefault(0) else 0
            Extras.definirTexto(ctx, CHAVE_ERRO,
                if (pausadoPorUsuarios(querer, outros)) ctx.getString(R.string.extras_diario_pausado) + " ($outros)" else "")
        } catch (e: Exception) {
            Log.w(TAG, "registro de rede recusado: ${e.safeSummary()}")
            Extras.definirTexto(ctx, CHAVE_ERRO, e.javaClass.simpleName + ": " + (e.message?.redactSecrets() ?: ""))
        }
        if (!querer) apagarTudo(ctx)
    }

    /**
     * O Android segura o registro de rede do Device Owner enquanto existir outro usuário (nenhum dos nossos é afiliado:
     * nunca somos profile owner neles). Puro (DiarioDnsTest).
     */
    fun pausadoPorUsuarios(ligado: Boolean, outrosUsuarios: Int): Boolean = ligado && outrosUsuarios > 0

    /**
     * Erro do diário ("" = nenhum). A pausa por outro usuário é conferida AGORA, não só no [ajustar]: na Sala (08/12/2026)
     * o usuário 11 foi removido, o diário voltou a encher, e o próprio Google TV criou outro perfil
     * (com.android.tv.profile, usuário 10) três minutos depois; o registro pausou de novo e o motivo guardado ainda dizia
     * "nenhum", porque o [ajustar] só roda na abertura do app ou quando a chave muda.
     */
    fun erro(ctx: Context): String {
        val ligado = Extras.ligado(ctx, Extras.Chave.DIARIO_DNS)
        val outros = if (ligado) runCatching { dpm(ctx).getSecondaryUsers(admin(ctx)).size }.getOrDefault(0) else 0
        return erroAtual(Extras.texto(ctx, CHAVE_ERRO), ctx.getString(R.string.extras_diario_pausado), ligado, outros)
    }

    /** Puro (DiarioDnsTest): a pausa de agora vence o texto guardado; uma pausa guardada que já passou some. */
    fun erroAtual(guardado: String, textoPausa: String, ligado: Boolean, outrosUsuarios: Int): String = when {
        pausadoPorUsuarios(ligado, outrosUsuarios) -> "$textoPausa ($outrosUsuarios)"
        guardado.startsWith(textoPausa) -> ""
        else -> guardado
    }

    /** Chamado pelo AdminReceiver (fora da thread da tela). */
    fun receberLote(ctx: Context, token: Long) {
        if (!Extras.ligado(ctx, Extras.Chave.DIARIO_DNS)) return
        val eventos = try { dpm(ctx).retrieveNetworkLogs(admin(ctx), token) } catch (e: Exception) {
            Log.w(TAG, "retrieveNetworkLogs falhou: ${e.safeSummary()}"); null
        } ?: return
        registrar(ctx, eventos.filterIsInstance<DnsEvent>()   // conexões TCP também chegam; aqui só interessam os nomes
            .mapNotNull { ev -> ev.hostname?.let { Consulta(ev.packageName ?: "?", it, ev.timestamp) } })
    }

    /** Uma consulta de nome já sem o tipo do Android (o que [registrar] precisa; também é o que os testes montam). */
    class Consulta(val pacote: String, val host: String, val ms: Long)

    /** Soma as consultas no arquivo do dia de cada uma e apaga os dias além de [DIAS]. Só roda com a chave ligada. Um lote por vez. */
    @Synchronized fun registrar(ctx: Context, consultas: List<Consulta>, agora: Long = System.currentTimeMillis()) {
        if (!Extras.ligado(ctx, Extras.Chave.DIARIO_DNS)) return
        val porDia = HashMap<String, AgregadorDns>()
        for (c in consultas) {
            val ag = porDia.getOrPut(diaDe(c.ms)) { carregar(ctx, diaDe(c.ms)) }
            ag.somar(c.pacote, c.host, c.ms)
        }
        for ((dia, ag) in porDia) gravar(ctx, dia, ag)
        limparAntigos(ctx, agora)
    }

    fun diaDe(ms: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

    private fun pasta(ctx: Context) = File(ctx.filesDir, PASTA).apply { mkdirs() }

    fun carregar(ctx: Context, dia: String): AgregadorDns {
        val f = File(pasta(ctx), "$dia.json")
        return if (f.exists()) try { AgregadorDns.deJson(JSONObject(f.readText())) } catch (e: Exception) { AgregadorDns() } else AgregadorDns()
    }

    private fun gravar(ctx: Context, dia: String, ag: AgregadorDns) {
        val f = File(pasta(ctx), "$dia.json")
        if (!StoredFile.mayReplace(f)) return
        val tmp = File(pasta(ctx), "$dia.json.tmp")
        tmp.writeText(ag.json().toString())
        tmp.renameTo(f)
    }

    fun diasGuardados(ctx: Context): List<String> =
        pasta(ctx).list()?.filter { it.endsWith(".json") }?.map { it.removeSuffix(".json") }?.sortedDescending() ?: emptyList()

    private fun limparAntigos(ctx: Context, agora: Long) {
        val manter = AgregadorDns.diasParaManter(agora, DIAS).toSet()
        // A data é o que vem antes de ".json": a cópia de um dia estragado (StoredFile, ".json.unreadable") vive o mesmo que o dia.
        pasta(ctx).listFiles()?.forEach { f -> if (f.name.substringBefore(".json") !in manter) f.delete() }
    }

    fun apagarTudo(ctx: Context) { File(ctx.filesDir, PASTA).deleteRecursively() }

    /** Resumo em texto (adb e tela de extras): os [n] pares app → nome mais consultados no dia. */
    fun resumo(ctx: Context, dia: String = diaDe(System.currentTimeMillis()), n: Int = 30): String {
        val ag = carregar(ctx, dia)
        if (ag.vazio()) return "sem registros em $dia" + (erro(ctx).takeIf { it.isNotEmpty() }?.let { " (erro: $it)" } ?: "")
        return ag.maisConsultados(n).joinToString("\n") { "${it.contagem}× ${it.pacote} → ${it.host}" }
    }
}

/** Contagem por (app, nome) de um dia. Pura (só org.json), para testar no PC: DiarioDnsTest. */
class AgregadorDns {
    class Linha(val pacote: String, val host: String, var contagem: Int, var ultimo: Long)

    private val mapa = LinkedHashMap<String, Linha>()

    fun somar(pacote: String, host: String, ms: Long) {
        val h = host.lowercase().trimEnd('.')
        val l = mapa.getOrPut("$pacote\u0000$h") { Linha(pacote, h, 0, 0) }
        l.contagem++
        if (ms > l.ultimo) l.ultimo = ms
    }

    fun vazio() = mapa.isEmpty()
    fun tamanho() = mapa.size

    fun maisConsultados(n: Int): List<Linha> = mapa.values.sortedWith(compareByDescending<Linha> { it.contagem }.thenBy { it.host }).take(n)

    /** Por app: quantos nomes distintos e quantas consultas. */
    fun porApp(): Map<String, Pair<Int, Int>> =
        mapa.values.groupBy { it.pacote }.mapValues { (_, ls) -> ls.size to ls.sumOf { it.contagem } }

    fun json(): JSONObject = JSONObject().put("linhas", JSONArray().apply {
        mapa.values.forEach { put(JSONArray().put(it.pacote).put(it.host).put(it.contagem).put(it.ultimo)) }
    })

    companion object {
        fun deJson(o: JSONObject): AgregadorDns {
            val ag = AgregadorDns()
            val a = o.optJSONArray("linhas") ?: return ag
            for (i in 0 until a.length()) {
                val l = a.optJSONArray(i) ?: continue
                val linha = Linha(l.optText(0), l.optText(1), l.optInt(2), l.optLong(3))
                ag.mapa["${linha.pacote}\u0000${linha.host}"] = linha
            }
            return ag
        }

        /** Os nomes de arquivo (AAAA-MM-DD) dos últimos [dias] dias, hoje incluído, no fuso da TV. */
        fun diasParaManter(agora: Long, dias: Int): List<String> =
            (0 until dias).map { DiarioDns.diaDe(agora - it * 86_400_000L) }
    }
}
