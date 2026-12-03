package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.Fundo
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaMetadataRetriever
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import br.paulo.tvlauncher.panel.PainelArquivos
import br.paulo.tvlauncher.settings.CorDoFundo
import br.paulo.tvlauncher.settings.Tema
import java.io.File
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.image.SampleSize

/**
 * O fundo do tema "Meu fundo" ([Tema.MEU], [FundoMeuRegras]): foto, GIF ou vídeo escolhido pela pessoa.
 *
 * Cuidados (ressalvas do plano):
 *  - O vídeo e o GIF só andam com a HOME visível: [onWindowVisibilityChanged] pausa quando outra tela cobre a HOME ou
 *    a TV dorme. Assim não gastam CPU/bateria fora da HOME e não seguram a tela acesa (o protetor começa normalmente).
 *  - Vídeo sem som, em laço, pelo motor leve [VideoLayer] (camada de vídeo da TV, decodificador de hardware).
 *  - Imagem decodificada já reduzida ao tamanho da tela ([FundoMeuRegras.amostragem]): uma foto de 12 MP não ocupa
 *    48 MB num aparelho de 2 GB.
 *  - Arquivo apagado ou ilegível: fica preto e a HOME segue (nada aqui pode derrubar o launcher).
 */
class FundoMeu(ctx: Context, private val emSegundoPlano: (() -> Unit) -> Unit, escolhido: File? = null) : FrameLayout(ctx), FundoVivo {
    /** [escolhido]: um arquivo que não é o "Meu fundo" da home (o do descanso, ou um item das fotos e vídeos passando). */
    private val arquivo: File? = escolhido ?: FundoMeuDados.arquivo(ctx)
    /**
     * A cor de foco da HOME ([CorDoFundo]) sai só do "Meu fundo" da home. Antes, cada foto ou vídeo do descanso também
     * a gravava, e depois de horas de descanso o foco da HOME ficava com a cor da última foto que passou (caça 01/12).
     */
    private val guardaCor = escolhido == null
    private val tipo = arquivo?.let { FundoMeuRegras.tipo(it.name) }
    private var imagem: ImageView? = null
    private var animada: AnimatedImageDrawable? = null
    private var video: VideoLayer? = null

    /** Chamado uma vez, na thread da tela, quando a imagem já está desenhável (ou falhou): o descanso só começa a fusão depois disso. */
    var aoPronto: (() -> Unit)? = null

    /**
     * Vídeo: chamado na thread da tela quando o 1º quadro APARECEU (um vídeo que o tocador recusa nunca chama). O descanso conta
     * por aqui se o vídeo tocou de verdade (lição SLEEP_VIDEO_NEVER_PLAYED), não pelo nome do arquivo.
     */
    var aoVideoTocou: (() -> Unit)? = null

    /** Filtro de brilho/contraste: o criarFundo usa como pintura da camada de hardware (null = sem filtro). */
    val pintura: Paint? = if (escolhido != null) null else FundoMeuRegras.matriz(FundoMeuDados.brilho(ctx), FundoMeuDados.contraste(ctx))?.let {
        Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(it)) }
    }

    init {
        when (tipo) {
            FundoMeuRegras.Tipo.IMAGEM, FundoMeuRegras.Tipo.ANIMADA -> montarImagem()
            FundoMeuRegras.Tipo.VIDEO -> montarVideo()
            null -> {}
        }
    }

    override fun atualizar(e: EstadoCeu) {}   // o fundo é da pessoa: não muda com o céu

    private fun montarImagem() {
        val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        imagem = iv
        addView(iv, LayoutParams(-1, -1))
        val f = arquivo ?: return
        val app = context.applicationContext
        val dm = resources.displayMetrics
        emSegundoPlano {
            val d = runCatching {
                if (tipo == FundoMeuRegras.Tipo.ANIMADA) {
                    // Cor do foco: o 1º quadro, já pequeno (antes o GIF não guardava cor e a borda ficava com a da Galeria).
                    // Só no "Meu fundo" da home: no descanso o quadro era decodificado e jogado fora.
                    if (guardaCor) runCatching {
                        Images.decodeFile("home/FundoMeu", f.path, BitmapFactory.Options().apply { inSampleSize = 8 })
                            ?.let { CorDoFundo.guardar(app, it); it.recycle() }
                    }
                    // Reduzido ao tamanho da tela, como a foto: um GIF 4K inteiro não cabe na HOME de uma TV de 32 bits.
                    Images.decodeDrawable("home/FundoMeu", ImageDecoder.createSource(f)) { dec, info, _ ->
                        dec.setTargetSampleSize(FundoMeuRegras.amostragem(info.size.width, info.size.height, FundoMeuRegras.alvo(dm.widthPixels), FundoMeuRegras.alvoAlt(dm.heightPixels)))
                    }
                } else {
                    // No máximo 1920x1080, e ENCOLHIDO até esse tamanho (exactTarget): uma foto 2560x1440 ficava inteira na
                    // memória (14 MB, Sala 02/12/2026) porque a metade dela (1280x720) já não cobria a tela.
                    val bmp = Images.decodeSized("home/FundoMeu", f.path, SampleSize.Mode.BOTH_SIDES_HALF,
                        FundoMeuRegras.alvo(dm.widthPixels), FundoMeuRegras.alvoAlt(dm.heightPixels), exactTarget = true)
                    if (guardaCor) bmp?.let { runCatching { CorDoFundo.guardar(app, it) } }
                    bmp?.let { android.graphics.drawable.BitmapDrawable(resources, it) }
                }
            }.getOrNull()
            post {
                if (d != null) {
                    iv.setImageDrawable(d)
                    (d as? AnimatedImageDrawable)?.let { a -> animada = a; if (windowVisibility == View.VISIBLE) a.start() }
                }
                aoPronto?.invoke(); aoPronto = null
            }
        }
    }

    private fun montarVideo() {
        val f = arquivo ?: return
        val app = context.applicationContext
        // Cor do fundo: o quadro do meio do vídeo, uma vez, fora da thread da tela. Só no "Meu fundo" da home ([guardaCor]):
        // num vídeo do descanso o quadro era decodificado (decodificador de hardware) e jogado fora, bem na hora em que o
        // VideoLayer abria o dele para o mesmo arquivo (caça r25).
        if (guardaCor) emSegundoPlano {
            runCatching {
                // Quadro já pequeno (a cor usa 24x24): o frameAtTime inteiro de um vídeo 4K ocupava ~33 MB.
                MediaMetadataRetriever().use { r ->
                    r.setDataSource(f.path)
                    r.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)?.let { CorDoFundo.guardar(app, it); it.recycle() }
                }
            }
        }
        // Motor leve (VideoLayer): camada de vídeo da TV, laço sem piscar, sem som. O brilho vira véu (a pintura de camada
        // não alcança um SurfaceView); o contraste não vale para vídeo.
        video = VideoLayer(context).apply {
            if (pintura != null) brilho(FundoMeuDados.brilho(context))
            aoPrimeiroQuadro = { aoVideoTocou?.invoke() }
            tocar(f)
        }
        addView(video, LayoutParams(-1, -1))
    }

    /** true quando este fundo é um vídeo (o criarFundo não põe camada de hardware nem desfoque nele). */
    val temVideo get() = tipo == FundoMeuRegras.Tipo.VIDEO

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        val visivel = v == View.VISIBLE
        animada?.let { if (visivel) it.start() else it.stop() }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animada?.stop()
    }

    /**
     * A foto saiu da tela de vez (o descanso trocou de item): larga o bitmap na hora. Sem isto a foto de antes ficava
     * na memória até o GC passar, e na troca duas fotos 1920x1200 somavam um pico acima de 200 MB (Sala 02/12/2026).
     * Só depois de tirar a view da tela: nada mais desenha este bitmap.
     */
    override fun soltar() {
        animada?.stop(); animada = null
        val d = imagem?.drawable
        imagem?.setImageDrawable(null)
        (d as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { if (!it.isRecycled) it.recycle() }
    }
}

/** Onde fica a escolha do "Meu fundo" (prefs "fundo_meu"). */
object FundoMeuDados {
    private const val PREFS = "fundo_meu"
    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun arquivo(ctx: Context): File? = p(ctx).getString("arquivo", null)?.let { File(it) }?.takeIf { it.isFile && it.canRead() }
    fun definirArquivo(ctx: Context, f: File?) = p(ctx).edit().putString("arquivo", f?.path).remove("link").apply()
    /** O link de onde veio o arquivo atual (fundo por link, [WallpaperLink]); null = arquivo escolhido na TV. */
    fun link(ctx: Context): String? = p(ctx).getString("link", null)?.takeIf { arquivo(ctx) != null }
    fun definirDoLink(ctx: Context, f: File, link: String) = p(ctx).edit().putString("arquivo", f.path).putString("link", link).apply()
    fun brilho(ctx: Context) = p(ctx).getInt("brilho", 0)
    fun contraste(ctx: Context) = p(ctx).getInt("contraste", 0)
    fun definirBrilho(ctx: Context, v: Int) = p(ctx).edit().putInt("brilho", v).apply()
    fun definirContraste(ctx: Context, v: Int) = p(ctx).edit().putInt("contraste", v).apply()
    /** Muda quando arquivo, brilho ou contraste mudam: a HOME se refaz ao voltar (MainActivity.onResume). */
    fun assinatura(ctx: Context) = "${arquivo(ctx)?.path}|${brilho(ctx)}|${contraste(ctx)}"

    /** Fotos, GIFs e vídeos das pastas comuns ([FundoMeuRegras.PASTAS]), os mais novos primeiro, no máximo 60. */
    fun candidatos(): List<File> {
        val raiz = PainelArquivos.raiz()
        val achados = ArrayList<File>()
        fun varrer(d: File, nivel: Int) {
            if (nivel > 2 || achados.size > 500) return
            d.listFiles()?.forEach { f ->
                if (f.name.startsWith(".")) return@forEach
                if (f.isDirectory) varrer(f, nivel + 1) else if (FundoMeuRegras.tipo(f.name) != null) achados += f
            }
        }
        FundoMeuRegras.PASTAS.forEach { varrer(File(raiz, it), 0) }
        return achados.sortedByDescending { it.lastModified() }.take(FundoMeuRegras.MAX_ARQUIVOS)
    }
}
