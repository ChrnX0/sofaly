package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.games.TurmaDiscordTv
import br.paulo.tvlauncher.network.AcordarPc

// Turma do Discord (configurar e chamar) e "Jogar no PC" (ideia 3) da JogosActivity, separados do arquivo principal
// (fase 5 da refatoração G). Extensões da tela: mesmo comportamento, só mudou de arquivo.

// ================================================================ turma: configurar e chamar

/**
 * O ID do servidor se digita aqui (só números; o teclado da TV abre no modo numérico). O webhook do "Chamar a
 * turma" é comprido demais para o controle: vai pelo painel web ou pelo adb (`EXTRAS --es o turma_webhook`).
 */
internal fun JogosActivity.configurarTurma() {
    val campo = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setSingleLine()
        hint = getString(R.string.turma_config_dica)
        setText(TurmaDiscordTv.servidor(this@configurarTurma))
    }
    val corpo = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(Estilo.texto(this@configurarTurma, Estilo.Papel.CORPO, getString(R.string.turma_config_texto)).apply { textSize = 18f; setLineSpacing(0f, 1.2f) })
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
    if (AcordarPc.macGuardado(this).isEmpty()) {
        CaixaTv(this).setTitle(R.string.jogos_jogar_pc).setMessage(R.string.jogos_pc_sem_mac)
            .setPositiveButton(android.R.string.ok, null).show(); return
    }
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
