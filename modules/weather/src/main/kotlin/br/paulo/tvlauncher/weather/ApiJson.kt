package br.paulo.tvlauncher.weather

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * O leitor de JSON das APIs de fora (refatoração G, 02/12/2026): era o `Json` privado do [MetJson]; agora o MET e a
 * WeatherAPI ([WeatherApiJson]) usam o mesmo, e as próximas conversões também.
 * Campos novos da API não quebram a leitura; um número entre aspas ainda vira número (como o optDouble aceitava).
 */
object ApiJson {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * O texto inteiro de uma resposta como árvore JSON, aceitando tudo o que o JSONObject(texto)/JSONArray(texto) de antes
     * aceitava. Toda leitura tipada que começa do texto passa por aqui (nunca [json].parseToJsonElement/decodeFromString
     * direto).
     * Por quê (rodada 25, 02/12/2026): o kotlinx recusa o que o leitor do Android engolia, e a conversão para JSON tipado
     * fez respostas boas virarem "sem dados": BOM no começo (painéis Xtream em PHP; o [JsonEmFluxo] já pula), lixo depois
     * do valor (`{...} <!-- -->`, um segundo objeto, NUL), escapes como \' e \x, separador `;` ou `=>`, comentários.
     * Como: tira o BOM (como o JSONTokener) e lê com o kotlinx; se ele recusar, lê com o JSONTokener do Android (o mesmo
     * nextValue do JSONObject(texto), que ignora o que vem depois do valor) e converte. O kotlinx continua primeiro, então
     * o que ele já lia sai igual (os testes golden não mudam). Pela volta só passa objeto ou lista na raiz, como antes;
     * o resto (HTML, texto solto) lança a recusa do kotlinx.
     * Lança se nenhum dos dois ler (quem chama já trata, como tratava o JSONException).
     * Fora daqui de propósito: MET e WeatherAPI ([MetJson], [WeatherApiJson]) leem o texto direto e recusam JSON fora da
     * norma (#1018, WeatherApiSourceTest.jsonForaDaNormaRecusado); o JsonGateTest lista essas exceções.
     */
    fun parse(texto: String): JsonElement {
        val limpo = texto.removePrefix("\uFEFF")
        val erro = try {
            return json.parseToJsonElement(limpo)
        } catch (e: Exception) {
            e
        } catch (_: StackOverflowError) {
            // Aninhamento absurdo estoura a pilha do kotlinx também: vira exceção comum, que quem chama já pega.
            throw IllegalArgumentException("JSON fundo demais")
        }
        val v = try {
            JSONTokener(limpo).nextValue()
        } catch (_: Exception) {
            throw erro
        } catch (_: StackOverflowError) {
            throw erro   // aninhamento absurdo: o kotlinx já recusou, não derruba o app aqui
        }
        if (v !is JSONObject && v !is JSONArray) throw erro
        return try {
            arvore(v)
        } catch (_: StackOverflowError) {
            throw erro
        }
    }

    /** Um valor do org.json como o kotlinx o teria lido: número inteiro exato, Double como o Android escreve (12.0). */
    private fun arvore(v: Any?): JsonElement = when (v) {
        null, JSONObject.NULL -> JsonNull
        is JSONObject -> JsonObject(LinkedHashMap<String, JsonElement>().also { m ->
            for (k in v.keys()) m[k] = arvore(v.opt(k))
        })
        is JSONArray -> JsonArray((0 until v.length()).map { arvore(v.opt(it)) })
        is Boolean -> JsonPrimitive(v)
        is Int -> JsonPrimitive(v.toLong())
        is Long -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v.toDouble())
        else -> JsonPrimitive(v.toString())
    }
}

/**
 * Número que nunca derruba a leitura, como o optDouble do JSONObject: null, texto que não é número, objeto, lista,
 * NaN ou infinito = null (quem lê põe o padrão). Número entre aspas ("5.2") vale o número.
 * Por quê: com Double? puro, um único campo estranho fazia a resposta inteira falhar, e o optDouble de antes só trocava
 * aquele valor pelo padrão. NaN/infinito viram null aqui para nunca chegarem a um JSONArray.put (que lança no Android).
 */
object TolerantDouble : KSerializer<Double?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("TolerantDouble", PrimitiveKind.DOUBLE).nullable

    override fun deserialize(decoder: Decoder): Double? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeDouble().takeIf { it.isFinite() }
        return (e as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
    }

    override fun serialize(encoder: Encoder, value: Double?) {
        if (value == null) encoder.encodeNull() else encoder.encodeDouble(value)
    }
}

/**
 * Inteiro tolerante, perto do optInt: um número com casas (1003.0, "1003") vira o inteiro (truncado); o resto, null
 * (quem lê põe o padrão). Diferenças de propósito: o optInt dava 0 para o texto "NaN" e Int.MAX_VALUE para "Infinity"
 * (não lançava); aqui os dois são null, ou seja, o padrão do campo. Inteiro fora do Int (9007199254740993) fica no
 * limite do Int; o optInt dava o resto da divisão (1), um número sem sentido.
 */
object TolerantInt : KSerializer<Int?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("TolerantInt", PrimitiveKind.INT).nullable

    override fun deserialize(decoder: Decoder): Int? = TolerantDouble.deserialize(decoder)?.toInt()

    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }
}

/**
 * Inteiro longo tolerante, como o optLong do Android: número inteiro vale exato (ids grandes não passam por Double);
 * número com casas é truncado; texto numérico passa por Double, como no Android ("12" = 12); o resto, null.
 */
object TolerantLong : KSerializer<Long?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("TolerantLong", PrimitiveKind.LONG).nullable

    override fun deserialize(decoder: Decoder): Long? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeLong()
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        if (!p.isString) p.content.toLongOrNull()?.let { return it }
        return p.doubleOrNull?.takeIf { it.isFinite() }?.toLong()
    }

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }
}

/**
 * Texto tolerante, como o optString: texto vale ele mesmo; número/booleano vale o que está escrito ("7"); objeto ou
 * lista vale o JSON dele (o optString também dava o toString(); quem lê trata como texto inválido). Diferença de
 * propósito: null explícito é null aqui (o optString dava o texto "null"; ver o KDoc do [WeatherApiSource.converter]).
 */
object TolerantString : KSerializer<String?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("TolerantString", PrimitiveKind.STRING).nullable

    override fun deserialize(decoder: Decoder): String? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeString()
        return when (e) {
            is JsonNull -> null
            is JsonPrimitive -> e.content
            else -> e.toString()
        }
    }

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }
}

/**
 * Lista de textos tolerante, como optJSONArray + optString(i): o que não é lista vira null; cada item segue o
 * [TolerantString] (número vale o que está escrito, objeto vale o JSON dele, null é null; o optString dava "null").
 */
object TolerantStringList : KSerializer<List<String?>?> {
    private val lista = ListSerializer(TolerantString)
    override val descriptor: SerialDescriptor = lista.descriptor.nullable

    override fun deserialize(decoder: Decoder): List<String?>? {
        val d = decoder as? JsonDecoder ?: return lista.deserialize(decoder)
        val e = d.decodeJsonElement() as? JsonArray ?: return null
        return e.map { if (it is JsonNull) null else if (it is JsonPrimitive) it.content else it.toString() }
    }

    override fun serialize(encoder: Encoder, value: List<String?>?) {
        if (value == null) encoder.encodeNull() else encoder.encodeSerializableValue(lista, value)
    }
}

/**
 * Booleano tolerante, como o optBoolean do Android: true/false, ou o texto "true"/"false" (sem ligar para maiúsculas);
 * o resto (número, null, objeto) = null, e quem lê põe o padrão (o optBoolean dava false).
 */
object TolerantBoolean : KSerializer<Boolean?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("TolerantBoolean", PrimitiveKind.BOOLEAN).nullable

    override fun deserialize(decoder: Decoder): Boolean? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeBoolean()
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return when {
            p.content.equals("true", ignoreCase = true) -> true
            p.content.equals("false", ignoreCase = true) -> false
            else -> null
        }
    }

    override fun serialize(encoder: Encoder, value: Boolean?) {
        if (value == null) encoder.encodeNull() else encoder.encodeBoolean(value)
    }
}

/**
 * Objeto tolerante, como o optJSONObject: o que não é objeto JSON (texto, número, lista, null) vira null em vez de
 * derrubar a resposta inteira. Os campos de dentro seguem as regras do próprio [inner].
 */
abstract class TolerantObject<T : Any>(private val inner: KSerializer<T>) : KSerializer<T?> {
    override val descriptor: SerialDescriptor = inner.descriptor.nullable

    override fun deserialize(decoder: Decoder): T? {
        val d = decoder as? JsonDecoder ?: return inner.deserialize(decoder)
        val e = d.decodeJsonElement()
        return if (e is JsonObject) d.json.decodeFromJsonElement(inner, e) else null
    }

    override fun serialize(encoder: Encoder, value: T?) {
        if (value == null) encoder.encodeNull() else encoder.encodeSerializableValue(inner, value)
    }
}

/**
 * Lista de objetos tolerante, como o optJSONArray: o que não é lista vira null. Um item que não é objeto vira null
 * DENTRO da lista (não some, para o índice não mudar): quem lê decide, como o antigo, se aquilo lança (getJSONObject(i))
 * ou é pulado.
 */
abstract class TolerantList<T : Any>(private val inner: KSerializer<T>) : KSerializer<List<T?>?> {
    private val lista = ListSerializer(inner.nullable)
    override val descriptor: SerialDescriptor = lista.descriptor.nullable

    override fun deserialize(decoder: Decoder): List<T?>? {
        val d = decoder as? JsonDecoder ?: return lista.deserialize(decoder)
        val e = d.decodeJsonElement() as? JsonArray ?: return null
        return e.map { if (it is JsonObject) d.json.decodeFromJsonElement(inner, it) else null }
    }

    override fun serialize(encoder: Encoder, value: List<T?>?) {
        if (value == null) encoder.encodeNull() else encoder.encodeSerializableValue(lista, value)
    }
}
