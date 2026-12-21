package br.paulo.tvlauncher

import org.json.JSONArray
import org.json.JSONObject

/**
 * Porta única para ler TEXTO de um JSON (21/12/2026). Por que existe: o org.json do Android devolve o texto "null" em
 * `optString` quando o campo é o `null` do JSON; isso virava nome "null", "23,5 null" na Casa ou "null" falado pela IA, e
 * vinha sendo remendado arquivo por arquivo. Aqui `null` vale o mesmo que campo ausente. O `optString` é recusado no
 * código por JsonTextGateTest. Esta pasta é compilada no :core e no app do celular (um arquivo só para os dois).
 */
fun JSONObject.optText(key: String, fallback: String = ""): String =
    if (isNull(key)) fallback else optString(key)

/** Null quando o campo falta ou é null. Função própria: um padrão genérico inferia `Nothing?` e quebrava em execução. */
fun JSONObject.optTextOrNull(key: String): String? = if (isNull(key)) null else optString(key)

fun JSONArray.optText(index: Int, fallback: String = ""): String =
    if (isNull(index)) fallback else optString(index)

fun JSONArray.optTextOrNull(index: Int): String? = if (isNull(index)) null else optString(index)
