package br.paulo.tvlauncher.input

import android.app.Activity
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Ideia 48 (14/11/2026): com a chave LER_FOCO ligada, toda tela do launcher fala o que ganhou o foco. Um ponto só,
 * sem tocar em cada tela: o `LauncherApp` chama [aoRetomar] em cada Activity, que ganha um ouvinte global de foco.
 *
 * Antes só o modo simples falava o card em foco; ele continua com a voz dele (a tela dele fica de fora daqui, para
 * não falar duas vezes). Fala depois de [ESPERA_MS] parado no item: descer uma lista rápido não vira uma enxurrada.
 * O motor de voz (o do Google, já na TV) só liga com a chave ligada e é solto quando ela desliga.
 */
object VozFoco {
    private const val ESPERA_MS = 350L
    // Vazamento corrigido (20/11/2026): antes era um WeakHashMap<tela, ouvinte>, mas o ouvinte (o valor) segura a
    // própria tela (a chave), e aí o mapa nunca soltava nenhuma: cada tela aberta com a leitura ligada ficava presa na
    // memória para sempre. Agora o ouvinte mora na própria tela (uma etiqueta da view) e aqui só fica uma referência
    // fraca, que não impede o Android de jogar a tela fechada fora.
    private val telas = ArrayList<WeakReference<View>>()
    private var voz: TextToSpeech? = null
    private var pronta = false
    // Fraca também: a fala pendente segura a tela (e a Activity) até rodar.
    private var pendente: WeakReference<Runnable>? = null

    // A tela da frente, para a chave fazer efeito na hora (item 266 da Revisão, 04/12/2026): o ouvinte só era posto ao
    // voltar a uma tela, então ligar a leitura nas Configurações deixava a própria tela muda até sair e voltar.
    private var atual: WeakReference<Activity>? = null
    // Forte de propósito: o SharedPreferences guarda os ouvintes num mapa fraco e soltaria este. Só o contexto do app.
    private var ouvinteChave: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var ouvinteApp: WeakReference<android.content.Context>? = null   // um app por processo; nos testes, um por teste
    // Frase pedida antes de o motor de voz ficar pronto (a 1ª, logo depois de ligar a chave): fala assim que ele abre.
    private var naFila: String? = null

    fun aoRetomar(a: Activity) {
        if (TvScreens.isScreen(a, TvScreens.SIMPLE_MODE)) return
        atual = WeakReference(a)
        vigiarChave(a.applicationContext)
        val ligado = Extras.ligado(a, Extras.Chave.LER_FOCO)
        if (!ligado) { soltar(); return }
        val raiz = a.window?.decorView ?: return
        if (raiz.getTag(R.id.voice_focus_listener) != null) return
        // Com o contexto do app, não a Activity: recreate() preserva a janela (e esta etiqueta), e o ouvinte com a 1ª
        // Activity dentro a segurava para sempre (retrato da Sala, 04/12/2026, WindowListeners).
        val app = a.applicationContext
        val ouvinte = ViewTreeObserver.OnGlobalFocusChangeListener { _, novo ->
            if (novo == null || !Extras.ligado(app, Extras.Chave.LER_FOCO)) return@OnGlobalFocusChangeListener
            pendente?.get()?.let { raiz.removeCallbacks(it) }
            val r = Runnable { if (novo.isFocused) falar(textoDe(novo)) }
            pendente = WeakReference(r)
            raiz.postDelayed(r, ESPERA_MS)
        }
        raiz.viewTreeObserver.addOnGlobalFocusChangeListener(ouvinte)
        raiz.setTag(R.id.voice_focus_listener, ouvinte)
        telas.removeAll { it.get() == null }
        telas += WeakReference(raiz)
        ligar(a)
    }

    /** Liga ou desliga na tela da frente quando a chave muda, e já diz o item em foco (a própria linha da chave). */
    private fun vigiarChave(app: android.content.Context) {
        if (ouvinteChave != null && ouvinteApp?.get() === app) return
        val o = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k != Extras.Chave.LER_FOCO.name) return@OnSharedPreferenceChangeListener
            val a = atual?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
            if (!Extras.ligado(app, Extras.Chave.LER_FOCO)) { soltar(); return@OnSharedPreferenceChangeListener }
            if (a == null) return@OnSharedPreferenceChangeListener
            aoRetomar(a)
            a.window?.decorView?.findFocus()?.let { falar(textoDe(it)) }
        }
        ouvinteChave = o; ouvinteApp = WeakReference(app)
        Extras.ouvir(app, o)
    }

    /**
     * A view que muda o que diz SEM mudar o foco (a cruz da home: o foco fica nela e só o item muda por dentro) chama
     * isto a cada troca. O ouvinte global não ouve essas trocas, e com LER_FOCO ligado a home ficava muda (Brainstorm
     * 26/11, item 5). Mesma espera de [ESPERA_MS]: andar rápido pela cruz não vira enxurrada.
     */
    fun anunciar(v: View) {
        if (!v.isFocused || !Extras.ligado(v.context, Extras.Chave.LER_FOCO)) return
        val raiz = v.rootView ?: return
        pendente?.get()?.let { raiz.removeCallbacks(it) }
        val r = Runnable { if (v.isFocused) falar(textoDe(v)) }
        pendente = WeakReference(r)
        raiz.postDelayed(r, ESPERA_MS)
    }

    /** O que a view em foco diz: a descrição dela, ou os textos visíveis dentro dela (nome, detalhe, valor). */
    fun textoDe(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return FalaFoco.frase(listOf(it)) }
        val partes = ArrayList<CharSequence?>()
        fun juntar(x: View, fundo: Int) {
            if (x.visibility != View.VISIBLE || fundo > 4) return
            when {
                x is TextView -> partes += x.text
                x.contentDescription != null && x !== v -> partes += x.contentDescription
                x is ViewGroup -> for (i in 0 until x.childCount) juntar(x.getChildAt(i), fundo + 1)
            }
        }
        juntar(v, 0)
        return FalaFoco.frase(partes)
    }

    private fun ligar(a: Activity) {
        if (voz != null) return
        val app = a.applicationContext
        voz = TextToSpeech(app) { s ->
            if (s != TextToSpeech.SUCCESS) return@TextToSpeech
            // Voz de acessibilidade (como a do TalkBack), não música: com o padrão (STREAM_MUSIC) a leitura do foco
            // contava como "outro app tocou" para o OuvirServico, que parava de vez a rádio ou o podcast pausado (r27 listen-3).
            runCatching { voz?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()) }
            val r = voz?.setLanguage(Locale.getDefault()) ?: TextToSpeech.LANG_NOT_SUPPORTED
            pronta = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            naFila?.let { naFila = null; falar(it) }
        }
    }

    private fun falar(frase: String) {
        if (frase.isEmpty()) return
        if (!pronta) { if (voz != null) naFila = frase; return }
        naFila = null
        try { voz?.speak(frase, TextToSpeech.QUEUE_FLUSH, null, "foco") } catch (_: Exception) {}
    }

    /** Chave desligada: tira os ouvintes e solta o motor de voz. */
    private fun soltar() {
        for (ref in telas) {
            val raiz = ref.get() ?: continue
            val o = raiz.getTag(R.id.voice_focus_listener) as? ViewTreeObserver.OnGlobalFocusChangeListener ?: continue
            try { raiz.viewTreeObserver.removeOnGlobalFocusChangeListener(o) } catch (_: Exception) {}
            raiz.setTag(R.id.voice_focus_listener, null)
        }
        telas.clear()
        pendente = null
        naFila = null
        voz?.shutdown(); voz = null; pronta = false
    }
}
