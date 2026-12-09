package br.paulo.onetv.celular.telas

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.onetv.celular.AppsActivity
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.EnviarActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TransmitirActivity
import br.paulo.onetv.celular.TvsActivity
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Teste de telas do celular (02/12/2026, varredura de design: o app do celular nunca tinha sido desenhado no CI).
 * Desenha as telas nativas (lista de TVs vazia e cheia, controle nos 2 modos, apps, transmitir para outra TV, enviar arquivo) num celular de 411x891 dp, claro e escuro, em pt e en, salva
 * as fotos em celular/build/telas/ e REPROVA o que foge do padrão de acessibilidade:
 *  - CONTRASTE (WCAG 2.1 AA): letra contra o fundo de verdade atrás dela (segunda foto com as letras transparentes);
 *    letra grande (24 sp, ou 18,7 sp em negrito) pede 3:1, o resto 4,5:1;
 *  - LETRA: menor que 12 sp; TEXTO CORTADO: o texto não cabe na própria caixa;
 *  - ALVO DE TOQUE: o que se toca com menos de 48x48 dp (Android e WCAG 2.5.5);
 *  - SEM NOME PARA O TALKBACK: o que se toca sem texto, descrição nem filho com texto.
 * A TV de teste aponta para 127.0.0.1 (porta fechada): as perguntas à TV falham na hora e a tela mostra o estado sem TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TelasCelularTest {
    private val saida = File("build/telas")

    // Celular no modo claro: o app continua escuro (03/12/2026), a foto confere que nada vira creme.
    @Config(qualifiers = "pt-w411dp-h891dp-port-notnight-xxhdpi") @Test fun ptClaro() = conferir("pt-claro")
    @Config(qualifiers = "pt-w411dp-h891dp-port-night-xxhdpi") @Test fun ptEscuro() = conferir("pt-escuro")
    @Config(qualifiers = "en-w411dp-h891dp-port-night-xxhdpi") @Test fun enEscuro() = conferir("en-escuro")
    // Alemão (palavras longas: "Zurück", "Fernbedienung" na fila de 4 botões) e árabe (direita para a esquerda), 02/12/2026.
    @Config(qualifiers = "de-w411dp-h891dp-port-night-xxhdpi") @Test fun deEscuro() = conferir("de-escuro")
    @Config(qualifiers = "ar-w411dp-h891dp-port-night-xxhdpi") @Test fun arEscuro() = conferir("ar-escuro")
    // Letra grande do sistema (130%, o "Grande" do Android): nada pode cortar nem sair da tela.
    @Config(qualifiers = "pt-w411dp-h891dp-port-night-xxhdpi") @Test fun ptLetraGrande() {
        RuntimeEnvironment.setFontScale(1.3f); conferir("pt-letra-grande")
    }
    // Letra grande também nas línguas de palavra longa e da direita para a esquerda (Sofy, 09/12/2026): o português sozinho não pega "Fernbedienung".
    @Config(qualifiers = "de-w411dp-h891dp-port-night-xxhdpi") @Test fun deLetraGrande() {
        RuntimeEnvironment.setFontScale(1.3f); conferir("de-letra-grande")
    }
    @Config(qualifiers = "ar-w411dp-h891dp-port-night-xxhdpi") @Test fun arLetraGrande() {
        RuntimeEnvironment.setFontScale(1.3f); conferir("ar-letra-grande")
    }
    @Config(qualifiers = "en-w411dp-h891dp-port-night-xxhdpi") @Test fun enLetraGrande() {
        RuntimeEnvironment.setFontScale(1.3f); conferir("en-letra-grande")
    }

    // Celular pequeno (320x568 dp) com a letra do sistema no máximo do Android (caça 09/12/2026, fontScale 1.3 a 2.0).
    @Config(qualifiers = "pt-w320dp-h568dp-port-night-xhdpi") @Test fun ptPequenoLetra13() {
        RuntimeEnvironment.setFontScale(1.3f); conferir("pt-pequeno-13")
    }
    @Config(qualifiers = "pt-w320dp-h568dp-port-night-xhdpi") @Test fun ptPequenoLetra20() {
        RuntimeEnvironment.setFontScale(2.0f); conferir("pt-pequeno-20")
    }
    @Config(qualifiers = "en-w360dp-h640dp-port-night-xxhdpi") @Test fun enMedioLetra15() {
        RuntimeEnvironment.setFontScale(1.5f); conferir("en-medio-15")
    }

    private val tv = Pareamento.Tv("Sala de estar", "127.0.0.1", fp = "AA:BB", id = "tv-teste")

    private fun conferir(nome: String) {
        saida.mkdirs()
        val app = RuntimeEnvironment.getApplication()
        val md = StringBuilder("# Telas do celular ($nome)\n\n")
        val achados = mutableListOf<String>()
        // Primeiro sem TV nenhuma (estado vazio da lista), depois com duas.
        abrirEMedir("tvs-vazia", Intent(app, TvsActivity::class.java), nome, md, achados)
        Tvs.guardar(app, tv)
        Tvs.guardar(app, Pareamento.Tv("Quarto", "127.0.0.2", fp = "CC:DD", id = "tv-quarto"))
        val chave = Pareamento.chave(tv)
        // Um arquivo de verdade para a tela de enviar (ela fecha sem arquivo); a TV não responde, então ela mostra o erro.
        val arq = File(app.cacheDir, "foto-teste.jpg").apply { writeBytes(ByteArray(2048)) }
        val telas = listOf(
            "tvs" to Intent(app, TvsActivity::class.java),
            "controle" to Intent(app, ControleActivity::class.java).putExtra("chave", chave),
            "apps" to Intent(app, AppsActivity::class.java).putExtra("chave", chave),
            "transmitir" to Intent(app, TransmitirActivity::class.java).putExtra(TransmitirActivity.EXTRA_CHAVE, chave),
            "enviar" to Intent(app, EnviarActivity::class.java).putExtra(EnviarActivity.EXTRA_CHAVE, chave)
                .putParcelableArrayListExtra(EnviarActivity.EXTRA_ARQUIVOS, arrayListOf(Uri.fromFile(arq))),
        )
        for ((tela, intent) in telas) abrirEMedir(tela, intent, nome, md, achados)
        // O controle no outro modo (cruz de setas no lugar da área de deslizar).
        app.getSharedPreferences("controle", Context.MODE_PRIVATE).edit().putString("modo", "SETAS").commit()
        abrirEMedir("controle-setas", Intent(app, ControleActivity::class.java).putExtra("chave", chave), nome, md, achados)
        app.getSharedPreferences("controle", Context.MODE_PRIVATE).edit().clear().commit()
        File(saida, "celular-$nome.md").writeText(md.toString())
        assertTrue("Telas do celular fora do padrão (contraste WCAG AA, letra < 12 sp, texto cortado, alvo < 48 dp, sem nome " +
            "para o TalkBack, nome só símbolo ou repetido):\n" + achados.joinToString("\n"), achados.isEmpty())
    }

    private fun abrirEMedir(tela: String, intent: Intent, nome: String, md: StringBuilder, achados: MutableList<String>) {
        val a = try { Robolectric.buildActivity(classe(intent), intent).setup().get() } catch (e: Throwable) {
            md.append("## $tela\n- NÃO ABRIU: ${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()}\n\n")
            achados += "$nome/$tela: NÃO ABRIU (${e.javaClass.simpleName})"; return
        }
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        if (a.isFinishing) { md.append("## $tela\n- fechou sozinha\n\n"); achados += "$nome/$tela: fechou sozinha"; return }
        val r = medir(a, File(saida, "$nome-$tela.png"))
        md.append("## $tela\n")
        if (r.isEmpty()) md.append("- nada fora do padrão\n")
        r.forEach { md.append("- ").append(it).append('\n'); achados += "$nome/$tela: $it" }
        md.append('\n')
        a.finish()
    }

    @Suppress("UNCHECKED_CAST")
    private fun classe(i: Intent) = Class.forName(i.component!!.className) as Class<out Activity>

    private fun medir(a: Activity, png: File): List<String> {
        val raiz = a.window.decorView
        val dp = a.resources.displayMetrics.density
        val sp = a.resources.displayMetrics.scaledDensity
        fun foto() = Bitmap.createBitmap(raiz.width, raiz.height, Bitmap.Config.ARGB_8888).also { raiz.draw(Canvas(it)) }
        val f = foto()
        png.outputStream().use { f.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val textos = mutableListOf<Pair<TextView, Rect>>()
        val tocaveis = mutableListOf<Pair<View, Rect>>()
        fun andar(v: View) {
            if (v.visibility != View.VISIBLE || v.alpha == 0f) return
            val vis = Rect()
            val aparece = v.width > 0 && v.height > 0 && v.getGlobalVisibleRect(vis)
            if (aparece && v is TextView && v.text.isNotBlank()) areaDoTexto(v)?.let { textos += v to it }
            // Abaixo da dobra de uma tela que rola, o botão alcança-se rolando: vale o tamanho dele, não só o pedaço visível.
            var rola = false; var p = v.parent
            while (p is View) { if (p is android.widget.ScrollView) rola = true; p = p.parent }
            if (aparece && v.isClickable && v.hasOnClickListeners()) tocaveis += v to (if (rola) Rect(0, 0, v.width, v.height) else vis)
            if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
        }
        andar(raiz)
        val cores = textos.map { it.first.currentTextColor }
        textos.forEach { it.first.setTextColor(Color.TRANSPARENT) }
        val fundo = foto()
        textos.forEachIndexed { i, (t, _) -> t.setTextColor(cores[i]) }
        val achados = mutableListOf<String>()
        fun rot(t: CharSequence?) = "\"" + t.toString().replace('\n', ' ').trim().take(36) + "\""
        for ((i, par) in textos.withIndex()) {
            val (t, r) = par
            val tam = ((t.textSize / sp) * 10).roundToInt() / 10f
            val negrito = t.typeface?.isBold == true || (t.typeface?.weight ?: 400) >= 600
            val bg = mediana(fundo, r) ?: continue
            val fg = compor(cores[i], bg)
            val c = contraste(fg, bg)
            val minimo = if (tam >= 24f || (negrito && tam >= 18.6f)) 3.0 else 4.5
            if (c < minimo) achados += "CONTRASTE ${"%.2f".format(java.util.Locale.ROOT, c)}:1 (mínimo $minimo) em ${rot(t.text)}: ${hex(fg)} sobre ${hex(bg)}, ${tam}sp"
            if (tam < 12f) achados += "LETRA PEQUENA ${tam}sp em ${rot(t.text)}"
            // Texto que não cabe na própria caixa (quebrou de linha e a última ficou cortada, como "Volta/r" no controle).
            val l = t.layout
            if (l != null && l.height > t.height - t.compoundPaddingTop - t.compoundPaddingBottom + 2)
                achados += "TEXTO CORTADO em ${rot(t.text)}: ${l.lineCount} linha(s) não cabem em ${(t.height / dp).roundToInt()} dp"
        }
        for ((v, r) in tocaveis) {
            val nome = nomeFalado(v)
            val w = (r.width() / dp).roundToInt(); val h = (r.height() / dp).roundToInt()
            if (w < 48 || h < 48) achados += "ALVO PEQUENO ${rot(nome.ifBlank { v.javaClass.simpleName })} com ${w}x${h} dp (mínimo 48x48)"
            if (nome.isBlank()) achados += "SEM NOME PARA O TALKBACK ${v.javaClass.simpleName} em ${w}x${h} dp"
            // O leitor só diz "botão" para quem se anuncia como botão; sem isso ele fala o texto e a pessoa não sabe que toca.
            val papel = v.createAccessibilityNodeInfo().className?.toString()
            if (papel != android.widget.Button::class.java.name) achados += "SEM PAPEL DE BOTÃO ${rot(nome)} (${papel ?: "sem classe"})"
        }
        // Nome que o leitor de tela fala: só símbolo ("⏯", "▲") vira "triângulo preto" ou nada; e dois controles com o mesmo
        // nome na mesma tela não dizem qual é qual (Sofy, 09/12/2026).
        val falados = tocaveis.map { (v, _) -> v to nomeFalado(v).trim() }.filter { it.second.isNotEmpty() }
        for ((v, nome) in falados) if (nome.none { it.isLetterOrDigit() })
            achados += "NOME SÓ SÍMBOLO ${rot(nome)} em ${v.javaClass.simpleName}: o leitor de tela não fala nada útil"
        falados.groupBy { it.second }.filter { it.value.size > 1 }.forEach { (nome, lista) ->
            achados += "NOME REPETIDO ${rot(nome)} em ${lista.size} controles da mesma tela"
        }
        f.recycle(); fundo.recycle()
        return achados
    }

    private fun nomeFalado(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        (v as? TextView)?.text?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        (v as? TextView)?.hint?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        if (v is ViewGroup) for (i in 0 until v.childCount) nomeFalado(v.getChildAt(i)).takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    private fun areaDoTexto(t: TextView): Rect? {
        val l = t.layout ?: return null
        val visivel = Rect()
        if (!t.getGlobalVisibleRect(visivel)) return null
        val pos = IntArray(2).also { t.getLocationInWindow(it) }
        var esq = Float.MAX_VALUE; var dir = -Float.MAX_VALUE
        for (i in 0 until l.lineCount) { esq = minOf(esq, l.getLineLeft(i)); dir = maxOf(dir, l.getLineRight(i)) }
        val x0 = pos[0] + t.compoundPaddingLeft - t.scrollX
        val y0 = pos[1] + t.extendedPaddingTop - t.scrollY
        val r = Rect(x0 + esq.toInt(), y0, x0 + dir.toInt(), y0 + l.height)
        return if (r.intersect(visivel)) r else null
    }

    private fun mediana(b: Bitmap, r: Rect): Int? {
        val x0 = r.left.coerceIn(0, b.width - 1); val x1 = r.right.coerceIn(0, b.width)
        val y0 = r.top.coerceIn(0, b.height - 1); val y1 = r.bottom.coerceIn(0, b.height)
        if (x1 <= x0 || y1 <= y0) return null
        val px = ArrayList<Int>()
        val passo = maxOf(1, (x1 - x0) * (y1 - y0) / 4000)
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) { if (n++ % passo == 0) px += b.getPixel(x, y) }
        if (px.isEmpty()) return null
        px.sortBy { lum(it) }
        return px[px.size / 2] or 0xFF000000.toInt()
    }

    private fun compor(fg: Int, bg: Int): Int {
        val a = Color.alpha(fg) / 255f
        fun c(f: Int, b: Int) = (f * a + b * (1 - a)).roundToInt()
        return Color.rgb(c(Color.red(fg), Color.red(bg)), c(Color.green(fg), Color.green(bg)), c(Color.blue(fg), Color.blue(bg)))
    }

    private fun lum(c: Int): Double {
        fun l(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * l(Color.red(c)) + 0.7152 * l(Color.green(c)) + 0.0722 * l(Color.blue(c))
    }

    private fun contraste(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }
    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
}
