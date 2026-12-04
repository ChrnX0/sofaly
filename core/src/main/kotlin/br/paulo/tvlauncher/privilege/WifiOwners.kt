package br.paulo.tvlauncher.privilege

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.TvShell

/**
 * Quem é "dono" de cada rede Wi-Fi salva, e a trava que vem disso (01/12/2026, estudo do cleanyourtv, ideia C).
 *
 * Porquê: o Android apaga as redes salvas de um app quando esse app é desativado. Se a rede da casa pertence a ele, a TV
 * sai da internet, e com ela vão o nosso shell, o painel e o acesso de fora: não tem volta sem alguém na sala. Visto pela
 * comunidade (cleanyourtv, listas do Chromecast HD/4K e da Sony Bravia 9 II) e conferido na Sala em 01/12/2026: a rede da
 * casa tem `cname=com.google.android.tungsten.setupwraith` (a rede foi criada pelo assistente da 1ª configuração).
 * Para quê: congelar/ocultar nunca derruba o Wi-Fi da casa, seja qual for o app (o setupwraith já está no NUNCA, mas
 * outros apps de fabricante também criam redes).
 * Como: lê `dumpsys wifi` (campo `cname=` de cada rede configurada) pelo shell próprio e recusa congelar quem aparece lá.
 * Liga com: Congelar.kt e PrivilegioDO.ocultar (os dois caminhos de congelar), Debloat e o catálogo de limpeza.
 *
 * Não verificado: se o setApplicationHidden do Device Owner também apaga as redes (o relato da comunidade é sobre
 * `pm disable-user`). A trava vale para os dois, do lado seguro.
 */
object WifiOwners {
    /** O comando do shell: só as linhas que interessam, para não trafegar as ~10 mil linhas do dumpsys inteiro. */
    const val COMANDO = "dumpsys wifi | grep -o 'cname=[^ ]*'"

    private val CNAME = Regex("""cname=([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)""")

    /**
     * Os pacotes donos de alguma rede salva. "android.uid.system:1000" (rede criada pelas Configurações) não é pacote
     * e fica fora: o sistema não é congelável. Saída vazia ou estranha = conjunto vazio.
     */
    fun parse(saida: String?): Set<String> =
        if (saida.isNullOrBlank()) emptySet()
        else CNAME.findAll(saida).map { it.groupValues[1] }.filterNot { it.startsWith("android.uid.") }.toSet()

    /**
     * Pode congelar [pacote]? [donos] = null quando não deu para ler (sem shell): aí vale o que era antes (pode), porque
     * travar tudo sem shell tiraria a limpeza de quem não tem esse risco. Com leitura, quem é dono de rede não pode.
     */
    fun podeCongelar(pacote: String, donos: Set<String>?): Boolean = pacote !in SEMPRE && (donos == null || pacote !in donos)

    /**
     * Donos da rede da casa em quase toda TV Google (o assistente da 1ª configuração cria a rede), travados mesmo sem
     * nenhuma leitura: numa TV com Device Owner e sem shell, [conhecidos] fica null para sempre e a trava sumia
     * (revisão do #773, 01/12/2026).
     */
    val SEMPRE = setOf("com.google.android.tungsten.setupwraith", "com.google.android.apps.tv.setupwraith")

    /** Tudo o que se sabe proteger agora, sem shell: [SEMPRE] + o último conjunto lido. Para quem só filtra (FiltroDpm). */
    fun protegidos(ctx: Context): Set<String> = SEMPRE + conhecidos(ctx).orEmpty()

    /**
     * O conjunto novo a partir da saída do shell. null = leitura que não vale: saída vazia (dumpsys wifi falha no boot e
     * depois de OTA com "Can't find service: wifi") ou cortada pelo tempo do shell ("[saída cortada..."). Uma leitura boa
     * nunca encolhe o que já se sabia ([antigos] entra na união): rede apagada deixa o app travado à toa (lado seguro),
     * leitura parcial nunca libera o dono da rede da casa (revisão do #773).
     */
    fun leitura(saida: String?, antigos: Set<String>?): Set<String>? {
        if (saida.isNullOrBlank() || saida.trimStart().startsWith("[saída cortada")) return null
        return parse(saida) + antigos.orEmpty()
    }

    /**
     * Pausa depois da mudança número [feitas] (contando de 1) numa leva de congelamentos: o Android grava o estado em
     * package-restrictions.xml um pouco depois, e um reinício logo em seguida perde o que acabou de mudar (relato do
     * cleanyourtv: 19 de 21 voltaram). Lotes de [LOTE] com [PAUSA_MS] entre eles passaram sem perda.
     */
    fun pausaApos(feitas: Int, total: Int): Long = if (feitas > 0 && feitas < total && feitas % LOTE == 0) PAUSA_MS else 0L

    /**
     * Os donos de rede nesta TV, pelo shell próprio (TvShell). Guarda por 1 min: uma leva de congelamentos não roda o
     * dumpsys a cada app. Sem resposta do shell, vale o último conjunto lido (guardado também no disco, porque os donos
     * quase nunca mudam) e o shell só é tentado de novo depois de [ESPERA_FALHA_MS]: com o shell fora, cada chamada
     * esperaria de 15 a 40 s (revisão do #766). null = nunca leu nesta TV e o shell não respondeu. BLOQUEIA até ~20 s.
     */
    @Synchronized fun donos(ctx: Context): Set<String>? {
        val agora = System.currentTimeMillis()
        lido?.let { (quando, d) -> if (ClockAge.of(quando, agora) < CACHE_MS) return d }
        if (ClockAge.of(falhouEm, agora) < ESPERA_FALHA_MS) return conhecidos(ctx)
        val antigos = conhecidos(ctx)
        val novo = leitura(TvShell.run(ctx, COMANDO), antigos)
        if (novo == null) { falhouEm = agora; return antigos }
        return novo.also { d ->
            lido = agora to d
            runCatching { prefs(ctx).edit().putStringSet(CHAVE, d).apply() }
        }
    }

    /** O último conjunto lido (memória ou disco), sem chamar o shell. null = nunca leu nesta TV. */
    fun conhecidos(ctx: Context): Set<String>? =
        lido?.second ?: runCatching { prefs(ctx).getStringSet(CHAVE, null)?.toSet() }.getOrNull()

    /**
     * A trava pronta para Congelar/PrivilegioDO: false (e um log) se [pacote] é dono de rede Wi-Fi salva. [consultarShell]
     * = false quando o shell nem é esperado nesta TV (nunca pareou): vale só o que já se sabe, sem acordar a depuração.
     */
    fun liberado(ctx: Context, pacote: String, consultarShell: Boolean = true): Boolean {
        val d = if (consultarShell) runCatching { donos(ctx) }.getOrNull() else conhecidos(ctx)
        return podeCongelar(pacote, d).also {
            if (!it) Log.w("TvLauncher.WifiOwners", "recusado: $pacote é dono de uma rede Wi-Fi salva (congelar apagaria a rede)")
        }
    }

    /** Este pacote é dono de rede, pelo que já se sabe (para dizer o motivo de uma recusa). */
    fun donoConhecido(ctx: Context, pacote: String): Boolean = pacote in SEMPRE || conhecidos(ctx)?.contains(pacote) == true

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("wifi_owners", Context.MODE_PRIVATE)
    private const val CHAVE = "donos"
    @Volatile private var lido: Pair<Long, Set<String>>? = null
    @Volatile private var falhouEm = 0L
    private const val CACHE_MS = 60_000L
    private const val ESPERA_FALHA_MS = 30_000L

    const val LOTE = 4
    const val PAUSA_MS = 20_000L
}
