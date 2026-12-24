package br.paulo.tvlauncher

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Preferências entre o processo principal e o `:player` (troca do MODE_MULTI_PROCESS, 27/11/2026).
 *
 * O defeito: Rádio, Podcasts, Gravações, Filmes, Séries e os players rodam no `:player`, que vive horas. Cada processo
 * guarda uma cópia do arquivo na memória e, ao salvar, regrava o arquivo INTEIRO com a cópia dele. O arquivo "player"
 * é gravado pelos dois (as Configurações gravam os ajustes; o `:player` grava atraso de legenda, tamanho da legenda,
 * legenda baixada...): o último a salvar apagava o que o outro tinha acabado de gravar. O MODE_MULTI_PROCESS (obsoleto
 * desde o Android 6, "não funciona de forma confiável") só relia o arquivo quando alguém pedia as preferências de novo.
 *
 * A troca: um dono só. No processo principal nada muda (é ele quem grava no disco). No `:player`, toda tela, serviço e
 * receptor pede as preferências por [wrap], que devolve um [RemotePrefs]: lê uma cópia que o [PrefsProvider] (no processo
 * principal) manda e manda para ele cada gravação. Quando o principal grava, o provider avisa e a cópia é jogada fora.
 * Arquivo grande (> [MAX_BYTES]) é cache, não ajuste: continua local no `:player` (não cabe numa chamada entre processos).
 */
object CrossProcessPrefs {
    /** Acima disso o arquivo é cache e fica local: a cópia viaja numa chamada entre processos (limite do Android ~1 MB). */
    const val MAX_BYTES = 256 * 1024L

    /**
     * Este processo é um dos que pedem as preferências ao dono: o `:player` e, desde 02/12/2026, o `:browser` (revisão:
     * o navegador gravava o contador do PIN e os sites liberados com a cópia dele, e o principal regravava por cima com a
     * sua, zerando o bloqueio do PIN e tirando favoritos do backup). O nome ficou o de antes para não mexer em quem usa.
     */
    val inPlayer: Boolean by lazy { remoteProcess(runCatching { android.app.Application.getProcessName() }.getOrNull()) }

    /** Puro, testado: os processos que não são donos das preferências. */
    fun remoteProcess(name: String?): Boolean = name != null && (name.endsWith(":player") || name.endsWith(":browser"))

    /** O arquivo de [bytes] é cache e fica no processo principal (o PrefsProvider responde KEY_BIG). Puro, testado. */
    fun tooBig(bytes: Long): Boolean = bytes > MAX_BYTES

    fun authority(ctx: Context) = "${ctx.packageName}.prefs"
    fun uri(ctx: Context, name: String): Uri = Uri.parse("content://${authority(ctx)}/${Uri.encode(name)}")

    private val remotos = ConcurrentHashMap<String, SharedPreferences>()

    /** As preferências [name] que este processo deve usar: no `:player`, as do dono; fora dele, [local]. */
    fun prefs(ctx: Context, name: String, local: () -> SharedPreferences, here: Boolean = inPlayer): SharedPreferences =
        if (!here) local() else remotos.getOrPut(name) { RemotePrefs(ctx.applicationContext ?: ctx, name, local) }

    /** Contexto cujo getSharedPreferences passa por [prefs]. Fora do `:player` devolve o próprio [base]. */
    fun wrap(base: Context, here: Boolean = inPlayer): Context = if (!here) base else Wrapped(base)

    /**
     * Antes de cada tela do `:player`: busca as cópias de novo (o processo principal pode ter reiniciado e perdido os
     * avisos). Em segundo plano, na fila das gravações ([RemotePrefs.refrescar]): antes jogava fora e a tela relia cada
     * arquivo na thread principal, esperando a fila (até 2 s) e a chamada ao dono (caça 03/12/2026).
     */
    fun refresh(here: Boolean = inPlayer) {
        if (!here) return
        for (p in remotos.values) (p as? RemotePrefs)?.refrescar()
    }

    /** Só para testes: esquece as instâncias remotas. */
    @androidx.annotation.VisibleForTesting
    fun resetForTest() = remotos.clear()

    /**
     * O contexto do processo por baixo do app (o ContextImpl do Application), para o arquivo local de [Wrapped].
     * Não o da tela: a cópia remota fica em [remotos] para sempre e segurava a 1ª tela que pediu cada arquivo (heap dump
     * do `:player` na Sala, 09/12/2026: SeriesActivity destruída presa por ContentObserver -> RemotePrefs -> local ->
     * Wrapped -> ContextImpl da tela, 1 Activity + 175 Views). Nem o Application em si: o getSharedPreferences dele
     * passa por [prefs] de novo, e o local tem que ser o arquivo deste processo.
     */
    private fun processContext(c: Context): Context {
        val app = c.applicationContext ?: return c
        return (app as? ContextWrapper)?.baseContext ?: app
    }

    private class Wrapped(base: Context) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val n = name ?: "null"
            val processo = processContext(baseContext)
            return prefs(processo, n, { processo.getSharedPreferences(name, mode) }, here = true)
        }
        override fun getApplicationContext(): Context = baseContext.applicationContext
    }

    // ---- o que vai e volta entre os processos (Bundle). Puro, testado.

    const val CALL_ALL = "all"
    const val CALL_EDIT = "edit"
    const val KEY_VALUES = "v"
    const val KEY_SETS = "s"
    const val KEY_BIG = "big"
    const val KEY_CLEAR = "clear"
    const val KEY_REMOVE = "rm"

    /** Mapa de preferências -> Bundle (conjuntos de texto vão à parte, como lista). */
    fun toBundle(map: Map<String, *>): Bundle {
        val v = Bundle(); val s = Bundle()
        for ((k, x) in map) when (x) {
            is Boolean -> v.putBoolean(k, x)
            is Int -> v.putInt(k, x)
            is Long -> v.putLong(k, x)
            is Float -> v.putFloat(k, x)
            is String -> v.putString(k, x)
            is Set<*> -> s.putStringArrayList(k, ArrayList(x.map { it.toString() }))
        }
        return Bundle().apply { putBundle(KEY_VALUES, v); putBundle(KEY_SETS, s) }
    }

    @Suppress("DEPRECATION")
    fun fromBundle(b: Bundle?): Map<String, Any> {
        val m = HashMap<String, Any>()
        val v = b?.getBundle(KEY_VALUES); val s = b?.getBundle(KEY_SETS)
        v?.keySet()?.forEach { k -> v.get(k)?.let { m[k] = it } }
        s?.keySet()?.forEach { k -> s.getStringArrayList(k)?.let { m[k] = HashSet(it) } }
        return m
    }

    /** Aplica num editor local o pedido de gravação que veio do `:player`. */
    fun applyEdit(e: SharedPreferences.Editor, b: Bundle): SharedPreferences.Editor {
        if (b.getBoolean(KEY_CLEAR)) e.clear()
        b.getStringArrayList(KEY_REMOVE)?.forEach { e.remove(it) }
        for ((k, x) in fromBundle(b)) when (x) {
            is Boolean -> e.putBoolean(k, x)
            is Int -> e.putInt(k, x)
            is Long -> e.putLong(k, x)
            is Float -> e.putFloat(k, x)
            is String -> e.putString(k, x)
            is Set<*> -> e.putStringSet(k, x.map { it.toString() }.toHashSet())
        }
        return e
    }
}

/**
 * SharedPreferences do `:player` que lê e grava pelo [PrefsProvider] do processo principal (ver [CrossProcessPrefs]).
 * Leitura: cópia em memória, buscada de novo só depois de um aviso de mudança. Gravação: a cópia muda na hora (quem
 * gravou lê o valor novo em seguida) e o pedido vai ao dono numa fila só (apply) ou na hora (commit).
 */
class RemotePrefs(private val ctx: Context, private val name: String, private val local: () -> SharedPreferences) :
    SharedPreferences {

    private val lock = Any()
    @Volatile private var cache: HashMap<String, Any>? = null
    @Volatile private var big: SharedPreferences? = null
    private val ouvintes = java.util.WeakHashMap<SharedPreferences.OnSharedPreferenceChangeListener, Boolean>()
    private val principal = Handler(Looper.getMainLooper())
    private val observador = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) = aoMudarNoDono()
    }

    init {
        runCatching { ctx.contentResolver.registerContentObserver(CrossProcessPrefs.uri(ctx, name), false, observador) }
    }

    /** Sobe a cada mudança da cópia feita aqui (gravação ou descarte): a busca de [refrescar] não cobre o que mudou no meio. */
    private var versao = 0

    fun invalidate() { synchronized(lock) { cache = null; versao++ } }

    /**
     * Busca a cópia de novo sem jogar fora a de agora: quem lê no meio tempo usa a cópia que os avisos do dono já mantêm
     * em dia, e o que mudou avisa os ouvintes quando a nova chega. Roda na [fila], então vem depois das gravações deste
     * processo que ainda estão a caminho. Sem cópia (ou arquivo grande), nada a fazer: a 1ª leitura busca, como sempre.
     */
    fun refrescar() {
        if (big != null || cache == null) return
        // Fora de [pendentes]: quem lê não precisa esperar esta busca (só as gravações), e a ordem já vem da fila.
        try { fila.execute { buscarDeNovo() } } catch (e: java.util.concurrent.RejectedExecutionException) { invalidate() }
    }

    private fun buscarDeNovo() {
        val v0 = synchronized(lock) { versao }
        val r = runCatching { chamar(CrossProcessPrefs.CALL_ALL, null) }.getOrNull()
        // Dono sem resposta ou arquivo que virou grande: joga fora, e a próxima leitura decide como sempre decidiu.
        if (r == null || r.getBoolean(CrossProcessPrefs.KEY_BIG)) { invalidate(); return }
        val novo = HashMap(CrossProcessPrefs.fromBundle(r))
        val antes = synchronized(lock) {
            // Gravou ou descartou aqui no meio: a cópia de agora já tem isso; o aviso do dono traz o resto depois.
            if (versao != v0) return
            cache.also { cache = novo }
        } ?: return
        val ls = synchronized(ouvintes) { ouvintes.keys.toList() }
        if (ls.isEmpty()) return
        val mudou = (antes.keys + novo.keys).filter { antes[it] != novo[it] }
        if (mudou.isNotEmpty()) principal.post { for (k in mudou) for (l in ls) l.onSharedPreferenceChanged(this, k) }
    }

    private fun chamar(metodo: String, extras: Bundle?): Bundle? =
        ctx.contentResolver.call(Uri.parse("content://${CrossProcessPrefs.authority(ctx)}"), metodo, name, extras)

    /** A cópia atual; busca no dono se foi jogada fora. Arquivo grande fica local ([big]). */
    private fun dados(): Map<String, Any> {
        big?.let { return it.all.filterValues { v -> v != null }.mapValues { it.value!! } }
        cache?.let { return it }
        synchronized(lock) {
            cache?.let { return it }
            esperarFila()   // uma gravação deste processo ainda a caminho: buscar antes dela leria o valor velho
            val tentativa = runCatching { chamar(CrossProcessPrefs.CALL_ALL, null) }
            val r = tentativa.getOrNull()
            if (r == null || r.getBoolean(CrossProcessPrefs.KEY_BIG)) {
                // Dono não respondeu ou é cache grande: usa o arquivo local (o comportamento de antes).
                // Rastro (29/11/2026, legenda e atraso perdidos depois das Configurações): diz quando a cópia local vale.
                if (r == null) android.util.Log.w(TAG, "$name: o dono não respondeu (${tentativa.exceptionOrNull()?.javaClass?.simpleName ?: "nulo"}); lendo o arquivo local")
                else android.util.Log.w(TAG, "$name: arquivo grande, fica local neste processo")
                val l = local(); if (r != null) big = l
                return l.all.filterValues { v -> v != null }.mapValues { it.value!! }
            }
            return HashMap(CrossProcessPrefs.fromBundle(r)).also { cache = it }
        }
    }

    private fun esperarFila() {
        if (pendentes.get() == 0 || Thread.currentThread().name == FILA) return
        runCatching { fila.submit { }.get(2, java.util.concurrent.TimeUnit.SECONDS) }
    }

    private fun aoMudarNoDono() {
        val antes = synchronized(lock) { cache.also { cache = null; versao++ } } ?: return
        val ls = synchronized(ouvintes) { ouvintes.keys.toList() }
        if (ls.isEmpty()) return
        val depois = dados()
        val mudou = (antes.keys + depois.keys).filter { antes[it] != depois[it] }
        if (mudou.isNotEmpty()) principal.post { for (k in mudou) for (l in ls) l.onSharedPreferenceChanged(this, k) }
    }

    override fun getAll(): MutableMap<String, *> = HashMap(dados())
    override fun getString(key: String?, defValue: String?): String? = dados()[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (dados()[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = dados()[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = dados()[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = dados()[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = dados()[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = dados().containsKey(key)

    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {
        big?.let { it.registerOnSharedPreferenceChangeListener(l); return }
        if (l != null) synchronized(ouvintes) { ouvintes[l] = true }
    }
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {
        big?.unregisterOnSharedPreferenceChangeListener(l)
        if (l != null) synchronized(ouvintes) { ouvintes.remove(l) }
    }

    override fun edit(): SharedPreferences.Editor {
        dados()   // decide se é grande antes de editar
        big?.let { return it.edit() }
        return Editor()
    }

    private inner class Editor : SharedPreferences.Editor {
        private val puts = HashMap<String, Any>()
        private val removes = LinkedHashSet<String>()
        private var clear = false

        override fun putString(key: String, value: String?) = apply { if (value == null) remove(key) else { puts[key] = value; removes.remove(key) } }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { if (values == null) remove(key) else { puts[key] = HashSet(values); removes.remove(key) } }
        override fun putInt(key: String, value: Int) = apply { puts[key] = value; removes.remove(key) }
        override fun putLong(key: String, value: Long) = apply { puts[key] = value; removes.remove(key) }
        override fun putFloat(key: String, value: Float) = apply { puts[key] = value; removes.remove(key) }
        override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value; removes.remove(key) }
        override fun remove(key: String) = apply { removes.add(key); puts.remove(key) }
        override fun clear() = apply { clear = true }

        /** Só os prefixos das chaves (antes do ":"), para o log: nunca os valores. */
        fun resumo(): String = (puts.keys + removes).map { it.substringBefore(':') }.distinct().take(8).joinToString(",")

        private fun pedido(): Bundle = CrossProcessPrefs.toBundle(puts).apply {
            putBoolean(CrossProcessPrefs.KEY_CLEAR, clear)
            putStringArrayList(CrossProcessPrefs.KEY_REMOVE, ArrayList(removes))
        }

        /**
         * A cópia local muda na hora, como no SharedPreferences do Android, e de uma vez só: monta um mapa novo e troca.
         * Quem lê ([dados]) usa o mapa sem trava; mexer nele no lugar deixava outra thread ver o meio da gravação (a
         * chave que ainda vai voltar depois do clear, o HashMap crescendo) e receber o padrão, ou getAll() quebrar.
         */
        private fun aplicarNaCopia(): List<String> {
            val mudou = ArrayList<String>()
            synchronized(lock) {
                versao++
                val c = HashMap(cache ?: return@synchronized)
                if (clear) { mudou += c.keys; c.clear() }
                for (k in removes) if (c.remove(k) != null) mudou += k
                for ((k, v) in puts) if (c.put(k, v) != v) mudou += k
                cache = c
            }
            val ls = synchronized(ouvintes) { ouvintes.keys.toList() }
            if (ls.isNotEmpty() && mudou.isNotEmpty()) principal.post { for (k in mudou.distinct()) for (l in ls) l.onSharedPreferenceChanged(this@RemotePrefs, k) }
            return mudou
        }

        override fun commit(): Boolean {
            aplicarNaCopia()
            esperarFila()   // na ordem: os apply() de antes chegam primeiro
            val r = runCatching { chamar(CrossProcessPrefs.CALL_EDIT, pedido()) }.getOrNull()
            if (r == null) { invalidate(); android.util.Log.w(TAG, "$name: gravação não chegou ao dono (${resumo()})") }
            return r?.getBoolean("ok") == true
        }

        override fun apply() {
            aplicarNaCopia()
            val b = pedido()
            pendentes.incrementAndGet()
            fila.execute {
                try { if (runCatching { chamar(CrossProcessPrefs.CALL_EDIT, b) }.getOrNull() == null) { invalidate(); android.util.Log.w(TAG, "$name: gravação não chegou ao dono") } }
                finally { pendentes.decrementAndGet() }
            }
        }
    }

    companion object {
        /** Uma fila só para as gravações em segundo plano: chegam ao dono na ordem em que foram feitas. */
        private const val FILA = "prefs-remotas"
        private const val TAG = "TvLauncher.Prefs"
        private val fila = Executors.newSingleThreadExecutor { r -> Thread(r, FILA).apply { isDaemon = true } }
        private val pendentes = java.util.concurrent.atomic.AtomicInteger()
    }
}
