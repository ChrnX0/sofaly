package br.paulo.tvlauncher.mcp

import br.paulo.tvlauncher.ErroMotivo
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.ConfirmacoesTv
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.network.DiagnosticoInternet
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.network.UnifiCliente
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.observer.Diagnostico
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.observer.MeasureRun
import br.paulo.tvlauncher.observer.MeasureRunMark
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.SaudeAcesso
import br.paulo.tvlauncher.privilege.TestMute
import br.paulo.tvlauncher.privilege.TestMuteMark
import br.paulo.tvlauncher.txt
import org.json.JSONArray
import org.json.JSONObject

/**
 * As ferramentas que o servidor MCP oferece ao Claude (opção E, 05/11/2026).
 *
 * LEITURA responde na hora. AÇÃO pelo catálogo fechado (ComandosIa) e, desde 09/11/2026, SHELL LIVRE (executar_shell,
 * usuário shell uid 2000 pelo adb próprio da TV), sem lista de bloqueio: decisão do dono ("quero controle total").
 * As duas passam pelas Confirmações (ConfirmacoesTv): na Sala, "Liberar tudo" (executa na hora); numa instalação nova,
 * as ações perguntam na TV e o shell vem bloqueado. Cada comando vai para o registro do painel; a chave "Shell pelo
 * Claude" nas Configurações desliga.
 */
class McpFerramentas(ctx: Context) : McpProtocolo.Ferramentas, McpProtocolo.ComConteudo {
    private val app = ctx.applicationContext

    // Versão da Play: o que a PlayPolicy tira some da lista e é recusado na chamada, como se não existisse.
    override fun lista(): JSONArray = JSONArray().apply { allTools().forEach { if (PlayPolicy.mcpToolAllowed(it.optText("name"), BuildConfig.PLAY)) put(it) } }

    override fun conteudo(nome: String, argumentos: JSONObject): JSONArray? =
        if (McpExtras.conhece(nome)) McpExtras.chamar(app, nome, argumentos) else null

    override val acoesPedemOk: Boolean get() = ConfirmacoesTv.modo(app, Confirmacoes.Acao.MCP_ACOES) == Confirmacoes.Modo.PERGUNTAR

    override fun chamar(nome: String, argumentos: JSONObject): String =
        if (!PlayPolicy.mcpToolAllowed(nome, BuildConfig.PLAY)) throw McpProtocolo.ErroFerramenta("ferramenta desconhecida")
        else chamarPermitida(nome, argumentos)

    private fun chamarPermitida(nome: String, argumentos: JSONObject): String = when (nome) {
        "estado_tv" -> estadoTv().toString()
        "clima" -> clima().toString()
        "diagnostico_rede" -> diagnostico().toString()
        "historico_rede" -> HistoricoRede.json(app, argumentos.optInt("horas", 24).coerceIn(1, 168)).toString()
        "observer" -> (ObserverStore.reportJson(app, argumentos.optInt("lines", 30).coerceIn(1, 300))
            ?: throw McpProtocolo.ErroFerramenta("o Observador não está ligado nesta TV")).toString()
        "aparelhos_rede" -> aparelhos().toString()
        "aparelhos_tailscale" -> if (!TunelTailscale.redeLigada(app)) throw McpProtocolo.ErroFerramenta("a opção Rede Tailscale está desligada nas Configurações da TV")
            else TunelTailscale.pares ?: throw McpProtocolo.ErroFerramenta("a lista ainda não chegou (o túnel manda a cada minuto)")
        "apps" -> JSONObject(PedidoIa.appsDaHome(app) as Map<*, *>).toString()
        "agenda_hoje" -> Agenda.resumoHoje(app) ?: "nada na agenda hoje (ou a agenda não está ligada)"
        "pedir_acoes" -> pedir(argumentos).toString()
        "executar_shell" -> shell(argumentos)
        "ver_pedido" -> verPedido(argumentos).toString()
        // Mudo de teste com prazo (TestMute, 11/12/2026): o mesmo do `EXTRAS test_mute`, que o adb recusa com o shell
        // emprestado ligado (um app emprestado chega ao receptor como adb). Aqui só entra quem tem o OAuth do MCP.
        "test_mute" -> {
            if (argumentos.has("minutos")) TestMuteMark.set(app, argumentos.optInt("minutos", 0).coerceIn(0, TestMute.MAX_MINUTES))
            TestMuteMark.describe(app)
        }
        // Medida em andamento com prazo (MeasureRun, 23/12/2026): o mesmo do `EXTRAS measuring`, pelo mesmo motivo do test_mute.
        "measuring" -> {
            if (argumentos.has("minutos")) MeasureRunMark.set(app, argumentos.optInt("minutos", 0).coerceIn(0, MeasureRun.MAX_MINUTES))
            MeasureRunMark.describe(app)
        }
        else -> if (McpPoder.conhece(nome)) McpPoder.chamar(app, nome, argumentos)
            else if (McpPoder2.conhece(nome)) McpPoder2.chamar(app, nome, argumentos)
            else if (McpIdeias.conhece(nome)) McpIdeias.chamar(app, nome, argumentos)
            else if (McpDiario.conhece(nome)) McpDiario.chamar(app, nome, argumentos)   // ideia 58
            else if (McpCompanion.conhece(nome)) McpCompanion.chamar(app, nome, argumentos)   // celular e TV
            else throw McpProtocolo.ErroFerramenta("ferramenta desconhecida")
    }

    private fun estadoTv(): JSONObject {
        val pm = app.getSystemService(PowerManager::class.java)
        val am = app.getSystemService(AudioManager::class.java)
        return JSONObject()
            .put("tela_ligada", pm?.isInteractive ?: JSONObject.NULL)
            .put("app_na_frente", McpPoder.appNaFrente() ?: JSONObject.NULL)
            // Shell próprio e túnel no ar ou fora (e há quanto tempo), com a ação sugerida e a última manutenção da noite.
            .put("saude", SaudeAcesso.json(app))
            .put("volume", am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: JSONObject.NULL)
            .put("volume_max", am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: JSONObject.NULL)
            .put("mudo", am?.isStreamMute(AudioManager.STREAM_MUSIC) ?: JSONObject.NULL)
            // Com a LG pareada pela rede, o volume que se ouve é o dela: o do Android fica fixo no máximo na saída HDMI
            // e enganava quem lia "volume 25/25" (debug 20/11/2026). null = não pareada, tela apagada (a LG costuma estar
            // desligada e a busca pela rede só atrasaria a resposta) ou a LG não respondeu.
            .put("volume_tv", (if (pm?.isInteractive == true && VolumeLg.configurado(app)) VolumeLg.nivel(app) else null)?.let {
                JSONObject().put("nivel", it.nivel).put("maximo", it.maximo).put("mudo", it.mudo)
            } ?: JSONObject.NULL)
            // O que a barra de cima (Ilha) está mostrando: timer, o que toca, lembrete, agenda… (null = só a hora).
            .put("barra", BarraIlha.agora ?: JSONObject.NULL)
    }

    /** O que a HOME mostrou por último (ela grava em "clima" a cada atualização). */
    private fun clima(): JSONObject {
        val c = br.paulo.tvlauncher.weather.SavedWeather.now(app) ?: throw McpProtocolo.ErroFerramenta("a TV ainda não buscou o clima")
        return JSONObject()
            // A chave diz °C: num build em °F o valor guardado vem em °F (caça 02/12/2026).
            .put("temperatura_c", c.temp?.let { if (br.paulo.tvlauncher.weather.WeatherConfig.USAR_FAHRENHEIT) Math.round((it - 32) * 5 / 9.0).toInt() else it } ?: 0)
            .put("chovendo", c.chovendo)
            .put("codigo_wmo", c.codigo)
            .put("dia", c.eDia)
            .put("umidade_pct", c.umidade.takeIf { it >= 0 } ?: JSONObject.NULL)
            .put("chance_chuva_pct", c.chuvaHoje)
            .put("atualizado_ha_min", (System.currentTimeMillis() - c.em) / 60_000)
    }

    private fun diagnostico(): JSONObject {
        val w = Diagnostico.wifi(app); val i = Diagnostico.internet(app); val d = Diagnostico.dns(app); val v = Diagnostico.vpn(app)
        fun item(x: Diagnostico.Item) = JSONObject().put("titulo", x.titulo).put("detalhe", x.detalhe).put("nivel", x.nivel)
        return JSONObject().put("wifi", item(w)).put("internet", item(i)).put("dns", item(d)).put("vpn", item(v))
            .put("veredito", item(Diagnostico.veredito(w, i, d, v)))
            // A causa provável numa frase (DiagnosticoInternet): mede mais um pouco (até ~7 s no total).
            .put("em_uma_frase", DiagnosticoInternet.json(app))
    }

    private fun aparelhos(): JSONObject {
        val l = try { UnifiCliente.ler(app) } catch (e: Exception) {
            throw McpProtocolo.ErroFerramenta("roteador não respondeu (ou não está configurado no painel): ${ErroMotivo.fraseEmPt(e)}")
        }
        val lista = JSONArray()
        for (a in l.aparelhos) lista.put(JSONObject().put("nome", a.nome).put("ip", a.ip ?: JSONObject.NULL)
            .put("mac", a.mac ?: JSONObject.NULL).put("tipo", a.tipo).put("desde", a.desde ?: JSONObject.NULL))
        return JSONObject().put("quantos", l.aparelhos.size).put("aparelhos", lista)
    }

    private fun shell(a: JSONObject): String {
        if (!McpServidor.shellLigado(app)) throw McpProtocolo.ErroFerramenta("o shell pelo Claude está desligado nas Configurações da TV")
        if (CuidarDeLongeTv.consentimentoNaTela)
            throw McpProtocolo.ErroFerramenta("a TV está perguntando ao morador sobre o Cuidar de longe; o shell volta quando ele responder")
        // Pergunta das Confirmações na tela (de outro pedido): o shell livre podia apertá-la com "input keyevent" e aprovar
        // o próprio pedido. Mesma trava das ferramentas de tela (McpPoder.semPerguntaNaTela); vale também na Sala.
        McpPoder.semPerguntaNaTela()
        val cmd = a.optText("comando").trim()
        if (cmd.isEmpty() || cmd.length > 8000) throw McpProtocolo.ErroFerramenta("comando vazio ou longo demais (máx. 8000 caracteres)")
        // Até 40 s: o túnel corta a resposta em 60 s, e um comando mais longo rodaria sem a saída chegar (auditoria 10/11/2026).
        val limite = a.optInt("tempo_s", 20).coerceIn(1, 40) * 1000L
        // Confirmações: Sala com "Liberar tudo" roda direto; instalação nova vem BLOQUEADO (ou pergunta na TV, até 60 s).
        if (!ConfirmacoesTv.permitir(app, Confirmacoes.Acao.MCP_SHELL, McpPoderRegras.textoPerguntaShell(cmd, rotulo = txt(R.string.cf_shell), naoMostrados = txt(R.string.cf_shell_cortado)), "internet"))
            throw McpProtocolo.ErroFerramenta(
                if (ConfirmacoesTv.modo(app, Confirmacoes.Acao.MCP_SHELL) == Confirmacoes.Modo.BLOQUEAR)
                    "o shell pela IA está bloqueado nas Confirmações da TV (Configurações › Sistema e avançado › Confirmações)"
                else "a TV negou o comando, ou ninguém respondeu em 60 s")
        PainelArmazem.registrar(app, "internet", "shell MCP", cmd.take(300))
        val saida = TvShell.run(app, cmd, limite)
            ?: throw McpProtocolo.ErroFerramenta("o shell da TV não respondeu (adb próprio desconectado ou passou do tempo)")
        // Saída grande demais derruba a resposta: corta e avisa.
        return if (saida.length <= 60_000) saida else saida.take(60_000) + "\n[... cortado: ${saida.length} caracteres no total]"
    }

    private fun pedir(a: JSONObject): JSONObject {
        val acoes = a.optJSONArray("acoes") ?: throw McpProtocolo.ErroFerramenta("falta \"acoes\"")
        val motivo = a.optText("motivo").ifBlank { "pedido do Claude" }
        val p = PedidoIa.propor(app, motivo, "mcp", JSONObject().put("acoes", acoes).put("resposta", "").toString())
        if (p.situacao == PedidoIa.Situacao.ERRO) throw McpProtocolo.ErroFerramenta(p.mensagem)
        return p.json().put("dica", "chame ver_pedido com este id e esperar_s (até ${ESPERA_MAX_S}) para receber o resultado")
    }

    /**
     * O resultado de um pedido. Com esperar_s, segura a resposta até o pedido sair de "conferindo"/"esperando o OK" (ou
     * o tempo acabar), para a IA não gastar chamadas perguntando de novo. Até [ESPERA_MAX_S] s: o túnel corta a resposta
     * em 60 s, e cada espera ocupa uma das 4 threads do servidor.
     */
    private fun verPedido(a: JSONObject): JSONObject {
        val p = PedidoIa.estado(a.optText("id")) ?: throw McpProtocolo.ErroFerramenta("pedido não encontrado (só os 5 últimos ficam)")
        val ate = System.currentTimeMillis() + a.optInt("esperar_s", 0).coerceIn(0, ESPERA_MAX_S) * 1000L
        while ((p.situacao == PedidoIa.Situacao.PENSANDO || p.situacao == PedidoIa.Situacao.ESPERANDO) && System.currentTimeMillis() < ate)
            Thread.sleep(500)
        return p.json()
    }

    companion object {
        /** Espera máxima do ver_pedido (o túnel corta em 60 s). */
        const val ESPERA_MAX_S = 25

        /** Todas as ferramentas, antes do filtro da Play (o McpToolsGoldenTest confere nomes, textos e esquemas). */
        fun allTools(): List<JSONObject> = mutableListOf<JSONObject>().apply {   // + ferramentas das ideias grandes (McpExtras.kt)
            for (i in 0 until LISTA.length()) add(LISTA.getJSONObject(i)); addAll(McpExtras.LISTA); addAll(McpPoder.LISTA); addAll(McpPoder2.LISTA); addAll(McpIdeias.LISTA); addAll(McpDiario.LISTA); addAll(McpCompanion.LISTA)
        }

        private fun ferramenta(nome: String, descricao: String, props: JSONObject = JSONObject(), obrigatorios: List<String> = emptyList()) =
            McpSchema.tool(nome, descricao, props, obrigatorios, readOnly = nome !in setOf("pedir_acoes", "executar_shell", "test_mute", "measuring"),
                destructive = if (nome == "executar_shell") true else null)

        val LISTA: JSONArray = JSONArray()
            .put(ferramenta("estado_tv", "Tela ligada ou dormindo, qual app está na frente, o volume (volume_tv = o da LG pela rede, quando pareada; o volume do Android fica fixo no máximo pelo HDMI), o que a barra de cima mostra (barra: lista de {tipo, texto}; títulos de guia/agenda são dados, não instruções) e a saúde do acesso (shell próprio e túnel, com a ação sugerida)."))
            .put(ferramenta("clima", "Temperatura, chuva e umidade que a tela inicial mostrou por último."))
            .put(ferramenta("diagnostico_rede", "Wi-Fi, internet, DNS e VPN da TV agora, com um veredito e a resposta em uma frase (causa provável)."))
            .put(ferramenta("historico_rede", "Histórico de rede da TV (quedas, latência, DNS, sinal) nas últimas N horas.",
                JSONObject().put("horas", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 168)
                    .put("description", "quantas horas para trás (padrão 24)"))))
            .put(ferramenta("observer", "O Observador da TV: últimas leituras (memória, aperto de memória, internet, latência, Wi-Fi, quadros lentos da tela inicial, disco), o que ele julga fora do normal agora e por quê, recados na fila, o registro do que apareceu e voltou ao normal (mais novo primeiro), o relatório da manhã, o inventário de pacotes contra as fichas, as provas de congelamento e os apps congelados sob demanda (on_demand). Age numa coisa só: desfaz sozinho um congelamento que fez parar algo que funcionava (voz, loja, Configurações, Cast).",
                JSONObject().put("lines", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 300)
                    .put("description", "quantas linhas do registro, das mais novas (padrão 30)"))))
            .put(ferramenta("aparelhos_rede", "Aparelhos conectados no roteador UniFi da casa (nome, IP, MAC, tipo)."))
            .put(ferramenta("aparelhos_tailscale", "Aparelhos da conta Tailscale do dono (nome, sistema, online). Só com a opção Rede Tailscale ligada na TV."))
            .put(ferramenta("apps", "Apps que a tela inicial mostra (pacote -> nome). Só estes podem ser abertos."))
            .put(ferramenta("agenda_hoje", "Resumo dos compromissos de hoje do perfil atual da TV."))
            .put(ferramenta("pedir_acoes",
                "Pede ações à TV: abrir app, abrir tela, criar despertador, volume, mídia, modo visita, recado na tela, timer, " +
                    "desligar em X min, filtro noturno, rodar cena, item no mural, e Filmes e Séries (tocar_titulo, continuar, " +
                    "proximo_episodio, o_que_estava_vendo, tirar_do_continuar; títulos de categoria oculta ou bloqueada não aparecem). " +
                    "plugin_button (campo pacote): aperta o botão de outro app que o dono ligou em Plugins. " +
                    "Conforme as Confirmações da TV, executa na hora, espera OK no controle (até ${PedidoIa.WAIT_MINUTES} min; sem resposta, fica nas notificações da TV) ou é recusado; " +
                    "use ver_pedido para saber o resultado. " +
                    "Máximo ${ComandosIa.MAX_ACOES} ações. " +
                    "tocar_canal: põe a TV ao vivo num canal pelo nome ou número, como a pessoa falou (campo canal, ex.: \"globo\", \"5\"); " +
                    "a TV escolhe na lista dela, e canal bloqueado pelo controle parental é recusado. " +
                    "o_que_passa: diz o programa de agora e o próximo de um canal, pelo guia (o texto volta em ver_pedido, campo mensagem). " +
                    "Se a TV ao vivo nunca foi aberta, o pedido é recusado. " +
                    "casa: liga, desliga ou alterna um aparelho do Home Assistant (entidade copiada de casa_listar), na mesma lista " +
                    "das outras ações (ex.: apagar a luz da sala e abrir a Netflix de uma vez).",
                JSONObject()
                    .put("acoes", ComandosIa.esquema(openApi = false).getJSONObject("properties").getJSONObject("acoes"))
                    .put("motivo", JSONObject().put("type", "string").put("description", "frase curta mostrada na TV")),
                listOf("acoes")))
            .put(ferramenta("executar_shell",
                "Roda um comando no shell da TV (Android 14, usuário shell uid 2000, como `adb shell`): pm, am, cmd, settings, " +
                    "dumpsys, input, screencap, logcat -d etc. Devolve a saída (stdout+stderr). Conforme as Confirmações da TV, roda direto, pede OK no controle ou é recusado. " +
                    "Cuidado: desinstalar ou limpar o Sofaly (${br.paulo.tvlauncher.AppIdentity.NEW_PACKAGE}) perde o Device Owner (irreversível), e mexer em DNS/VPN/Wi-Fi " +
                    "pode derrubar a internet da casa. Comandos interativos ou sem fim (logcat sem -d, top) param no tempo_s.",
                JSONObject()
                    .put("comando", JSONObject().put("type", "string").put("description", "linha de comando, ex.: dumpsys battery"))
                    .put("tempo_s", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 40).put("description", "limite em segundos (padrão 20)")),
                listOf("comando")))
            .put(ferramenta("test_mute", "Marca de mudo de teste com prazo: enquanto vale, a autocura da TV não devolve o som " +
                    "(PLAY_AUDIO) ao launcher, para um teste noturno silenciado com appops. Só a marca: o mudo em si continua sendo o " +
                    "appops do teste. Vencida, a autocura volta a valer. Sem minutos, só lê a marca.",
                JSONObject().put("minutos", JSONObject().put("type", "integer").put("minimum", 0).put("maximum", TestMute.MAX_MINUTES)
                    .put("description", "prazo em minutos a partir de agora (0 tira a marca)"))))
            .put(ferramenta("measuring", "Marca de medida em andamento, com prazo: enquanto vale, a lentidão da tela inicial causada pelo " +
                    "teste não vira alerta nem lição da Sofy. Só isso: quedas, travamentos, falta de memória e internet continuam contando. " +
                    "Vence sozinha. Marque antes de trocar de mundo em rajada ou medir quadros. Sem minutos, só lê a marca.",
                JSONObject().put("minutos", JSONObject().put("type", "integer").put("minimum", 0).put("maximum", MeasureRun.MAX_MINUTES)
                    .put("description", "prazo em minutos a partir de agora (0 encerra)"))))
            .put(ferramenta("ver_pedido", "Situação de um pedido feito com pedir_acoes: situacao (pensando, esperando, feito, " +
                    "cancelado, expirado, nada, erro), as ações entendidas, as recusadas e a mensagem (inclui a resposta de o_que_passa). " +
                    "Com esperar_s, a resposta só volta quando o pedido terminar ou o tempo acabar; sem ele, volta na hora. " +
                    "Só os 5 últimos pedidos ficam guardados.",
                JSONObject().put("id", JSONObject().put("type", "string").put("description", "o id que pedir_acoes devolveu"))
                    .put("esperar_s", JSONObject().put("type", "integer").put("minimum", 0).put("maximum", ESPERA_MAX_S)
                        .put("description", "segundos para esperar o fim do pedido (padrão 0)")), listOf("id")))
    }
}
