package br.paulo.tvlauncher.network

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.provider.Settings
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.resources.R
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean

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

    /**
     * Guarda o servidor escolhido no painel. Reescolher um da lista vem sem nome ([digitado] vazio): fica o que ele já
     * tem (dado pela pessoa ou pelo AdGuard); só um servidor novo sem nome ganha o começo do endereço.
     */
    fun salvarEscolhido(ctx: Context, host: String, digitado: String) {
        val nome = digitado.trim().take(40).ifEmpty {
            salvos(ctx).firstOrNull { it.host.equals(host, ignoreCase = true) }?.nome ?: host.substringBefore('.')
        }
        salvar(ctx, Servidor(nome, host))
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

    // ---------------------------------------------------------------- rede de segurança (refeita em 14/12/2026)
    // Regras puras em DnsFallback (testadas no PC); aqui só o que mexe no sistema e na rede.

    private const val CHAVE_CAIU = "caiu_de"               // servidor escolhido que falhou
    private const val CHAVE_RESERVA = "caiu_reserva"       // reserva protegido em uso (sem ela = foi para o Automático)
    private const val CHAVE_TENTOU = "caiu_tentou_em"      // hora (relógio do dia, ms) da queda ou da última tentativa de voltar
    private const val CHAVE_TENTATIVAS = "caiu_tentativas" // quantas tentativas de voltar já houve (escolhe a espera)

    /** Horas das falhas seguidas do servidor fixo (só na memória: depois de reiniciar, a contagem começa do zero). */
    private val falhas = mutableListOf<Long>()
    private val conferindo = AtomicBoolean(false)
    private val reconferirMarcado = AtomicBoolean(false)
    private val voltaAgendada = AtomicBoolean(false)
    private val tentandoVoltar = AtomicBoolean(false)

    /**
     * Se o DNS fixo parou de funcionar, troca por um que funcione — numa TV da família, "DNS fora do ar" = "internet
     * quebrada", e o Android não sai sozinho de um servidor fixo mudo (ver [testarResolucao]).
     * Uma falha só conta quando as QUATRO coisas valem: modo é servidor fixo, a rede Wi-Fi perdeu a validação, um teste
     * real de resolução falhou (por ~9 s) e a internet responde por IP ([internetPorIp]; sem isso é queda da internet,
     * não do DNS). E só troca depois de [DnsFallback.FALHAS_PARA_TROCAR] falhas em [DnsFallback.JANELA_MS] (confere de
     * novo sozinha a cada [DnsFallback.RECONFERIR_MS] enquanto conta). Troca primeiro para o reserva protegido
     * ([DnsFallback.reserva], com filtro de malware); o Automático só se o reserva também não responder. Guarda qual
     * caiu e qual está no lugar ([queda]) para as Configurações avisarem, e agenda a volta ([agendarVolta]).
     * No estado da queda, tenta voltar ao escolhido ([voltarAoEscolhidoSeVoltou]); no reserva, também confere se ELE caiu.
     * Os três lugares que chamam esta função (HOME retomada, guardião a cada 10 min, rede que subiu) seguem os mesmos.
     * Chamar fora da thread da tela. Devolve true se trocou.
     */
    fun voltarAoAutomaticoSeQuebrado(ctx: Context): Boolean {
        val app = ctx.applicationContext ?: ctx
        if (servidorQueCaiu(app) != null) {
            agendarVolta(app)
            voltarAoEscolhidoSeVoltou(app)
        }
        val e = atual(app)
        if (e.modo != Modo.HOST) { limparFalhas(); return false }
        val host = e.host ?: return false
        if (!conferindo.compareAndSet(false, true)) return false
        try {
            val wifi = wifiComFixoMudo(app) ?: run { limparFalhas(); return false }
            val agora = System.currentTimeMillis()
            val lista = synchronized(falhas) {
                val nova = DnsFallback.registrar(falhas.toList(), agora)
                falhas.clear(); falhas.addAll(nova); nova
            }
            if (!DnsFallback.deveTrocar(lista, agora)) {
                val n = DnsFallback.recentes(lista, agora).size
                android.util.Log.i("TvLauncher.Dns", "DNS fixo $host sem resposta ($n de ${DnsFallback.FALHAS_PARA_TROCAR}); confiro de novo")
                reconferir(app)
                return false
            }
            limparFalhas()
            return trocarPorFuncionando(app, host, wifi)
        } finally {
            conferindo.set(false)
        }
    }

    /** O Wi-Fi, se o DNS fixo está mudo nele de verdade (as quatro condições de [voltarAoAutomaticoSeQuebrado]); senão null. */
    private fun wifiComFixoMudo(ctx: Context): android.net.Network? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        // A rede Wi-Fi, não a "ativa": com o AdGuard VPN ligado a ativa é a VPN, e quem perde a validação quando o DNS
        // fixo cai é o Wi-Fi por baixo.
        val wifi = redeWifi(cm) ?: return null
        val caps = cm.getNetworkCapabilities(wifi) ?: return null
        if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return null
        // E o que os apps sentem: resolução na rede ativa (pela VPN, se houver). Se ainda resolve, não mexe.
        if (testarResolucao(ctx) != null) return null
        // Sem internet nenhuma (provedor fora, roteador reiniciando) o DNS fixo também "falha": não é ele o quebrado. Sem
        // esta conta, toda queda de internet da casa trocava o DNS escolhido (o filtro da família, por ex.) e nada voltava
        // (caça de defeitos 02/12/2026). Só conta se a internet responde por IP, sem DNS.
        if (!internetPorIp(wifi)) return null
        return wifi
    }

    @Suppress("DEPRECATION")
    private fun redeWifi(cm: ConnectivityManager): android.net.Network? = cm.allNetworks.firstOrNull {
        cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun limparFalhas() = synchronized(falhas) { falhas.clear() }

    /** Confere de novo daqui a [DnsFallback.RECONFERIR_MS] (uma só agendada por vez). */
    private fun reconferir(app: Context) {
        if (!reconferirMarcado.compareAndSet(false, true)) return
        Fundo.escopo.launch(CoroutineName("dns-reconferir")) {
            try { delay(DnsFallback.RECONFERIR_MS) } finally { reconferirMarcado.set(false) }
            runCatching { voltarAoAutomaticoSeQuebrado(app) }
                .onFailure { android.util.Log.w("TvLauncher.Dns", "conferencia do DNS falhou: ${it.javaClass.simpleName}") }
        }
    }

    /**
     * [caiuHost] (o escolhido, ou o reserva que estava no lugar dele) falhou de vez: põe o reserva protegido, ou o
     * Automático se o reserva também não responder ou se o próprio reserva foi quem caiu. O servidor do AdGuard fica com
     * o Automático, como antes: a pausa/volta do AdGuard cuida dele ([AdGuardTv]).
     */
    private fun trocarPorFuncionando(app: Context, caiuHost: String, wifi: android.net.Network): Boolean {
        val p = prefs(app)
        val reservaAtual = if (servidorQueCaiu(app) != null) p.getString(CHAVE_RESERVA, null) else null
        val escolhido = if (reservaAtual != null) p.getString(CHAVE_CAIU, null) ?: caiuHost else caiuHost
        val r = DnsFallback.reserva(escolhido)
        val tentarReserva = reservaAtual == null && !escolhido.equals(AdGuardStore.hostDot(app), ignoreCase = true)
        var foiPara: String? = null
        if (tentarReserva && servidorResponde(wifi, r, ips = DnsFallback.enderecos(r))) {
            if (aplicar(app, Modo.HOST, r) && testarResolucao(app) != null) foiPara = r
            else android.util.Log.w("TvLauncher.Dns", "reserva $r respondeu direto mas nao resolveu pelo sistema")
        }
        if (foiPara == null && !aplicar(app, Modo.AUTOMATICO)) {
            android.util.Log.w("TvLauncher.Dns", "DNS fixo $caiuHost sem resposta; nao consegui gravar o automatico")
            return false
        }
        p.edit().putString(CHAVE_CAIU, escolhido)
            .apply { if (foiPara != null) putString(CHAVE_RESERVA, foiPara) else remove(CHAVE_RESERVA) }
            .putLong(CHAVE_TENTOU, System.currentTimeMillis()).putInt(CHAVE_TENTATIVAS, 0).apply()
        android.util.Log.w("TvLauncher.Dns", "DNS fixo $caiuHost sem resposta (${DnsFallback.FALHAS_PARA_TROCAR} vezes); " +
            "agora ${foiPara ?: "automatico"} ate $escolhido voltar")
        agendarVolta(app)
        return true
    }

    /**
     * Enquanto houver marca de queda, tenta voltar ao escolhido na hora da espera crescente ([DnsFallback.ESPERAS_MS]).
     * Uma só por processo; se o processo morrer, a próxima chamada de [voltarAoAutomaticoSeQuebrado] agenda de novo.
     */
    fun agendarVolta(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        if (!voltaAgendada.compareAndSet(false, true)) return
        Fundo.escopo.launch(CoroutineName("dns-volta")) {
            try {
                while (true) {
                    val caiu = servidorQueCaiu(app) ?: break
                    if (caiu.equals(AdGuardStore.hostDot(app), ignoreCase = true)) break   // o AdGuard tem a volta dele
                    val p = prefs(app)
                    val falta = DnsFallback.faltaParaTentar(p.getInt(CHAVE_TENTATIVAS, 0), System.currentTimeMillis(),
                        p.getLong(CHAVE_TENTOU, 0L))
                    if (falta > 0) { delay(falta + 500); continue }
                    runCatching { voltarAoEscolhidoSeVoltou(app) }
                        .onFailure { android.util.Log.w("TvLauncher.Dns", "volta do DNS falhou: ${it.javaClass.simpleName}") }
                    if (servidorQueCaiu(app) == null) break
                    delay(DnsFallback.MIN_ENTRE_TENTATIVAS_MS)   // não era hora (Wi-Fi sem validar, pausa do AdGuard): olha de novo
                }
            } finally {
                voltaAgendada.set(false)
            }
        }
    }

    /** A rede Wi-Fi acabou de ficar validada (subiu ou mudou): as falhas velhas não valem e vale tentar o escolhido já. */
    fun redeValidou(ctx: Context) {
        limparFalhas()
        voltarAoEscolhidoSeVoltou(ctx.applicationContext ?: ctx, forcar = true)
    }

    /**
     * Se o servidor escolhido que caiu voltou a responder, põe a TV nele de novo e apaga o aviso. Antes (até 14/12/2026)
     * a troca era para sempre. Pergunta ao servidor direto ([servidorResponde]) antes de mexer no sistema; depois de
     * trocar, [DnsSeguro.conferirDepoisDeTrocar] testa como os apps veem e devolve o estado da queda (reserva ou
     * Automático) se não resolver. Quando tentar: [DnsFallback.deveTentarVoltar]; [forcar] = a rede mudou ou validou.
     * Chamar fora da thread da tela. Devolve true se voltou.
     */
    fun voltarAoEscolhidoSeVoltou(ctx: Context, forcar: Boolean = false): Boolean {
        if (!tentandoVoltar.compareAndSet(false, true)) return false
        try {
            val p = prefs(ctx)
            val caiu = servidorQueCaiu(ctx) ?: return false
            val reserva = p.getString(CHAVE_RESERVA, null)
            val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
            val wifi = redeWifi(cm)
            val validado = wifi?.let { cm.getNetworkCapabilities(it) }
                ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val agora = System.currentTimeMillis()
            val feitas = p.getInt(CHAVE_TENTATIVAS, 0)
            val ultima = p.getLong(CHAVE_TENTOU, 0L)
            if (!DnsFallback.deveTentarVoltar(caiu, true, validado, AdGuardStore.pausaAte(ctx) != null,
                    caiu.equals(AdGuardStore.hostDot(ctx), ignoreCase = true), feitas, agora, ultima, forcar)) return false
            // Só a tentativa da hora avança a espera; a forçada (rede validou) só marca quando foi.
            val naHora = DnsFallback.faltaParaTentar(feitas, agora, ultima) == 0L
            p.edit().putLong(CHAVE_TENTOU, agora).apply { if (naHora) putInt(CHAVE_TENTATIVAS, feitas + 1) }.apply()
            if (wifi == null || !servidorResponde(wifi, caiu)) {
                android.util.Log.i("TvLauncher.Dns", "DNS $caiu ainda sem resposta; sigo no ${reserva ?: "automatico"}")
                return false
            }
            val antes = if (reserva != null) Estado(Modo.HOST, reserva) else Estado(Modo.AUTOMATICO, null)
            val novo = Estado(Modo.HOST, caiu)
            if (!aplicar(ctx, Modo.HOST, caiu)) return false
            if (DnsSeguro.conferirDepoisDeTrocar(ctx, antes, novo)) {
                android.util.Log.w("TvLauncher.Dns", "DNS $caiu respondeu direto mas nao resolveu pelo sistema; fiquei no ${reserva ?: "automatico"}")
                return false
            }
            if (!DnsSeguro.igual(atual(ctx), novo)) return false   // alguém trocou nesse meio tempo: a escolha é dele
            p.edit().remove(CHAVE_CAIU).remove(CHAVE_RESERVA).remove(CHAVE_TENTOU).remove(CHAVE_TENTATIVAS).apply()
            limparFalhas()
            android.util.Log.w("TvLauncher.Dns", "DNS $caiu voltou a responder; voltei para ele")
            return true
        } finally {
            tentandoVoltar.set(false)
        }
    }

    /**
     * O servidor DoT [host] responde pela [rede]? Conecta na porta 853, faz o TLS com a confiança padrão do Android,
     * CONFERE que o certificado é de [host] (o verificador de nome padrão do HTTPS; nada é afrouxado) e faz uma pergunta
     * de DNS de verdade ([DotProbe]). [ips] = endereços já conhecidos (os do reserva, [DnsFallback.enderecos]: com o
     * escolhido mudo não há DNS para achar o reserva); vazio = resolve [host] pelo DNS atual. Faz rede.
     */
    fun servidorResponde(rede: android.net.Network, host: String, nome: String = "www.google.com",
                         ips: List<ByteArray> = emptyList()): Boolean {
        val enderecos = if (ips.isNotEmpty()) ips.map { java.net.InetAddress.getByAddress(host, it) }
            else runCatching { rede.getAllByName(host).take(2) }.getOrNull() ?: return false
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
     * O servidor escolhido que falhou e foi trocado (null = nenhum). Só vale enquanto o sistema CONTINUA no estado que a
     * queda pôs (o reserva gravado, ou o Automático: [DnsFallback.noEstadoDaQueda]): se o DNS mudou por qualquer outro
     * caminho (Configurações do Android, AdGuard ligado, linha de base de fábrica), o aviso é velho e sai aqui. Antes a
     * marca só saía pela tela de DNS e pela pausa do AdGuard, e a tela de Rede da Sala dizia "security.cloudflare-dns.com
     * não respondeu" muito depois de a casa ter outro DNS (Revisão, 09/12/2026).
     */
    fun servidorQueCaiu(ctx: Context): String? {
        val p = prefs(ctx)
        val caiu = p.getString(CHAVE_CAIU, null) ?: return null
        val e = atual(ctx)
        if (!DnsFallback.noEstadoDaQueda(e.modo, e.host, p.getString(CHAVE_RESERVA, null))) { esquecerQueCaiu(ctx); return null }
        return caiu
    }

    /** Para a tela: quem caiu e quem está no lugar dele, os dois com o nome que a pessoa reconhece. */
    class Queda(val caiu: String, val emUso: String)

    /** A queda em curso (null = nenhuma). [Queda.emUso] é o reserva ("Quad9") ou "automático". */
    fun queda(ctx: Context): Queda? {
        val caiu = servidorQueCaiu(ctx) ?: return null
        val reserva = prefs(ctx).getString(CHAVE_RESERVA, null)
        return Queda(nomeAmigavel(caiu), reserva?.let(::nomeAmigavel) ?: ctx.getString(R.string.dns_rot_auto))
    }

    /** Nome que a pessoa reconhece ("Cloudflare"), não o endereço técnico; host desconhecido (DNS digitado à mão) fica como está. */
    fun nomeAmigavel(host: String): String = PRESETS.firstOrNull { it.host.equals(host, ignoreCase = true) }?.nome ?: host
    /** Como [servidorQueCaiu], mas já com o nome para mostrar na tela. */
    fun nomeDoServidorQueCaiu(ctx: Context): String? = servidorQueCaiu(ctx)?.let(::nomeAmigavel)
    fun esquecerQueCaiu(ctx: Context) {
        prefs(ctx).edit().remove(CHAVE_CAIU).remove(CHAVE_RESERVA).remove(CHAVE_TENTOU).remove(CHAVE_TENTATIVAS).apply()
        limparFalhas()
    }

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
