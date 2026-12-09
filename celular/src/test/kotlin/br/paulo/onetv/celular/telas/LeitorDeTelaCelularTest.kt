package br.paulo.onetv.celular.telas

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import br.paulo.onetv.celular.AppsActivity
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.EnviarActivity
import br.paulo.onetv.celular.ForaDeCasa
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.TransmitirActivity
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import br.paulo.onetv.celular.Visual
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Leitor de tela (TalkBack) nas telas do celular (Sofy, 09/12/2026). O [TelasCelularTest] já confere nome, papel de botão,
 * alvo de toque e contraste; este confere o que ele não olha:
 *  - CABEÇALHO: toda tela tem título marcado como cabeçalho e ele é a PRIMEIRA coisa que o leitor fala (quem navega por
 *    cabeçalhos pula de seção em seção; sem marca a tela é uma lista plana);
 *  - ORDEM: a ordem em que o TalkBack percorre (a da árvore de views) segue a ordem em que se vê, de cima para baixo e,
 *    na mesma linha, do começo para o fim da frase (esquerda→direita; direita→esquerda no árabe);
 *  - PERGUNTA DO PIN FORA DE CASA (um Dialog montado à mão, que o teste de telas não abre): título como cabeçalho primeiro,
 *    campo com nome, botões e campo com pelo menos 48x48 dp, dica do campo com contraste 4,5:1 contra o fundo dele.
 * Mede por [View.offsetDescendantRectToMyCoords], sem depender de a janela estar anexada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LeitorDeTelaCelularTest {
    private val tv = Pareamento.Tv("Sala de estar", "127.0.0.1", fp = "AA:BB", id = "tv-teste")

    @Config(qualifiers = "pt-w411dp-h891dp-port-night-xxhdpi") @Test fun pt() = conferirTudo("pt")
    @Config(qualifiers = "en-w411dp-h891dp-port-night-xxhdpi") @Test fun en() = conferirTudo("en")
    @Config(qualifiers = "ar-w411dp-h891dp-port-night-xxhdpi") @Test fun ar() = conferirTudo("ar")
    @Config(qualifiers = "de-w411dp-h891dp-port-night-xxhdpi") @Test fun deLetraGrande() {
        RuntimeEnvironment.setFontScale(1.5f); conferirTudo("de-1.5")
    }

    private fun conferirTudo(nome: String) {
        val app = RuntimeEnvironment.getApplication()
        val achados = mutableListOf<String>()
        // Sem TV nenhuma, depois com duas (a lista com linhas).
        achados += telaDeLeitura("$nome/tvs-vazia", Intent(app, TvsActivity::class.java))
        Tvs.guardar(app, tv)
        Tvs.guardar(app, Pareamento.Tv("Quarto", "127.0.0.2", fp = "CC:DD", id = "tv-quarto"))
        val chave = Pareamento.chave(tv)
        val arq = File(app.cacheDir, "foto-leitor.jpg").apply { writeBytes(ByteArray(2048)) }
        achados += telaDeLeitura("$nome/tvs", Intent(app, TvsActivity::class.java))
        achados += telaDeLeitura("$nome/controle", Intent(app, ControleActivity::class.java).putExtra("chave", chave))
        app.getSharedPreferences("controle", Context.MODE_PRIVATE).edit().putString("modo", "SETAS").commit()
        achados += telaDeLeitura("$nome/controle-setas", Intent(app, ControleActivity::class.java).putExtra("chave", chave))
        app.getSharedPreferences("controle", Context.MODE_PRIVATE).edit().clear().commit()
        achados += telaDeLeitura("$nome/apps", Intent(app, AppsActivity::class.java).putExtra("chave", chave))
        achados += telaDeLeitura("$nome/transmitir",
            Intent(app, TransmitirActivity::class.java).putExtra(TransmitirActivity.EXTRA_CHAVE, chave))
        achados += telaDeLeitura("$nome/enviar", Intent(app, EnviarActivity::class.java).putExtra(EnviarActivity.EXTRA_CHAVE, chave)
            .putParcelableArrayListExtra(EnviarActivity.EXTRA_ARQUIVOS, arrayListOf(Uri.fromFile(arq))))
        achados += perguntaDoPin(nome, Robolectric.buildActivity(TvsActivity::class.java).setup().get())
        assertTrue("Leitor de tela nas telas do celular (cabeçalho, ordem de leitura, pergunta do PIN):\n" +
            achados.joinToString("\n"), achados.isEmpty())
    }

    // ---------- telas ----------

    private fun telaDeLeitura(rotulo: String, intent: Intent): List<String> {
        val a = try {
            Robolectric.buildActivity(Class.forName(intent.component!!.className).asSubclass(Activity::class.java), intent).setup().get()
        } catch (e: Throwable) { return listOf("$rotulo: NÃO ABRIU (${e.javaClass.simpleName})") }
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        if (a.isFinishing) return listOf("$rotulo: fechou sozinha")
        val raiz = a.findViewById<ViewGroup>(android.R.id.content)
        val r = conferirLeitura(rotulo, raiz)
        a.finish()
        return r
    }

    private fun conferirLeitura(rotulo: String, raiz: ViewGroup): List<String> {
        val itens = mutableListOf<View>()
        leitura(raiz, itens)
        if (itens.isEmpty()) return listOf("$rotulo: o leitor não tem nada para falar")
        val achados = mutableListOf<String>()
        if (!itens.first().isAccessibilityHeading) {
            achados += "$rotulo: a primeira coisa lida (\"${nome(itens.first())}\") não é um cabeçalho"
        }
        val rtl = raiz.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val caixas = itens.map { caixa(it, raiz) }
        for (i in 1 until itens.size) {
            val p = caixas[i - 1]; val q = caixas[i]
            if (p.isEmpty || q.isEmpty) continue
            val comum = Rect(p)
            if (comum.intersect(q) && area(comum) * 2 > minOf(area(p), area(q))) continue   // sobrepostos: sem ordem visual
            val verticalComum = minOf(p.bottom, q.bottom) - maxOf(p.top, q.top)
            val mesmaLinha = verticalComum * 2 > minOf(p.height(), q.height())
            if (mesmaLinha) {
                val voltou = if (rtl) q.centerX() > p.centerX() + TOLERANCIA else q.centerX() < p.centerX() - TOLERANCIA
                if (voltou) achados += "$rotulo: \"${nome(itens[i])}\" é lido depois de \"${nome(itens[i - 1])}\", mas fica " +
                    "${if (rtl) "à direita" else "à esquerda"} dele na mesma linha"
            } else if (q.bottom <= p.top + TOLERANCIA) {
                achados += "$rotulo: \"${nome(itens[i])}\" é lido depois de \"${nome(itens[i - 1])}\", mas fica acima dele na tela"
            }
        }
        return achados
    }

    /** O que o TalkBack lê, na ordem da árvore: o que se toca (de uma vez, com os filhos) e o texto solto. */
    private fun leitura(v: View, saida: MutableList<View>) {
        if (v.visibility != View.VISIBLE) return
        val imp = v.importantForAccessibility
        if (imp == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) return
        if (imp != View.IMPORTANT_FOR_ACCESSIBILITY_NO) {
            if (v.isClickable || v is EditText) { saida += v; return }
            if (v is TextView && v.text.isNotBlank()) { saida += v; return }
            if (v !is ViewGroup && !v.contentDescription.isNullOrBlank()) { saida += v; return }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) leitura(v.getChildAt(i), saida)
    }

    // ---------- pergunta do PIN fora de casa ----------

    private fun perguntaDoPin(nome: String, a: Activity): List<String> {
        val d = ForaDeCasa.perguntar(a, tv) { } ?: return listOf("$nome/pin: a pergunta não abriu")
        val raiz = d.findViewById<ViewGroup>(android.R.id.content) ?: return listOf("$nome/pin: sem conteúdo")
        if (raiz.width == 0) {   // janela de diálogo sem anexar: mede e posiciona à mão, na largura que o app pede (90%)
            val largura = (a.resources.displayMetrics.widthPixels * 0.9).toInt()
            raiz.measure(View.MeasureSpec.makeMeasureSpec(largura, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(a.resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST))
            raiz.layout(0, 0, raiz.measuredWidth, raiz.measuredHeight)
        }
        val achados = conferirLeitura("$nome/pin", raiz).toMutableList()
        val dp = a.resources.displayMetrics.density
        val itens = mutableListOf<View>().also { leitura(raiz, it) }
        for (v in itens.filter { it.isClickable || it is EditText }) {
            val c = caixa(v, raiz)
            if (c.width() < 48 * dp - 1 || c.height() < 48 * dp - 1) {
                achados += "$nome/pin: alvo de toque \"${nome(v)}\" com ${(c.width() / dp).toInt()}x${(c.height() / dp).toInt()} dp (mínimo 48x48)"
            }
        }
        val campo = itens.filterIsInstance<EditText>().firstOrNull()
        if (campo == null) achados += "$nome/pin: sem campo de PIN"
        else {
            if (campo.hint.isNullOrBlank() && campo.contentDescription.isNullOrBlank()) achados += "$nome/pin: o campo do PIN não tem nome para o leitor"
            // O fundo do campo é Visual.cartao (cor da superfície); a dica usa a cor própria de dica.
            val c = contraste(campo.currentHintTextColor, Visual.SUPERFICIE)
            if (c < 4.5) achados += "$nome/pin: dica do campo com contraste %.2f:1 (mínimo 4,5:1)".format(c)
        }
        d.dismiss()
        return achados
    }

    // ---------- ajudantes ----------

    private fun nome(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        (v as? TextView)?.text?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        (v as? TextView)?.hint?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        if (v is ViewGroup) for (i in 0 until v.childCount) nome(v.getChildAt(i)).takeIf { it.isNotBlank() }?.let { return it }
        return v.javaClass.simpleName
    }

    private fun caixa(v: View, raiz: ViewGroup): Rect {
        val r = Rect(0, 0, v.width, v.height)
        if (v !== raiz) raiz.offsetDescendantRectToMyCoords(v, r)
        return r
    }

    private fun area(r: Rect) = maxOf(0, r.width()).toLong() * maxOf(0, r.height())

    private fun lum(c: Int): Double {
        fun l(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * l(Color.red(c)) + 0.7152 * l(Color.green(c)) + 0.0722 * l(Color.blue(c))
    }

    private fun contraste(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    private companion object { const val TOLERANCIA = 4 }
}
