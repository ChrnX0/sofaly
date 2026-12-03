package br.paulo.tvlauncher.cast

/**
 * Aparelhos Cast achados na rede (mDNS, serviço `_googlecast._tcp`): leitura dos campos de texto (TXT) e lista sem repetição.
 * Porquê: o mesmo aparelho aparece várias vezes (Wi-Fi e cabo, reanúncio) e com nomes feios; o dono precisa ver uma linha por TV.
 * Para quê: o botão "Enviar para outra TV" mostrar "Quarto" e não "Chromecast-a1b2...", sem duplicar nem listar a própria TV.
 * Como: [CastDevices.parse] lê o anúncio; [CastDevices.merge] junta por id, o mais novo vence, e tira os endereços que são nossos.
 * Campos TXT (li no código do Open Screen, android.googlesource.com/platform/external/openscreen,
 * cast/common/public/service_info.h): id = UUID do receptor, fn = nome amigável, md = modelo, ca = capacidades
 * (bit 0 = saída de vídeo; os outros bits não conferi), st = estado, ve = versão.
 * Liga com: [CastCompat] (usa `model`), [CastConnection] (usa `host`/`port`/`id` para fixar o certificado).
 */
data class CastDevice(
    val id: String,
    val name: String,
    val model: String?,
    val host: String,
    val port: Int,
    /** Bitfield `ca`; null = o aparelho não disse. */
    val capabilities: Int?,
) {
    /** Só desconsidera quem diz claramente que não tem saída de vídeo; sem dado, deixa tentar. Rádio vale em qualquer um. */
    val hasVideoOut: Boolean get() = capabilities == null || capabilities and 1 != 0
}

object CastDevices {
    const val SERVICE_TYPE = "_googlecast._tcp"
    const val DEFAULT_PORT = 8009

    /**
     * [serviceName] é o nome do serviço mDNS (o plano B do nome), [host] o IP já resolvido, [txt] os pares do TXT.
     * Devolve null se não dá para falar com ele (sem IP IPv4 ou sem id nenhum).
     */
    fun parse(serviceName: String, host: String?, port: Int, txt: Map<String, String>): CastDevice? {
        val ip = host?.trim()?.takeIf { isIpv4(it) } ?: return null
        val id = normalizeId(txt["id"] ?: serviceName.substringAfterLast('-', "")) ?: return null
        val name = txt["fn"]?.trim()?.takeIf { it.isNotEmpty() } ?: serviceName.trim().ifEmpty { return null }
        return CastDevice(
            id = id, name = name,
            model = txt["md"]?.trim()?.takeIf { it.isNotEmpty() },
            host = ip, port = if (port in 1..65535) port else DEFAULT_PORT,
            capabilities = txt["ca"]?.trim()?.toIntOrNull(),
        )
    }

    /** O id vem com ou sem hífens e em caixa variada (`UUID` do receptor); o pino do certificado precisa de uma forma só. */
    fun normalizeId(raw: String): String? {
        val s = raw.trim().lowercase().replace("-", "")
        return s.takeIf { it.length >= 8 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /** Junta o que já se sabia com o que acabou de aparecer: um por id (o novo vence), sem nossos endereços, em ordem de nome. */
    fun merge(known: List<CastDevice>, found: List<CastDevice>, selfHosts: Set<String> = emptySet()): List<CastDevice> {
        val byId = LinkedHashMap<String, CastDevice>()
        for (d in known) byId[d.id] = d
        for (d in found) byId[d.id] = d
        return byId.values.filter { it.host !in selfHosts }
            .sortedWith(compareBy<CastDevice> { it.name.lowercase() }.thenBy { it.id })
    }

    fun remove(known: List<CastDevice>, id: String): List<CastDevice> = known.filter { it.id != id }

    private fun isIpv4(s: String): Boolean {
        val p = s.split('.')
        return p.size == 4 && p.all { it.isNotEmpty() && it.length <= 3 && it.all(Char::isDigit) && it.toInt() in 0..255 }
    }
}
