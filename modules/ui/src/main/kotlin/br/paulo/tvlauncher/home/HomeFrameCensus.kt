package br.paulo.tvlauncher.home

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Quem faz a HOME parada desenhar (10/12/2026). Na Sala, com a HOME parada e o foco em Assistir, saem ~10 quadros por
 * segundo, e nenhuma das reduções (nem capa_sem_zoom) muda isso. O código tem dezenas de lugares que pedem quadro
 * (texto que anda, ilha, relógio, fundo...), e ler o código não diz qual está ativo na TV.
 *
 * `EXTRAS --es o home_quadros [--ei seg 5]` liga a contagem por [seg] segundos (1 a 30). Antes de cada quadro da HOME,
 * percorre as views e anota em cada uma:
 * - sujo: a view mudou o desenho (invalidate; texto, imagem, scroll). Conta só a mais funda de cada ramo, porque o
 *   Android marca os pais também;
 * - prop: mudou uma propriedade da camada (alpha, translação, escala, rotação), que pede quadro sem marcar sujo;
 * - layout: pediu layout (requestLayout).
 * `EXTRAS --es o home_quadros_ver` dá o resultado: quadros no período e as views que mais apareceram, com classe, pai,
 * posição e o começo do texto. Quadro sem nenhuma view marcada conta como "sem_dono" (pedido por um Choreographer
 * sem mudar nada, ou pela RenderThread).
 *
 * Só lê; não pede quadro nem muda nada. Fora do período o custo é uma comparação de tempo por quadro.
 */
object HomeFrameCensus {
    private const val PADRAO_S = 5
    private const val MAX_S = 30
    private const val TOPO = 15

    @Volatile private var ate = 0L          // elapsedRealtime em que o período acaba (0 = nunca ligado)
    private var quadros = 0
    private var semDono = 0
    private var resultado: String? = null
    private val contas = java.util.WeakHashMap<View, IntArray>()     // [sujo, prop, layout]
    private val antes = java.util.WeakHashMap<View, FloatArray>()
    private val mudou = java.util.WeakHashMap<View, MutableSet<String>>()

    /** O período em segundos pedido pelo adb, dentro de 1..[MAX_S]. Puro (HomeDrawDebugTest). */
    fun segundos(pedido: Int?): Int = (pedido ?: PADRAO_S).coerceIn(1, MAX_S)

    /** Liga a contagem. Roda na thread da tela, para não disputar os mapas com [quadro]. */
    fun comecar(pedido: Int?): String {
        val s = segundos(pedido)
        naTela {
            contas.clear(); antes.clear(); mudou.clear(); quadros = 0; semDono = 0; resultado = null
            ate = SystemClock.elapsedRealtime() + s * 1000L
        }
        return "home_quadros: contando por $s s; depois peça EXTRAS --es o home_quadros_ver (não mexa no controle)"
    }

    fun ver(): String {
        var r = "home_quadros: a thread da tela não respondeu em 2 s"
        naTela(espera = true) {
            r = when {
                ate == 0L -> "home_quadros: nunca ligado (EXTRAS --es o home_quadros --ei seg 5)"
                SystemClock.elapsedRealtime() < ate -> "home_quadros: ainda contando (${(ate - SystemClock.elapsedRealtime()) / 1000 + 1} s)"
                else -> resultado ?: fechar().also { resultado = it }
            }
        }
        return r
    }

    /** Antes de cada quadro da HOME (o preDraw que já chama o [HomeDrawDebug.aplicar]). */
    fun quadro(raiz: View) {
        if (ate == 0L || SystemClock.elapsedRealtime() >= ate) return
        quadros++
        var achou = false
        fun conta(v: View, i: Int) { contas.getOrPut(v) { IntArray(3) }[i]++; achou = true }
        // Devolve se algo no ramo está sujo, para marcar só a view mais funda.
        fun percorrer(v: View): Boolean {
            // Só o que está na tela (10/12/2026). Uma view GONE/INVISIBLE nunca é medida nem desenhada, então o pedido de
            // layout e o "sujo" que ela tinha ao sair de cena ficam marcados para sempre: eram contados em TODO quadro
            // (Sala, v494184: layout=86 em 86 quadros nos nomes dos apps escondidos pelo descanso) e escondiam o dono real.
            if (v.visibility != View.VISIBLE) return false
            var filhoSujo = false
            if (v is ViewGroup) for (k in 0 until v.childCount) if (percorrer(v.getChildAt(k))) filhoSujo = true
            if (v.isDirty && !filhoSujo) conta(v, 0)
            val p = props(v)
            val a = antes[v]
            if (a == null) antes[v] = p
            else if (!a.contentEquals(p)) {
                conta(v, 1)
                mudou.getOrPut(v) { mutableSetOf() }.addAll(NOMES.filterIndexed { k, _ -> a[k] != p[k] })
                antes[v] = p
            }
            if (v.isLayoutRequested && (v !is ViewGroup || (0 until v.childCount).none { v.getChildAt(it).isLayoutRequested })) conta(v, 2)
            return v.isDirty || filhoSujo
        }
        percorrer(raiz)
        if (!achou) semDono++
    }

    private val NOMES = listOf("alpha", "x", "y", "escala_x", "escala_y", "rotacao", "scroll_x", "scroll_y", "visib")
    private fun props(v: View) = floatArrayOf(v.alpha, v.translationX, v.translationY, v.scaleX, v.scaleY, v.rotation,
        v.scrollX.toFloat(), v.scrollY.toFloat(), v.visibility.toFloat())

    private fun fechar(): String {
        val xy = IntArray(2)
        val linhas = contas.entries.filter { it.key.isAttachedToWindow }
            .sortedByDescending { it.value.sum() }.take(TOPO).map { (v, c) ->
                v.getLocationOnScreen(xy)
                val pai = (v.parent as? View)?.javaClass?.simpleName ?: "-"
                val id = runCatching { if (v.id != View.NO_ID) "#" + v.resources.getResourceEntryName(v.id) else "" }.getOrDefault("")
                val txt = (v as? TextView)?.text?.toString()?.take(16)?.replace('\n', ' ')?.let { " \"$it\"" } ?: ""
                val props = mudou[v]?.joinToString(",")?.let { " ($it)" } ?: ""
                "sujo=${c[0]} prop=${c[1]}$props layout=${c[2]} ${v.javaClass.simpleName}$id<$pai ${xy[0]},${xy[1]} ${v.width}x${v.height}$txt"
            }
        contas.clear(); antes.clear(); mudou.clear()
        return "home_quadros: $quadros quadros, sem_dono=$semDono\n" + linhas.joinToString("\n")
    }

    private fun naTela(espera: Boolean = false, f: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) { f(); return }
        val pronto = java.util.concurrent.CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { try { f() } finally { pronto.countDown() } }
        if (espera) pronto.await(2, java.util.concurrent.TimeUnit.SECONDS)
    }
}
