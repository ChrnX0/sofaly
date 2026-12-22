package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.image.SampleSize
import br.paulo.tvlauncher.settings.Fontes
import java.io.File

/**
 * A imagem de cada perfil (ordem de preferência na doc de [Perfil]): foto, inicial num quadro grafite com toque de
 * laranja, ou ícone de pessoa. Saiu do [Perfil] (Refatoração G, 01/12/2026): é desenho de tela (Estilo, Fontes) e
 * prendia os dados do perfil no :app.
 */
object PerfilAvatar {
    private const val TAG = "TvLauncher.Perfil"

    /**
     * Cache dos avatares já desenhados (04/11/2026): o onResume da HOME redesenhava a bolinha toda vez — decodificar a
     * foto, recortar e escalar na thread da tela. A chave inclui o caminho e a data da foto, então trocar a foto por
     * adb (ou trocar de conta) gera chave nova e redesenha. Poucas contas na TV: o mapa fica pequeno.
     * Quem recebe o Bitmap não pode dar recycle() nele (hoje ninguém dá).
     */
    private val cacheAvatar = HashMap<String, Bitmap>()

    @Synchronized
    fun avatar(contexto: Context, lado: Int, conta: String? = Perfil.ativa(contexto), todas: List<String>? = null): Bitmap {
        if (conta != null) {
            // O nome antigo perfil.jpg é só da primeira conta GOOGLE: um perfil local nunca o herda (01/12/2026).
            val primeira = !Perfil.ehLocal(conta) && conta == (todas ?: Perfil.contas(contexto)).firstOrNull()
            val arquivo = acharFoto(contexto, conta, primeira)
            if (arquivo != null) {
                val chave = "$conta|$lado|${arquivo.path}|${arquivo.lastModified()}"
                cacheAvatar[chave]?.let { return it }
                carregarFoto(arquivo, lado)?.let { foto ->
                    cacheAvatar.keys.removeAll { it.startsWith("$conta|$lado|") }   // a versão velha desta foto
                    cacheAvatar[chave] = foto
                    return foto
                }
            }
        }
        // Perfil local: a inicial do nome da pessoa (do id "p-ana-x7k2" todo perfil viraria "P"). O cache é por letra
        // (cor e desenho só dependem dela), então renomear para outra inicial já gera chave nova.
        // Nome só de emoji não tem letra: fica o ícone de pessoa.
        val letra = if (conta != null && Perfil.ehLocal(conta)) Perfil.nome(contexto, conta).firstOrNull { it.isLetterOrDigit() }
            else conta?.firstOrNull()
        val inicial = letra?.uppercaseChar()?.toString() ?: ""
        return cacheAvatar.getOrPut("inicial|$inicial|$lado") { desenharInicial(inicial, lado) }
    }

    /**
     * Memória apertada (LauncherApp.onTrimMemory, etapa 5 da G, 02/12/2026): esquece os avatares. Só a referência, nunca
     * recycle(): o botão da HOME segura o dele e continua desenhando; o próximo [avatar] lê a foto (ou a inicial) de novo.
     */
    @Synchronized fun soltar() = cacheAvatar.clear()

    private fun acharFoto(contexto: Context, conta: String, primeira: Boolean): File? {
        val pasta = contexto.getExternalFilesDir(null) ?: return null
        val base = "perfil-" + Perfil.usuario(conta).lowercase()
        val nomes = mutableListOf("$base.jpg", "$base.jpeg", "$base.png")
        if (primeira) nomes += listOf("perfil.jpg", "perfil.jpeg", "perfil.png")   // nome antigo
        return nomes.map { File(pasta, it) }.firstOrNull { it.exists() }
    }

    private fun carregarFoto(arquivo: File, lado: Int): Bitmap? {
        return try {
            // 1º lê só o tamanho; 2º decodifica já reduzido (poupa RAM numa foto grande): cobre 2x o lado (potência de 2)
            // e o decodificador ajusta ao exato que ainda cobre 2x o lado, antes do recorte.
            val original = Images.decodeSized("family/PerfilAvatar", arquivo.path, SampleSize.Mode.BOTH_SIDES_HALF, lado * 2,
                exactTarget = true) ?: return null
            // Recorta o quadrado central e ajusta ao tamanho do botão. O recorte redondo é feito pela View.
            val menor = minOf(original.width, original.height)
            val quadrado = Images.create("family/PerfilAvatar", 
                original, (original.width - menor) / 2, (original.height - menor) / 2, menor, menor
            )
            Images.scaled("family/PerfilAvatar", quadrado, lado, lado, true)
        } catch (e: Exception) {
            Log.w(TAG, "foto invalida: ${e.safeSummary()}")
            null
        }
    }

    private fun desenharInicial(letra: String, lado: Int): Bitmap {
        val bitmap = Images.create("family/PerfilAvatar", lado, lado, Bitmap.Config.ARGB_8888)
        val tela = Canvas(bitmap)
        val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
        // Grafite com um toque de laranja pela letra (era verde/azul/roxo; 27/11/2026 só a paleta).
        tinta.color = br.paulo.tvlauncher.Estilo.corCapa(letra)
        tela.drawRect(0f, 0f, lado.toFloat(), lado.toFloat(), tinta)
        tinta.color = Color.WHITE
        if (letra.isNotEmpty()) {
            tinta.textSize = lado * 0.5f
            tinta.textAlign = Paint.Align.CENTER
            tinta.typeface = Fontes.nunito(500)
            val y = lado / 2f - (tinta.descent() + tinta.ascent()) / 2f   // centraliza na vertical
            tela.drawText(letra, lado / 2f, y, tinta)
        } else {
            // ícone de pessoa: cabeça + ombros
            tela.drawCircle(lado / 2f, lado * 0.38f, lado * 0.18f, tinta)
            tela.drawOval(RectF(lado * 0.22f, lado * 0.58f, lado * 0.78f, lado * 1.1f), tinta)
        }
        return bitmap
    }
}
