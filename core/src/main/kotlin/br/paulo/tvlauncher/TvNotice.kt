package br.paulo.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.alarm.NaoPerturbe

/**
 * O aviso na tela da TV, visto de fora do app (refatoração G, 28/11/2026). Quem mostra de verdade é o AvisoTv, que mora
 * no :app (usa o serviço de acessibilidade, o tema e a Sofy); os módulos de área não enxergam o :app, então pedem por
 * aqui. O LauncherApp liga o [display] na partida do processo. Sem ele (testes JVM, processo sem o app): nada aparece
 * e o resultado é [Result.NO_ACCESSIBILITY], o mesmo de uma TV sem o serviço ligado.
 */
object TvNotice {
    /**
     * O que aconteceu com o aviso (espelha AvisoTv.Resultado). [word] é a palavra que sai do app (registro do painel,
     * resposta 409 do webhook do recado, resultado do adb): a de sempre, em português, para quem já lê essas respostas.
     */
    enum class Result(val word: String) {
        SHOWN("mostrado"), KEPT("guardado"), DROPPED("descartado"), NO_ACCESSIBILITY("sem_acessibilidade"),
        /** O Não perturbe (filme, madrugada, visita) segurou o aviso: sai num resumo quando o motivo acabar (checklist 261). */
        HELD("segurado"),
    }

    /** Quem desenha o aviso (o AvisoTv). */
    interface Display {
        fun show(
            ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
            image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo,
            seenId: String?,
        ): Result

        fun quick(ctx: Context, title: String, text: String, seconds: Int)
    }

    @Volatile var display: Display? = null

    /** Mesmos parâmetros e padrões de AvisoTv.mostrar. */
    fun show(
        ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
        image: Bitmap? = null, icon: Drawable? = null,
        history: Boolean = true, priority: NaoPerturbe.Tipo = NaoPerturbe.Tipo.COMUM, seenId: String? = null,
    ): Result = display?.show(ctx, title, text, seconds, sound, keepIfScreenOff, image, icon, history, priority, seenId)
        ?: Result.NO_ACCESSIBILITY

    /** Confirmação curta (AvisoTv.rapido). */
    fun quick(ctx: Context, title: String, text: String, seconds: Int = 5) { display?.quick(ctx, title, text, seconds) }
}
