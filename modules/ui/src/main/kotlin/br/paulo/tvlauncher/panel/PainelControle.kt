package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ErroMotivo

import br.paulo.tvlauncher.ClockAge
import android.accessibilityservice.AccessibilityService
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.util.Log
import android.view.Display
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.home.Home
import br.paulo.tvlauncher.input.DigitarNaTv
import br.paulo.tvlauncher.input.TextoNaTv
import br.paulo.tvlauncher.mcp.McpPoderRegras
import br.paulo.tvlauncher.network.LgNetcast
import br.paulo.tvlauncher.network.VolumeLg
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import br.paulo.tvlauncher.image.Images

/**
 * Aba "Controle" do painel no navegador e as ações extras de cada app (ver PainelWeb.kt):
 *  - foto da tela pela ACESSIBILIDADE (takeScreenshot, medido na fase 0: 1920x1080 em 37 ms; não depende do adb);
 *  - teclas do controle remoto e texto: VOLTAR e INÍCIO pela acessibilidade (na hora); as demais pelo shell
 *    (`input keyevent`, cerca de 1 s cada, porque o comando sobe uma JVM);
 *  - abrir, parar e limpar os dados de um app; ligar/apagar a tela e reiniciar a TV (Device Owner);
 *  - tempo de uso de hoje e espaço ocupado por app.
 * Nenhuma rota recebe comando livre: tecla vem de uma tabela fixa, texto só com letras e números simples.
 */
object PainelControle {
    private const val TAG = "TvLauncher.PainelCtl"

    // ---------------------------------------------------------------- foto da tela

    private val trava = Any()
    @Volatile private var ultimaFoto: Pair<Long, ByteArray>? = null
    private val executor by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "Painel-foto") } }

    /**
     * A tela da TV em JPEG 1280x720. Reaproveita a última foto se tiver menos de 700 ms (o Android só deixa tirar
     * uma a cada 333 ms, e duas abas abertas não dobram o custo). Devolve null e o motivo se não deu.
     */
    fun foto(): Pair<ByteArray?, String?> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null to "Android antigo demais para foto da tela"
        val servico = TvAccessibility.service ?: return null to "o serviço de acessibilidade do Sofaly está desligado"
        synchronized(trava) {
            ultimaFoto?.let { (quando, jpg) -> if (ClockAge.of(quando) < 700) return jpg to null }
            val pronto = CountDownLatch(1)
            var jpg: ByteArray? = null
            var erro: String? = null
            servico.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                        r.hardwareBuffer.close()
                        if (hw == null) { erro = "o Android não entregou a imagem"; return }
                        // HARDWARE -> memória comum já reduzida (1280x720 = 3,7 MB transitórios em vez de 8 MB).
                        val sw = Images.copy("panel/PainelControle", hw, Bitmap.Config.ARGB_8888, false)!!
                        hw.recycle()
                        val menor = if (sw.width > 1280) Images.scaled("panel/PainelControle", sw, 1280, sw.height * 1280 / sw.width, true) else sw
                        if (menor !== sw) sw.recycle()
                        jpg = ByteArrayOutputStream().use { menor.compress(Bitmap.CompressFormat.JPEG, 70, it); it.toByteArray() }
                        menor.recycle()
                    } catch (e: Exception) { erro = "erro ao converter: ${ErroMotivo.fraseEmPt(e)}" } finally { pronto.countDown() }
                }
                override fun onFailure(codigo: Int) {
                    // Código 3 = pediu de novo antes de 333 ms; 1 = o serviço não declarou canTakeScreenshot.
                    erro = "o Android recusou a foto (código $codigo)"; pronto.countDown()
                }
            })
            if (!pronto.await(5, TimeUnit.SECONDS)) return null to "a foto demorou demais"
            jpg?.let { ultimaFoto = System.currentTimeMillis() to it }
            return jpg to erro
        }
    }

    // ---------------------------------------------------------------- teclas e texto

    /** Nome no painel -> código da tecla (KeyEvent.KEYCODE_*). A lista fecha o que o navegador pode pedir. */
    val TECLAS = mapOf(
        "cima" to 19, "baixo" to 20, "esquerda" to 21, "direita" to 22, "ok" to 23,
        "voltar" to 4, "inicio" to 3, "menu" to 82, "play" to 85, "avancar" to 90, "retroceder" to 89,
        "volume+" to 24, "volume-" to 25, "mudo" to 164, "ligar" to 224, "apagar" to 223,
        "apagar_letra" to 67, "entrar" to 66,
        // Celular, folha "Mais" (15/12/2026): canal e entrada da TV, as teclas raras que o controle do celular agrupa.
        "canal+" to 166, "canal-" to 167, "entrada" to 178,
    )

    /** Teclas de volume que vão direto para a LG pela rede quando ela está pareada ([VolumeLg]). */
    private val teclaLg = mapOf("volume+" to LgNetcast.TECLA_SUBIR, "volume-" to LgNetcast.TECLA_DESCER, "mudo" to LgNetcast.TECLA_MUDO)

    /**
     * Aperta uma tecla. Devolve null se deu certo, ou o motivo. [pelaIa] = pedido do Claude pelo MCP: na versão da Play
     * a IA não usa a acessibilidade (PlayPolicy), então VOLTAR vai pelo shell e INÍCIO abre a nossa tela por Intent.
     */
    fun tecla(ctx: Context, nome: String, pelaIa: Boolean = false): String? {
        val codigo = TECLAS[nome] ?: return "tecla desconhecida"
        if (nome !in TECLAS_SEM_PERGUNTA) perguntaNaTela()?.let { return it }
        // Tecla pelo painel também é alguém usando a TV. Com o aviso de desligar na tela, ela só o cancela (igual ao controle).
        val cancelouAviso = AutoDesligar.avisoNaTela()
        AutoDesligar.atividade()
        if (soCancelaAviso(nome, cancelouAviso)) return null
        val servico = TvAccessibility.service.takeIf { !pelaIa || PlayPolicy.aiMayUseAccessibility(BuildConfig.PLAY) }
        // `input keyevent 3` não passa pelo filtro de teclas da acessibilidade e cairia no launcher do Google: sem o
        // serviço (IA na versão da Play), INÍCIO é a nossa própria tela inicial por Intent.
        // Teste 100% (Sala, 23/11/2026): o GLOBAL_ACTION_HOME da acessibilidade também resolve para o HomeActivity do
        // Google (prioridade 2) e o esqueleto dele aparecia ~1 s antes do vigia trazer a Sofaly. Agora INÍCIO é sempre a
        // nossa tela inicial por Intent, com ou sem o serviço.
        if (nome == "inicio") return null.also { Home.irParaHome(ctx) }
        // VOLTAR e INÍCIO pela acessibilidade: imediatos e sem shell.
        if (servico != null && nome == "voltar") return if (servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) null else "o Android recusou"
        // Volume com a LG pareada pela rede (ideia 49): a saída HDMI tem volume fixo e esta LG ignora o volume por CEC,
        // então `input keyevent 24` não mudava nada (debug 20/11/2026). Sem resposta da LG, tenta a tecla como antes.
        // Quem chama já está fora da thread da tela (painel e MCP); VolumeLg espera a rede.
        teclaLg[nome]?.let { lg -> if (VolumeLg.configurado(ctx) && VolumeLg.tecla(ctx, lg)) return null }
        return shell(ctx, "input keyevent $codigo")
    }

    /**
     * Com o aviso "a TV vai desligar" na tela, a tecla só o cancela (igual ao controle)... menos DORMIR ("apagar", o botão
     * Dormir do celular): quem a aperta quer a TV apagada agora, não mais um intervalo inteiro ligada (02/12/2026).
     */
    fun soCancelaAviso(nome: String, avisoNaTela: Boolean): Boolean = avisoNaTela && nome != "apagar"

    /** Roda um comando montado aqui no nosso shell. null = rodou; senão o motivo (sem resposta do shell). */
    private fun shell(ctx: Context, cmd: String): String? =
        if (TvShell.run(ctx, cmd) == null) "o acesso avançado do Sofaly não respondeu (a depuração sem fio está ligada?)" else null

    /** Texto aceito: o ASCII de ChecagensPainel.textoTvValido ou, com acento, TextoNaTv.validoPainel (ideia 56). */
    fun textoValido(t: String) = ChecagensPainel.textoTvValido(t) || TextoNaTv.validoPainel(t)

    /**
     * Com uma pergunta da TV aberta ("Permitir?", Confirmações "Perguntar na TV"), nenhuma tecla nem texto vindo de fora
     * (painel, convidado, MCP): quem responde é quem está na frente da TV. Revisor de segurança, 24/11/2026: pelo painel,
     * até o papel convidado apertava ▶ OK e aprovava o próprio PC no MTP. Liga, desliga e volume não respondem nada.
     */
    private val TECLAS_SEM_PERGUNTA = setOf("ligar", "apagar", "volume+", "volume-", "mudo")
    // Público (não internal): o teste PerguntaTravaTesteTest, no :app, chama.
    fun perguntaNaTela(): String? =
        if (br.paulo.tvlauncher.ConfirmacoesTv.atual() != null) "há uma pergunta na TV esperando a resposta de quem está na frente dela" else null

    fun digitar(ctx: Context, texto: String): String? {
        perguntaNaTela()?.let { return it }
        AutoDesligar.atividade()
        // Símbolos (senha com # $ % & ! ...): só pela acessibilidade, que escreve no campo sem passar por shell.
        // Sem campo em foco não há plano B (o `input text` não pode receber esses caracteres).
        if (!textoValido(texto)) {
            if (!TextoNaTv.validoSimbolos(texto, TextoNaTv.MAX_ACESSIBILIDADE)) return "texto inválido (até 500 caracteres, sem emoji nem quebra de linha)"
            return motivo(DigitarNaTv.tentar(texto))
        }
        // Ideia 56: com acento, escreve pela acessibilidade no campo em foco. Sem campo ou sem o serviço, cai no
        // `input text` sem acento ("ação" -> "acao"), como era antes.
        val ascii = if (TextoNaTv.precisaAcessibilidade(texto)) {
            when (val r = DigitarNaTv.tentar(texto)) {
                DigitarNaTv.Resultado.ESCRITO -> return null
                // Senha com texto: "é" sem acento ("e") também daria a senha errada; melhor dizer o porquê.
                DigitarNaTv.Resultado.SENHA_COM_TEXTO -> return motivo(r)
                DigitarNaTv.Resultado.SEM_CAMPO -> Unit
            }
            TextoNaTv.semAcento(texto).takeIf { ChecagensPainel.textoTvValido(it) } ?: return "nenhum campo de texto em foco na TV"
        } else texto
        // %s é como o `input text` entende espaço; o texto vai entre aspas simples e não tem aspas (barrado acima).
        val arg = ascii.replace(" ", "%s")
        return shell(ctx, "input text '$arg'")
    }

    /** O motivo, para o painel, de a acessibilidade não ter escrito. null = escreveu. */
    private fun motivo(r: DigitarNaTv.Resultado): String? = when (r) {
        DigitarNaTv.Resultado.ESCRITO -> null
        DigitarNaTv.Resultado.SEM_CAMPO -> "nenhum campo de texto em foco na TV"
        DigitarNaTv.Resultado.SENHA_COM_TEXTO -> SENHA_COM_TEXTO
    }

    /** Texto do painel (i18n-*.js): a senha já tem letras e a TV só lê bolinhas, então não dá para completar. */
    const val SENHA_COM_TEXTO = "o campo de senha já tem texto: apague o campo e envie a senha inteira de uma vez"

    /** Abre um link http(s) na TV (ideia 55, compartilhar do celular). null = abriu; senão o motivo. */
    fun abrirLink(ctx: Context, link: String): String? {
        if (!McpPoderRegras.linkValido(link)) return "link inválido"
        AutoDesligar.atividade()
        return try {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); null
        } catch (e: android.content.ActivityNotFoundException) { "nenhum app da TV abre este link" }
        catch (e: Exception) { "o Android não deixou abrir (${ErroMotivo.fraseEmPt(e)})" }
    }

    /**
     * Abre um link http(s) no navegador do Sofaly (item 4 da fila do navegador, 02/12/2026): o link que veio do "compartilhar"
     * do celular cai no navegador com cursor, cadeado, modo infantil e botão de vídeo, em vez de depender de qual app da TV
     * se registrou para links. null = abriu; senão o motivo.
     */
    fun abrirNoNavegador(ctx: Context, link: String): String? {
        if (!McpPoderRegras.linkValido(link)) return "link inválido"
        AutoDesligar.atividade()
        return try {
            ctx.startActivity(android.content.Intent(ctx, br.paulo.tvlauncher.BrowserActivity::class.java)
                .putExtra(br.paulo.tvlauncher.BrowserActivity.EXTRA_URL, link)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); null
        } catch (e: Exception) { "o Android não deixou abrir (${ErroMotivo.fraseEmPt(e)})" }
    }

    // ---------------------------------------------------------------- apps: abrir, parar, limpar dados

    fun abrir(ctx: Context, pacote: String): String? {
        val pm = ctx.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(pacote) ?: pm.getLaunchIntentForPackage(pacote)
            ?: return "este app não tem tela para abrir"
        return try {
            // Abrir tela vindo de segundo plano: liberado porque o launcher tem a permissão de sobreposição.
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
        } catch (e: Exception) { "o Android não deixou abrir: ${ErroMotivo.fraseEmPt(e)}" }
    }

    /** Força a parada (como "Forçar parada" nas Configurações). O app volta a funcionar ao ser aberto de novo. */
    fun parar(ctx: Context, pacote: String): String? {
        if (PainelApps.protegido(ctx, pacote)) return "este app não se para pelo painel (o sistema ou o Sofaly dependem dele)"
        if (!ChecagensPainel.pacoteValido(pacote)) return "pacote inválido"
        return shell(ctx, "am force-stop $pacote")
    }

    // ---------------------------------------------------------------- uso e espaço

    /** Minutos de uso HOJE (desde a meia-noite) por pacote, só os que foram usados. */
    fun usoHoje(ctx: Context): JSONObject {
        val o = JSONObject()
        try {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val meiaNoite = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            for ((p, s) in usm.queryAndAggregateUsageStats(meiaNoite, System.currentTimeMillis())) {
                val min = s.totalTimeInForeground / 60_000
                if (min > 0) o.put(p, min)
            }
        } catch (e: Exception) { Log.w(TAG, "uso: ${e.safeSummary()}") }
        return o
    }

    /** Espaço do app em bytes: o app, os dados e o cache. null se o Android não informar. */
    fun espaco(ctx: Context, pacote: String): JSONObject? = try {
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, pacote, Process.myUserHandle())
        JSONObject().put("app", s.appBytes).put("dados", s.dataBytes).put("cache", s.cacheBytes)
    } catch (e: Exception) { null }
}
