package br.paulo.tvlauncher.telas

import android.animation.ObjectAnimator
import android.animation.ValueAnimator

/**
 * Vigia de animação sem fim nos testes de tela (caça 02/12/2026). O Robolectric pausado gira o quadro na hora a cada
 * pedido; uma animação que nunca acaba prende o teste para sempre (o #975 travou 21 min duas vezes em
 * [ConfigAbaPedidaTest], e a pilha só mostrava o AnimationHandler, sem dizer qual animação). Ligado na thread
 * principal do teste, depois de [segundos] imprime as animações vivas: classe, duração, repetição e o alvo.
 */
object AnimacaoPresa {
    fun vigiar(nome: String, segundos: Long = 40): Thread {
        val handler = runCatching {
            Class.forName("android.animation.AnimationHandler").getMethod("getInstance").invoke(null)
        }.getOrNull()
        return Thread {
            try { Thread.sleep(segundos * 1000) } catch (_: InterruptedException) { return@Thread }
            val lista = runCatching {
                val f = handler!!.javaClass.getDeclaredField("mAnimationCallbacks").apply { isAccessible = true }
                ArrayList(f.get(handler) as List<*>)
            }.getOrElse { listOf("(não li: $it)") }
            val texto = StringBuilder("ANIMACAO PRESA em $nome após ${segundos}s: ${lista.size} viva(s)\n")
            for (a in lista) texto.append("  ").append(descrever(a)).append('\n')
            System.err.println(texto)
            runCatching { java.io.File("build/animacao-presa.txt").appendText(texto.toString()) }
        }.apply { isDaemon = true; start() }
    }

    /** Campos simples (números, booleanos) de [o] e das classes-mãe: o estado interno da animação presa. */
    private fun campos(o: Any): String {
        val r = StringBuilder()
        var c: Class<*>? = o.javaClass
        while (c != null && c != Any::class.java) {
            for (f in c.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                if (!(f.type.isPrimitive || f.type == String::class.java)) continue
                runCatching { f.isAccessible = true; r.append(f.name).append('=').append(f.get(o)).append(' ') }
            }
            c = c.superclass
        }
        return r.toString()
    }

    private fun descrever(a: Any?): String {
        if (a is android.animation.AnimatorSet) {
            val filhos = a.childAnimations.joinToString("\n    ") { "filho " + descrever(it) + " | " + campos(it) }
            return "AnimatorSet dur=${a.duration} atraso=${a.startDelay} rodando=${a.isRunning} | ${campos(a)} relogio=${android.os.SystemClock.uptimeMillis()}\n    $filhos"
        }
        if (a !is ValueAnimator) return a?.javaClass?.name ?: "null"
        val alvo = (a as? ObjectAnimator)?.target?.let { "${it.javaClass.name}@${System.identityHashCode(it)}" }
        val ouvintes = runCatching {
            val f = ValueAnimator::class.java.getDeclaredField("mUpdateListeners").apply { isAccessible = true }
            (f.get(a) as? List<*>)?.joinToString { it?.javaClass?.name ?: "null" }
        }.getOrNull()
        return "${a.javaClass.name} dur=${a.duration} repete=${a.repeatCount} alvo=$alvo ouvintes=[$ouvintes] $a"
    }
}
