package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.SplashOverlay
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * Auditoria de medidas (pente fino de 19/11/2026). Abre TODAS as telas do manifesto que abrem sem dados de fora,
 * desenha cada uma numa TV 1920x1080 (960x540 dp) e mede cada elemento contra regras fixas:
 *
 *  - CONTRASTE (WCAG 2.1 AA, 1.4.3): cor da letra contra o fundo DE VERDADE atrás dela. O fundo sai de uma segunda
 *    foto com as letras transparentes, então vale para cartão, foto e degradê. Letra grande (24 sp, ou 18,7 sp em
 *    negrito) pede 3:1; o resto 4,5:1.
 *  - LETRA: menor que 14 sp é pequena para ler a 3 m (vale para a TV, não para o celular).
 *  - ESCALA DE LETRAS: tamanhos fora da escala de papéis do app ([ESCALA]) e quantos tamanhos diferentes a tela usa.
 *  - MARGEM SEGURA (overscan, Android TV): texto ou elemento com foco a menos de 48 dp das laterais ou 27 dp de cima e
 *    de baixo (5% da tela) pode sumir em TVs que cortam a borda.
 *  - GRADE DE 4 dp: margens e paddings que não são múltiplos de 4 dp.
 *  - QUASE ALINHADO: dois textos cujas bordas esquerdas ficam a 1-3 dp uma da outra (parece erro, não intenção).
 *  - FOCO: elemento com foco menor que 32 dp de altura (alvo difícil de ver), e se alguém tem o foco ao abrir.
 *  - FOCO INVISÍVEL (acessibilidade, 02/12/2026): passa o foco por até [MAX_FOCO] focáveis de cada tela e compara a foto
 *    da área de cada um com e sem foco; quase nenhum ponto mudou = quem usa o controle não vê onde está.
 *  - SEM NOME PARA O TALKBACK (02/12/2026): focável sem texto, sem descrição e sem filho com texto. O leitor de tela
 *    diz só "botão" (ou nada).
 *  - TEMAS (02/12/2026): o mesmo pente nos 4 temas do sistema ([SystemLook]): o português roda no tema de fábrica (Vidro
 *    colorido) e os testes tema* rodam Vidro, Azulejos e Aconchego, porque a caixa e o foco mudam de cor com o tema.
 *
 * Grava app/build/telas/auditoria-<idioma>.json e .md. Roda só com -Ptelas -Pauditoria (o CI das telas passa os dois).
 * REPROVA (auditoria 27/11/2026, padrão visual do Paulo) CONTRASTE, LETRA PEQUENA, FOCO INVISÍVEL e SEM NOME (02/12/2026), menos o que estiver em
 * app/src/test/telas/padrao-excecoes.txt com o motivo. As outras regras continuam só no relatório. O painel e o site
 * têm a mesma checagem no navegador (scripts/padrao-visual.mjs).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class AuditoriaTelasTest {
    private val saida = File("build/telas/auditoria")

    /** O tema fica em variáveis estáticas: o próximo teste da mesma caixa de areia começa no de fábrica. */
    @org.junit.After fun voltarTema() {
        br.paulo.tvlauncher.settings.SystemLook.atual = br.paulo.tvlauncher.settings.SystemLook.PADRAO
        br.paulo.tvlauncher.settings.FocusStyle.atual = br.paulo.tvlauncher.settings.SystemLook.PADRAO.focoPadrao
    }

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun portugues() = auditar("pt")

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = auditar("en")

    // Os outros 3 temas do sistema (o português acima roda o de fábrica, Vidro colorido).
    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun temaVidro() = auditar("pt", br.paulo.tvlauncher.settings.SystemLook.GLASS)

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun temaAzulejos() = auditar("pt", br.paulo.tvlauncher.settings.SystemLook.TILES)

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun temaAconchego() = auditar("pt", br.paulo.tvlauncher.settings.SystemLook.COZY)

    /**
     * Letra grande do sistema (130%): algumas TVs deixam aumentar o texto nas configurações de acessibilidade. Aqui só
     * TEXTO CORTADO reprova (auditoria-pt-letra130.md): o resto (escala, margem) muda de propósito com a letra maior.
     */
    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun letraGrande() { RuntimeEnvironment.setFontScale(1.3f); auditar("pt", rotulo = "pt-letra130", so = listOf("TEXTO CORTADO ")) }

    /**
     * Alemão e finlandês (palavras longas, o texto que mais estoura) e árabe (direita para a esquerda): só TEXTO CORTADO
     * e PALAVRA PARTIDA reprovam (finlandês desde 03/12/2026: "Nukkumaanmenoaik|a" sem hífen no Extras).
     */
    @Config(qualifiers = "de-w960dp-h540dp-land-television-xhdpi")
    @Test fun alemao() = auditar("de", so = listOf("TEXTO CORTADO ", "PALAVRA PARTIDA ", "PORTUGUÊS NO TEXTO "))
    @Config(qualifiers = "fi-w960dp-h540dp-land-television-xhdpi")
    @Test fun finlandes() = auditar("fi", so = listOf("TEXTO CORTADO ", "PALAVRA PARTIDA ", "PORTUGUÊS NO TEXTO "))
    @Config(qualifiers = "ar-w960dp-h540dp-land-television-xhdpi")
    @Test fun arabe() = auditar("ar", so = listOf("TEXTO CORTADO ", "PORTUGUÊS NO TEXTO "))

    /**
     * Russo (09/12/2026): palavras longas em cirílico, o outro texto que mais estoura. Relatório limpo na CI (116 telas, 0
     * corte, 0 palavra partida, 0 português), então reprova TEXTO CORTADO, PALAVRA PARTIDA e PORTUGUÊS NO TEXTO.
     */
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
    @Test fun russo() = auditar("ru", so = listOf("TEXTO CORTADO ", "PALAVRA PARTIDA ", "PORTUGUÊS NO TEXTO "))

    private fun auditar(idioma0: String, tema: br.paulo.tvlauncher.settings.SystemLook? = null, rotulo: String? = null,
                        so: List<String> = REPROVAM) {
        assumeTrue(System.getProperty("telas.auditoria") == "true")
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        saida.mkdirs()
        val app = RuntimeEnvironment.getApplication()
        if (tema != null) br.paulo.tvlauncher.settings.SystemLook.gravar(app, tema)
        // O nome do tema entra no "idioma" do relatório e da exceção (pt-TILES/Tela: ...).
        val idioma = rotulo ?: if (tema == null) idioma0 else "$idioma0-${tema.name}"
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        val pm = app.packageManager
        val atividades = pm.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .map { it.name }.sorted()
        // Sem rede: a medida não pode depender do clima do dia nem de servidor de fora.
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        System.setProperty("http.proxyHost", "127.0.0.1"); System.setProperty("http.proxyPort", "9")
        val tudo = JSONObject()
        val md = StringBuilder("# Auditoria de medidas ($idioma), ${atividades.size} telas no manifesto\n\n")
        val naoAbriu = mutableListOf<String>()
        val reprovados = mutableListOf<String>()
        val excecoes = excecoes()
        for (nome in atividades) {
            val curto = nome.substringAfterLast('.')
            @Suppress("UNCHECKED_CAST")
            val cls = try { Class.forName(nome) as Class<out Activity> } catch (e: Throwable) { naoAbriu += "$curto (classe)"; continue }
            val r = try { medir(cls, "$idioma-$curto") } catch (e: Throwable) {
                naoAbriu += "$curto (${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(100)})"; continue
            }
            tudo.put(curto, r)
            val achados = r.getJSONArray("achados")
            md.append("## $curto\n")
            md.append("textos ${r.getInt("textos")}, focáveis ${r.getInt("focaveis")}, tamanhos de letra ${r.getJSONArray("tamanhos")}, foco ao abrir: ${r.getBoolean("foco")}, foco medido em ${r.getInt("focoMedido")}, tema ${r.getString("tema")}\n\n")
            if (achados.length() == 0) md.append("- nada fora das regras\n")
            for (i in 0 until achados.length()) md.append("- ").append(achados.getString(i)).append('\n')
            md.append('\n')
            for (i in 0 until achados.length()) {
                val linha = "$idioma/$curto: " + achados.getString(i)
                if (so.any { linha.contains(": $it") } && excecoes.none { it.containsMatchIn(linha) })
                    reprovados += linha
            }
        }
        md.append("## Telas que não abriram sozinhas (precisam de dados de fora; conferir na TV)\n")
        for (n in naoAbriu) md.append("- ").append(n).append('\n')
        File(saida, "auditoria-$idioma.json").writeText(tudo.toString(1))
        File(saida, "auditoria-$idioma.md").writeText(md.toString())
        org.junit.Assert.assertTrue("Fora do padrão visual (contraste WCAG AA, letra < 14 sp, texto cortado, foco invisível, alvo menor que 32 dp ou sem nome para o TalkBack). Corrija a tela ou, se for de " +
            "propósito, ponha uma regex com o motivo em app/src/test/telas/padrao-excecoes.txt:\n" + reprovados.joinToString("\n"),
            reprovados.isEmpty())
    }

    private fun medir(cls: Class<out Activity>, arquivo: String): JSONObject {
        val a = Robolectric.buildActivity(cls).setup().get()
        if (cls == MainActivity::class.java) repeat(10) { Thread.sleep(100); org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS) }
        else org.robolectric.shadows.ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        esperarCarregar(a)
        return medirAberta(a, File(saida, "$arquivo.png")).also { a.finish() }
    }

    companion object {
        /**
         * Telas que montam a lista numa thread e põem na tela depois (Serviços de filmes, 03/12/2026): a foto saía antes,
         * vazia, e tela vazia esconde defeito. Espera até a árvore de views parar de mudar (duas olhadas iguais seguidas),
         * no máximo ~2 s; a tela que já estava pronta custa só 2 x 100 ms.
         */
        fun esperarCarregar(a: Activity) {
            fun assinatura(): Int {
                var n = 0
                fun andar(v: View) {
                    n = n * 31 + v.javaClass.hashCode() + (if (v is TextView) v.text.toString().hashCode() else 0)
                    if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
                }
                andar(a.window.decorView)
                return n
            }
            var antes = assinatura(); var iguais = 0
            for (i in 0 until 20) {
                Thread.sleep(100)
                org.robolectric.shadows.ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS)
                val agora = assinatura()
                if (agora == antes) { if (++iguais >= 2) return } else { iguais = 0; antes = agora }
            }
        }

        /**
         * Mede uma tela já aberta (com ou sem dados). O TelasComDadosTest usa a mesma régua nas telas que só abrem com
         * dados falsos (acessibilidade, 02/12/2026). [png] = onde salvar a foto (null = não salva).
         */
        fun medirAberta(a: Activity, png: File?, moverFoco: Boolean = true): JSONObject {
        val raiz: View = a.window.decorView
        val dm = a.resources.displayMetrics
        val dp = dm.density
        val sp = dm.scaledDensity
        val foto = Bitmap.createBitmap(raiz.width, raiz.height, Bitmap.Config.ARGB_8888)
        raiz.draw(Canvas(foto))
        png?.outputStream()?.use { foto.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val textos = mutableListOf<Pair<TextView, Rect>>()
        val focaveis = mutableListOf<Pair<View, Rect>>()
        val todas = mutableListOf<View>()
        fun andar(v: View) {
            if (v.visibility != View.VISIBLE || v.alpha == 0f) return
            todas += v
            val vis = Rect()
            val aparece = v.width > 0 && v.height > 0 && v.getGlobalVisibleRect(vis)
            if (aparece && v is TextView && v.text.isNotBlank()) areaDoTexto(v)?.let { textos += v to it }
            // Linha de lista focável (ViewGroup com texto e ícone dentro) também conta, desde que nenhum filho pegue o foco
            // no lugar dela (antes só contava View solta: as listas ficavam de fora da medida, 02/12/2026).
            if (aparece && v.isFocusable && (v !is ViewGroup || v.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS || !temFocavelDentro(v))) focaveis += v to vis
            if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
        }
        andar(raiz)

        // Segunda foto: as mesmas telas com as letras transparentes = o fundo de verdade atrás de cada texto.
        val cores = textos.map { it.first.currentTextColor }
        textos.forEach { it.first.setTextColor(Color.TRANSPARENT) }
        val fundo = Bitmap.createBitmap(raiz.width, raiz.height, Bitmap.Config.ARGB_8888)
        raiz.draw(Canvas(fundo))
        textos.forEachIndexed { i, (t, _) -> t.setTextColor(cores[i]) }

        val achados = mutableListOf<String>()
        fun rot(t: TextView) = "\"" + t.text.toString().replace('\n', ' ').trim().take(36) + "\""
        val w = raiz.width; val h = raiz.height
        val tamanhos = sortedSetOf<Float>()
        for ((i, par) in textos.withIndex()) {
            val (t, r) = par
            val tam = ((tamanhoVisto(t, dp) / sp) * 10).roundToInt() / 10f
            tamanhos += tam
            val negrito = t.typeface?.isBold == true || (t.typeface?.weight ?: 400) >= 600
            // Contraste: o fundo é a mediana da luminância dos pontos atrás das letras.
            val bg = mediana(fundo, r)
            if (bg != null) {
                val fg = compor(cores[i], bg)
                val c = contraste(fg, bg)
                val grande = tam >= 24f || (negrito && tam >= 18.6f)
                val minimo = if (grande) 3.0 else 4.5
                if (c < minimo) achados += "CONTRASTE ${"%.2f".format(c)}:1 (mínimo $minimo) em ${rot(t)}: letra ${hex(fg)} sobre ${hex(bg)}, ${tam}sp"
            }
            // Texto que não cabe na própria caixa: quebrou de linha e a última saiu cortada (o celular tinha "Volta/r", 02/12/2026).
            val lay = t.layout
            if (lay != null && t.maxLines > 0 && lay.height > t.height - t.compoundPaddingTop - t.compoundPaddingBottom + 2)
                achados += "TEXTO CORTADO em ${rot(t)}: ${lay.lineCount} linha(s) não cabem em ${(t.height / dp).roundToInt()} dp"
            // Palavra partida sem hífen (03/12/2026, alemão nos Planos: "B / ildschirmschoner"): palavra maior que a coluna
            // quebra no meio sem marca. Linha que termina com hífen desenhado pela hifenização não conta.
            if (lay != null) for (ln in 0 until lay.lineCount - 1) {
                val e = lay.getLineEnd(ln); val tx = lay.text
                if (e in 1 until tx.length && alfabetica(tx[e - 1]) && alfabetica(tx[e]) && !hifenNoFim(lay, ln, t))
                    achados += "PALAVRA PARTIDA em ${rot(t)}: \"${tx.substring(maxOf(0, e - 12), e)}|${tx.substring(e, minOf(tx.length, e + 12))}\""
            }
            // Português que sobrou numa tela de outro idioma (09/12/2026): letras que só o português usa (ã, õ, ç) ou
            // palavras que só ele tem. Só em idiomas que não usam essas letras (en, de, fi, ar, ru); o nome de app ou de
            // canal que vem de fora também pode aparecer aqui: confira antes de achar que é texto nosso.
            if (idiomaDaTela(a) in SEM_LETRAS_PT && PORTUGUES.containsMatchIn(t.text)) achados += "PORTUGUÊS NO TEXTO em ${rot(t)}"
            if (tam < 14f) achados += "LETRA PEQUENA ${tam}sp em ${rot(t)} (mínimo 14 sp para ler a 3 m)"
            if (tam !in ESCALA) achados += "FORA DA ESCALA ${tam}sp em ${rot(t)} (escala: ${ESCALA.joinToString()})"
            if (r.left < 48 * dp || r.right > w - 48 * dp || r.top < 27 * dp || r.bottom > h - 27 * dp)
                achados += "FORA DA MARGEM SEGURA ${rot(t)} em ${caixa(r, dp)} (5%: 48 dp dos lados, 27 dp em cima e embaixo)"
        }
        for ((v, r) in focaveis) {
            val nome = (v.contentDescription ?: (v as? TextView)?.text ?: v.javaClass.simpleName).toString().take(30)
            if (r.height() < 32 * dp) achados += "FOCO PEQUENO \"$nome\" com ${(r.height() / dp).roundToInt()} dp de altura (mínimo 32 dp)"
            // Alvo (04/12/2026, acessibilidade por código): o lado menor do focável NO LAYOUT (o retângulo visto vem cortado
            // quando o item está meio fora da lista que rola, e aí 5 dp seria engano). Só no relatório por enquanto; tela
            // inteira (lista desenhada à mão num focável só) não é um alvo.
            val telaInteira = v.width >= w * 0.9f && v.height >= h * 0.9f
            if (!telaInteira && minOf(v.width, v.height) < 32 * dp)
                achados += "ALVO PEQUENO \"$nome\" com ${(v.width / dp).roundToInt()}x${(v.height / dp).roundToInt()} dp (mínimo 32 dp no lado menor)"
            else if (!telaInteira && minOf(v.width, v.height) < 48 * dp)
                achados += "ALVO ABAIXO DE 48 dp \"$nome\" com ${(v.width / dp).roundToInt()}x${(v.height / dp).roundToInt()} dp (só relatório: o botão padrão do app tem 44 dp)"
            if (r.left < 48 * dp || r.right > w - 48 * dp || r.top < 27 * dp || r.bottom > h - 27 * dp)
                achados += "FOCÁVEL FORA DA MARGEM SEGURA \"$nome\" em ${caixa(r, dp)}"
        }
        // Grade de 4 dp: margens e paddings (o que alguém escolheu à mão).
        val foraGrade = sortedMapOf<Int, Int>()
        for (v in todas) {
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
            val vals = listOfNotNull(lp?.leftMargin, lp?.topMargin, lp?.rightMargin, lp?.bottomMargin,
                v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom)
            for (px in vals) if (px > 0) {
                val d = (px / dp).roundToInt()
                if (d % 4 != 0 && abs(px / dp - d) < 0.3f) foraGrade[d] = (foraGrade[d] ?: 0) + 1
            }
        }
        if (foraGrade.isNotEmpty()) achados += "FORA DA GRADE DE 4 dp: " + foraGrade.entries.joinToString { "${it.key} dp ×${it.value}" }
        // Quase alinhado: bordas esquerdas de textos a 1-3 dp (mesma coluna "quase").
        val bordas = textos.map { it.second.left / dp to it.first }
        val vistos = mutableSetOf<String>()
        for (i in bordas.indices) for (j in i + 1 until bordas.size) {
            val d = abs(bordas[i].first - bordas[j].first)
            if (d >= 1f && d <= 3f) {
                val k = "${rot(bordas[i].second)} × ${rot(bordas[j].second)}"
                if (vistos.add(k) && vistos.size <= 8) achados += "QUASE ALINHADO (${"%.1f".format(d)} dp) $k"
            }
        }
        if (raiz.findFocus() == null && focaveis.isNotEmpty()) achados += "SEM FOCO AO ABRIR: o controle não sabe onde começa"
        val foco = raiz.findFocus() != null
        // TalkBack: o que o leitor de tela fala ao chegar em cada focável.
        for ((v, r) in focaveis) if (nomeFalado(v).isBlank())
            achados += "SEM NOME PARA O TALKBACK ${v.javaClass.simpleName} em ${caixa(r, dp)} (sem texto nem contentDescription)"
        // Nome só símbolo, nome repetido e papel (Sofy, 09/12/2026; o celular tem a mesma régua no TelasCelularTest): o leitor
        // fala "triângulo preto" para ▶, não diz qual de dois "Remover" é qual, e só diz "botão" a quem se anuncia como tal.
        val falados = focaveis.map { (v, r) -> Triple(v, r, nomeFalado(v).replace('\n', ' ').trim()) }.filter { it.third.isNotEmpty() }
        for ((v, r, n) in falados) if (n.none { it.isLetterOrDigit() })
            achados += "NOME SÓ SÍMBOLO \"${n.take(20)}\" em ${v.javaClass.simpleName} ${caixa(r, dp)}: o leitor de tela não fala nada útil"
        falados.groupBy { it.third }.filter { it.value.size > 1 }.forEach { (n, l) ->
            achados += "NOME REPETIDO \"${n.take(28)}\" em ${l.size} focáveis da mesma tela"
        }
        for ((v, r) in focaveis) if (v.isClickable) {
            val papel = v.createAccessibilityNodeInfo().className?.toString() ?: ""
            if (papel in PAPEL_GENERICO) achados += "SEM PAPEL \"${nomeFalado(v).take(24)}\" (${papel.substringAfterLast('.')}) em ${caixa(r, dp)}"
        }
        val medidos = IntArray(1)
        if (moverFoco) achados += alcanceEOrdem(raiz, focaveis.map { it.first }, dp, w, h)
        if (moverFoco) achados += focoInvisivel(raiz, focaveis.map { it.first }, dp, medidos)
        return JSONObject().put("textos", textos.size).put("focaveis", focaveis.size).put("foco", foco)
            .put("focoMedido", medidos[0]).put("tema", br.paulo.tvlauncher.settings.SystemLook.atual.name)
            .put("tamanhos", JSONArray(tamanhos.toList())).put("achados", JSONArray(achados))
    }

    /**
     * Ordem e alcance do foco (04/12/2026, acessibilidade por código). Anda pelo foco como o controle: a partir de quem
     * tem o foco (ou do primeiro), segue o focusSearch de ↓ ↑ → ← e junta quem encontra.
     *  - FOCO INALCANÇÁVEL: focável visível que o controle nunca alcança (um botão que só o toque abre).
     *  - ORDEM DO FOCO: ↓ que sobe mais de 8 dp, ou ↑ que desce mais de 8 dp (o foco pula para onde ninguém espera).
     * Só no relatório; telas de um focável só (lista desenhada à mão) ficam de fora.
     */
    private fun alcanceEOrdem(raiz: View, focaveis: List<View>, dp: Float, w: Int, h: Int): List<String> {
        val lista = focaveis.filter { it.isFocusable && it.isEnabled && it.visibility == View.VISIBLE }.take(60)
        if (lista.size < 2) return emptyList()
        fun nome(v: View) = nomeFalado(v).replace('\n', ' ').take(28).ifBlank { v.javaClass.simpleName }
        fun topo(v: View) = lugar(v).second / dp
        val achados = mutableListOf<String>()
        // Parte do primeiro focável da tela, não de quem tem o foco: o CI (04/12/2026) mostrou o focado devolvendo "nada"
        // nas quatro setas enquanto o mesmo item, perguntado como item, achava o vizinho (Casas, Cenas, Home segura).
        val inicio = lista.first()
        val vistos = LinkedHashSet<View>(); val fila = java.util.ArrayDeque<View>()
        vistos += inicio; fila += inicio
        val ordem = LinkedHashSet<String>()
        while (fila.isNotEmpty() && vistos.size < 120) {
            val v = fila.removeFirst()
            for (d in intArrayOf(View.FOCUS_DOWN, View.FOCUS_UP, View.FOCUS_RIGHT, View.FOCUS_LEFT)) {
                val prox = runCatching { v.focusSearch(d) }.getOrNull() ?: continue
                if (prox === v || !prox.isFocusable) continue
                if (d == View.FOCUS_DOWN && topo(prox) + 8 < topo(v)) ordem += "ORDEM DO FOCO ↓ de \"${nome(v)}\" vai para \"${nome(prox)}\", que está ${(topo(v) - topo(prox)).roundToInt()} dp acima"
                if (d == View.FOCUS_UP && topo(prox) > topo(v) + 8) ordem += "ORDEM DO FOCO ↑ de \"${nome(v)}\" vai para \"${nome(prox)}\", que está ${(topo(prox) - topo(v)).roundToInt()} dp abaixo"
                if (vistos.add(prox)) fila += prox
            }
        }
        achados += ordem.take(6)
        for (v in lista) {
            if (v in vistos) continue
            val r = Rect(); if (!v.getGlobalVisibleRect(r)) continue
            if (r.width() >= w * 0.9f && r.height() >= h * 0.9f) continue
            // Diagnóstico para achar a causa: de onde partiu a busca e o que cada seta devolve dali e do próprio item.
            fun setas(x: View) = listOf("↓" to View.FOCUS_DOWN, "↑" to View.FOCUS_UP, "→" to View.FOCUS_RIGHT, "←" to View.FOCUS_LEFT)
                .joinToString(" ") { (n, d) -> n + (runCatching { x.focusSearch(d) }.getOrNull()?.let { if (it === x) "mesmo" else nome(it) } ?: "nada") }
            achados += "FOCO INALCANÇÁVEL \"${nome(v)}\" em ${caixa(r, dp)}: o controle (↓ ↑ → ←) não chega nele " +
                "[início \"${nome(inicio)}\" focado=${inicio.isFocused}: ${setas(inicio)}; do item: ${setas(v)}; vistos ${vistos.size} de ${lista.size}]"
        }
        return achados
    }

    /** O lugar de layout (sem escala nem translação de animação) na janela, descontando a rolagem dos pais. */
    private fun lugar(v: View): Pair<Int, Int> {
        var x = v.left; var y = v.top
        var p = v.parent
        while (p is View) { x += p.left - p.scrollX; y += p.top - p.scrollY; p = p.parent }
        return x to y
    }

    private fun temFocavelDentro(g: ViewGroup): Boolean {
        for (i in 0 until g.childCount) {
            val f = g.getChildAt(i)
            if (f.visibility == View.VISIBLE && (f.isFocusable || f is ViewGroup && temFocavelDentro(f))) return true
        }
        return false
    }

    /** O que o TalkBack fala num focável: a descrição, o texto, ou o texto dos filhos (ele lê o grupo inteiro). */
    private fun nomeFalado(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        (v as? TextView)?.text?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        // Campo vazio: o TalkBack lê a dica (hint).
        (v as? TextView)?.hint?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            val f = v.getChildAt(i)
            if (f.visibility == View.VISIBLE) nomeFalado(f).takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    /**
     * Passa o foco por até [MAX_FOCO] focáveis e conta quantos pontos da área de cada um (com folga de 6 dp para o anel
     * de fora) mudam entre "sem foco" e "com foco". Menos de [MIN_PONTOS_FOCO] pontos = foco invisível. Se a lista
     * rolou ao trocar o foco, a área mudou de lugar e aquele item não é medido.
     */
    private fun focoInvisivel(raiz: View, focaveis: List<View>, dp: Float, medidos: IntArray): List<String> {
        val alvos = focaveis.filter { it.isFocusable && it.isEnabled }.take(MAX_FOCO)
        fun foto(): Bitmap {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
            return Bitmap.createBitmap(raiz.width, raiz.height, Bitmap.Config.ARGB_8888).also { raiz.draw(Canvas(it)) }
        }
        if (alvos.size < 2) {
            // Lista desenhada à mão num só focável (Alarmes, Ajuda, a HOME): aperta ↓ e vê se algo na tela mudou. Só no
            // relatório: uma lista de um item só não tem para onde andar.
            if (raiz.findFocus() == null) return emptyList()
            val a = foto()
            for (acao in intArrayOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP))
                raiz.dispatchKeyEvent(android.view.KeyEvent(acao, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
            val b = foto()
            var mudou = 0
            val n = a.width * a.height
            val pa = IntArray(n).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
            val pb = IntArray(n).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            for (i in 0 until n) if (pa[i] != pb[i]) mudou++
            a.recycle(); b.recycle()
            return if (mudou < MIN_PONTOS_FOCO) listOf("FOCO NÃO ANDA COM ↓ (num focável só): $mudou pontos mudam") else emptyList()
        }
        val folga = (6 * dp).roundToInt()
        val achados = mutableListOf<String>()
        alvos[1].requestFocus()
        var anterior = foto()
        for (v in alvos) {
            val antes = Rect(); if (!v.getGlobalVisibleRect(antes)) continue
            val lugarAntes = lugar(v)
            if (!v.requestFocus() || !v.isFocused) continue
            val agora = foto()
            val depois = Rect(); v.getGlobalVisibleRect(depois)
            // A lista rolou (o lugar de layout mudou) = não dá para comparar. O cartão que cresce com o foco (escala) muda
            // só o retângulo visto, não o lugar: esse é medido na união dos dois retângulos.
            if (lugar(v) == lugarAntes) {
                val area = Rect(antes).apply { union(depois); inset(-folga, -folga) }
                area.intersect(0, 0, agora.width, agora.height)
                var mudou = 0
                if (area.width() > 0 && area.height() > 0) {
                    val n = area.width() * area.height()
                    val pa = IntArray(n).also { agora.getPixels(it, 0, area.width(), area.left, area.top, area.width(), area.height()) }
                    val pb = IntArray(n).also { anterior.getPixels(it, 0, area.width(), area.left, area.top, area.width(), area.height()) }
                    for (i in 0 until n) {
                        val p = pa[i]; val q = pb[i]
                        val d = maxOf(abs(Color.red(p) - Color.red(q)), abs(Color.green(p) - Color.green(q)), abs(Color.blue(p) - Color.blue(q)))
                        if (d > 24) mudou++
                    }
                }
                medidos[0]++
                if (mudou < MIN_PONTOS_FOCO) {
                    val nome = nomeFalado(v).replace('\n', ' ').take(30).ifBlank { v.javaClass.simpleName }
                    achados += "FOCO INVISÍVEL \"$nome\" em ${caixa(antes, dp)}: $mudou pontos mudam com o foco"
                }
            }
            anterior.recycle(); anterior = agora
        }
        anterior.recycle()
        return achados
    }

    private fun caixa(r: Rect, dp: Float) = "(${(r.left / dp).roundToInt()},${(r.top / dp).roundToInt()})-(${(r.right / dp).roundToInt()},${(r.bottom / dp).roundToInt()}) dp"

    private fun mediana(b: Bitmap, r: Rect): Int? {
        val x0 = r.left.coerceIn(0, b.width - 1); val x1 = r.right.coerceIn(0, b.width)
        val y0 = r.top.coerceIn(0, b.height - 1); val y1 = r.bottom.coerceIn(0, b.height)
        if (x1 <= x0 || y1 <= y0) return null
        val px = ArrayList<Int>()
        val passo = maxOf(1, ((x1 - x0) * (y1 - y0) / 4000))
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

        /** Os achados que reprovam o teste (o resto fica só no relatório). */
        /** As exceções de app/src/test/telas/padrao-excecoes.txt (uma regex por linha, com o motivo em comentário). */
        fun excecoes(): List<Regex> = File("src/test/telas/padrao-excecoes.txt").takeIf { it.exists() }?.readLines().orEmpty()
            .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { Regex(it) }

        /**
         * A linha [ln] termina com hífen desenhado? Layout.getEndHyphenEdit é API escondida no SDK de compilação, mas
         * existe no Android do Robolectric: chama por reflexão. Sem ela, vale "a hifenização está ligada".
         */
        fun hifenNoFim(lay: android.text.Layout, ln: Int, t: TextView): Boolean = try {
            (android.text.Layout::class.java.getMethod("getEndHyphenEdit", Int::class.javaPrimitiveType).invoke(lay, ln) as Int) != 0
        } catch (e: Exception) { t.hyphenationFrequency != android.text.Layout.HYPHENATION_FREQUENCY_NONE }

        /** Letra de escrita com espaço entre palavras (latim, cirílico, grego): em chinês, japonês e tailandês partir é normal. */
        fun alfabetica(c: Char): Boolean = c.isLetter() && Character.UnicodeScript.of(c.code) in
            setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK)

        val SEM_LETRAS_PT = setOf("en", "de", "fi", "ar", "ru")
        val PORTUGUES = Regex("[ãõçÃÕÇ]|\\b(não|você|também|então|nenhum|nenhuma|agora|ligar|desligar|configurações|ajuda)\\b", RegexOption.IGNORE_CASE)
        fun idiomaDaTela(a: Activity): String = a.resources.configuration.locales[0].language

        val REPROVAM = listOf("CONTRASTE ", "LETRA PEQUENA ", "FOCO INVISÍVEL ", "SEM NOME PARA O TALKBACK ", "TEXTO CORTADO ", "PALAVRA PARTIDA ", "ALVO PEQUENO ",
            "NOME SÓ SÍMBOLO ", "NOME REPETIDO ", "SEM PAPEL ", "PORTUGUÊS NO TEXTO ")
        /** Classes que o leitor de tela fala como "nada em especial": um clicável assim não diz que é botão. */
        val PAPEL_GENERICO = setOf("android.widget.TextView", "android.view.View", "android.widget.LinearLayout",
            "android.widget.FrameLayout", "android.widget.RelativeLayout", "android.widget.ImageView", "android.view.ViewGroup")
        /** Quantos focáveis de cada tela recebem o foco na medida (o resto da lista usa o mesmo desenho). */
        private const val MAX_FOCO = 10
        /** Menos pontos que isso mudando com o foco = invisível (2x: 150 pontos são ~37 dp², um risco de 1 dp por 37 dp). */
        private const val MIN_PONTOS_FOCO = 150

        /**
         * O tamanho que a tela mostra: onde o texto usa AbsoluteSizeSpan (título e detalhe na mesma linha, como Cenas,
         * Rotinas, Teclas e Diagnóstico), vale o menor span; o tamanho base do TextView (14 sp, nunca definido) não
         * aparece e acusava 14 sp onde a tela mostra 18 e 20 (varredura de design, 01/12/2026).
         */
        private fun tamanhoVisto(t: TextView, dp: Float): Float {
            val spans = (t.text as? android.text.Spanned)?.let { it.getSpans(0, it.length, android.text.style.AbsoluteSizeSpan::class.java) }
            if (spans.isNullOrEmpty()) return t.textSize
            return spans.minOf { if (it.dip) it.size * dp else it.size.toFloat() }
        }

        /** A escala declarada no app: os 5 papéis de [br.paulo.tvlauncher.Estilo.Papel] + os tamanhos de leitura de [br.paulo.tvlauncher.Estilo.Leitura]. */
        val ESCALA: Set<Float> by lazy {
            br.paulo.tvlauncher.Estilo.Papel.entries.map { it.sp }.toSet() +
                br.paulo.tvlauncher.Estilo.Leitura::class.java.declaredFields.filter { it.type == java.lang.Float.TYPE }
                    .map { it.isAccessible = true; it.getFloat(null) }
        }
    }
}
