package br.paulo.onetv.celular

import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * O que o app lê do QR da TV e guarda de cada TV (sem Android: testado na JVM em PareamentoTest).
 *
 * O QR de "Entrar pelo celular" (EntrarPeloQrActivity do launcher) é um endereço do painel:
 *   http://192.168.1.50:8080/#qr=<código de 48>[&ir=<aba>][&fp=<SHA-256 do certificado https, 64 hex>][&ts=<nome.ts.net>]
 * e o da primeira configuração (TV sem PIN): http://<ip>:8080/#primeira=<código de 48>.
 *
 * Fixação do certificado: o "fp" é a impressão do certificado https da TV (porta 8444), lida no QR, que só quem está
 * na frente da TV vê. Daí em diante o app só aceita ESSE certificado naquele endereço; qualquer outro (até um
 * válido de outra CA) é recusado. Sem "fp" (TV antiga), o app usa o http da rede de casa, como o navegador.
 */
object Pareamento {
    const val PORTA_HTTP = 8080
    const val PORTA_HTTPS = 8444
    const val PORTA_TAILSCALE = 8443
    const val MAX_TVS = 8

    /** Uma TV salva. [fp] vazio = sem https (TV antiga ou sem certificado ainda). [ts] = nome no Tailscale, se houver. */
    data class Tv(val nome: String, val ip: String, val fp: String = "", val ts: String = "", val id: String = "", val casa: String = "")

    /**
     * Várias casas (degrau 3, 16/11/2026): o IP de casa se repete entre casas (192.168.1.50 existe nas duas), então a
     * TV é identificada pelo nome no Tailscale (único no mundo) ou pelo id; sem eles, pela casa + IP.
     */
    fun chave(tv: Tv): String = when {
        tv.ts.isNotEmpty() -> "ts:${tv.ts}"
        tv.id.isNotEmpty() -> "id:${tv.id}"
        else -> "ip:${tv.casa}|${tv.ip}"
    }

    /** Nome de casa limpo (letras, números, espaço e . - '; até 30). Vazio = a casa sem nome ("Casa"). */
    fun nomeCasa(bruto: String?): String = (bruto ?: "").filter { it.isLetterOrDigit() || it in " .-'" }
        .replace(Regex("\\s+"), " ").trim().take(30)

    /**
     * O nome digitado em "Outra casa…" vira qual casa (checklist 405, 03/12/2026). Antes só limpava, e "Casa" digitado
     * (o nome que a lista mostra para a casa sem nome, [nomePadrao]) criava uma segunda casa com o mesmo título, e
     * "casa da praia" uma segunda "Casa da Praia". Agora: uma casa já salva com o mesmo nome (sem olhar maiúsculas) é
     * ela; o nome da casa padrão é a casa sem nome (""); vazio também. Pura.
     */
    fun casaDigitada(bruto: String?, casas: List<String>, nomePadrao: String): String {
        val n = nomeCasa(bruto)
        if (n.isEmpty()) return ""
        casas.firstOrNull { it.isNotEmpty() && it.equals(n, ignoreCase = true) }?.let { return it }
        return if (n.equals(nomeCasa(nomePadrao), ignoreCase = true)) "" else n
    }

    /** As casas, na ordem em que aparecem na lista (a da TV usada por último primeiro), com as TVs de cada uma. */
    fun porCasa(l: List<Tv>): List<Pair<String, List<Tv>>> = l.groupBy { it.casa }.toList()

    /** Os nomes de casa já usados (para a pergunta "Em qual casa fica esta TV?"). */
    fun casas(l: List<Tv>): List<String> = l.map { it.casa }.distinct()

    /** O que veio no QR: a TV e o código de uso único para entrar sem PIN (ou criar o PIN, se [primeira]). */
    data class Lido(val ip: String, val codigo: String, val primeira: Boolean, val fp: String, val ts: String, val ir: String, val id: String = "")

    // Sem zero à esquerda (17/11/2026): "01.1.2.3" passava como rede local, mas o WebView lê 01 como octal e abria
    // outro endereço (público) por http dentro do app.
    private val IPV4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
    private val HEX48 = Regex("^[0-9a-f]{48}$")
    private val HEX64 = Regex("^[0-9a-f]{64}$")
    private val ID_TV = Regex("^[0-9a-f]{8}$")
    private val NOME_TS = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*\\.ts\\.net$")
    private val IR = Regex("^[a-zA-Z0-9]+(\\.[a-zA-Z0-9]+)?$")

    /**
     * Lê o QR. Null se não é um QR da TV: só http, IPv4 da rede local (privado), porta 8080 e os campos no formato
     * certo. Assim um QR qualquer da rua não faz o app abrir um site de fora como se fosse a TV.
     */
    fun ler(texto: String?): Lido? {
        val t = texto?.trim() ?: return null
        if (!t.startsWith("http://")) return null
        val semEsquema = t.removePrefix("http://")
        val hostPorta = semEsquema.substringBefore('/')
        val fragmento = t.substringAfter('#', "")
        val ip = hostPorta.substringBefore(':')
        if (hostPorta.substringAfter(':', "") != PORTA_HTTP.toString()) return null
        if (!IPV4.matches(ip) || !privado(ip)) return null
        val campos = fragmento.split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val primeira = campos.containsKey("primeira")
        val codigo = (if (primeira) campos["primeira"] else campos["qr"]) ?: return null
        if (!HEX48.matches(codigo)) return null
        val fp = campos["fp"]?.lowercase().orEmpty().takeIf { HEX64.matches(it) }.orEmpty()
        val ts = campos["ts"]?.lowercase().orEmpty().takeIf { NOME_TS.matches(it) }.orEmpty()
        val ir = campos["ir"].orEmpty().takeIf { IR.matches(it) }.orEmpty()
        val id = campos["id"]?.lowercase().orEmpty().takeIf { ID_TV.matches(it) }.orEmpty()
        return Lido(ip, codigo, primeira, fp, ts, ir, id)
    }

    /**
     * Nome da TV como o app guarda e mostra: sem caracteres de controle, espaços juntos, até 40 letras. "" = sem nome
     * (o app mostra o IP). Vem do próprio aparelho (Configurações > Sistema > Sobre > Nome), via mDNS ou /api/estado.
     */
    fun nomeLimpo(bruto: String?): String =
        (bruto ?: "").replace(Regex("\\s+"), " ").filter { !it.isISOControl() }.trim().take(40).trim()   // tab/quebra viram espaço antes

    /**
     * O nome que a TV anuncia na rede. O TXT "nome" é o certo; o nome do serviço leva o id junto ("Sala 1a2b3c4d", às
     * vezes com " (2)" do Android), por isso só serve de reserva e sem esses pedaços (caça 27/11: aparecia o id na lista).
     */
    fun nomeAnunciado(servico: String?, txtNome: String?, id: String): String {
        nomeLimpo(txtNome).takeIf { it.isNotEmpty() }?.let { return it }
        var s = nomeLimpo(servico).replace(Regex(" \\(\\d+\\)$"), "")
        if (id.isNotEmpty()) s = s.removeSuffix(" $id")
        return s.trim()
    }

    /**
     * A TV disse o próprio nome (mDNS pelo id ou /api/estado): troca na lista, no mesmo lugar. Caça 27/11: pareada pelo
     * QR antes de o mDNS achar, ela ficava "TV" para sempre. Null = nada a mudar (nome vazio, igual ou TV não salva).
     */
    fun renomear(lista: List<Tv>, tv: Tv, nome: String?): List<Tv>? {
        val n = nomeLimpo(nome)
        if (n.isEmpty() || lista.none { mesma(it, tv) && it.nome != n }) return null
        return lista.map { if (mesma(it, tv)) it.copy(nome = n) else it }
    }

    /** O id curto que a TV anuncia no mDNS (TXT "id") e põe no QR: 8 hex. */
    fun idValido(id: String?): String = id?.trim()?.lowercase().orEmpty().takeIf { ID_TV.matches(it) }.orEmpty()

    /**
     * Brainstorm 26/11, item 8: a TV mudou de IP (o roteador deu outro). O mDNS diz "TV [id] está em [ip]"; se uma TV
     * salva tem esse id e outro IP, devolve ela com o IP novo (senão null). Seguro: o app só confia no certificado
     * fixado no QR (fp), então um aparelho que finja o id no IP novo não passa da primeira chamada. Sem fp (TV só do
     * painel com PIN), não segue: ali o IP é a única prova de quem é.
     */
    fun seguir(salvas: List<Tv>, id: String, ip: String): Tv? {
        val i = idValido(id)
        if (i.isEmpty() || !IPV4.matches(ip) || !privado(ip)) return null
        val tv = salvas.firstOrNull { it.id == i } ?: return null
        return if (tv.ip != ip && tv.fp.isNotEmpty()) tv.copy(ip = ip) else null
    }

    /**
     * 10.x, 172.16-31.x, 192.168.x: o painel só atende a rede de casa. Só um IPv4 escrito certo ([IPV4]): "10.x.1.2.3" e
     * "10.999.1.1" passavam, e em "010.1.2.3" o WebView lê octal e abriria 8.1.2.3, público (24/12/2026).
     */
    fun privado(ip: String): Boolean {
        if (!IPV4.matches(ip)) return false
        val p = ip.split('.').map { it.toInt() }
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }

    /** O endereço que o app abre para esta TV em casa: https fixado quando há "fp", senão http. */
    fun enderecoCasa(tv: Tv): String =
        if (tv.fp.isNotEmpty()) "https://${tv.ip}:$PORTA_HTTPS/" else "http://${tv.ip}:$PORTA_HTTP/"

    /**
     * O endereço é um dos que a TV serve (esquema + host + porta)? Só o host não basta: outra porta do mesmo IP pode ser
     * outro programa, e ele ficaria dentro do app com a ponte de downloads. O https de casa só vale com o certificado
     * fixado; o http fica (primeira entrada pelo QR e TVs sem certificado).
     */
    fun daTv(tv: Tv, esquema: String?, host: String?, porta: Int): Boolean = when {
        host == tv.ip && esquema == "http" -> porta == PORTA_HTTP
        host == tv.ip && esquema == "https" -> tv.fp.isNotEmpty() && porta == PORTA_HTTPS
        tv.ts.isNotEmpty() && host == tv.ts && esquema == "https" -> porta == PORTA_TAILSCALE
        else -> false
    }

    /**
     * O que um link que NÃO é da TV pode abrir fora do app: só http e https (o navegador). A página do painel do http da
     * primeira configuração viaja sem criptografia na rede de casa; quem estiver no meio dela não pode, por um link, discar
     * (tel:), mandar SMS ou abrir o esquema de outro app sem a pessoa pedir (revisão de segurança 04/12/2026). Pura.
     */
    fun abreFora(esquema: String?): Boolean = esquema == "http" || esquema == "https"

    /** Fora de casa: o https do Tailscale (certificado de verdade, sem fixação), se a TV mandou o nome. */
    fun enderecoFora(tv: Tv): String? = tv.ts.takeIf { it.isNotEmpty() }?.let { "https://$it:$PORTA_TAILSCALE/" }

    /**
     * Viés 11/12/2026 (camada do celular = controlar): o QR comum (sem "ir" para uma aba e sem a 1ª configuração) entra
     * pelo app e abre o controle, não o painel de ajustes. Só com o certificado no QR: sem ele não há conversa direta.
     */
    fun controleAposQr(l: Lido): Boolean = !l.primeira && l.ir.isEmpty() && l.fp.isNotEmpty()

    /** O fim do endereço para entrar com o código lido (o painel tira do endereço na hora). */
    fun fragmento(l: Lido): String =
        if (l.primeira) "#primeira=${l.codigo}" else "#qr=${l.codigo}" + (if (l.ir.isNotEmpty()) "&ir=${l.ir}" else "")

    /** SHA-256 do certificado (DER), em hex minúsculo: o mesmo que a TV põe no "fp". */
    fun impressao(der: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }

    /**
     * O certificado que chegou é o da TV pareada? Só compara a impressão: nome, validade e CA não importam, porque a
     * confiança vem de ter lido o QR na tela da TV. Comparação em tempo constante.
     */
    fun confere(tv: Tv, der: ByteArray?): Boolean =
        tv.fp.isNotEmpty() && der != null && MessageDigest.isEqual(impressao(der).toByteArray(), tv.fp.toByteArray())

    // ---------------------------------------------------------------- lista de TVs

    /**
     * Junta a TV lida à lista: a mesma TV é atualizada no lugar; a mais recente vai para o topo. [antiga] = a entrada que
     * o QR lido substitui (escolhida pela tela), mesmo que [mesma] não a reconheça: a TV salva só com o IP que agora
     * manda id e nome no Tailscale.
     */
    fun guardar(lista: List<Tv>, nova: Tv, antiga: Tv? = null): List<Tv> =
        (listOf(nova) + lista.filter { !substitui(it, nova, antiga) }).take(MAX_TVS)

    private fun substitui(t: Tv, nova: Tv, antiga: Tv?) = mesma(t, nova) || (antiga != null && chave(t) == chave(antiga))

    /**
     * A TV salva que este QR lido é (a mesma de antes), ou null se é uma TV nova: pelo nome no Tailscale, pelo id e, numa
     * casa só, pela única salva naquele IP. O IP não vale quando os dois lados têm id (ou nome no Tailscale) e eles
     * diferem (checklist 405, 03/12/2026): o IP de casa se repete entre casas (192.168.1.50 na sua e na dos pais), e o
     * QR da TV dos pais era tomado pela TV de casa; com outro certificado a de casa era ESQUECIDA, com a chave de
     * aparelho e as do relay, e a pergunta "Em qual casa fica?" nunca aparecia. Pura.
     */
    fun antigaDoQr(salvas: List<Tv>, l: Lido): Tv? {
        salvas.firstOrNull { l.ts.isNotEmpty() && it.ts == l.ts }?.let { return it }
        salvas.firstOrNull { l.id.isNotEmpty() && it.id == l.id }?.let { return it }
        val noIp = salvas.filter { it.ip == l.ip }.singleOrNull() ?: return null
        if (casas(salvas).size > 1) return null
        val outra = (noIp.id.isNotEmpty() && l.id.isNotEmpty() && noIp.id != l.id) ||
            (noIp.ts.isNotEmpty() && l.ts.isNotEmpty() && noIp.ts != l.ts)
        return if (outra) null else noIp
    }

    /**
     * Com várias casas o QR lido não acha a entrada antiga pelo IP, e a tela pergunta a casa. Escolhida a [casa], a mesma
     * TV é a ÚNICA salva nela naquele [ip] sem id e sem nome no Tailscale (pareada antes de a TV mandar o id), qualquer
     * que seja o certificado: quem decide se ela é herdada ou esquecida é [certificadoMudou] (revisor 02/12/2026). Senão
     * o QR lido de novo, agora com id, duplicava a TV, e com certificado novo a velha ficava presa ao certificado morto.
     * Com id/ts é outra TV (ou outro pareamento); duas sem id no mesmo IP da casa nunca são adivinhadas; duas TVs no
     * mesmo IP em casas diferentes continuam duas. Pura.
     */
    fun semIdNaCasa(salvas: List<Tv>, ip: String, casa: String): Tv? =
        salvas.filter { it.casa == casa && it.ip == ip && it.id.isEmpty() && it.ts.isEmpty() }.singleOrNull()

    /**
     * O QR lido traz outro certificado que o fixado na [salva] (TV renovou, ou um QR que não veio da TV)? Então nada
     * dela passa para a nova: a entrada é esquecida (chave de aparelho e relay vão embora, nada se move) e a nova entra
     * sem herdar id, nome no Tailscale nem chaves. Sem certificado de um dos lados não há o que comparar. Pura.
     */
    fun certificadoMudou(salva: Tv, fp: String): Boolean = salva.fp.isNotEmpty() && fp.isNotEmpty() && fp != salva.fp

    /**
     * As chaves antigas (de [chave]) cujas prefs da TV (chave de aparelho, relay, última TV) passam para a chave de
     * [nova] ao guardar: a TV pareada sem nome no Tailscale que depois ligou o túnel virava "ts:..." e perdia a chave de
     * aparelho e as do relay (caça 02/12/2026). Só do mesmo certificado: a chave de aparelho nunca vai para outro. Pura.
     */
    fun chavesParaMover(lista: List<Tv>, nova: Tv, antiga: Tv? = null): List<String> {
        val k = chave(nova)
        return lista.filter { substitui(it, nova, antiga) && it.fp.isNotEmpty() && it.fp == nova.fp }
            .map { chave(it) }.filter { it != k }.distinct()
    }

    /**
     * Mesma TV: mesmo nome no Tailscale, mesmo id, ou (os dois sem nenhum deles) mesmo IP NA MESMA CASA. Uma com id e
     * outra sem não é "a mesma" pelo IP (caça 02/12/2026): a TV que seguia para um IP novo apagava da lista a outra TV,
     * sem id, que tinha usado aquele IP. O QR lido de novo indica a entrada antiga por [guardar] (antiga).
     */
    fun mesma(a: Tv, b: Tv): Boolean = when {
        a.ts.isNotEmpty() && b.ts.isNotEmpty() -> a.ts == b.ts
        a.id.isNotEmpty() && b.id.isNotEmpty() -> a.id == b.id
        a.ts.isEmpty() && b.ts.isEmpty() && a.id.isEmpty() && b.id.isEmpty() -> a.ip == b.ip && a.casa == b.casa
        else -> false
    }

    /**
     * A TV anunciada no mDNS já está salva? Com id, pelo id; numa casa só, também a salva sem id no mesmo IP (pareada
     * antes de a TV mandar o id). Sem id no anúncio, pelo IP. Antes era só o IP, de qualquer casa, e a TV nova da rede
     * sumia quando outra casa tinha uma TV naquele IP (caça 02/12/2026). A salva com o mesmo id mas SEM certificado
     * fixado em outro IP não conta (checklist 403, 03/12/2026): ela não segue o IP novo ([seguir]), e a TV sumia da
     * lista, sem como abrir com o PIN; agora aparece em "Achadas na rede". Pura.
     */
    fun jaSalva(salvas: List<Tv>, ip: String, id: String): Boolean {
        if (id.isEmpty()) return salvas.any { it.ip == ip }
        if (salvas.any { it.id == id && (it.ip == ip || it.fp.isNotEmpty()) }) return true
        return casas(salvas).size <= 1 && salvas.any { it.id.isEmpty() && it.ip == ip }
    }

    fun paraJson(l: List<Tv>): String = JSONArray().apply {
        for (t in l) put(JSONObject().put("nome", t.nome).put("ip", t.ip).put("fp", t.fp).put("ts", t.ts).put("id", t.id).put("casa", t.casa))
    }.toString()

    fun deJson(s: String?): List<Tv> = try {
        val a = JSONArray(s ?: "[]")
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let {
            Tv(it.optText("nome"), it.optText("ip"), it.optText("fp"), it.optText("ts"), it.optText("id"), nomeCasa(it.optText("casa")))
        } }.filter { IPV4.matches(it.ip) }
    } catch (e: Exception) { emptyList() }

    /** Tecla da TV para cada botão de volume do celular (nomes do PainelControle.TECLAS do launcher). */
    fun teclaDoVolume(sobe: Boolean): String = if (sobe) "volume+" else "volume-"
}
