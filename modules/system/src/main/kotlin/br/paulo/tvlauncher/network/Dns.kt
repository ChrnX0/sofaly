package br.paulo.tvlauncher.network

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.provider.Settings
import br.paulo.tvlauncher.resources.R
import java.net.UnknownHostException

/**
 * DNS privado do Android (DNS sobre TLS, "DoT"): o sistema criptografa as consultas de nome para um servidor
 * que você escolhe. Tudo fica em duas configurações do sistema:
 *   private_dns_mode      = "opportunistic" (Automático) | "hostname" (um servidor fixo) | "off"
 *   private_dns_specifier = o nome do servidor, só usado no modo "hostname"
 * O Android só aceita NOME (dns.exemplo.com), nunca número de IP.
 *
 * Gravar essas configurações exige a permissão WRITE_SECURE_SETTINGS, que um app comum não pode pedir pela tela.
 * Ela é dada uma única vez pelo computador:  adb shell pm grant tv.sofaly.launcher android.permission.WRITE_SECURE_SETTINGS
 * (continua valendo depois de reinstalar o app).
 */
object Dns {
    private const val CONFIG_MODO = "private_dns_mode"
    private const val CONFIG_HOST = "private_dns_specifier"
    private const val PREFS = "dns"
    private const val CHAVE_SALVOS = "salvos"

    /** [nota] = texto traduzido que vai entre parênteses depois do nome (0 = nenhum): os presets seguem o idioma da TV. */
    class Servidor(val nome: String, val host: String, val nota: Int = 0) {
        fun nome(ctx: Context): String = if (nota == 0) nome else "$nome (${ctx.getString(nota)})"
    }

    enum class Modo { AUTOMATICO, DESLIGADO, HOST }

    /** Como o sistema está configurado agora. [host] só vale quando [modo] é HOST. */
    class Estado(val modo: Modo, val host: String?)

    /** Servidores públicos conhecidos. Os nomes foram conferidos no DNS, mas o TLS de cada um não foi testado aqui. */
    val PRESETS = listOf(
        Servidor("AdGuard", "dns.adguard-dns.com"),
        Servidor("AdGuard", "family.adguard-dns.com", R.string.dns_nota_familia),
        Servidor("Cloudflare", "one.one.one.one"),
        Servidor("Cloudflare", "security.cloudflare-dns.com", R.string.dns_nota_malware),
        Servidor("Google", "dns.google"),
        Servidor("Quad9", "dns.quad9.net", R.string.dns_nota_malware),
    )

    // ---------------------------------------------------------------- ler e gravar no sistema

    fun atual(ctx: Context): Estado {
        val cr = ctx.contentResolver
        val modo = when (Settings.Global.getString(cr, CONFIG_MODO)) {
            "off" -> Modo.DESLIGADO
            "hostname" -> Modo.HOST
            else -> Modo.AUTOMATICO   // vazio/nulo também significa "opportunistic", o padrão do Android
        }
        val host = Settings.Global.getString(cr, CONFIG_HOST)?.trim()?.ifEmpty { null }
        return Estado(modo, if (modo == Modo.HOST) host else null)
    }

    /** Grava no sistema. Devolve false se o app ainda não recebeu WRITE_SECURE_SETTINGS. */
    fun aplicar(ctx: Context, modo: Modo, host: String? = null): Boolean = try {
        val cr = ctx.contentResolver
        // Primeiro o servidor, depois o modo: assim o sistema nunca vê "hostname" sem servidor.
        val servidorOk = if (modo == Modo.HOST) Settings.Global.putString(cr, CONFIG_HOST, host) else true
        val valorModo = when (modo) {
            Modo.AUTOMATICO -> "opportunistic"
            Modo.DESLIGADO -> "off"
            Modo.HOST -> "hostname"
        }
        servidorOk && Settings.Global.putString(cr, CONFIG_MODO, valorModo)
    } catch (e: SecurityException) {
        false
    }

    // ---------------------------------------------------------------- endereço digitado

    private val REGEX_NOME = Regex("^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}$")

    /**
     * Limpa o que a pessoa digitou/colou: aceita "tls://dns.exemplo.com", tira porta e caminho.
     * Devolve null se não for um nome de servidor válido (número de IP também é recusado: o Android não aceita).
     */
    fun normalizar(entrada: String): String? {
        var s = entrada.trim().lowercase()
        for (prefixo in listOf("tls://", "https://", "http://")) s = s.removePrefix(prefixo)
        s = s.substringBefore('/').substringBefore(':').trimEnd('.')
        return if (REGEX_NOME.matches(s)) s else null
    }

    // ---------------------------------------------------------------- servidores salvos (SharedPreferences)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Cada servidor salvo vira um texto "nome<TAB>host" dentro de um conjunto de textos. */
    fun salvos(ctx: Context): List<Servidor> =
        (prefs(ctx).getStringSet(CHAVE_SALVOS, emptySet()) ?: emptySet())
            .mapNotNull { linha ->
                val partes = linha.split('\t', limit = 2)
                if (partes.size == 2) Servidor(partes[0], partes[1]) else null
            }
            .sortedBy { it.nome.lowercase() }

    fun salvar(ctx: Context, servidor: Servidor) {
        // O conjunto devolvido pelo Android não pode ser alterado direto: copiamos antes.
        val novo = HashSet(prefs(ctx).getStringSet(CHAVE_SALVOS, emptySet()) ?: emptySet())
        novo.removeAll { it.endsWith("\t" + servidor.host) }   // mesmo servidor com outro nome: substitui
        novo.add(servidor.nome + "\t" + servidor.host)
        prefs(ctx).edit().putStringSet(CHAVE_SALVOS, novo).apply()
    }

    fun remover(ctx: Context, host: String) {
        val novo = HashSet(prefs(ctx).getStringSet(CHAVE_SALVOS, emptySet()) ?: emptySet())
        novo.removeAll { it.endsWith("\t" + host) }
        prefs(ctx).edit().putStringSet(CHAVE_SALVOS, novo).apply()
    }

    /**
     * Se o sistema usa um servidor que não é um dos pré-definidos nem está salvo (ex.: o seu DNS pessoal configurado
     * por fora), guarda na lista. Assim, ao trocar para outro, você não perde o endereço e volta com um toque.
     */
    fun guardarAtualSeDesconhecido(ctx: Context) {
        val e = atual(ctx)
        val host = e.host ?: return
        if (nomeDe(ctx, host) != null) return
        // Endereços "<código>.d.adguard-dns.com" (ou "<código>.adguard-dns.com", o formato da API em 27/11/2026) são os
        // perfis pessoais do AdGuard DNS: damos um nome legível. Os públicos (dns., family.) já estão nos PRESETS.
        val nome = if (host.endsWith(".adguard-dns.com", ignoreCase = true))ctx.getString(R.string.dns_adguard_pessoal) else ctx.getString(R.string.dns_personalizado, host.substringBefore('.'))
        salvar(ctx, Servidor(nome, host))
    }

    fun nomeDe(ctx: Context, host: String): String? =
        (PRESETS + salvos(ctx)).firstOrNull { it.host.equals(host, ignoreCase = true) }?.nome(ctx)

    /** Texto curto para o rodapé da tela inicial. */
    fun rotulo(ctx: Context): String {
        guardarAtualSeDesconhecido(ctx)   // dá nome ao servidor configurado por fora; senão o rodapé mostraria só o endereço
        val e = atual(ctx)
        return when (e.modo) {
            Modo.AUTOMATICO -> "DNS: " + ctx.getString(R.string.dns_rot_auto)
            Modo.DESLIGADO -> "DNS: " + ctx.getString(R.string.dns_rot_desl)
            Modo.HOST -> "DNS: " + (e.host?.let { nomeDe(ctx, it) ?: it } ?: "?")
        }
    }

    // ---------------------------------------------------------------- o que a rede está fazendo de verdade

    /** [tlsAtivo] = o Android confirma que está usando DNS sobre TLS na rede atual; [servidor] = com qual nome. */
    class Situacao(val tlsAtivo: Boolean, val servidor: String?)

    fun situacaoDaRede(ctx: Context): Situacao {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val lp = cm.getLinkProperties(cm.activeNetwork)
        return Situacao(lp?.isPrivateDnsActive == true, lp?.privateDnsServerName)
    }

    // ---------------------------------------------------------------- volta automática (revisão de 04/11/2026)

    private const val CHAVE_CAIU = "caiu_de"   // servidor fixo que falhou e foi trocado pelo automático

    /**
     * Se o DNS fixo parou de funcionar, volta para o Automático — numa TV da família, "DNS fora do ar" = "internet
     * quebrada", e o Android não volta sozinho (ver [testarResolucao]). Só age quando as QUATRO coisas valem: modo é
     * servidor fixo, a rede Wi-Fi perdeu a validação, um teste real de resolução falhou (por ~9 s) e a internet responde
     * por IP ([internetPorIp]; sem isso é queda da internet, não do DNS). Guarda qual
     * servidor caiu ([servidorQueCaiu]) para a tela de Configurações avisar e para dar para voltar a ele.
     * Chamar fora da thread da tela. Devolve true se trocou.
     *
     * No caminho de volta (14/12/2026): no Automático com a marca de queda, tenta o servidor escolhido de novo
     * ([voltarAoEscolhidoSeVoltou]); assim os mesmos três lugares que já chamam esta função (HOME retomada, guardião a
     * cada 10 min, rede que subiu) também desfazem a troca quando a queda passa.
     */
    fun voltarAoAutomaticoSeQuebrado(ctx: Context): Boolean {
        val e = atual(ctx)
        if (e.modo == Modo.AUTOMATICO) { voltarAoEscolhidoSeVoltou(ctx); return false }
        if (e.modo != Modo.HOST) return false
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        // A rede Wi-Fi, não a "ativa": com o AdGuard VPN ligado a ativa é a VPN, e quem perde a validação quando o DNS
        // fixo cai é o Wi-Fi por baixo.
        @Suppress("DEPRECATION")
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: return false
        val caps = cm.getNetworkCapabilities(wifi) ?: return false
        if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return false
        // E o que os apps sentem: resolução na rede ativa (pela VPN, se houver). Se ainda resolve, não mexe.
        if (testarResolucao(ctx) != null) return false
        // Sem internet nenhuma (provedor fora, roteador reiniciando) o DNS fixo também "falha": não é ele o quebrado. Sem
        // esta conta, toda queda de internet da casa trocava o DNS escolhido (o filtro da família, por ex.) pelo automático
        // e nada voltava (caça de defeitos 02/12/2026). Só troca se a internet responde por IP, sem DNS.
        if (!internetPorIp(wifi)) return false
        val trocou = aplicar(ctx, Modo.AUTOMATICO)
        android.util.Log.w("TvLauncher.Dns", "DNS fixo ${e.host} sem resposta; voltei para o automatico (gravou=$trocou)")
        if (trocou) prefs(ctx).edit().putString(CHAVE_CAIU, e.host).apply()
        return trocou
    }

    private const val CHAVE_TENTOU = "caiu_tentou_em"   // hora (relógio do dia, ms) da última tentativa de voltar
    /** Intervalo entre tentativas de voltar ao escolhido: cada uma faz uma conexão TLS e, se trocar, até ~27 s de conferência. */
    const val INTERVALO_VOLTA_MS = 30 * 60_000L

    /**
     * Regra pura (DnsVoltaTest) de quando tentar o servidor que caiu de novo. Só com TUDO isto:
     *  - há marca de queda ([caiu]) e o sistema segue no Automático que a queda pôs;
     *  - o Wi-Fi está validado (internet de pé; sem ela o teste falharia por outro motivo);
     *  - nenhuma pausa do AdGuard está correndo e o servidor que caiu não é o do AdGuard (o AdGuard tem a volta dele);
     *  - a última tentativa foi há [INTERVALO_VOLTA_MS] ou mais (relógio que andou para trás conta como "já deu").
     */
    fun deveTentarVoltar(caiu: String?, modo: Modo, wifiValidado: Boolean, pausaAdGuard: Boolean,
                         caiuEhDoAdGuard: Boolean, agoraMs: Long, ultimaMs: Long): Boolean {
        if (caiu.isNullOrBlank() || modo != Modo.AUTOMATICO) return false
        if (!wifiValidado || pausaAdGuard || caiuEhDoAdGuard) return false
        // ClockAge.of: marca muito no futuro (relógio voltou) = idade infinita, então tenta.
        return ultimaMs <= 0L || br.paulo.tvlauncher.ClockAge.of(ultimaMs, agoraMs) >= INTERVALO_VOLTA_MS
    }

    /**
     * Se o servidor fixo que caiu voltou a responder, põe a TV nele de novo e apaga o aviso. Antes a troca para o
     * Automático era para sempre: uma queda curta deixava a casa sem o DNS escolhido (o filtro de malware, o da
     * família) até alguém abrir a tela de DNS. Pergunta ao servidor direto ([servidorResponde]) antes de mexer no
     * sistema; depois de trocar, [DnsSeguro.conferirDepoisDeTrocar] testa como os apps veem e desfaz se não resolver
     * (aí a marca fica e a próxima tentativa é daqui a [INTERVALO_VOLTA_MS]). Chamar fora da thread da tela.
     * Devolve true se voltou.
     */
    fun voltarAoEscolhidoSeVoltou(ctx: Context): Boolean {
        val p = prefs(ctx)
        val caiu = p.getString(CHAVE_CAIU, null)
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        val validado = wifi?.let { cm.getNetworkCapabilities(it) }
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val agora = System.currentTimeMillis()
        if (!deveTentarVoltar(caiu, atual(ctx).modo, validado, AdGuardStore.pausaAte(ctx) != null,
                caiu.equals(AdGuardStore.hostDot(ctx), ignoreCase = true), agora, p.getLong(CHAVE_TENTOU, 0L))) return false
        p.edit().putLong(CHAVE_TENTOU, agora).apply()
        val host = caiu ?: return false
        if (wifi == null || !servidorResponde(wifi, host)) {
            android.util.Log.i("TvLauncher.Dns", "DNS $host ainda sem resposta; sigo no automatico")
            return false
        }
        val antes = Estado(Modo.AUTOMATICO, null)
        val novo = Estado(Modo.HOST, host)
        if (!aplicar(ctx, Modo.HOST, host)) return false
        if (DnsSeguro.conferirDepoisDeTrocar(ctx, antes, novo)) {
            android.util.Log.w("TvLauncher.Dns", "DNS $host respondeu direto mas nao resolveu pelo sistema; fiquei no automatico")
            return false
        }
        if (!DnsSeguro.igual(atual(ctx), novo)) return false   // alguém trocou nesse meio tempo: a escolha é dele
        p.edit().remove(CHAVE_CAIU).remove(CHAVE_TENTOU).apply()
        android.util.Log.w("TvLauncher.Dns", "DNS $host voltou a responder; voltei para ele")
        return true
    }

    /**
     * O servidor DoT [host] responde pela [rede]? Conecta na porta 853, faz o TLS com a confiança padrão do Android,
     * CONFERE que o certificado é de [host] (o verificador de nome padrão do HTTPS; nada é afrouxado) e faz uma pergunta
     * de DNS de verdade ([DotProbe]). O nome do servidor é resolvido pelo DNS atual (o Automático). Faz rede.
     */
    fun servidorResponde(rede: android.net.Network, host: String, nome: String = "www.google.com"): Boolean {
        val enderecos = runCatching { rede.getAllByName(host).take(2) }.getOrNull() ?: return false
        val id = java.security.SecureRandom().nextInt(0x10000)
        return enderecos.any { ip ->
            runCatching {
                rede.socketFactory.createSocket().use { cru ->
                    cru.connect(java.net.InetSocketAddress(ip, 853), 3_000)
                    cru.soTimeout = 4_000
                    val fabrica = javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory
                    (fabrica.createSocket(cru, host, 853, true) as javax.net.ssl.SSLSocket).use { tls ->
                        tls.startHandshake()
                        if (!javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.session)) return@use false
                        val saida = tls.outputStream
                        saida.write(DotProbe.pergunta(id, nome)); saida.flush()
                        val entrada = java.io.DataInputStream(tls.inputStream)
                        val tamanho = entrada.readUnsignedShort()
                        if (tamanho < 12) return@use false
                        val corpo = ByteArray(tamanho).also { entrada.readFully(it) }
                        DotProbe.respostaBoa(id, corpo)
                    }
                }
            }.getOrDefault(false)
        }
    }

    /** Endereços públicos conhecidos (IP, sem DNS) e as portas: um responder basta para dizer "a internet está de pé". */
    private val SEM_DNS = listOf(byteArrayOf(1, 1, 1, 1) to 443, byteArrayOf(8, 8, 8, 8) to 53, byteArrayOf(9, 9, 9, 9) to 443)

    /** A internet responde pela [rede] sem passar pelo DNS? Abre (e fecha) uma conexão TCP com um IP público. Faz rede. */
    private fun internetPorIp(rede: android.net.Network): Boolean = SEM_DNS.any { (ip, porta) ->
        runCatching {
            rede.socketFactory.createSocket().use { s ->
                s.connect(java.net.InetSocketAddress(java.net.InetAddress.getByAddress(ip), porta), 3_000)
                true
            }
        }.getOrDefault(false)
    }

    /**
     * O servidor fixo que falhou e foi trocado pelo automático (null = nenhum). Some quando se escolhe outro DNS.
     * Só vale enquanto o sistema CONTINUA no automático que a queda pôs: se o DNS virou fixo ou desligado por qualquer
     * caminho (Configurações do Android, AdGuard ligado, linha de base de fábrica), o aviso é velho e sai aqui. Antes a
     * marca só saía pela tela de DNS e pela pausa do AdGuard, e a tela de Rede da Sala dizia "security.cloudflare-dns.com
     * não respondeu" muito depois de a casa ter outro DNS (Revisão, 09/12/2026).
     */
    fun servidorQueCaiu(ctx: Context): String? {
        val caiu = prefs(ctx).getString(CHAVE_CAIU, null) ?: return null
        if (atual(ctx).modo != Modo.AUTOMATICO) { esquecerQueCaiu(ctx); return null }
        return caiu
    }
    /** Nome que a pessoa reconhece ("Cloudflare"), não o endereço técnico; host desconhecido (DNS digitado à mão) fica como está. */
    fun nomeAmigavel(host: String): String = PRESETS.firstOrNull { it.host == host }?.nome ?: host
    /** Como [servidorQueCaiu], mas já com o nome para mostrar na tela. */
    fun nomeDoServidorQueCaiu(ctx: Context): String? = servidorQueCaiu(ctx)?.let(::nomeAmigavel)
    fun esquecerQueCaiu(ctx: Context) = prefs(ctx).edit().remove(CHAVE_CAIU).apply()

    /**
     * Tenta resolver um nome pela rede ativa e devolve quantos ms levou, ou null se não conseguiu.
     * Repete por até ~9 s NO TOTAL (prazo único: cada consulta sem cache espera só o que sobra), porque logo após trocar
     * o servidor o Android ainda está validando o TLS.
     * Num servidor fixo que não responde, o Android NÃO volta para o DNS normal: os nomes simplesmente param de resolver.
     * Chamar fora da thread da tela (faz rede).
     */
    fun testarResolucao(ctx: Context): Long? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val rede = cm.activeNetwork ?: return null
        // Prazo único de ~9 s: com o servidor mudo cada consulta poderia esperar 4 s, e 6 voltas virariam ~33 s
        // (e ~99 s nas 3 tentativas do DnsSeguro, longe dos ~27 s que ele conta).
        val fim = SystemClock.elapsedRealtime() + 9_000L
        while (true) {
            val resto = fim - SystemClock.elapsedRealtime()
            if (resto <= 0) return null
            resolverSemCache(rede, limiteMs = minOf(4_000L, resto))?.let { return it }
            if (fim - SystemClock.elapsedRealtime() <= 1_500L) return null
            Thread.sleep(1500)
        }
    }

    /**
     * Uma consulta de [nome] pela [rede] que PULA o cache do Android (rede-4, 10/11/2026). Devolve os ms ou null.
     * Por quê: `getAllByName` responde do cache por até alguns minutos depois de o servidor cair, e o teste dizia "ok"
     * com o DNS fora do ar. O `DnsResolver` (Android 10+) com FLAG_NO_CACHE_LOOKUP sempre pergunta ao servidor (pelo
     * mesmo caminho dos apps, com o DNS privado, se houver). Nada é configurado: é só uma pergunta.
     * Android 8/9 (sem DnsResolver; a TV é 14, então não acontece nela): fica o jeito antigo, que pode vir do cache.
     * Um nome inventado não serviria ali: "esse nome não existe" e "o servidor não respondeu" dão o mesmo erro.
     */
    fun resolverSemCache(rede: android.net.Network, nome: String = "www.google.com", limiteMs: Long = 4000): Long? {
        val inicio = SystemClock.elapsedRealtime()
        if (android.os.Build.VERSION.SDK_INT < 29) return try {
            rede.getAllByName(nome); SystemClock.elapsedRealtime() - inicio
        } catch (e: UnknownHostException) { null }
        val pronto = java.util.concurrent.CountDownLatch(1)
        var deu = false   // escrito na thread do resolvedor; o CountDownLatch garante que a gente lê o valor certo
        val cancelar = android.os.CancellationSignal()
        try {
            android.net.DnsResolver.getInstance().query(rede, nome, android.net.DnsResolver.FLAG_NO_CACHE_LOOKUP,
                Runnable::run, cancelar, object : android.net.DnsResolver.Callback<List<java.net.InetAddress>> {
                    // rcode 0 com endereço = o servidor respondeu de verdade. Qualquer outra coisa = falha.
                    override fun onAnswer(resposta: List<java.net.InetAddress>, rcode: Int) {
                        deu = rcode == 0 && resposta.isNotEmpty(); pronto.countDown()
                    }
                    override fun onError(erro: android.net.DnsResolver.DnsException) { pronto.countDown() }
                })
            if (!pronto.await(limiteMs, java.util.concurrent.TimeUnit.MILLISECONDS)) { cancelar.cancel(); return null }
        } catch (e: Exception) { return null }
        return if (deu) SystemClock.elapsedRealtime() - inicio else null
    }
}
