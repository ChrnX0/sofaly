package br.paulo.tvlauncher.backup

import android.content.Context
import br.paulo.tvlauncher.ExternalStore
import org.json.JSONObject
import java.io.File

/**
 * Quanto o Sofaly ocupa, pasta por pasta (KB), no interno e no pen drive (`EXTRAS --es o storage_usage`).
 * Porquê: o Chromecast tem pouca memória e o shell não lê a pasta do app; sem medir, não dá para saber o que mandar
 * para o pen drive (ExternalStore). Só leitura.
 */
object StorageUsage {
    fun json(ctx: Context): JSONObject {
        val o = JSONObject()
        val dados = ctx.filesDir.parentFile
        o.put("interno", pastas(dados, 2))
        o.put("interno_livre_mb", ctx.filesDir.usableSpace / 1_048_576)
        val pen = ExternalStore.pen(ctx)
        o.put("pen", pen?.absolutePath ?: JSONObject.NULL)
        if (pen != null) {
            o.put("pen_livre_mb", pen.usableSpace / 1_048_576)
            pen.parentFile?.let { o.put("pen_uso", pastas(it, 2)) }   // files/ e cache/ do app no pen drive
        }
        return o
    }

    /** Tamanho (KB) de cada pasta até [nivel] de profundidade; só as de 64 KB ou mais, para caber na saída do adb. */
    private fun pastas(raiz: File?, nivel: Int): JSONObject {
        val o = JSONObject()
        fun andar(d: File, prefixo: String, n: Int) {
            for (f in d.listFiles().orEmpty().sortedBy { it.name }) {
                if (!f.isDirectory || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                val kb = tamanho(f) / 1024
                if (kb < 64) continue
                o.put(prefixo + f.name, kb)
                if (n > 1) andar(f, prefixo + f.name + "/", n - 1)
            }
        }
        raiz?.let { andar(it, "", nivel) }
        return o
    }

    private fun tamanho(f: File): Long =
        if (f.isFile) f.length() else f.listFiles().orEmpty().sumOf { tamanho(it) }
}
