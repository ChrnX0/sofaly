package br.paulo.tvlauncher.web

import br.paulo.tvlauncher.optText
import org.json.JSONArray

/**
 * Sites liberados no modo infantil do navegador (item 2 da fila do navegador, 02/12/2026).
 *
 * Porquê: com o modo infantil ligado, TV ao vivo, Filmes e Séries já só mostram o que os pais liberaram; um navegador
 * aberto na internet inteira furaria essa regra. Para quê: no modo infantil só abrem os sites da lista dos pais; qualquer
 * outro mostra "site não liberado" e só os pais, com o PIN, liberam na hora. Como: a lista guarda só o site (sem "www.");
 * liberar "exemplo.com" vale também para "api.exemplo.com" mas nunca para "exemplo.com.golpe.net" nem "meuexemplo.com".
 * Lógica pura, sem Android, testada em BrowserKidsTest. Quem decide se o modo infantil está ligado é o ControleParental.
 */
object BrowserKids {
    const val MAX = 100

    /**
     * O site de um endereço (minúsculo, sem "www."), ou null se não for http/https com site. Lê o endereço como o
     * Chromium: a barra invertida também fecha o site e vale o ÚLTIMO "@" (revisão 02/12/2026: "evil.com\.youtube.com"
     * passava como youtube.com e abria evil.com). Site com qualquer letra fora de a-z, 0-9, "." e "-" (acento, "%",
     * espaço) vira null, o lado seguro: o site de verdade chega em punycode e passa.
     */
    fun host(url: String): String? {
        val u = url.trim()
        if (!BrowserRules.allowed(u)) return null
        val depois = u.substringAfter("://", "")
        val fim = depois.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
        val autoridade = if (fim < 0) depois else depois.substring(0, fim)
        val semUsuario = autoridade.substringAfterLast('@')
        val h = (if (semUsuario.startsWith("[")) "" else semUsuario.substringBefore(':')).lowercase().trimEnd('.').removePrefix("www.")
        return h.takeIf { it.isNotEmpty() && '.' in it && SITE.matches(it) }
    }

    private val SITE = Regex("[a-z0-9-]+(\\.[a-z0-9-]+)+")

    /** O endereço está liberado? Vale o site igual ou um subdomínio dele. */
    fun allows(sites: Set<String>, url: String): Boolean {
        val h = host(url) ?: return false
        return sites.any { h == it || h.endsWith(".$it") }
    }

    /**
     * Quadro de dentro (iframe) de site fora da lista, no modo infantil (revisão 02/12/2026, achado F7). Porquê: o filtro só
     * olhava a página principal; um site liberado que embute um portal de jogos ou vídeo de outro site abria esse quadro, a
     * criança navegava dentro dele e o vídeo dele ia para o "Tocar no Sofaly". Para quê: o quadro de outro site não carrega
     * (a tela devolve resposta vazia). Como: só pedido de documento ([isDocument]: o que o Chromium pede ao abrir um quadro)
     * e só http/https; imagem, script e vídeo do próprio site liberado seguem (costumam vir de CDN com outro nome).
     * Modo infantil desligado ou página principal: nunca (a principal tem o aviso com PIN no shouldOverrideUrlLoading).
     */
    fun blocksSubframe(kidsOn: Boolean, sites: Set<String>, url: String, isMainFrame: Boolean, headers: Map<String, String>?): Boolean {
        if (!kidsOn || isMainFrame || !BrowserRules.allowed(url)) return false
        if (!isDocument(headers)) return false
        return !allows(sites, url)
    }

    /**
     * O pedido é de uma página (documento HTML), não de imagem, script ou dados? Vale o "Accept" com text/html ou xhtml
     * (o do Chromium ao abrir um quadro) ou o "Sec-Fetch-Dest" de quadro/documento; o nome do cabeçalho não diferencia
     * maiúscula. Sem nenhum dos dois: não é página (bloquear aí quebraria imagens e scripts do site liberado).
     */
    fun isDocument(headers: Map<String, String>?): Boolean {
        if (headers.isNullOrEmpty()) return false
        fun valor(nome: String) = headers.entries.firstOrNull { it.key.equals(nome, true) }?.value?.lowercase().orEmpty()
        val accept = valor("Accept")
        if ("text/html" in accept || "application/xhtml+xml" in accept) return true
        return valor("Sec-Fetch-Dest").trim() in setOf("iframe", "frame", "document")
    }

    // ---------------------------------------------------------------- modo infantil que muda com a tela aberta

    /**
     * O arquivo das regras dos pais (files/player/parental.json, o do ControleParental). Porquê (revisão 02/12/2026,
     * achado F1): a rotina "hora das crianças", o painel no celular e o perfil da criança ligam o modo infantil no processo
     * principal com o navegador aberto na frente, e o :browser só relia ao voltar à tela. O arquivo é trocado de uma vez
     * (temporário + renomear), então a tela vigia a pasta e reage só a este nome (o temporário tem outro).
     */
    const val RULES_FILE = "parental.json"

    /**
     * A lista dos sites liberados (files/player/browser_kids.json). Porquê (caça 03/12/2026): ficava nas preferências do
     * :browser, e as preferências ficam guardadas na memória de cada processo; as Configurações (processo principal) não
     * tinham como tirar um site com o navegador vivo atrás da HOME, e o próximo "liberar" gravava a lista velha de volta.
     * No arquivo, os dois processos leem do disco e a tela aberta relê quando ele muda (vigia da pasta, [isRulesFile]).
     */
    const val SITES_FILE = "browser_kids.json"

    /** O evento da pasta é o arquivo das regras ou o dos sites (e não um temporário "parental.json.123.tmp" nem outro arquivo do player)? */
    fun isRulesFile(name: String?): Boolean = name == RULES_FILE || name == SITES_FILE

    /** O que fazer ao reler o modo infantil: [OFF] nada; [JUST_ON] limpar o histórico dos pais; [STILL_ON] só conferir a página. */
    enum class Change { OFF, JUST_ON, STILL_ON }

    fun change(before: Boolean, now: Boolean): Change = when {
        !now -> Change.OFF
        !before -> Change.JUST_ON
        else -> Change.STILL_ON
    }

    /**
     * O histórico das abas guardado quando o :browser morreu pode voltar? (revisão 02/12/2026) Porquê: o modo infantil pode
     * ligar com o processo morto (o sistema o matou com o vídeo no player); ao recriar, a tela já nasce com ele ligado e o
     * "acabou de ligar" nunca acontece, então o VOLTAR da criança andava pelas páginas dos pais. Volta só se o modo infantil
     * está desligado agora ou já estava ligado quando o histórico foi guardado. Estado sem a marca ([savedKids] null, de uma
     * versão anterior): no modo infantil não volta, o lado seguro.
     */
    fun keepSavedHistories(savedKids: Boolean?, kidsNow: Boolean): Boolean = !kidsNow || savedKids == true

    /** Libera o site do endereço (sem repetir, no máximo [MAX]); endereço sem site válido não muda nada. */
    fun add(sites: Set<String>, url: String): Set<String> {
        val h = host(url) ?: return sites
        return if (h in sites || sites.size >= MAX) sites else sites + h
    }

    fun remove(sites: Set<String>, site: String): Set<String> = sites - site.lowercase().removePrefix("www.")

    fun toJson(sites: Set<String>): String = JSONArray(sites.sorted()).toString()

    /** Texto estragado ou vazio vira lista vazia (tudo bloqueado, o lado seguro). */
    fun parse(json: String?): Set<String> {
        if (json.isNullOrBlank()) return emptySet()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                if (a.isNull(i)) null
                else a.optText(i).trim().lowercase().removePrefix("www.").takeIf { it.isNotEmpty() && '.' in it && SITE.matches(it) }
            }.take(MAX).toSet()
        }.getOrDefault(emptySet())
    }
}
