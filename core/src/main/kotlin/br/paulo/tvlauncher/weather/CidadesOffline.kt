package br.paulo.tvlauncher.weather

import android.content.Context
import java.io.BufferedReader
import java.io.FileNotFoundException
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Lista de cidades DENTRO do app (build da Play, 16/11/2026), no lugar do Nominatim e da busca de cidades da Open-Meteo:
 * os dois não servem a um app pago (Nominatim pede no máximo 1 pedido/s somando todos os usuários e desaconselha uso
 * comercial; a Open-Meteo grátis é só não comercial). Também substitui a localização pelo IP (ipwho.is, grátis só não
 * comercial): sem Wi-Fi do Android e sem cidade cadastrada, vale a maior cidade do fuso horário da TV.
 *
 * Dados: GeoNames (CC BY 4.0, crédito na tela de Licenças), montados por scripts/montar-cidades.py em
 * app/src/main/assets/cidades.tsv.gz (todo build desde 19/11/2026): o mundo com 15 mil habitantes ou mais e o Brasil com mil ou mais (~37 mil
 * cidades, ~1 MB). Ordem: da mais populosa para a menos, então o primeiro achado é o mais provável.
 * Nada sai da TV ao buscar uma cidade.
 */
object CidadesOffline {
    class Cidade(val nome: String, val apelidos: List<String>, val pais: String, val estado: String,
                 val lat: Double, val lon: Double, val populacao: Long, val fuso: String)

    @Volatile private var cache: List<Cidade>? = null

    /**
     * O arquivo no APK. O AGP DESCOMPACTA o .gz dos assets ao juntá-los e tira a extensão (mergeReleaseAssets/cidades.tsv,
     * 2,5 MB; conferido no APK da Play 484649, 03/12/2026): o "cidades.tsv.gz" nunca existiu no APK, a lista vinha vazia
     * e a Play ficava "sem localização" com o fuso certo; a busca por nome e o CEP também falhavam. Lê o texto puro e, se
     * um dia o .gz voltar a chegar inteiro, ele.
     */
    private fun abrir(ctx: Context): BufferedReader =
        try { ctx.assets.open(ARQUIVO).bufferedReader(Charsets.UTF_8) }
        catch (e: FileNotFoundException) { GZIPInputStream(ctx.assets.open("$ARQUIVO.gz")).bufferedReader(Charsets.UTF_8) }

    const val ARQUIVO = "cidades.tsv"

    /** A lista do APK (lida uma vez, ~37 mil linhas). Fora da thread da tela. */
    fun lista(ctx: Context): List<Cidade> = cache ?: synchronized(this) {
        cache ?: (try { abrir(ctx).use { linhas(it) } } catch (e: Exception) {
            android.util.Log.w("TvLauncher.Local", "lista de cidades ilegível: ${e.javaClass.simpleName}")
            emptyList()
        }).also { cache = it }
    }

    /** GZIP (o arquivo do repositório) ou texto puro (o que o APK traz): decide pelos 2 bytes mágicos 1f 8b (vindo do #1189). */
    fun texto(entrada: InputStream): BufferedReader {
        val b = java.io.BufferedInputStream(entrada)
        b.mark(2)
        val gz = b.read() == 0x1f && b.read() == 0x8b
        b.reset()
        return (if (gz) GZIPInputStream(b) else b).bufferedReader(Charsets.UTF_8)
    }

    /** O arquivo, comprimido ou não ([texto]). */
    fun ler(entrada: InputStream): List<Cidade> = linhas(texto(entrada))

    /** As linhas em texto (TSV), como saem do APK. */
    fun linhas(leitor: BufferedReader): List<Cidade> = leitor.useLines { linhas ->
        linhas.mapNotNull { linha(it) }.toList()
    }

    /** "São Paulo" -> "sao paulo": sem acento, minúsculo, só letras, números e espaço (o teclado da TV erra acento). */
    fun normalizar(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    /**
     * Busca por nome. Aceita "Cidade", "Cidade, Estado" ou "Cidade, País" (o que vem depois da vírgula filtra pelo
     * estado, pelo código do país ou pelo nome do país no idioma da TV). Ordem: nome exato, apelido exato (Londres,
     * Nova York), começo do nome. Entre iguais, a mais populosa.
     */
    fun buscar(lista: List<Cidade>, texto: String, idioma: Locale = Locale.getDefault()): Cidade? {
        val partes = texto.split(',').map { normalizar(it) }.filter { it.isNotEmpty() }
        val nome = partes.firstOrNull() ?: return null
        val filtro = partes.drop(1)
        fun passa(c: Cidade) = filtro.all { f ->
            normalizar(c.estado) == f || c.pais.equals(f, true) || normalizar(Locale("", c.pais).getDisplayCountry(idioma)) == f ||
                normalizar(Locale("", c.pais).getDisplayCountry(Locale.ENGLISH)) == f || siglaUf(c) == f
        }
        return lista.firstOrNull { normalizar(it.nome) == nome && passa(it) }
            ?: lista.firstOrNull { c -> c.apelidos.any { normalizar(it) == nome } && passa(c) }
            ?: lista.firstOrNull { normalizar(it.nome).startsWith(nome) && nome.length >= 3 && passa(it) }
    }

    /** A cidade do CEP (ViaCEP manda cidade e UF) na lista, para virar coordenada sem o Nominatim. */
    fun noBrasil(lista: List<Cidade>, cidade: String, uf: String): Cidade? {
        val n = normalizar(cidade); val u = uf.lowercase(Locale.ROOT)
        return lista.firstOrNull { it.pais == "BR" && normalizar(it.nome) == n && siglaUf(it) == u }
            ?: lista.firstOrNull { it.pais == "BR" && normalizar(it.nome) == n }
    }

    /** A maior cidade do fuso da TV ("America/Sao_Paulo" -> São Paulo): o palpite de lugar sem Wi-Fi e sem cadastro. */
    fun doFuso(lista: List<Cidade>, fuso: String): Cidade? = lista.firstOrNull { it.fuso == fuso }

    /**
     * O mesmo palpite sem carregar a lista inteira: lê o arquivo só até a primeira cidade do fuso (a mais populosa vem
     * antes) e não guarda nada. Para a reserva de coordenadas do céu (WeatherConfig), que não deve prender ~37 mil
     * cidades na memória de uma TV pequena. Fora da thread da tela.
     */
    fun doFusoSemGuardar(ctx: Context, fuso: String): Cidade? {
        cache?.let { return doFuso(it, fuso) }
        return try {
            abrir(ctx).use { doFusoNasLinhas(it, fuso) }
        } catch (e: Exception) { null }
    }

    /** Puro (CidadesOfflineTest): a primeira linha válida do fuso, comprimido ou não ([texto]), parando de ler ali. */
    fun doFusoEm(entrada: InputStream, fuso: String): Cidade? = doFusoNasLinhas(texto(entrada), fuso)

    /** O mesmo em texto (TSV), como sai do APK. */
    fun doFusoNasLinhas(leitor: BufferedReader, fuso: String): Cidade? =
        leitor.useLines { linhas ->
            linhas.mapNotNull { l ->
                val f = l.split('\t')
                if (f.size < 8 || f[7] != fuso) return@mapNotNull null
                Cidade(f[0], f[1].split(';').filter { it.isNotBlank() }, f[2], f[3],
                    f[4].toDoubleOrNull() ?: return@mapNotNull null, f[5].toDoubleOrNull() ?: return@mapNotNull null,
                    f[6].toLongOrNull() ?: 0, f[7])
            }.firstOrNull()
        }

    /**
     * A cidade do ponto (caça 03/12/2026: a previsão não dizia de onde era quando o lugar vinha do Wi-Fi do Android).
     * Não é a mais perto pura: o GeoNames traz bairros ("Sé", "Yoyogi") a 300 m do centro da cidade. Vale a menor
     * distância dividida pela raiz da população, com piso de 2 km (o build da Play arredonda o ponto a ~1 km): no centro
     * de São Paulo dá São Paulo, em Niterói ou Guarulhos dá a própria cidade. Nada a mais de [maxKm]: null.
     */
    fun maisPerto(cidades: Sequence<Cidade>, lat: Double, lon: Double, maxKm: Double = 50.0): Cidade? {
        val janela = maxKm / 111.0   // graus de latitude: descarta de cara o que está longe
        var melhor: Cidade? = null; var nota = Double.MAX_VALUE
        for (c in cidades) {
            if (Math.abs(c.lat - lat) > janela) continue
            val d = km(lat, lon, c.lat, c.lon)
            if (d > maxKm) continue
            val n = Math.max(d, 2.0) / Math.sqrt(Math.max(c.populacao, 1L).toDouble())
            if (n < nota) { nota = n; melhor = c }
        }
        return melhor
    }

    fun maisPerto(lista: List<Cidade>, lat: Double, lon: Double, maxKm: Double = 50.0): Cidade? = maisPerto(lista.asSequence(), lat, lon, maxKm)

    /** O mesmo lendo o arquivo sem guardar a lista (como [doFusoSemGuardar]): a tela da previsão não prende ~37 mil cidades. */
    fun maisPertoEm(entrada: InputStream, lat: Double, lon: Double, maxKm: Double = 50.0): Cidade? =
        maisPertoNasLinhas(texto(entrada), lat, lon, maxKm)

    /** O mesmo em texto (TSV), como sai do APK ([abrir]). */
    fun maisPertoNasLinhas(leitor: BufferedReader, lat: Double, lon: Double, maxKm: Double = 50.0): Cidade? =
        leitor.useLines { linhas -> maisPerto(linhas.mapNotNull { linha(it) }, lat, lon, maxKm) }

    @Volatile private var ultimoPerto: Triple<Double, Double, Cidade?>? = null

    /** [maisPerto] na TV: usa a lista se já está carregada, senão lê o arquivo; lembra o último ponto. Fora da thread da tela. */
    fun maisPertoSemGuardar(ctx: Context, lat: Double, lon: Double): Cidade? {
        ultimoPerto?.let { (la, lo, c) -> if (la == lat && lo == lon) return c }
        val lista = cache
        val c = if (lista != null) maisPerto(lista, lat, lon) else try {
            maisPertoNasLinhas(abrir(ctx), lat, lon)
        } catch (e: Exception) { null }
        ultimoPerto = Triple(lat, lon, c)
        return c
    }

    /** Distância aproximada em km (Localizacao.km usa esta; boa para dezenas de km). */
    fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val x = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2))
        val y = Math.toRadians(lat2 - lat1)
        return Math.sqrt(x * x + y * y) * 6371.0
    }

    private fun linha(l: String): Cidade? {
        val f = l.split('\t')
        if (f.size < 8) return null
        return Cidade(f[0], f[1].split(';').filter { it.isNotBlank() }, f[2], f[3],
            f[4].toDoubleOrNull() ?: return null, f[5].toDoubleOrNull() ?: return null, f[6].toLongOrNull() ?: 0, f[7])
    }

    /** "Campinas, São Paulo, Brasil" no idioma da TV (o mesmo jeito da busca antiga). */
    fun rotulo(c: Cidade, idioma: Locale = Locale.getDefault()): String =
        listOf(c.nome, c.estado.takeIf { it.isNotEmpty() && it != c.nome }, Locale("", c.pais).getDisplayCountry(idioma).takeIf { it.isNotEmpty() })
            .filterNotNull().joinToString(", ")

    // Estados do Brasil no GeoNames vêm por nome; o ViaCEP manda a sigla.
    private val UFS = mapOf("acre" to "ac", "alagoas" to "al", "amapa" to "ap", "amazonas" to "am", "bahia" to "ba", "ceara" to "ce",
        "federal district" to "df", "distrito federal" to "df", "espirito santo" to "es", "goias" to "go", "maranhao" to "ma",
        "mato grosso" to "mt", "mato grosso do sul" to "ms", "minas gerais" to "mg", "para" to "pa", "paraiba" to "pb", "parana" to "pr",
        "pernambuco" to "pe", "piaui" to "pi", "rio de janeiro" to "rj", "rio grande do norte" to "rn", "rio grande do sul" to "rs",
        "rondonia" to "ro", "roraima" to "rr", "santa catarina" to "sc", "sao paulo" to "sp", "sergipe" to "se", "tocantins" to "to")

    private fun siglaUf(c: Cidade): String? = if (c.pais == "BR") UFS[normalizar(c.estado)] else null
}
