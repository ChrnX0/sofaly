package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.games.TurmaDiscord
import br.paulo.tvlauncher.games.TurmaDiscordTv
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.JogosActivity.Companion.P_TURMA
import br.paulo.tvlauncher.network.AcordarPc
import br.paulo.tvlauncher.settings.OpcaoTv
import br.paulo.tvlauncher.settings.comPinNaTv
import br.paulo.tvlauncher.settings.gravarNaTv
import br.paulo.tvlauncher.settings.listaNaTv
import br.paulo.tvlauncher.settings.pcNaTv
import br.paulo.tvlauncher.settings.textoNaTv

// Turma do Discord (a prateleira, a busca, configurar e chamar) e "Jogar no PC" (ideia 3) da JogosActivity, separados do arquivo principal
// (fase 5 da refatoração G). Extensões da tela: mesmo comportamento, só mudou de arquivo.

// ================================================================ turma: a prateleira e a busca

/** A sala de voz (OK = QR grande), quem está online, "Chamar a turma" e a configuração. */
internal fun JogosActivity.prateleiraTurma(): CruzOuvir.Prateleira {
    val itens = ArrayList<CruzOuvir.Item>()
    val config = CruzOuvir.Item("config", getString(R.string.turma_config_titulo), getString(R.string.turma_mostrar_texto),
        icone = IconeOuvir.Tipo.OPCOES, abrir = { configurarTurma() })
    when (val e = turma) {
        null -> itens += CruzOuvir.Item("procurando", getString(R.string.turma_procurando), "", icone = IconeOuvir.Tipo.TURMA)
        TurmaDiscordTv.Estado.SemServidor -> itens += CruzOuvir.Item("config", getString(R.string.turma_mostrar_titulo),
            getString(R.string.turma_mostrar_texto), icone = IconeOuvir.Tipo.TURMA, abrir = { configurarTurma() })
        TurmaDiscordTv.Estado.Desligado -> itens += CruzOuvir.Item("config", getString(R.string.turma_desligado_titulo),
            getString(R.string.turma_desligado_texto), icone = IconeOuvir.Tipo.TURMA, abrir = { configurarTurma() })
        TurmaDiscordTv.Estado.SemRede -> { itens += CruzOuvir.Item("semrede", getString(R.string.turma_sem_rede), "",
            icone = IconeOuvir.Tipo.REDE, abrir = { buscarTurma() }); itens += config }
        is TurmaDiscordTv.Estado.Pronta -> {
            val t = e.turma
            val servidor = TurmaDiscordTv.servidor(this)
            for (sala in t.salas) {
                val nomes = sala.membros.map { it.nome }
                itens += CruzOuvir.Item("sala:" + sala.id, getString(R.string.turma_na_voz) + " · " + sala.nome,
                    juntar(nomes) + "\n" + getString(R.string.turma_qr_dica), icone = IconeOuvir.Tipo.TURMA,
                    abrir = { mostrarQrGrande(sala, servidor) })
            }
            if (TurmaDiscordTv.temWebhook(this)) itens += CruzOuvir.Item("chamar", getString(R.string.turma_chamar),
                getString(R.string.turma_chamado), icone = IconeOuvir.Tipo.CONTROLE, abrir = { chamarTurma(escolhido?.nome) })
            val gente = t.salas.flatMap { it.membros } + t.outros
            for ((i, m) in gente.withIndex()) itens += CruzOuvir.Item("membro:$i:" + m.nome, m.nome, statusMembro(m), capa = m.avatar.orEmpty(),
                cobrir = true, cor = Estilo.corCapa(m.nome),
                monograma = ShortText.first(m.nome).uppercase(), abrir = { m.canalVoz?.let { id -> t.salas.firstOrNull { it.id == id } }?.let { mostrarQrGrande(it, servidor) } })
            if (gente.isEmpty()) itens += CruzOuvir.Item("ninguem", getString(R.string.turma_ninguem), "", icone = IconeOuvir.Tipo.TURMA)
            else if (t.online > gente.size) itens += CruzOuvir.Item("mais_online", getString(R.string.turma_mais_online, t.online - gente.size),
                t.servidor, icone = IconeOuvir.Tipo.TURMA)
            itens += config
        }
    }
    val nome = (turma as? TurmaDiscordTv.Estado.Pronta)?.turma?.let { t -> getString(R.string.turma_titulo) + "\n" + getString(R.string.turma_online, t.online) /* pente fino 19/11: " · " quebrava e a 2ª linha começava com "·" */ }
        ?: getString(R.string.turma_titulo)
    return CruzOuvir.Prateleira(P_TURMA, nome, IconeOuvir.Tipo.TURMA, itens)
}

/** "online", "Fortnite" ou "ocupado · EA FC": a palavra do status vai junto quando não está só online. */
private fun JogosActivity.statusMembro(m: TurmaDiscord.Membro): String {
    val status = getString(when (m.status) {
        TurmaDiscord.Status.ONLINE -> R.string.turma_status_online
        TurmaDiscord.Status.AUSENTE -> R.string.turma_ausente
        TurmaDiscord.Status.OCUPADO -> R.string.turma_ocupado
    })
    return when { m.jogo == null -> status; m.status == TurmaDiscord.Status.ONLINE -> m.jogo!!; else -> "$status · ${m.jogo}" }
}

internal fun JogosActivity.buscarTurma() {
    if (TurmaDiscordTv.servidor(this).isEmpty()) { turma = TurmaDiscordTv.Estado.SemServidor; montar(); return }
    val app = applicationContext
    Fundo.rodar("jogos-turma") {
        val e = TurmaDiscordTv.buscar(app)
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            // A rede caiu por um instante: fica a turma de antes em vez de piscar "sem conexão".
            if (e is TurmaDiscordTv.Estado.SemRede && turma is TurmaDiscordTv.Estado.Pronta) return@runOnUiThread
            turma = e; montar()
        }
    }
}

// ================================================================ turma: configurar e chamar

/** O servidor (só números) e o webhook do "Chamar a turma" (21/12/2026; antes só pelo painel ou pelo adb). */
internal fun JogosActivity.configurarTurma() {
    val tem = TurmaDiscordTv.temWebhook(this)
    listaNaTv(getString(R.string.turma_config_titulo), listOf(
        OpcaoTv(getString(R.string.turma_config_dica), TurmaDiscordTv.servidor(this).ifEmpty { getString(R.string.cl_nao_definido) }) { configurarServidor() },
        OpcaoTv(getString(R.string.tvp_turma_webhook), getString(if (tem) R.string.cl_definido else R.string.cl_nao_definido)) { comPinNaTv { configurarWebhook() } }))
}

/** Quem tem o link escreve no canal: pede o PIN antes e o guardado nunca aparece. Em branco apaga. */
private fun JogosActivity.configurarWebhook() {
    val titulo = getString(R.string.turma_config_titulo)
    textoNaTv(titulo, getString(R.string.tvp_turma_webhook), max = 300, endereco = true, vazio = true) { url ->
        gravarNaTv(titulo, depois = { montar(); buscarTurma() }) { c ->
            if (TurmaDiscordTv.guardarWebhook(c, url)) null else getString(R.string.tvp_turma_webhook_invalido)
        }
    }
}

/** O ID do servidor: o teclado da TV abre no modo numérico. */
private fun JogosActivity.configurarServidor() {
    val campo = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setSingleLine()
        hint = getString(R.string.turma_config_dica)
        setText(TurmaDiscordTv.servidor(this@configurarServidor))
    }
    val corpo = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(Estilo.texto(this@configurarServidor, Estilo.Papel.CORPO, getString(R.string.turma_config_texto)).apply { textSize = 18f; setLineSpacing(0f, 1.2f) })
        addView(campo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E2) })
    }
    val caixa = CaixaTv(this).setTitle(R.string.turma_config_titulo).setView(corpo)
        .setPositiveButton(R.string.turma_config_guardar) { _, _ -> guardarServidor(campo.text.toString()) }
        .setNegativeButton(android.R.string.cancel, null)
    if (TurmaDiscordTv.servidor(this).isNotEmpty()) caixa.setNeutralButton(getString(R.string.turma_config_tirar)) { _, _ -> guardarServidor("") }
    caixa.show()
    campo.requestFocus()
}

internal fun JogosActivity.guardarServidor(id: String) {
    if (!TurmaDiscordTv.guardarServidor(this, id)) {
        AvisoTv.rapido(this, getString(R.string.turma_config_titulo), getString(R.string.turma_id_invalido)); return
    }
    turma = if (id.isBlank()) TurmaDiscordTv.Estado.SemServidor else null
    montar()
    buscarTurma()
}

/** Manda "Bora jogar <jogo>?" no canal do webhook, depois de mostrar o texto e perguntar. */
internal fun JogosActivity.chamarTurma(jogo: String?) {
    val texto = if (jogo.isNullOrBlank()) getString(R.string.turma_chamado) else getString(R.string.turma_chamado_jogo, jogo)
    CaixaTv(this).setTitle(R.string.turma_chamar_pergunta).setMessage(texto)
        .setPositiveButton(R.string.turma_mandar) { _, _ ->
            val app = applicationContext
            Fundo.rodar("jogos-chamar") {
                val r = TurmaDiscordTv.chamar(app, texto)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    AvisoTv.rapido(this, getString(R.string.turma_chamar), getString(when (r) {
                        TurmaDiscordTv.Chamado.ENVIADO -> R.string.turma_enviado
                        TurmaDiscordTv.Chamado.ESPERE -> R.string.turma_espere
                        TurmaDiscordTv.Chamado.SEM_WEBHOOK, TurmaDiscordTv.Chamado.FALHOU -> R.string.turma_falhou
                    }))
                }
            }
        }
        .setNegativeButton(android.R.string.cancel, null).show()
}

// ================================================================ jogar no PC (ideia 3)

/** [pacote] = o app de PC em foco ("Ligar o PC e jogar"); null = o botão geral, que escolhe o app. */
internal fun JogosActivity.jogarNoPc(pacote: String?) {
    if (AcordarPc.macGuardado(this).isEmpty()) { pcNaTv(); return }   // guarda o PC aqui mesmo (21/12/2026); antes mandava ao painel
    if (pacote != null) { acordarEAbrir(pacote); return }
    val instalados = Jogos.APPS_PC.filter { JogosTv.instalado(this, it) }.toSet()
    val app = Jogos.appDoPc(instalados, JogosTv.appPcEscolhido(this))
    if (app == null) {
        CaixaTv(this).setTitle(R.string.jogos_jogar_pc).setMessage(R.string.jogos_pc_sem_app)
            .setPositiveButton(R.string.jogos_baixar) { _, _ -> mostrarLoja() }
            .setNegativeButton(android.R.string.cancel, null).show(); return
    }
    if (instalados.size > 1 && JogosTv.appPcEscolhido(this) == null) { escolherAppPc(instalados.toList()); return }
    acordarEAbrir(app)
}

/** Mais de um app de PC instalado: pergunta uma vez qual usar (a escolha fica guardada). */
internal fun JogosActivity.escolherAppPc(apps: List<String>) = lista(getString(R.string.jogos_pc_qual_app), apps.map { p ->
    val nome = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
    nome to { JogosTv.escolherAppPc(this, p); acordarEAbrir(p) }
})

internal fun JogosActivity.acordarEAbrir(app: String) {
    if (esperandoPc) return
    esperandoPc = true
    val texto = Estilo.texto(this, Estilo.Papel.CORPO, getString(R.string.jogos_pc_acordando, 0)).apply { textSize = 19f }
    val janela = CaixaTv(this).setTitle(R.string.jogos_jogar_pc).setView(texto)
        .setNegativeButton(android.R.string.cancel) { _, _ -> esperandoPc = false }
        .setOnCancelListener { esperandoPc = false }.show()
    val app0 = applicationContext
    Fundo.rodar("jogos-pc") {
        val ok = JogosTv.acordarEEsperar(app0, { s -> runOnUiThread { texto.text = getString(R.string.jogos_pc_acordando, s) } }, { !esperandoPc })
        runOnUiThread {
            if (isDestroyed || !esperandoPc) return@runOnUiThread
            esperandoPc = false
            runCatching { janela.dismiss() }
            if (!ok) AvisoTv.rapido(this, getString(R.string.jogos_jogar_pc), getString(R.string.jogos_pc_nao_respondeu))
            abrirOuAvisar(app)   // abre mesmo sem resposta: o app de PC mostra o próprio erro e deixa tentar de novo
        }
    }
}
