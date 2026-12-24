package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.safeSummary
import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.resources.R
import java.io.File

/**
 * Fonte do launcher (21/11/2026, item 1 do plano para passar o Projectivy: "Ajuste fino").
 *
 * Porquê: a letra é metade da cara de uma tela; o Projectivy deixa trocar, a Sofaly só tinha a Nunito.
 * Para quê: cada casa escolhe a letra que lê melhor. A Atkinson Hyperlegible foi desenhada para baixa visão (o nosso
 * público inclui idosos) e a Lexend para leitura rápida; as outras são gosto.
 * Como: uma lista CURADA de fontes do Google Fonts (todas OFL, legíveis a 3 m). A Nunito vem no APK; as outras baixam
 * do repositório oficial google/fonts na primeira escolha (100 KB a 900 KB) e ficam em filesDir/fonts. Funciona sem os
 * serviços do Google (Fire TV). Quem usa a fonte: [Fontes.nunito] (125 chamadas no código) devolve a escolhida no peso
 * pedido, e [aplicarNaTela] troca a letra dos textos que só herdam a fonte do tema. Com a Nunito nada disso roda.
 * Liga com: Tamanho do texto (TamanhoTexto), Visuais prontos e o QR do visual (VisualCodigo leva a chave junto).
 */
object FontChoice {
    private const val TAG = "TvLauncher.Fonte"
    const val KEY = "font_family"
    /** Régua de estilo (22/11/2026, variação A escolhida pelo Paulo): a Roboto do próprio Android, sem baixar nada. */
    const val DEFAULT = "roboto"
    /** A Nunito embutida no APK (a de antes; a família do logo). */
    const val NUNITO = "nunito"

    /** id, nome para mostrar, caminho no google/fonts (null = embutida), true = serifa. */
    class Font(val id: String, val name: String, val path: String?)

    val FONTS = listOf(
        Font(DEFAULT, "Roboto", null),       // do sistema (Typeface.create): todos os pesos, de 100 a 900
        Font(NUNITO, "Nunito", null),
        Font("atkinson", "Atkinson Hyperlegible", "ofl/atkinsonhyperlegiblenext/AtkinsonHyperlegibleNext%5Bwght%5D.ttf"),
        Font("lexend", "Lexend", "ofl/lexend/Lexend%5Bwght%5D.ttf"),
        Font("inter", "Inter", "ofl/inter/Inter%5Bopsz,wght%5D.ttf"),
        Font("figtree", "Figtree", "ofl/figtree/Figtree%5Bwght%5D.ttf"),
        Font("outfit", "Outfit", "ofl/outfit/Outfit%5Bwght%5D.ttf"),
        Font("dmsans", "DM Sans", "ofl/dmsans/DMSans%5Bopsz,wght%5D.ttf"),
        Font("jakarta", "Plus Jakarta Sans", "ofl/plusjakartasans/PlusJakartaSans%5Bwght%5D.ttf"),
        Font("manrope", "Manrope", "ofl/manrope/Manrope%5Bwght%5D.ttf"),
        Font("rubik", "Rubik", "ofl/rubik/Rubik%5Bwght%5D.ttf"),
        Font("quicksand", "Quicksand", "ofl/quicksand/Quicksand%5Bwght%5D.ttf"),
        Font("comfortaa", "Comfortaa", "ofl/comfortaa/Comfortaa%5Bwght%5D.ttf"),
        Font("fredoka", "Fredoka", "ofl/fredoka/Fredoka%5Bwdth,wght%5D.ttf"),
        Font("spacegrotesk", "Space Grotesk", "ofl/spacegrotesk/SpaceGrotesk%5Bwght%5D.ttf"),
        Font("montserrat", "Montserrat", "ofl/montserrat/Montserrat%5Bwght%5D.ttf"),
        Font("lora", "Lora", "ofl/lora/Lora%5Bwght%5D.ttf"),
    )
    private const val BASE = "https://raw.githubusercontent.com/google/fonts/main/"
    private const val MAX_BYTES = 2_000_000

    fun byId(id: String) = FONTS.firstOrNull { it.id == id } ?: FONTS[0]
    fun currentId(ctx: Context) = byId(Extras.texto(ctx, KEY, DEFAULT)).id
    fun current(ctx: Context) = byId(currentId(ctx))

    private fun file(ctx: Context, f: Font) = File(File(ctx.filesDir, "fonts").apply { mkdirs() }, f.id + ".ttf")

    /** A fonte escolhida está pronta para usar (embutida, ou baixada). */
    fun ready(ctx: Context, f: Font = current(ctx)) = f.path == null || file(ctx, f).length() > 0

    /** Cabeçalho de TTF/OTF: 00 01 00 00, "true", "OTTO". Puro (FontChoiceTest): nunca grava uma página de erro como fonte. */
    fun looksLikeFont(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val h = (b[0].toInt() and 0xFF shl 24) or (b[1].toInt() and 0xFF shl 16) or (b[2].toInt() and 0xFF shl 8) or (b[3].toInt() and 0xFF)
        return h == 0x00010000 || h == 0x74727565 || h == 0x4F54544F
    }

    /**
     * Escolhe [id]. Se precisar baixar, baixa fora da tela e chama [pronto] (na thread da tela) com true/false.
     * A escolha só grava depois que o arquivo existe: sem internet, a TV continua com a fonte de antes.
     */
    fun choose(ctx: Context, id: String, pronto: (Boolean) -> Unit) {
        val f = byId(id)
        val app = ctx.applicationContext
        val pedido = ultimoPedido.incrementAndGet()
        if (ready(app, f)) { gravar(app, f); pronto(true); return }
        Fundo.rodar("fonte-${f.id}") {
            // Um de cada vez: dois OK seguidos na mesma fonte gravavam o mesmo arquivo provisório ao mesmo tempo.
            val ok = runCatching { synchronized(baixando) { ready(app, f) || baixar(app, f) } }.onFailure { Log.w(TAG, "baixar ${f.id}: ${it.safeSummary()}") }.getOrDefault(false)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                // Enquanto baixava, a pessoa escolheu outra: vale a última escolha, não a que chegou por último.
                if (pedido != ultimoPedido.get()) return@post
                if (ok) gravar(app, f)
                pronto(ok)
            }
        }
    }

    private val ultimoPedido = java.util.concurrent.atomic.AtomicInteger()
    private val baixando = Any()

    private fun gravar(ctx: Context, f: Font) {
        Extras.definirTexto(ctx, KEY, f.id)
        Fontes.limpar()
        synchronized(cache) { cache.clear() }
    }

    private fun baixar(ctx: Context, f: Font): Boolean {
        // Sem User-Agent nosso, como sempre foi (o do sistema).
        val bytes = Http.call(Http.Request(BASE + f.path, connectMs = 15_000, readMs = 30_000, userAgent = null)) { r ->
            // Lê no máximo MAX_BYTES + 1 (para saber que passou do limite): passou, vem null. Não readNBytes: ele só
            // existe do Android 13 em diante e no 10-12 derrubava a troca de fonte com NoSuchMethodError (lint, 24/11/2026).
            if (r.code != 200) null else r.bytes(MAX_BYTES, cut = false)
        } ?: return false
        if (!looksLikeFont(bytes)) return false
        val destino = file(ctx, f)
        val tmp = File(destino.path + ".tmp")
        tmp.writeBytes(bytes)
        return tmp.renameTo(destino)
    }

    private val cache = HashMap<String, Typeface>()

    /**
     * A fonte escolhida no peso pedido (escala da Nunito: até 450 = texto, até 550 = médio, acima = destaque), ou null
     * se for a Nunito ou se o arquivo sumiu (aí quem chamou usa a Nunito).
     */
    fun typeface(ctx: Context, peso: Int): Typeface? {
        val f = current(ctx)
        if (f.id == DEFAULT) return synchronized(cache) {
            val w = weight(peso)
            cache.getOrPut("roboto|$w") { Typeface.create(Typeface.SANS_SERIF, w, false) }
        }
        if (f.path == null) return null
        val arq = file(ctx, f)
        if (!arq.exists()) return null
        val w = weight(peso)
        return synchronized(cache) {
            cache.getOrPut("${f.id}|$w") {
                runCatching { Typeface.Builder(arq).setFontVariationSettings("'wght' $w").setWeight(w).build() }
                    .getOrDefault(Typeface.DEFAULT)
            }
        }
    }

    /**
     * O peso de verdade de um pedido. Régua de estilo (22/11/2026: "pesos leves, sem negrito"): o que pedia 500 vira
     * regular (400) e o que pedia negrito (600-800) vira médio (500); 300 e abaixo ficam finos. Assim as ~125 chamadas
     * antigas que pediam negrito ficam leves sem mexer em cada uma. A Nunito embutida só tem 600-800 e segue o dela. Puro.
     */
    fun weight(peso: Int) = when { peso <= 250 -> 200; peso <= 350 -> 300; peso <= 550 -> 400; else -> 500 }

    /**
     * Troca a letra dos textos que só herdaram a fonte do tema (não chamaram setTypeface). Roda a cada desenho novo da
     * tela, só quando há fonte escolhida; cada TextView é marcada para não ser trocada duas vezes.
     */
    fun aplicarNaTela(a: Activity) {
        if (current(a).id == NUNITO) return
        val raiz = a.window?.decorView ?: return
        // Uma vez por janela, sem segurar a Activity: recreate() preserva a janela, e um ouvinte por Activity nova (com a
        // Activity dentro) prendia cada tela recriada para sempre (retrato da Sala, 04/12/2026, WindowListeners).
        if (raiz.getTag(R.id.font_choice_listener) != null) return
        raiz.setTag(R.id.font_choice_listener, true)
        val app = a.applicationContext
        raiz.viewTreeObserver.addOnGlobalLayoutListener { trocar(app, raiz) }
    }

    private val MARCA = "font_choice".hashCode()

    private fun trocar(ctx: Context, v: View) {
        if (v is TextView && v.getTag(MARCA) == null) {
            v.setTag(MARCA, true)
            val atual = v.typeface
            // Só troca quem está na Nunito (padrão do tema) ou sem fonte: Fraunces do protetor, ícones etc. ficam.
            if (atual == null || atual == Typeface.DEFAULT || Fontes.ehNunito(atual)) {
                val peso = if (atual?.isBold == true) 800 else (if (android.os.Build.VERSION.SDK_INT >= 28) atual?.weight ?: 400 else 400)
                typeface(ctx, peso)?.let { v.typeface = it }
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) trocar(ctx, v.getChildAt(i))
    }
}
