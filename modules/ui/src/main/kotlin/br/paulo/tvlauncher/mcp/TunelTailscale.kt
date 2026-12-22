package br.paulo.tvlauncher.mcp

import br.paulo.tvlauncher.DeviceName
import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.KeystoreAes
import br.paulo.tvlauncher.NomeNo
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.resources.R
import java.io.File
import java.net.Inet4Address

/**
 * Sobe e vigia o túnel para a internet (programa Go em tunel/, empacotado como libtsnet.so). Opção E, 05/11/2026.
 *
 * O túnel é o Tailscale rodando DENTRO de um processo comum (tsnet), sem usar a vaga de VPN do Android: o AdGuard VPN
 * e o DNS privado continuam como estão. Ele publica https://<nome>.ts.net -> 127.0.0.1:[Config.MCP_PORTA] (McpServidor).
 *
 * Roda como o próprio launcher (não precisa do shell): o binário fica na pasta nativa do app, de onde o Android deixa
 * executar. Liga junto com o MCP; morreu, religa com espera crescente (10 s, 20 s ... até 5 min).
 *
 * Login no Tailscale: por QR code (o programa imprime "LOGIN <url>"; a TV e o painel mostram como QR; a pessoa abre no
 * celular e entra, por exemplo com a conta Google). Conta nova sem HTTPS/Funnel: "ATIVAR <url>", outro QR. Alternativa
 * para quem prefere: chave "tskey-auth-..." colada no painel (com PIN), guardada CIFRADA e APAGADA depois do 1º login.
 * Daí em diante o túnel usa o estado salvo na pasta tunel/ dos dados do app.
 *
 * Opção "rede Tailscale" (desligada por padrão, escolha do dono em 05/11/2026): o painel também abre pelos aparelhos da
 * conta Tailscale (http://sofaly-sala:8080, nunca pela internet aberta) e o MCP lista esses aparelhos (só leitura).
 */
object TunelTailscale {
    private const val TAG = "TvLauncher.Tunel"
    private const val PREFS = "tunel_seguro"     // fora do backup
    private const val APELIDO = "tailscale_chave"
    private const val CHAVE_PREFIXO = "prefixo"
    private const val CHAVE_HOSTNAME = "hostname"
    /**
     * Nome na rede Tailscale: prefixo + o nome do aparelho nas configurações da TV (NomeNo). TV nova nasce "sofaly-";
     * a que já tinha entrado no Tailscale segue "onetv-" (o endereço público, o conector MCP e as outras TVs dependem
     * dele) até alguém pedir a troca ([trocarPrefixo]). O NOME INTEIRO fica gravado na 1ª vez (03/12/2026; antes só o
     * prefixo, e renomear a TV nas configurações renomeava o nó e quebrava o conector) e não muda sozinho
     * ([NomeNo.hostnamePara]). Vai no backup da mesma TV junto com o crachá; para outra TV, não (IDENTIDADE_DA_TV).
     */
    fun nomeNo(ctx: Context): String {
        val p = prefs(ctx)
        val salvo = p.getString(CHAVE_HOSTNAME, null)
        val escolhido = NomeNo.hostnamePara(salvo, nome(ctx), DeviceName.of(ctx), prefixo(ctx))
        if (salvo != escolhido) p.edit().putString(CHAVE_HOSTNAME, escolhido).apply()
        return escolhido
    }

    /** "sofaly" ou "onetv" (ver [nomeNo]). */
    fun prefixo(ctx: Context): String {
        val p = prefs(ctx)
        val salvo = p.getString(CHAVE_PREFIXO, null)
        val escolhido = NomeNo.prefixoPara(salvo, nome(ctx), File(pastaEstado(ctx), "tailscaled.state").exists())
        if (salvo != escolhido) p.edit().putString(CHAVE_PREFIXO, escolhido).apply()
        return escolhido
    }

    /**
     * Troca o prefixo (só por adb: EXTRAS --es o tailscale_prefixo --es valor sofaly). O endereço público muda junto
     * (onetv-sala... -> sofaly-sala...): fazer só no horário combinado com o Paulo, e trocar o conector MCP em seguida.
     * O túnel sobe de novo com o nome novo; o endereço gravado fica o velho até o programa dizer o novo.
     */
    fun trocarPrefixo(ctx: Context, novo: String): String {
        if (novo !in NomeNo.PREFIXOS) return "prefixo inválido: use ${NomeNo.PREFIXOS.joinToString(" ou ")}"
        val antes = nomeNo(ctx)
        if (NomeNo.prefixoDe(antes) == novo) { prefs(ctx).edit().putString(CHAVE_PREFIXO, novo).apply(); return "já era $antes" }
        // O único caminho que troca o nome gravado: monta de novo com o nome do aparelho de agora.
        val depois = NomeNo.montar(DeviceName.of(ctx), novo)
        prefs(ctx).edit().putString(CHAVE_PREFIXO, novo).putString(CHAVE_HOSTNAME, depois).apply()
        reiniciar()
        return "$antes -> $depois; túnel reiniciando (o endereço novo aparece em tailscale_prefixo depois do login)"
    }

    /** Para o adb: prefixo, nome que o túnel usa e o endereço que ele recebeu. */
    fun estadoPrefixo(ctx: Context): String = "prefixo=${prefixo(ctx)} nome=${nomeNo(ctx)} endereco=${nome(ctx) ?: "-"}"

    @Volatile private var processo: Process? = null
    @Volatile private var querRodando = false
    @Volatile private var vigia: Thread? = null

    // O que o programa disse por último (só em memória: valem enquanto ele roda).
    @Volatile var urlLogin: String? = null; private set
    @Volatile var urlAtivar: String? = null; private set
    @Volatile var pares: String? = null; private set   // JSON (lista) dos aparelhos da conta, só com a opção de rede

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Lida na hora (Parts.nativeLibDir): com o túnel como parte instalada depois, a pasta do processo é a velha. */
    fun binario(ctx: Context) = File(br.paulo.tvlauncher.parts.Parts.nativeLibDir(ctx), "libtsnet.so")
    fun pastaEstado(ctx: Context) = File(ctx.filesDir, "tunel")

    /** O endereço público (ex.: sofaly-sala.tail1234.ts.net), ou null antes do 1º login. */
    fun nome(ctx: Context): String? = prefs(ctx).getString("nome", null)
    fun ultimoErro(ctx: Context): String? = prefs(ctx).getString("erro", null)
    fun conta(ctx: Context): String? = prefs(ctx).getString("conta", null)

    /** Painel e lista de aparelhos pela rede Tailscale. Desligado por padrão. */
    fun redeLigada(ctx: Context): Boolean = prefs(ctx).getBoolean("rede", false)
    fun definirRede(ctx: Context, sim: Boolean) {
        prefs(ctx).edit().putBoolean("rede", sim).apply()
        if (!sim) pares = null
        reiniciar()
    }

    fun atalhos(ctx: Context): String = prefs(ctx).getString("atalhos", "") ?: ""
    /** False se o texto for inválido (ver AtalhosTunel.ler). */
    fun definirAtalhos(ctx: Context, texto: String): Boolean {
        val l = AtalhosTunel.ler(texto) ?: return false
        prefs(ctx).edit().putString("atalhos", l.joinToString(", ")).apply()
        reiniciar()
        return true
    }

    /** O programa lê as opções só ao iniciar: derruba e o vigia sobe de novo (10 s). */
    fun reiniciar() { reinicioPedido = true; processo?.destroy() }
    /** Reinício pedido por quem mudou uma opção: o vigia volta em 10 s, sem herdar a espera crescente das quedas. */
    @Volatile private var reinicioPedido = false
    fun rodando(): Boolean = processo?.isAlive == true

    /** O IP de casa que o túnel recebeu ao subir (o programa só lê TUNEL_PAINEL no início). */
    @Volatile private var ipPainel: String? = null

    /**
     * Revisor 26/11: depois de o roteador trocar o IP da TV (ou de a TV ligar antes do Wi-Fi), o painel pela rede
     * Tailscale apontava para o endereço velho até reiniciar o launcher. O AnuncioUpnp confere o IP a cada minuto e
     * chama isto; mudou, o túnel sobe de novo com o IP certo.
     */
    fun conferirIp(ctx: Context) {
        if (!rodando() || !redeLigada(ctx.applicationContext)) return
        val agora = ipDaRede() ?: return
        if (agora != ipPainel) { Log.i(TAG, "IP de casa mudou: reiniciando o túnel"); reiniciar() }
    }

    /** Já entrou no Tailscale alguma vez (estado salvo) ou tem chave esperando o 1º login. Sem isso o login é pelo QR. */
    fun configurado(ctx: Context): Boolean = temChave(ctx) || File(pastaEstado(ctx), "tailscaled.state").exists()

    /** Liga ou desliga conforme o MCP. Idempotente; chamar de qualquer thread. */
    @Synchronized fun ajustar(ctx: Context) {
        val app = ctx.applicationContext
        querRodando = McpServidor.precisaServidor(app) && binario(app).exists()
        // Instalado em partes e sem a do túnel: pede (PartInstallResult chama este ajustar de novo quando ela entrar).
        if (McpServidor.precisaServidor(app) && !binario(app).exists()) br.paulo.tvlauncher.parts.PartsInstall.request(app, br.paulo.tvlauncher.parts.Parts.TUNNEL)
        if (querRodando && vigia?.isAlive != true) {
            vigia = Thread({ vigiar(app) }, "Tunel-vigia").apply { isDaemon = true; start() }
        } else if (!querRodando) {
            processo?.destroy()
            processo = null
        }
    }

    /**
     * Só para o túnel, sem apagar nada (auditoria de 10/11/2026). Usado ao restaurar o backup completo: se a restauração
     * falhar no meio, o crachá e a chave de antes continuam lá e o túnel volta como estava ([ajustar]).
     */
    @Synchronized fun pararSemApagar() {
        querRodando = false
        val p = processo; processo = null
        // destroy() é assíncrono: espera o processo sair de verdade antes de quem chamou mexer na pasta do túnel
        // (senão o tsnet ainda vivo podia regravar o crachá antigo por cima do restaurado).
        if (p != null) {
            p.destroy()
            if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly().waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    /** "Esquecer o Tailscale": para o túnel e apaga estado e chave (para entrar com outra conta). */
    @Synchronized fun esquecer(ctx: Context) {   // mesma trava do ajustar e do início do processo (mcp-10)
        val app = ctx.applicationContext
        querRodando = false
        processo?.destroy(); processo = null
        pastaEstado(app).deleteRecursively()
        prefs(app).edit().clear().commit()
        urlLogin = null; urlAtivar = null; pares = null
    }

    private fun vigiar(app: Context) {
        var espera = 10_000L
        while (querRodando) {
            val inicio = SystemClock.elapsedRealtime()
            try { rodarUmaVez(app) } catch (e: Exception) {
                // Boot da Sala (10/12/2026): "IP de casa mudou" derruba o processo de propósito, a leitura da saída dele
                // quebra ("erro ao gravar") e isso virava erro mostrado ao usuário, 40 ms depois do reinício pedido.
                if (reinicioPedido || !querRodando) Log.i(TAG, "túnel derrubado de propósito (${e.javaClass.simpleName})")
                else {
                    Log.w(TAG, "não iniciou: ${e.javaClass.simpleName}")   // o nome da exceção fica só no log
                    anotarErro(app, app.getString(R.string.tn_generico), "não iniciou: ${br.paulo.tvlauncher.ErroClaro.texto(app, e)}")
                }
            }
            if (!querRodando) break
            // Ficou de pé mais de 10 min: era uma queda, não um erro de configuração. Recomeça a espera curta.
            if (SystemClock.elapsedRealtime() - inicio > 10 * 60_000L) espera = 10_000L
            // Derrubado de propósito (opção mudou): não é erro, então não herda a espera de até 5 min.
            if (reinicioPedido) { reinicioPedido = false; espera = 10_000L }
            Log.i(TAG, "túnel parou; religo em ${espera / 1000} s")
            try { Thread.sleep(espera) } catch (_: InterruptedException) { break }
            espera = (espera * 2).coerceAtMost(5 * 60_000L)
        }
    }

    private fun rodarUmaVez(app: Context) {
        val pasta = pastaEstado(app).apply { mkdirs() }
        encerrarSobra(pasta)
        val pb = ProcessBuilder(binario(app).absolutePath).directory(pasta).redirectErrorStream(true)
        val env = pb.environment()
        env["TUNEL_DIR"] = pasta.absolutePath
        env["TUNEL_NOME"] = nomeNo(app)
        env["TUNEL_ALVO"] = "127.0.0.1:${Config.MCP_PORTA}"
        env["SSL_CERT_DIR"] = "/system/etc/security/cacerts"
        env["HOME"] = pasta.absolutePath
        dnsDoSistema(app)?.let { env["TUNEL_DNS"] = it }
        // Saída pela ponte Java (PonteTunel): o tráfego direto do processo filho não sai da TV (medido 06/11/2026).
        PonteTunel.garantir()?.let { env["HTTPS_PROXY"] = it; env["https_proxy"] = it; env["NO_PROXY"] = "127.0.0.1,localhost" }
        chave(app)?.let { env["TS_AUTHKEY"] = it }   // só existe até o 1º login dar certo
        if (redeLigada(app)) {
            ipPainel = ipDaRede()
            ipPainel?.let { env["TUNEL_PAINEL"] = "$it:${Config.PAINEL_PORTA}" }
            AtalhosTunel.ler(atalhos(app))?.takeIf { it.isNotEmpty() }?.let { env["TUNEL_ATALHOS"] = AtalhosTunel.paraAmbiente(it) }
        }
        // Degrau 4: Sessão junto / Continuar em outra TV precisam só da lista de TVs da conta (sem o painel na rede).
        if (EntreTvs.ligado(app)) env["TUNEL_PARES"] = "1"
        // Perfil de CPU do túnel sob pedido do adb (tunel/main.go, vigiarPedidoDePerfil): a pasta diag, onde o adb escreve.
        app.getExternalFilesDir(null)?.let { env["TUNEL_DIAG"] = java.io.File(it, "diag").apply { mkdirs() }.absolutePath }
        val p = pb.start()
        // mcp-10: publica o processo sob a MESMA trava de ajustar/esquecer e confere de novo. Se o MCP foi desligado
        // enquanto o programa subia, o destroy deles pegou "processo" ainda nulo; sem esta conferência o túnel ficava
        // de pé com o MCP desligado (ou recriava o estado que o esquecer acabou de apagar).
        synchronized(this) {
            if (!querRodando) { p.destroy(); return }
            processo = p
        }
        Log.i(TAG, "túnel iniciado")
        p.inputStream.bufferedReader().useLines { linhas ->
            for (l in linhas) {
                val (tipo, resto) = l.substringBefore(' ') to l.substringAfter(' ', "").trim()
                when (tipo) {
                    "LOGIN" -> if (urlTailscale(resto)) { urlLogin = resto; Log.i(TAG, "falta entrar no Tailscale (QR)") }
                    "ATIVAR" -> if (urlTailscale(resto)) { urlAtivar = resto; urlLogin = null; Log.i(TAG, "falta ligar o Funnel (QR)") }
                    "CONTA" -> { urlLogin = null; prefs(app).edit().putString("conta", resto.take(120)).apply() }
                    "PARES" -> if (resto.startsWith("[") && resto.length < 64_000) pares = resto
                    "NOME" -> {
                        val host = resto.lowercase()
                        if (host.endsWith(".ts.net") && host.all { it.isLetterOrDigit() || it in ".-" }) {
                            urlLogin = null; urlAtivar = null
                            prefs(app).edit().putString("nome", host).remove("erro").apply()
                            definirChave(app, null)   // login feito: a chave não é mais necessária
                            Log.i(TAG, "túnel no ar: https://$host")
                        }
                    }
                    "ERRO" -> anotarErro(app, mensagemDoErro(app, resto), resto.take(200))
                    "LOG" -> Log.i(TAG, "tsnet: " + resto.take(400))
                }
            }
        }
        p.waitFor()
        // Sob a trava e só se ainda for ESTE processo: desligar e religar rápido não pode deixar a vigia antiga zerar a
        // referência do processo novo (aí um "desligar" depois não conseguiria derrubá-lo).
        synchronized(this) { if (processo === p) processo = null }
        urlLogin = null; urlAtivar = null
    }

    /** Um túnel de uma vida anterior do launcher (ex.: reiniciou duas vezes seguidas) ainda rodando com a mesma pasta:
     *  encerra antes de subir outro. Confere em /proc que o número é mesmo do nosso binário (o número pode ter sido
     *  reaproveitado por outro processo). Mesmo UID: o Android deixa matar. */
    private fun encerrarSobra(pasta: File) {
        val arq = File(pasta, "tunel.pid")
        val pid = try { arq.readText().trim().toInt() } catch (_: Exception) { return }
        if (pid <= 1 || pid == android.os.Process.myPid()) return
        val linha = try { File("/proc/$pid/cmdline").readText() } catch (_: Exception) { "" }
        if (linha.contains("libtsnet.so")) { Log.w(TAG, "túnel antigo $pid ainda de pé; encerrando"); android.os.Process.killProcess(pid); Thread.sleep(500) }
        arq.delete()
    }

    /** Só mostramos como QR uma URL do próprio Tailscale (a saída do programa não decide para onde o celular vai). */
    fun urlTailscale(u: String): Boolean = u.length < 300 &&
        (u.startsWith("https://login.tailscale.com/") || u.startsWith("https://tailscale.com/")) && u.none { it.isWhitespace() }

    /** O IPv4 da TV na rede de casa (o painel só aceita conexão vinda da rede local; o túnel repassa por ele). */
    private fun ipDaRede(): String? = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    /** O erro cru do programa em Go (português técnico) vira uma frase clara no idioma do app; o texto cru só vai ao log. */
    internal fun mensagemDoErro(app: Context, cru: String): String = app.getString(
        when {
            cru.startsWith("login no Tailscale") || cru.startsWith("sessão do Tailscale expirou") -> R.string.tn_login
            cru.startsWith("Funnel (ligue") -> R.string.tn_funnel
            else -> R.string.tn_generico
        })

    private fun anotarErro(app: Context, mostrar: String, cru: String = mostrar) {
        Log.w(TAG, "túnel: $cru")
        prefs(app).edit().putString("erro", mostrar).apply()
    }

    /** O DNS da rede ativa (o Android não tem /etc/resolv.conf para o Go ler). Primeiro IPv4, ou null (o túnel usa 1.1.1.1). */
    private fun dnsDoSistema(app: Context): String? = try {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.dnsServers?.firstOrNull { it is Inet4Address }?.hostAddress
    } catch (e: Exception) { null }

    // ---------------------------------------------------------------- chave do Tailscale (só até o 1º login)

    /** "tskey-auth-..." ou "tskey-...": letras, números e hífen, de 20 a 200 caracteres. */
    fun chaveValida(c: String?): Boolean = c != null && c.startsWith("tskey-") && c.length in 20..200 &&
        c.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }

    fun temChave(ctx: Context): Boolean = prefs(ctx).contains("chave_cifrada")

    /** Grava (cifrada) ou apaga (null). False se o formato for inválido ou o Keystore falhar. */
    fun definirChave(ctx: Context, chave: String?): Boolean {
        if (chave == null) { prefs(ctx).edit().remove("chave_cifrada").remove("chave_iv").apply(); return true }
        if (!chaveValida(chave)) return false
        return try {
            val s = KeystoreAes.cifrar(APELIDO, chave.toByteArray(Charsets.US_ASCII))
            prefs(ctx).edit()
                .putString("chave_cifrada", s.dadosB64)
                .putString("chave_iv", s.ivB64)
                .remove("erro")
                .commit()
        } catch (e: Exception) { Log.w(TAG, "não cifrou a chave: ${e.javaClass.simpleName}"); false }
    }

    fun chave(ctx: Context): String? {
        val p = prefs(ctx)
        val cifrada = p.getString("chave_cifrada", null) ?: return null
        val iv = p.getString("chave_iv", null) ?: return null
        return try {
            String(KeystoreAes.decifrarB64(APELIDO, cifrada, iv), Charsets.US_ASCII)
        } catch (e: Exception) { Log.w(TAG, "não decifrou a chave: ${e.javaClass.simpleName}"); null }
    }
}
