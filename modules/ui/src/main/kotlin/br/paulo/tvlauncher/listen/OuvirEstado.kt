package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.takeSafe
import br.paulo.tvlauncher.ClockAge
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.alarm.TocandoAgora
import br.paulo.tvlauncher.player.PlayerArmazem
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

/**
 * Áudio que continua (17/11/2026, "Ouvir" parte 1): o que o NOSSO som (rádio; depois podcast) está tocando, contado do
 * processo ":player" (onde mora o [OuvirServico]) ao processo principal (HOME, protetor, painel, MCP).
 *
 * Por que um arquivo e não a sessão de mídia: ler as sessões de outros apps exige o "ouvinte de notificações" ligado
 * (Tocando agora). O nosso próprio som não pode depender disso: a pílula da HOME e o protetor têm que mostrar a rádio
 * em qualquer TV. O serviço grava files/player/tocando.json a cada mudança e avisa com [ACAO_MUDOU] (só para o próprio
 * app); quem lê confere se o processo que gravou ainda está vivo (o arquivo de um ":player" que caiu não vale).
 *
 * Os comandos (pausar/continuar/parar) vão no sentido contrário por [comandar]: um broadcast explícito ao
 * OuvirComandoReceiver (pelo nome, TvScreens.LISTEN_COMMAND_RECEIVER), que roda no ":player". Explícito = chega mesmo com o app em segundo plano (protetor de tela).
 * Lógica pura (JSON, validade): OuvirEstadoTest.
 */
object OuvirEstado {
    const val ACAO_MUDOU = "br.paulo.tvlauncher.OUVIR_MUDOU"
    const val ACAO_COMANDO = "br.paulo.tvlauncher.OUVIR_COMANDO"
    const val EXTRA_O = "o"
    /** Comandos aceitos por [comandar]. */
    const val ALTERNAR = "alternar"
    const val PAUSAR = "pausar"
    const val CONTINUAR = "continuar"
    /** Pausa de quem vai pedir [VOLTAR_SE_LIVRE] (o fim do timer): o som de quem pausou não conta como "outro app tocou". */
    const val PAUSAR_E_VOLTAR = "pausar_e_voltar"
    const val PARAR = "parar"
    /** Fecha um [PAUSAR_E_VOLTAR]: continua, ou para de vez se outro app ficou tocando enquanto isso. */
    const val VOLTAR_SE_LIVRE = "voltar_se_livre"
    const val AVANCAR = "avancar"   // podcast: +30 s
    const val VOLTAR = "voltar"     // podcast: -15 s
    val COMANDOS = setOf(ALTERNAR, PAUSAR, PAUSAR_E_VOLTAR, VOLTAR_SE_LIVRE, CONTINUAR, PARAR, AVANCAR, VOLTAR)

    /**
     * [tipo] "radio" (depois "podcast"); [id] da fonte; [titulo] = o nome da rádio; [detalhe] = a música que ela manda
     * (vazio se não manda); [tocando] = tocar pedido (true também enquanto conecta; false = pausado); [pid] do ":player" que gravou;
     * [desde] = SystemClock.elapsedRealtime() da última mudança (o relógio é do sistema, vale entre processos).
     * [ate] = quando o timer para dormir acaba (mesmo relógio; 0 = sem timer). O "Desligar a TV sem uso" lê isso para
     * não cortar no meio um som para dormir que já acaba sozinho (sons para dormir, 01/12/2026).
     */
    data class Estado(val tipo: String, val id: String, val titulo: String, val detalhe: String, val tocando: Boolean,
                      val pid: Int, val desde: Long, val ate: Long = 0L)

    // ---------------------------------------------------------------- puro

    /**
     * Pausada e com som no aparelho: é de outro app, para de vez? Não quando alguém vai devolver o som ([passageira]: o
     * Assistente; [vaiVoltar]: o timer, cujo toque é o som que se ouve), nem logo depois de pausar ([pausadoHaMs]: o
     * nosso próprio som ainda pode constar como ativo).
     */
    fun outroAppTocou(ativo: Boolean, pausado: Boolean, passageira: Boolean, vaiVoltar: Boolean, pausadoHaMs: Long,
                      temSom: Boolean): Boolean = ativo && pausado && !passageira && !vaiVoltar && pausadoHaMs >= 2_000 && temSom

    fun paraJson(e: Estado): String = JSONObject().put("tipo", e.tipo).put("id", e.id).put("titulo", e.titulo)
        .put("detalhe", e.detalhe).put("tocando", e.tocando).put("pid", e.pid).put("desde", e.desde).put("ate", e.ate).toString()

    /** Null para texto inválido, sem título ou sem pid (arquivo truncado, versão antiga). */
    fun deJson(t: String?): Estado? = runCatching {
        val o = JSONObject(t ?: return null)
        val titulo = o.optText("titulo").trim()
        val pid = o.optInt("pid", 0)
        if (titulo.isEmpty() || pid <= 0) null
        else Estado(o.optText("tipo", "radio"), o.optText("id"), titulo.takeSafe(120), o.optText("detalhe").trim().take(200),
            o.optBoolean("tocando"), pid, o.optLong("desde", 0L), o.optLong("ate", 0L))
    }.getOrNull()

    /**
     * O estado ainda vale? Só se o processo que gravou está vivo ([pidsVivos] = os processos do app agora). Pausado há
     * mais de [TocandoAgora.PAUSADA_MAX_MS] não vale (o serviço já terá parado; não mostra pílula de rádio esquecida).
     */
    fun valido(e: Estado?, pidsVivos: Set<Int>, agora: Long): Estado? = when {
        e == null || e.pid !in pidsVivos -> null
        e.desde > agora -> null   // gravado antes de reiniciar a TV (o relógio do boot recomeçou)
        !e.tocando && e.desde > 0 && ClockAge.of(e.desde, agora) > TocandoAgora.PAUSADA_MAX_MS -> null
        else -> e
    }

    // ---------------------------------------------------------------- Android

    private fun arquivo(ctx: Context) = File(PlayerArmazem.pasta(ctx), "tocando.json")

    /**
     * Escritas em ordem, fora de quem chama (caça 03/12/2026: o serviço gravava na thread da tela a cada troca de faixa,
     * pausa e parada). O aviso aos outros processos sai depois da escrita, na mesma fila.
     */
    private val fila = Fundo.Fila("ouvir-estado")
    private val naFila = AtomicInteger()
    /** O texto da última escrita ainda na fila: quem lê neste processo vê o que já foi pedido, não o disco atrasado. */
    @Volatile private var naFilaTexto: String? = null

    /** Grava (ou apaga, com null) e avisa os outros processos. Escrita atômica: quem lê nunca vê meio arquivo. */
    fun gravar(ctx: Context, e: Estado?) {
        val app = ctx.applicationContext ?: ctx
        val texto = e?.let { paraJson(it) }
        synchronized(naFila) { naFilaTexto = texto; naFila.incrementAndGet() }
        fila.rodar {
            try {
                val f = arquivo(app)
                runCatching {
                    if (texto == null) f.delete()
                    else { val tmp = File(f.parentFile, "tocando.json.tmp"); tmp.writeText(texto); tmp.renameTo(f) }
                }
            } finally { naFila.decrementAndGet() }
            runCatching { app.sendBroadcast(Intent(ACAO_MUDOU).setPackage(app.packageName)) }
        }
    }

    /** O que o nosso som está tocando agora, ou null. Qualquer processo; fora da thread da tela não é preciso (é leve). */
    fun ler(ctx: Context): Estado? {
        val pendente = synchronized(naFila) { if (naFila.get() > 0) Pair(true, naFilaTexto) else Pair(false, null) }
        val texto = if (pendente.first) pendente.second
            else runCatching { arquivo(ctx).takeIf { it.exists() }?.readText() }.getOrNull()
        val e = deJson(texto) ?: return null
        // Só o ":player" conta: depois de reiniciar a TV, outro processo nosso pode ter ganhado o mesmo número.
        val vivos = runCatching {
            ctx.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty()
                .filter { it.processName == ctx.packageName + ":player" }.map { it.pid }.toSet()
        }.getOrDefault(emptySet())
        return valido(e, vivos, SystemClock.elapsedRealtime())
    }

    /** Manda [o] (um de [COMANDOS]) ao som que está tocando. Sem nada tocando, o receptor ignora. */
    fun comandar(ctx: Context, o: String): Boolean {
        if (o !in COMANDOS) return false
        return runCatching {
            ctx.sendBroadcast(Intent().setClassName(ctx, TvScreens.className(TvScreens.LISTEN_COMMAND_RECEIVER)).setAction(ACAO_COMANDO).putExtra(EXTRA_O, o)); true
        }.getOrDefault(false)
    }
}
