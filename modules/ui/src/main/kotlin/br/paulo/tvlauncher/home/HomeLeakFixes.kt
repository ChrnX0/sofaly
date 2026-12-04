package br.paulo.tvlauncher.home

import android.app.Activity
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView

/**
 * Correções candidatas para a HOME recriada que fica presa na memória (04/12/2026), cada uma atrás de uma chave para o
 * retrato da Sala confirmar qual resolve. No Robolectric a HOME velha já solta (HomeRecriadaSoltaTest): quem a segura na TV
 * é algo que só existe no Android de verdade (serviço do sistema, outro processo com um binder nosso, thread do player).
 *
 * Como medir na Sala (uma chave por vez):
 *  1. `EXTRAS --es o home_leak --es ligar media_session` (as outras listas vazias = todas desligadas);
 *  2. trocar o tema ou recriar a HOME umas 5 vezes;
 *  3. `EXTRAS --es o vazamentos` (LeakWatch): "nenhuma tela fechada presa" = a chave resolveu; ou `retrato` para o caminho.
 * Fica só na memória do processo (um REINICIAR desliga tudo). A que resolver vira o padrão e a chave sai.
 *
 * - media_session: a pílula "Tocando agora" (TocandoAgoraTv.Vigia) se registra no MediaSessionManager, nos MediaController
 *   dos outros apps e num receiver usando a própria Activity como Context; o sistema e os apps que tocam guardam um binder
 *   nosso até o coletor DELES rodar. Com a chave: Context da aplicação e o aviso solto no onDestroy (o binder que sobrar
 *   segura só um objeto vazio). No Robolectric o caminho nem roda (sem acesso às sessões).
 * - video: o fundo em vídeo (VideoLayer) cria o ExoPlayer com a Activity e o release() espera no máximo 0,5 s pela thread
 *   do player; decodificador lento na TV = thread viva depois. Com a chave: Context da aplicação, superfície e ouvintes
 *   tirados antes do release.
 * - imagens: não acha o culpado, diminui o estrago: no onDestroy a HOME solta as imagens das views (fundo, capas, ícones).
 *   Se alguém ainda segurar a Activity, fica presa uma árvore de views vazia em vez de dezenas de MB de bitmaps.
 *   Desde a varredura das telas grandes (04/12/2026) vale para TODA tela do launcher ([aoDestruir]): Configurações, Rádio,
 *   Podcasts, Filmes, Séries, Previsão, Busca, Alarmes, Jogos... (as Configurações também aparecem presas na Sala).
 * - tts: a Previsão (boletim falado, "Bom dia") e a Tela fácil (nome falado) criam o TextToSpeech com a própria Activity.
 *   O TextToSpeech liga um serviço de outro processo (o motor de voz) com esse Context, e a conexão e o aviso de "pronto"
 *   ficam com o motor até o coletor dele rodar. Com a chave: Context da aplicação.
 *
 * Varredura das Configurações (04/12/2026): no Robolectric, depois de passar pelas 9 abas e fechar, a tela solta
 * (ConfigAbasSoltaTest). Pelo código, nenhum registro no sistema usa a Activity (receivers, bindService e o Tocando agora
 * usam o Context da aplicação); o que pode segurar na TV é trabalho em fundo das abas ainda rodando (rede, PBKDF2,
 * medir o armazenamento), que solta quando termina. Por isso nelas só a chave "imagens".
 */
object HomeLeakFixes {
    val CHAVES = listOf("media_session", "video", "imagens", "tts")

    @Volatile var ligadas: Set<String> = emptySet()
        private set

    fun ligada(chave: String) = chave in ligadas

    /** Nomes conhecidos da lista do adb (separados por vírgula); o resto fica de fora. Puro (HomeLeakFixesTest). */
    fun ler(lista: String?): Set<String> =
        lista.orEmpty().split(',').map { it.trim().lowercase() }.filter { it in CHAVES }.toSet()

    fun comando(ligar: String?): String {
        ligadas = ler(ligar)
        return "ligadas=${ligadas.joinToString(",").ifEmpty { "nenhuma" }}; chaves: ${CHAVES.joinToString(",")} " +
            "(recrie a HOME algumas vezes, ou abra e feche a tela, e confira com EXTRAS --es o vazamentos)"
    }

    /** O Context para o TextToSpeech de uma tela: o da aplicação com a chave "tts", senão a própria tela (o jeito antigo). */
    fun contextoDaVoz(tela: Activity): android.content.Context = if (ligada("tts")) tela.applicationContext else tela

    /**
     * Toda tela que fecha passa por aqui (LauncherApp, ao lado do LeakWatch): com a chave "imagens" ela solta as imagens da
     * sua árvore (também na recriada pelo tema: a nova monta views novas). Devolve quantas views soltou (0 sem a chave).
     */
    fun aoDestruir(a: Activity): Int {
        if (!ligada("imagens")) return 0
        return runCatching { a.window?.peekDecorView()?.let { soltarImagens(it) } ?: 0 }.getOrDefault(0)
    }

    /**
     * Chave "imagens": tira os bitmaps das views da árvore (ImageView e fundos de bitmap). Não recicla nada: o bitmap pode
     * estar no ImageCache e numa HOME nova; só corta a referência desta árvore morta. Devolve quantas views soltou.
     */
    fun soltarImagens(raiz: View): Int {
        var n = 0
        fun percorrer(v: View) {
            if (v is ImageView && v.drawable != null) { v.setImageDrawable(null); n++ }
            if (v.background is BitmapDrawable) { v.background = null; n++ }
            if (v is ViewGroup) for (i in 0 until v.childCount) percorrer(v.getChildAt(i))
        }
        percorrer(raiz)
        return n
    }
}
