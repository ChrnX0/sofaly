package br.paulo.tvlauncher

import org.json.JSONArray
import org.json.JSONObject

/**
 * Porta única para ler TEXTO de um JSON (21/12/2026). Por que existe: o org.json do Android devolve o texto "null" em
 * `optString` quando o campo é o `null` do JSON; isso virava nome "null", "23,5 null" na Casa ou "null" falado pela IA, e
 * vinha sendo remendado arquivo por arquivo. Aqui `null` vale o mesmo que campo ausente. O `optString` é recusado no
 * código por JsonTextGateTest. Esta pasta é compilada no :core e no app do celular (um arquivo só para os dois).
 *
 * [fallback] é genérico para o padrão `null` devolver `String?` e o padrão texto devolver `String`.
 */
@Suppress("UNCHECKED_CAST")
fun <T : String?> JSONObject.optText(key: String, fallback: T): T =
    if (isNull(key)) fallback else optString(key) as T

fun JSONObject.optText(key: String): String = optText(key, "")

@Suppress("UNCHECKED_CAST")
fun <T : String?> JSONArray.optText(index: Int, fallback: T): T =
    if (isNull(index)) fallback else optString(index) as T

fun JSONArray.optText(index: Int): String = optText(index, "")
