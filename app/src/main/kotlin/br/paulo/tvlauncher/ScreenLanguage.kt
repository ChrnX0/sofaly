package br.paulo.tvlauncher

import android.app.Activity
import java.util.WeakHashMap

/**
 * Idioma trocado com a tela aberta (caça de 04/12/2026). 16 telas declaram `locale` em configChanges no manifesto
 * (para o controle que reconecta ou a HDMI não recriarem a tela no meio do uso), e o Android então NÃO as remonta
 * quando a TV muda de idioma. A HOME e a Previsão já se refazem sozinhas; as outras (Filmes, Séries, Rádio, Jogos,
 * Navegador...) voltavam com os textos no idioma antigo até serem fechadas.
 * Aqui: o idioma em que cada tela foi montada fica guardado; ao voltar para a frente num idioma diferente, ela é
 * recriada. Os players ficam de fora: recriar no meio do vídeo ou do podcast corta o que está tocando.
 */
object ScreenLanguage {
    /** Telas que cuidam disso sozinhas, ou que não podem ser recriadas no meio do que tocam. */
    val FORA = setOf("MainActivity", "PrevisaoActivity", "PlayerActivity", "PodcastPlayerActivity")

    private val montadas = WeakHashMap<Activity, String>()

    fun idioma(a: Activity): String = a.resources.configuration.locales[0].toLanguageTag()

    /** Pura: a tela [nome], montada em [montado], precisa ser refeita agora que o idioma é [agora]? */
    fun precisaRefazer(nome: String, montado: String?, agora: String): Boolean =
        nome !in FORA && montado != null && montado != agora

    fun aoCriar(a: Activity) { synchronized(montadas) { montadas[a] = idioma(a) } }

    fun aoVoltar(a: Activity) {
        val antes = synchronized(montadas) { montadas[a] }
        if (!precisaRefazer(a.javaClass.simpleName, antes, idioma(a)) || a.isFinishing) return
        synchronized(montadas) { montadas.remove(a) }
        android.util.Log.i("TvLauncher.Idioma", "${a.javaClass.simpleName}: idioma $antes -> ${idioma(a)}, refazendo")
        a.recreateOnce()   // uma vez só, nunca numa tela fechando (SafeRecreate.kt)
    }
}
