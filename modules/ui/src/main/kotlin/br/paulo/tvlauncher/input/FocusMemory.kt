package br.paulo.tvlauncher.input

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView

/**
 * A tela volta ao mesmo ponto depois de recriada ou de o Android matar o processo em segundo plano (09/12/2026).
 *
 * Porquê: o Android só devolve o foco e o texto digitado de views com id fixo, e as nossas telas montam tudo em código
 * com ids gerados (que mudam a cada montagem). Recriar (idioma, tema) ou voltar depois de o sistema matar o processo
 * levava o foco ao primeiro item e apagava o que estava digitado (TodaTelaEstadoTest: 16 telas).
 * Para quê: quem desceu até "Volume ao tocar" nos Alarmes, ou estava digitando um nome, volta exatamente ali.
 * Como: um ponto só, sem tocar em cada tela. O `LauncherApp` chama [save] no onSaveInstanceState de toda tela e [restore]
 * quando ela renasce com estado salvo. O ponto é o caminho (posição de cada filho) até a view em foco mais o texto dela;
 * se o caminho mudou (lista carregou em outra ordem), vale a view focável com o mesmo texto. Uma view que guarda posição
 * por dentro (a cruz do Ouvir/Jogos) implementa [RemembersPlace]. A HOME fica de fora (tem o seu próprio jeito).
 */
object FocusMemory {
    /** Uma view que tem um "ponto" por dentro (prateleira e item da cruz), além de ter ou não o foco. */
    interface RemembersPlace {
        fun place(): String?
        /** Vai ao ponto; false enquanto ele ainda não existe (a lista ainda carrega). */
        fun goTo(place: String): Boolean
    }

    private const val CHAVE = "sofaly:focus"
    private const val TENTATIVAS = 30          // a cada [INTERVALO_MS]: até 3 s para a lista carregar
    private const val INTERVALO_MS = 100L
    private const val GUARDA_MS = 700L         // a tela ainda arruma o próprio foco; a pessoa ainda não apertou nada
    private val main = Handler(Looper.getMainLooper())

    fun save(a: Activity, out: Bundle) {
        val raiz = conteudo(a) ?: return
        val b = Bundle()
        raiz.findFocus()?.let { f ->
            caminho(raiz, f)?.let { b.putIntArray("path", it) }
            // Campo de senha em foco: guarda só o caminho, nunca o que está digitado (o texto iria para o estado salvo do sistema).
            b.putString("text", if (f is EditText && senha(f)) "" else texto(f))
            (f as? RemembersPlace)?.place()?.let { b.putString("place", it) }
        }
        // Texto digitado em campos sem id fixo (o Android já guarda os que têm). Senha nunca vai para o estado salvo.
        val campos = ArrayList<Bundle>()
        percorrer(raiz) { v ->
            if (v is EditText && v.id == View.NO_ID && !senha(v) && v.text.isNotEmpty())
                caminho(raiz, v)?.let { campos += Bundle().apply { putIntArray("path", it); putString("text", v.text.toString()) } }
        }
        if (campos.isNotEmpty()) b.putParcelableArrayList("fields", campos)
        if (!b.isEmpty) out.putBundle(CHAVE, b)
    }

    fun restore(a: Activity, salvo: Bundle?) {
        val b = salvo?.getBundle(CHAVE) ?: return
        val path = b.getIntArray("path")
        val text = b.getString("text").orEmpty()
        val place = b.getString("place")
        @Suppress("DEPRECATION")
        val campos = b.getParcelableArrayList<Bundle>("fields").orEmpty().toMutableList()
        var aplicado = path == null && text.isEmpty()
        var focoPronto = aplicado
        var focoDepoisDaGuarda: View? = null
        var tentativa = 0
        val inicio = SystemClock.uptimeMillis()
        val passo = object : Runnable {
            override fun run() {
                if (a.isFinishing || a.isDestroyed) return
                val raiz = conteudo(a) ?: return reagendar()
                val agora = raiz.findFocus()
                val naGuarda = SystemClock.uptimeMillis() - inicio < GUARDA_MS
                if (!focoPronto) {
                    if (!naGuarda && aplicado) focoPronto = true
                    else if (!naGuarda && focoDepoisDaGuarda == null) focoDepoisDaGuarda = agora ?: raiz
                    // A lista ainda carregava e a pessoa já andou com o controle: não puxa o foco de volta.
                    else if (!naGuarda && agora != null && agora !== focoDepoisDaGuarda) focoPronto = true
                    if (!focoPronto) alvo(raiz, path, text, place != null)?.let { v ->
                        // Na guarda a tela ainda põe o foco no 1º item por conta própria (post no onCreate/onResume):
                        // o ponto lembrado vence.
                        if (agora !== v) v.requestFocus()
                        if (!aplicado) aplicado = place == null || (v as? RemembersPlace)?.goTo(place) != false
                    }
                }
                campos.removeAll { c ->
                    val v = c.getIntArray("path")?.let { em(raiz, it) } as? EditText ?: return@removeAll false
                    if (v.text.isEmpty() && !senha(v)) v.setText(c.getString("text"))
                    true
                }
                if (focoPronto && campos.isEmpty()) return
                reagendar()
            }
            fun reagendar() { if (++tentativa < TENTATIVAS) main.postDelayed(this, INTERVALO_MS) }
        }
        // Depois do onCreate/onStart/onResume (o Android devolve o que sabe no onRestoreInstanceState); sem tocar na
        // janela antes do setContentView da tela.
        main.post(passo)
    }

    private fun alvo(raiz: ViewGroup, path: IntArray?, text: String, lembraLugar: Boolean): View? {
        // Quem lembra o lugar por dentro descreve o item em foco: o texto muda até o goTo, então vale achar a view.
        if (lembraLugar) {
            path?.let { em(raiz, it) }?.takeIf { it is RemembersPlace && focavel(it) }?.let { return it }
            var lugar: View? = null
            percorrer(raiz) { v -> if (lugar == null && v is RemembersPlace && focavel(v)) lugar = v }
            if (lugar != null) return lugar
        }
        val porCaminho = path?.let { em(raiz, it) }?.takeIf { focavel(it) && (text.isEmpty() || texto(it) == text) }
        if (porCaminho != null || text.isEmpty()) return porCaminho
        var achado: View? = null
        percorrer(raiz) { v -> if (achado == null && focavel(v) && texto(v) == text) achado = v }
        return achado
    }

    private fun conteudo(a: Activity): ViewGroup? =
        a.window?.peekDecorView()?.findViewById<ViewGroup>(android.R.id.content)

    private fun focavel(v: View) = v.isFocusable && v.isShown && v.isEnabled

    private fun senha(v: EditText): Boolean {
        val t = v.inputType and InputType.TYPE_MASK_VARIATION
        return t == InputType.TYPE_TEXT_VARIATION_PASSWORD || t == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            t == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || t == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    /** O que a pessoa vê na view: o texto, a descrição, ou o primeiro texto de dentro (uma linha de lista). */
    fun texto(v: View): String =
        ((v as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() }
            ?: v.contentDescription?.toString()
            ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }
                .filterIsInstance<TextView>().firstOrNull { it.text.isNotBlank() }?.text?.toString() }
            ?: "").take(120)

    private fun caminho(raiz: ViewGroup, v: View): IntArray? {
        val passos = ArrayList<Int>()
        var atual: View = v
        while (atual !== raiz) {
            val pai = atual.parent as? ViewGroup ?: return null
            passos += pai.indexOfChild(atual)
            atual = pai
        }
        return passos.reversed().toIntArray()
    }

    private fun em(raiz: ViewGroup, path: IntArray): View? {
        var v: View = raiz
        for (i in path) v = (v as? ViewGroup)?.getChildAt(i) ?: return null
        return v
    }

    private fun percorrer(v: View, f: (View) -> Unit) {
        f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) percorrer(v.getChildAt(i), f)
    }
}
