package br.paulo.tvlauncher.home

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.image.Images
import java.io.File

/**
 * As cópias de ícones guardadas dentro do launcher (PNG em filesDir/icon-cache/<pacote>/<nome>.png) e a lista de
 * pacotes de ícones que nós congelamos. Era a parte de disco do IconPackFreezer; desceu para o :system na refatoração G
 * (01/12/2026) para o "abre só quando chamado" (OnDemandTv) e a foto de fábrica (FactoryBaseline) usarem sem o :app.
 * O IconPackFreezer continua dono de congelar e descongelar e chama daqui.
 */
object IconCache {
    /** Prefs dos pacotes de ícones congelados por nós (pacote -> nome). Não mudar: é o arquivo de sempre. */
    const val FROZEN_PREFS = "icon_pack_frozen"
    /** px da cópia: o maior ícone da cruz (112 dp) numa TV xhdpi cabe com folga. */
    const val SIDE = 192

    private fun file(ctx: Context, pkg: String, name: String) = File(File(ctx.filesDir, "icon-cache/$pkg"), "$name.png")

    /** A cópia guardada do ícone [name] do pacote, ou null. */
    fun copy(ctx: Context, pkg: String, name: String): Drawable? {
        val f = file(ctx, pkg, name)
        if (!f.isFile) return null
        return Images.decodeFile("home/IconCache", f.path)?.let { BitmapDrawable(ctx.resources, it) }
    }

    /** Guarda a cópia (PNG [SIDE] x [SIDE]). Silencioso se falhar: na próxima vez lê do pacote de novo. */
    fun save(ctx: Context, pkg: String, name: String, d: Drawable) {
        runCatching {
            val bmp = Images.create("home/IconCache", SIDE, SIDE, Bitmap.Config.ARGB_8888)
            d.mutate().setBounds(0, 0, SIDE, SIDE); d.draw(Canvas(bmp))
            val f = file(ctx, pkg, name).apply { parentFile?.mkdirs() }
            val tmp = File(f.path + ".part")
            val gravou = tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            // disco cheio: compress() devolve false com o PNG pela metade, e o ícone cortado ficava para sempre (caça 02/12/2026)
            if (!gravou || tmp.length() == 0L || !tmp.renameTo(f)) tmp.delete()
        }
    }

    /** Pacotes de ícones que NÓS congelamos e ainda estão instalados (pacote -> nome). */
    fun frozenPacks(ctx: Context): List<Pair<String, String>> =
        ctx.getSharedPreferences(FROZEN_PREFS, Context.MODE_PRIVATE).all.mapNotNull { (k, v) ->
            if (!installed(ctx, k)) null else k to (v as? String ?: k)
        }

    private fun installed(ctx: Context, p: String) =
        runCatching { ctx.packageManager.getApplicationInfo(p, PackageManager.MATCH_DISABLED_COMPONENTS); true }.getOrDefault(false)
}
