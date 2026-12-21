package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.DestinoPainel
import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.BackupNoturnoRegras
import br.paulo.tvlauncher.backup.CofreBackup
import br.paulo.tvlauncher.backup.DriveBackup
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.backup.BackupNoturno

/**
 * Tela do backup noturno cifrado (BackupNoturno.kt). Abre pela linha "Backup automático" das Configurações > Sistema.
 * Mesmo jeito da tela de Extras: fundo escuro, uma linha por opção, OK muda, ◀ ▶ ajustam o horário.
 *
 * Com PIN definido (o do painel), qualquer mudança pede o PIN uma vez: sem isso, quem pegasse o controle trocaria o
 * destino ou desligaria o backup.
 */
class BackupNoturnoActivity : Activity() {
    // Molde das telas de ajuste (ColumnsScreen; passada da Sala 27/11/2026: esta ainda era a coluna única esticada):
    // rótulo à esquerda, o valor de agora à direita. Uma seção só, então o trilho some.
    private lateinit var tela: ColumnsScreen
    private lateinit var coluna: LinearLayout
    /** Cada linha: o texto do valor e como relê-lo (o rótulo não muda). */
    private val linhas = mutableListOf<Triple<LinearLayout, TextView, () -> String>>()
    private var pinOk = false
    internal var rodando = false
        private set

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro da atualização vigiada
        tela = ColumnsScreen(this, getString(R.string.bkn_titulo), getString(R.string.bkn_explica))
        coluna = tela.section(getString(R.string.bkn_titulo))
        montar()
        setContentView(tela.root)
        tela.start(linhas.firstOrNull()?.first)
    }

    override fun onResume() { super.onResume(); atualizar() }

    private fun dp(v: Int) = Estilo.dp(this, v)

    private fun montar() {
        linha(getString(R.string.bkn_titulo), { getString(if (BackupNoturno.ligado(this)) R.string.bkn_ligado else R.string.bkn_desligado) }) {
            comPin {
                val ligar = !BackupNoturno.ligado(this)
                if (!BackupNoturno.definirLigado(this, ligar)) mostrar(getString(R.string.bkn_sem_senha))
            }
        }
        linha(getString(R.string.bkn_senha), { getString(if (BackupNoturno.temSenha(this)) R.string.bkn_senha_ok else R.string.bkn_senha_falta) }) {
            comPin { pedirSenha() }
        }
        val horario = linha(getString(R.string.bkn_horario), { "‹  " + TimeText.minuteOfDay(BackupNoturno.minutoDoDia(this)) + "  ›" }) {
            comPin { mudarHorario(30) }
        }
        horario.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { comPin { mudarHorario(-30) }; true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { comPin { mudarHorario(30) }; true }
                else -> false
            }
        }
        linha(getString(R.string.bkn_extra), { BackupNoturno.rotuloDestino(this, BackupNoturno.destino(this)) }) {
            comPin {
                // Ler as contas decifra pelo Keystore: fora da thread da tela, e aplica o resultado nela.
                val app = applicationContext
                Fundo.rodar {
                    val lidas = MidiaArmazem.contasOuNull(app)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        // Sem ler as contas, passar ao próximo destino trocaria o que está escolhido.
                        if (lidas == null) { AvisoTv.rapido(this, getString(R.string.contas_nao_leu), "", 8); return@runOnUiThread }
                        val contas = BackupNoturno.contasSmb(lidas)
                        val nuvens = BackupNoturno.contasNuvem(lidas)
                        val novo = BackupNoturnoRegras.proximoDestino(BackupNoturno.destino(app), contas.map { it.id },
                            comDrive = DriveBackup.conectado(app), idsNuvem = nuvens.map { it.id })
                        val nome = contas.firstOrNull { it.id == BackupNoturnoRegras.idSmb(novo) }?.nome
                            ?: nuvens.firstOrNull { it.id == BackupNoturnoRegras.idNuvem(novo) }?.let { BackupNoturno.nomeNuvem(it) }.orEmpty()
                        BackupNoturno.definirDestino(app, novo, nome)
                        atualizar()
                    }
                }
            }
        }
        // Google Drive (DriveBackup): conectar abre a tela do código para o celular; conectada, OK oferece desconectar.
        linha(getString(R.string.drv_conta), { (DriveBackup.email(this) ?: getString(R.string.drv_nao_conectada)) }) {
            comPin {
                if (!DriveBackup.conectado(this))
                    startActivity(android.content.Intent(this, FotoPerfilActivity::class.java).putExtra(FotoPerfilActivity.EXTRA_DRIVE, true))
                else CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setMessage(getString(R.string.drv_desconectar_pergunta, DriveBackup.email(this) ?: ""))
                    .setPositiveButton(R.string.drv_desconectar) { _, _ ->
                        val app = applicationContext
                        Fundo.rodar { DriveBackup.desconectar(app); runOnUiThread { if (!isDestroyed) atualizar() } }
                    }.setNegativeButton(android.R.string.cancel, null).show()
            }
        }
        linha(getString(R.string.drv_restaurar), { "" }) { comPin { restaurarDoDrive() } }
        // As 7 cópias guardadas na própria TV (achado 24, 03/12/2026): sem Drive, eram listadas e conferidas toda noite,
        // mas ninguém as restaurava. Mesmo caminho do Drive: escolher, senha do backup, restaurar e reiniciar.
        linha(getString(R.string.bkn_restaurar_local), { "" }) { comPin { restoreLocalCopy() } }
        // O que só o painel tinha (BackupOnTv.kt, 21/12/2026): nada do celular pode faltar na TV.
        linha(getString(R.string.tvp_copias), { "" }) { comPin { copiasAutomaticas() } }
        linha(getString(R.string.tvp_recuperacao), { "" }) { comPin { chaveDeRecuperacao() } }
        linha(getString(R.string.tvp_completo), { "" }) { comPin { if (!rodando) backupCompletoEmArquivo() } }
        linha(getString(R.string.tvp_completo_restaurar), { "" }) { comPin { if (!rodando) restaurarDeArquivo() } }
        linha(getString(R.string.tvp_levar), { "" }) { comPin { if (!rodando) levarParaTvNova() } }
        linha(getString(R.string.bkn_agora), { if (rodando) "…" else "" }) {
            comPin {
                if (rodando) return@comPin
                if (!BackupNoturno.temSenha(this)) { mostrar(getString(R.string.bkn_sem_senha)); return@comPin }
                rodando = true
                BackupNoturno.fazerAgora(this) { r -> runOnUiThread { if (!isDestroyed) { rodando = false; mostrar(r); atualizar() } } }
            }
        }
        // OK relê e mostra (TodoBotaoFazAlgoTest, 25/11/2026: a linha focava e o OK não fazia nada).
        linha(getString(R.string.bkn_ultimo), { BackupNoturno.ultimo(this).ifEmpty { getString(R.string.bkn_nunca) } }) {
            AvisoTv.rapido(this, getString(R.string.bkn_titulo), getString(R.string.bkn_ultimo) + ": " + BackupNoturno.ultimo(this).ifEmpty { getString(R.string.bkn_nunca) })
        }
        AjustarNoCelular.naColuna(this, tela, coluna, DestinoPainel.BACKUP, getString(R.string.bkn_titulo))
    }

    private fun mudarHorario(delta: Int) =
        BackupNoturno.definirMinutoDoDia(this, BackupNoturnoRegras.mudarHorario(BackupNoturno.minutoDoDia(this), delta))

    /** Linha de ajuste do molde ([ColumnsScreen.valueRow]): [rotulo] fixo, [valor] relido a cada [atualizar]. */
    private fun linha(rotulo: String, valor: () -> String, ao: () -> Unit): LinearLayout {
        val (row, label, value) = tela.valueRow()
        label.text = rotulo
        value.text = valor()
        row.setOnClickListener { ao(); atualizar() }
        coluna.addView(row, tela.lpRow())
        linhas += Triple(row, value, valor)
        return row
    }

    private fun atualizar() { for ((_, v, valor) in linhas) v.text = valor() }

    /** Roda [acao] direto se não há PIN ou já foi conferido nesta tela; senão pede o PIN antes. */
    internal fun comPin(acao: () -> Unit) {
        if (pinOk || !PainelArmazem.temPin(this)) { acao(); atualizar(); return }
        PinTv.pedir(this, getString(R.string.bkn_pin)) { certo ->
            if (certo) { pinOk = true; acao(); atualizar() } else mostrar(getString(R.string.trava_home_errado))
        }
    }

    /**
     * "Restaurar do Drive": lista as cópias do Drive, pede a senha do backup e restaura (BackupCompleto.importar, o
     * mesmo do painel). É o caminho depois de um reset de fábrica: instalar o launcher, conectar a conta, restaurar.
     */
    private fun restaurarDoDrive() {
        if (!DriveBackup.conectado(this)) { mostrar(getString(R.string.drv_precisa_conta)); return }
        if (rodando) return
        rodando = true; atualizar()
        val app = applicationContext
        Fundo.rodar {
            val r = runCatching { DriveBackup.listar(app) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                rodando = false; atualizar()
                val copias = r.getOrElse { mostrar(getString(R.string.drv_falhou, br.paulo.tvlauncher.backup.BackupCompleto.motivoNaTela(this, it))); return@runOnUiThread }
                if (copias.isEmpty()) { mostrar(getString(R.string.drv_nenhuma)); return@runOnUiThread }
                // Uma linha por cópia (a mais nova em cima), dentro da caixa padrão da TV.
                val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val caixa = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(R.string.drv_escolha)
                    .setView(lista).setNegativeButton(android.R.string.cancel, null)
                var janela: CaixaTv.Janela? = null
                for (c in copias) lista.addView(Estilo.linhaTexto(this,
                    BackupNoturnoRegras.diaDoNome(c.nome) + " · " + maxOf(1L, c.tamanho / 1024) + " KB").apply {
                    setOnClickListener { janela?.dismiss(); pedirSenhaRestaurar("restaurar do Google Drive ${c.nome}") { DriveBackup.baixar(app, c.id) } }
                }, Estilo.lpLinha(this))
                janela = caixa.show()
                lista.getChildAt(0)?.requestFocus()
            }
        }
    }

    /**
     * "Restaurar uma cópia desta TV": as cópias de filesDir/backups-cifrados (BackupNoturno.listar, a mais nova em cima),
     * na mesma caixa do Drive. Ler e restaurar roda fora da tela, em [pedirSenhaRestaurar].
     */
    private fun restoreLocalCopy() {
        if (rodando) return
        val copias = BackupNoturno.listar(this)
        if (copias.isEmpty()) { mostrar(getString(R.string.bkn_nenhuma_local)); return }
        val app = applicationContext
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val caixa = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(R.string.drv_escolha)
            .setView(lista).setNegativeButton(android.R.string.cancel, null)
        var janela: CaixaTv.Janela? = null
        for (f in copias) {
            val nome = f.name
            lista.addView(Estilo.linhaTexto(this,
                BackupNoturnoRegras.diaDoNome(nome) + " · " + maxOf(1L, f.length() / 1024) + " KB").apply {
                setOnClickListener {
                    janela?.dismiss()
                    // A cópia pode ter saído na rotação entre a lista e o OK: lê de novo pelo nome validado.
                    pedirSenhaRestaurar("restaurar cópia da TV $nome") {
                        (BackupNoturno.localCopy(app, nome) ?: throw java.io.FileNotFoundException(nome)).readText(Charsets.UTF_8)
                    }
                }
            }, Estilo.lpLinha(this))
        }
        janela = caixa.show()
        lista.getChildAt(0)?.requestFocus()
    }

    /** Senha do backup e restaura o que [ler] devolve (fora da tela). [registro] vai para o registro do painel. */
    internal fun pedirSenhaRestaurar(registro: String, ler: () -> String) {
        caixaSenha(getString(R.string.drv_senha)) { senha ->
            rodando = true; atualizar()
            val app = applicationContext
            Fundo.rodar {
                val msg = try {
                    val n = BackupCompleto.importar(app, ler(), senha)
                    PainelArmazem.registrar(app, "TV", registro, "ok, $n chaves")
                    null
                } catch (e: CofreBackup.SenhaErrada) { getString(R.string.drv_senha_errada) }
                catch (e: Exception) { getString(R.string.drv_falhou, br.paulo.tvlauncher.backup.BackupCompleto.motivoNaTela(this, e)) }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    rodando = false; atualizar()
                    if (msg != null) { mostrar(msg); return@runOnUiThread }
                    reiniciarDepoisDeRestaurar()
                }
            }
        }
    }

    /** Senha digitada duas vezes (escondida). Esquecer a senha = backup que ninguém abre: a tela avisa para anotar. */
    private fun pedirSenha() {
        caixaSenha(getString(R.string.bkn_senha_nova)) { s1 ->
            if (!CofreBackup.senhaNovaValida(s1)) { mostrar(getString(R.string.bkn_senha_curta)); return@caixaSenha }
            caixaSenha(getString(R.string.bkn_senha_repetir)) { s2 ->
                if (s2 != s1) { mostrar(getString(R.string.bkn_senha_diferente)); return@caixaSenha }
                Fundo.rodar {
                    val ok = BackupNoturno.definirSenha(applicationContext, s1)
                    runOnUiThread { if (!isDestroyed) { mostrar(getString(if (ok) R.string.bkn_senha_gravada else R.string.bkn_senha_erro)); atualizar() } }
                }
            }
        }
    }

    internal fun caixaSenha(titulo: String, ok: (String) -> Unit) {
        val campo = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            contentDescription = titulo   // senha não é lida: o leitor de tela diz o que se pede
        }
        val moldura = FrameLayout(this).apply { setPaddingRelative(dp(20), dp(8), dp(20), 0); addView(campo) }
        val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(titulo).setView(moldura)
            .setPositiveButton(android.R.string.ok) { _, _ -> ok(campo.text.toString()) }
            .setNegativeButton(android.R.string.cancel, null).create()
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }

    internal fun mostrar(texto: String) {
        CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setMessage(texto)
            .setPositiveButton(android.R.string.ok, null).show()
    }
}
