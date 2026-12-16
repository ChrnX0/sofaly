package br.paulo.tvlauncher.player

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Cópia binária do catálogo de filmes e séries (e, desde a mesma data, dos canais) ao lado do JSON (`<conta>.filmes.json.bin`), só para ABRIR mais rápido
 * (15/12/2026). Na Sala, com o processo do player frio, Filmes ficava 3,6 s em "Carregando": 3,3 s eram ler os 22.834
 * filmes do JSON (um caractere por vez e um JSONObject por filme). A Busca, no processo principal, pagava o mesmo.
 *
 * O JSON continua sendo a verdade: é ele que o download grava. Esta cópia guarda o tamanho e a data do JSON de que
 * saiu e só vale enquanto os dois batem; se o JSON mudou (download novo, conta mudou de endereço, pen drive), a cópia é
 * ignorada e refeita na próxima leitura do JSON. Arquivo estragado ou de outro formato = null (lê o JSON, como antes).
 * Pura (só java.io), testada em CatalogBinTest.
 */
object CatalogBin {
    private const val MAGIC = 0x53464342   // "SFCB"
    private const val VERSAO = 1
    private const val FILMES = 1
    private const val SERIES = 2
    private const val CANAIS = 3
    /** Canais cujo guia repetido já sai limpo pela regra gravada no cabeçalho (ver [lerCanaisComGuia]). */
    private const val CANAIS_LIMPOS = 4
    private const val FIM = 0x46494D21      // "FIM!": a cópia foi escrita até o fim
    private const val MAX_ITENS = 1_000_000

    fun arquivo(json: File) = File(json.path + ".bin")

    /** A marca do JSON (tamanho, data) para gravar a cópia: pegue ANTES de ler o JSON, para nunca selar conteúdo velho com data nova. */
    fun marca(json: File): Pair<Long, Long> = json.length() to json.lastModified()

    fun lerFilmes(json: File, fonteId: String): List<Filme>? = ler(json, FILMES) { d, unico ->
        Filme(d.readUTF(), fonteId, d.readUTF(), unico(d.readUTF()), d.readUTF(), d.readFloat().takeIf { it > 0f },
            d.readInt().takeIf { it > 0 }, unico(d.readUTF()), d.readLong(), d.readInt().takeIf { it > 0 })
    }

    fun lerSeries(json: File, fonteId: String): List<Serie>? = ler(json, SERIES) { d, unico ->
        Serie(d.readUTF(), fonteId, d.readUTF(), unico(d.readUTF()), d.readUTF(), d.readFloat().takeIf { it > 0f },
            d.readInt().takeIf { it > 0 }, d.readLong(), d.readInt().takeIf { it > 0 })
    }

    /**
     * Canais da TV ao vivo (`<conta>.canais.json` / `<conta>.m3u-canais.json`, 15/12/2026): guarda os campos do JSON como
     * estão, sem o endereço remontado; quem lê passa por [PlayerDados.canaisDeGuardados], como na leitura do JSON. Na Sala,
     * os 2792 canais custavam ~450 ms a cada abertura da TV ao vivo com o processo do player frio.
     */
    fun lerCanais(json: File): List<PlayerDados.CanalGuardado>? = lerCanaisComGuia(json)?.guardados

    /**
     * Os canais da cópia e se o guia repetido JÁ está limpo neles ([guiaLimpo], 15/12/2026). A lista baixada passa por
     * [SharedGuideId.clean] antes de ser gravada, e limpar de novo dá a mesma lista; mesmo assim a abertura refazia a
     * limpeza a cada vez: na Sala, 163-181 ms dos ~330 ms de montar os 2792 canais. Quem grava a cópia (em segundo plano)
     * confere com a regra atual e marca; quem lê pula a limpeza só se a marca for da regra de agora ([SharedGuideId.REGRA]).
     */
    class Canais(val guardados: List<PlayerDados.CanalGuardado>, val guiaLimpo: Boolean)

    fun lerCanaisComGuia(json: File): Canais? {
        var limpo = false
        val l = ler(json, intArrayOf(CANAIS, CANAIS_LIMPOS), { tipo, d -> limpo = tipo == CANAIS_LIMPOS && d.readInt() == SharedGuideId.REGRA }) { d, unico ->
            PlayerDados.CanalGuardado(d.readUTF(), d.readUTF(), d.readInt(), unico(d.readUTF()), d.readUTF(), d.readUTF(),
                d.readUTF(), unico(d.readUTF()), d.readInt(), d.readLong(), d.readUTF())
        } ?: return null
        return Canais(l, limpo)
    }

    /** [guiaLimpo]: por padrão confere aqui (custa a limpeza uma vez, em segundo plano, em vez de a cada abertura). */
    fun gravarCanais(
        json: File, marca: Pair<Long, Long>, l: List<PlayerDados.CanalGuardado>, guiaLimpo: Boolean = PlayerDados.guiaJaLimpo(l),
    ): Boolean = gravar(json, marca, if (guiaLimpo) CANAIS_LIMPOS else CANAIS, l, { d -> if (guiaLimpo) d.writeInt(SharedGuideId.REGRA) }) { d, c ->
        d.writeUTF(c.id); d.writeUTF(c.nome); d.writeInt(c.numero); d.writeUTF(c.grupo); d.writeUTF(c.logo); d.writeUTF(c.url)
        d.writeUTF(c.guia); d.writeUTF(c.ua); d.writeInt(c.arq); d.writeLong(c.add); d.writeUTF(c.dg)
    }

    fun gravarFilmes(json: File, marca: Pair<Long, Long>, l: List<Filme>): Boolean = gravar(json, marca, FILMES, l) { d, f ->
        d.writeUTF(f.id); d.writeUTF(f.nome); d.writeUTF(f.grupo); d.writeUTF(f.capa); d.writeFloat(f.nota ?: 0f)
        d.writeInt(f.ano ?: 0); d.writeUTF(f.extensao); d.writeLong(f.adicionado); d.writeInt(f.tmdb ?: 0)
    }

    fun gravarSeries(json: File, marca: Pair<Long, Long>, l: List<Serie>): Boolean = gravar(json, marca, SERIES, l) { d, s ->
        d.writeUTF(s.id); d.writeUTF(s.nome); d.writeUTF(s.grupo); d.writeUTF(s.capa); d.writeFloat(s.nota ?: 0f)
        d.writeInt(s.ano ?: 0); d.writeLong(s.atualizada); d.writeInt(s.tmdb ?: 0)
    }

    private fun <T> ler(json: File, tipo: Int, item: (DataInputStream, (String) -> String) -> T): List<T>? =
        ler(json, intArrayOf(tipo), null, item)

    /** [extra]: o que o tipo lido guarda depois da marca (o leitor de canais lê ali a regra do guia). */
    private fun <T> ler(
        json: File, tipos: IntArray, extra: ((Int, DataInputStream) -> Unit)?, item: (DataInputStream, (String) -> String) -> T,
    ): List<T>? {
        val bin = arquivo(json)
        if (!bin.exists() || !json.exists()) return null
        val (tamanho, data) = marca(json)
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(bin), 128 * 1024)).use { d ->
                if (d.readInt() != MAGIC || d.readInt() != VERSAO) return null
                val tipo = d.readInt()
                if (tipo !in tipos) return null
                if (d.readLong() != tamanho || d.readLong() != data) return null
                extra?.invoke(tipo, d)
                val n = d.readInt()
                if (n !in 0..MAX_ITENS) return null
                // Uma só cópia de cada categoria e extensão, como na leitura do JSON.
                val unicos = HashMap<String, String>()
                val unico = { t: String -> unicos.getOrPut(t) { t } }
                val saida = ArrayList<T>(n)
                repeat(n) { saida += item(d, unico) }
                if (d.readInt() != FIM) return null
                saida
            }
        }.getOrNull()
    }

    private fun <T> gravar(json: File, marca: Pair<Long, Long>, tipo: Int, l: List<T>, item: (DataOutputStream, T) -> Unit): Boolean =
        gravar(json, marca, tipo, l, null, item)

    private fun <T> gravar(
        json: File, marca: Pair<Long, Long>, tipo: Int, l: List<T>, extra: ((DataOutputStream) -> Unit)?, item: (DataOutputStream, T) -> Unit,
    ): Boolean {
        val bin = arquivo(json)
        val tmp = File(bin.path + ".tmp-" + java.util.UUID.randomUUID().toString().take(8))
        return runCatching {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 128 * 1024)).use { d ->
                d.writeInt(MAGIC); d.writeInt(VERSAO); d.writeInt(tipo); d.writeLong(marca.first); d.writeLong(marca.second)
                extra?.invoke(d)
                d.writeInt(l.size)
                l.forEach { item(d, it) }
                d.writeInt(FIM)
            }
            tmp.renameTo(bin).also { if (!it) tmp.delete() }
        }.onFailure { tmp.delete() }.getOrDefault(false)
    }
}
