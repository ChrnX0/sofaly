package br.paulo.tvlauncher.parts

import br.paulo.tvlauncher.optText
import org.json.JSONObject

/**
 * Lógica pura das partes sob demanda (refatoração G, 27/11/2026). O Release publica, além do APK cheio de sempre, os
 * APKs da base e das partes e um `parts.json` que os descreve (feito pelo release.yml a partir de app/build/outputs/parts):
 *
 * ```
 * {"versionCode": 476305, "files": [
 *   {"name": "part-base.apk", "split": "base", "abi": "", "sha256": "…", "size": 25067008},
 *   {"name": "part-base-armeabi_v7a.apk", "split": "base", "abi": "armeabi-v7a", "sha256": "…", "size": 5337088}, …]}
 * ```
 *
 * "abi" vazio = o APK que vale para as duas arquiteturas (o "master" do bundletool: igual byte a byte nas duas).
 * Os nomes começam por "part-" de propósito: o Atualizador antigo procura nomes exatos (sofaly-launcher*.apk) e nunca
 * pega um destes.
 */
object PartsPlan {
    const val INDEX = "parts.json"
    const val BASE = "base"
    val KNOWN = setOf(BASE, "translate", "tunnel")
    val ABIS = setOf("armeabi-v7a", "arm64-v8a")

    data class File(val name: String, val split: String, val abi: String, val sha256: String, val size: Long)
    data class Index(val versionCode: Long, val files: List<File>)

    private val NOME = Regex("part-[a-z0-9_-]+\\.apk")
    private val SHA = Regex("[0-9a-f]{64}")
    /** Nome de parte (conhecida ou de um Release mais novo): o mesmo alfabeto do bundletool. */
    private val PARTE = Regex("[a-z][a-z0-9_]{0,40}")
    /** Nenhum APK nosso passa disso (a base inteira tem ~24 MB); protege o disco de um índice estranho. */
    const val MAX_SIZE = 96L * 1024 * 1024

    /**
     * Lê o índice; null se qualquer entrada for estranha (nome, nome de parte, arquitetura, sha, tamanho) ou repetida.
     * Parte que esta versão não conhece (de um Release mais novo, ex.: ffmpeg) é deixada de fora, sem derrubar o índice,
     * SÓ quando todas as entradas dela dizem `"onDemand": true` (o parts-publish.py escreve isso a partir do
     * `<dist:on-demand/>` do manifesto da parte): o app novo abre sem ela. Parte desconhecida sem essa marca (ou com
     * false) = null, e a TV leva o APK cheio: instalar a base sem uma parte de que ela precisa derrubaria o launcher a
     * cada abertura. Antes de 02/12/2026 qualquer parte nova mandava toda TV com o leitor velho ao APK cheio.
     */
    fun parse(text: String): Index? = try {
        var sobDemanda: Set<File> = emptySet()
        val o = JSONObject(text)
        val code = o.getLong("versionCode")
        val arr = o.getJSONArray("files")
        val files = (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            val file = File(f.getString("name"), f.getString("split"), f.optText("abi", ""), f.getString("sha256").lowercase(), f.getLong("size"))
            // Só o valor booleano true marca a parte como sob demanda (o texto "true" ou 1 não valem).
            file to (f.opt("onDemand") == true)
        }.let { lidos -> lidos.map { it.first }.also { sobDemanda = lidos.filter { it.second }.map { it.first }.toSet() } }
        val ok = code > 0 && files.isNotEmpty() && files.all {
            NOME.matches(it.name) && PARTE.matches(it.split) && (it.abi.isEmpty() || it.abi in ABIS) && SHA.matches(it.sha256) &&
                it.size in 1..MAX_SIZE
        } && files.map { it.name }.toSet().size == files.size && files.map { it.split to it.abi }.toSet().size == files.size
        val desconhecidas = files.filter { it.split !in KNOWN }
        val conhecidas = files.filter { it.split in KNOWN }
        if (ok && conhecidas.isNotEmpty() && desconhecidas.all { it in sobDemanda }) Index(code, conhecidas) else null
    } catch (_: Exception) { null }

    /**
     * Os arquivos para instalar [parts] (além da base, que vai sempre) numa TV de arquitetura [abi]: para cada uma, o
     * APK comum e o da arquitetura. Null se faltar algum (Release incompleto): aí vale o APK cheio.
     */
    fun files(index: Index, abi: String, parts: Set<String>): List<File>? {
        if (abi !in ABIS) return null
        val wanted = listOf(BASE) + parts.filter { it != BASE }.sorted()
        if (wanted.any { it !in KNOWN }) return null
        val out = ArrayList<File>()
        for (split in wanted) {
            out += index.files.firstOrNull { it.split == split && it.abi.isEmpty() } ?: return null
            out += index.files.firstOrNull { it.split == split && it.abi == abi } ?: return null
        }
        return out
    }

    /**
     * Quais partes uma atualização leva. Instalada como partes: as que já estão (o Android apagaria as que não vierem)
     * mais as em uso. No APK cheio: só as em uso; as outras vêm sob demanda quando alguém liga a função.
     * [installedSplits] = `splitNames` do PackageManager (inclui os de arquitetura, como "config.arm64_v8a").
     */
    fun keep(installedSplits: Collection<String>, inUse: Set<String>): Set<String> =
        (installedSplits.filter { it in KNOWN && it != BASE } + inUse.filter { it in KNOWN && it != BASE }).toSortedSet()

    /**
     * true se a TV tem instalada uma parte que esta versão não conhece (veio de uma versão mais nova, e alguém voltou a
     * uma mais velha por `commit=`). [keep] a deixaria de fora e o Android a apagaria na atualização por partes; o
     * Atualizador leva então o APK cheio, que traz tudo. Split de arquitetura conta pela parte dona: "config.arm64_v8a"
     * é da base, "translate.config.arm64_v8a" é do translate.
     */
    fun hasUnknown(installedSplits: Collection<String>): Boolean =
        installedSplits.any { !it.startsWith("config.") && it.substringBefore(".config.") !in KNOWN }

    /** Arquitetura do processo, no nome que o bundletool usa nas pastas ("armeabi-v7a" / "arm64-v8a"). */
    fun abi(is64: Boolean): String = if (is64) "arm64-v8a" else "armeabi-v7a"
}
