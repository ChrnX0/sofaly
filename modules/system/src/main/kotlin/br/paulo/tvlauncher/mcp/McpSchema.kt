package br.paulo.tvlauncher.mcp

import org.json.JSONArray
import org.json.JSONObject

/**
 * Peças do esquema das ferramentas MCP (enxugamento da G, 01/12/2026): McpFerramentas, McpExtras, McpPoder, McpPoder2
 * e McpIdeias tinham cada um a sua cópia destes construtores.
 */
object McpSchema {
    /** Uma ferramenta: nome, descrição, parâmetros e as dicas para o cliente. [destructive] null = sem a dica. */
    fun tool(name: String, description: String, props: JSONObject, required: List<String>, readOnly: Boolean, destructive: Boolean? = null): JSONObject =
        JSONObject().put("name", name).put("description", description)
            .put("inputSchema", JSONObject().put("type", "object").put("properties", props)
                .apply { if (required.isNotEmpty()) put("required", JSONArray(required)) })
            .put("annotations", JSONObject().put("readOnlyHint", readOnly).apply { if (destructive != null) put("destructiveHint", destructive) })

    fun s(desc: String): JSONObject = JSONObject().put("type", "string").put("description", desc)
    fun i(desc: String): JSONObject = JSONObject().put("type", "integer").put("description", desc)
    fun enumS(vararg v: String): JSONObject = JSONObject().put("type", "string").put("enum", JSONArray(v.toList()))
}
