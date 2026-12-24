package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.CofreBackup
import br.paulo.tvlauncher.backup.VaultTv
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.panel.PainelArmazem

/**
 * Cofre na nuvem (15/12/2026, Paulo): uma cópia da TV, já cifrada AQUI com a senha que só a pessoa sabe, guardada no
 * api.sofaly.tv por 90 dias. Porquê: se a TV morrer, a pessoa não perde tudo. Para quê: restaurar numa TV nova sem
 * pendrive nem conta de terceiros. Como: BackupCompleto.exportar gera o envelope cifrado e VaultTv só o transporta;
 * a senha e a chave nunca saem da TV. Desligado por padrão. Tudo (ligar, enviar, restaurar, apagar) é feito aqui na
 * TV, sem depender do painel. Mesmo molde de BackupNoturnoActivity.
 */
class VaultActivity : Activity() {
    private lateinit var tela: ColumnsScreen
    private lateinit var coluna: LinearLayout
    private val linhas = mutableListOf<Triple<LinearLayout, TextView, () -> String>>()
    private var pinOk = false
    private var rodando = false
    /** Texto da linha "Sua cópia": lido da rede fora da thread de tela. */
    @Volatile private var copia: String = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        tela = ColumnsScreen(this, getString(R.string.vlt_titulo), getString(R.string.vlt_explica))
        coluna = tela.section(getString(R.string.vlt_titulo))
        copia = getString(R.string.vlt_copia_nenhuma)
        montar()
        setContentView(tela.root)
        tela.start(linhas.firstOrNull()?.first)
    }

    override fun onResume() {
        super.onResume()
        atualizar()
        lerCopia()
    }

    private fun montar() {
        linha(getString(R.string.vlt_titulo), {
            if (VaultTv.on(this)) getString(R.string.vlt_ligado) else getString(R.string.vlt_desligado)
        }) { comPin { VaultTv.set(this, !VaultTv.on(this)); lerCopia() } }
        linha(getString(R.string.vlt_copia), { if (rodando) "…" else copia }) { lerCopia() }
        linha(getString(R.string.vlt_enviar), { "" }) { if (!rodando) enviar() }
        linha(getString(R.string.vlt_restaurar), { "" }) { if (!rodando) restaurar() }
        linha(getString(R.string.vlt_apagar), { "" }) { if (!rodando) apagar() }
    }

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

    /** Pergunta ao servidor o que há guardado (fora da thread de tela; só se o cofre está ligado). */
    private fun lerCopia() {
        if (!VaultTv.on(this)) { copia = getString(R.string.vlt_copia_nenhuma); atualizar(); return }
        val app = applicationContext
        Fundo.rodar {
            val e = VaultTv.estado()
            val txt = if (e.res == VaultTv.Res.OK && e.bytes > 0)
                app.getString(R.string.vlt_copia_tem, (e.bytes + 1023) / 1024,
                    android.text.format.DateFormat.getMediumDateFormat(app).format(java.util.Date(e.em)))
            else app.getString(R.string.vlt_copia_nenhuma)
            runOnUiThread { if (!isDestroyed) { copia = txt; atualizar() } }
        }
    }

    private fun comPin(acao: () -> Unit) {
        if (pinOk || !PainelArmazem.temPin(this)) { acao(); atualizar(); return }
        PinTv.pedir(this, getString(R.string.bkn_pin)) { certo ->
            if (certo) { pinOk = true; acao(); atualizar() } else mostrar(getString(R.string.trava_home_errado))
        }
    }

    private fun textoDe(r: VaultTv.Res): String = when (r) {
        VaultTv.Res.OK -> ""
        VaultTv.Res.VAZIO -> getString(R.string.vlt_vazio)
        VaultTv.Res.GRANDE -> getString(R.string.vlt_erro_grande)
        VaultTv.Res.LIMITE_DO_DIA -> getString(R.string.vlt_erro_limite)
        VaultTv.Res.INDISPONIVEL -> getString(R.string.vlt_erro_indisp)
        VaultTv.Res.SEM_REDE -> getString(R.string.vlt_erro_rede)
        VaultTv.Res.RECUSADO -> getString(R.string.vlt_erro_recusado)
    }

    private fun enviar() {
        if (!VaultTv.on(this)) { mostrar(getString(R.string.vlt_ligue_antes)); return }
        comPin {
            caixaSenha(getString(R.string.drv_senha)) { senha ->
                if (!CofreBackup.senhaValida(senha)) { mostrar(getString(R.string.drv_senha_errada)); return@caixaSenha }
                rodando = true; atualizar()
                val app = applicationContext
                Fundo.rodar {
                    val msg = try {
                        val env = BackupCompleto.exportar(app, senha)
                        val r = VaultTv.enviar(env)
                        if (r == VaultTv.Res.OK) null else textoDe(r)
                    } catch (e: Exception) {
                        getString(R.string.drv_falhou, BackupCompleto.motivoNaTela(this, e))
                    }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        rodando = false; atualizar()
                        mostrar(msg ?: getString(R.string.vlt_enviado))
                        lerCopia()
                    }
                }
            }
        }
    }

    private fun restaurar() {
        if (!VaultTv.on(this)) { mostrar(getString(R.string.vlt_ligue_antes)); return }
        comPin {
            caixaSenha(getString(R.string.drv_senha)) { senha ->
                rodando = true; atualizar()
                val app = applicationContext
                Fundo.rodar {
                    val msg = try {
                        val (r, env) = VaultTv.baixar()
                        if (r != VaultTv.Res.OK || env == null) textoDe(if (r == VaultTv.Res.OK) VaultTv.Res.VAZIO else r)
                        else {
                            val n = BackupCompleto.importar(app, env, senha)
                            PainelArmazem.registrar(app, "TV", "restaurar do cofre", "ok, $n chaves")
                            null
                        }
                    } catch (e: CofreBackup.SenhaErrada) {
                        getString(R.string.drv_senha_errada)
                    } catch (e: Exception) {
                        getString(R.string.drv_falhou, BackupCompleto.motivoNaTela(this, e))
                    }
                    runOnUiThread { terminouRestaurar(msg) }
                }
            }
        }
    }

    /**
     * Fim da restauração ([erro] null = deu certo). Igual ao restaurar do Drive, o processo recomeça para ler as preferências
     * novas, também quando a pessoa já saiu desta tela: sem o reinício, o resto do app seguia com o que estava na memória e
     * gravava por cima do que acabou de voltar (24/12/2026).
     */
    internal fun terminouRestaurar(erro: String?) {
        val texto = erro ?: getString(R.string.drv_restaurado)
        if (isDestroyed) AvisoTv.rapido(applicationContext, getString(R.string.vlt_titulo), texto)
        else { rodando = false; atualizar(); mostrar(texto) }
        if (erro == null) android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 2500)
    }

    private fun apagar() {
        comPin {
            CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
                .setMessage(getString(R.string.vlt_apagar_pergunta))
                .setPositiveButton(R.string.vlt_apagar_ok) { _, _ ->
                    rodando = true; atualizar()
                    Fundo.rodar {
                        val r = VaultTv.apagar()
                        runOnUiThread {
                            if (isDestroyed) return@runOnUiThread
                            rodando = false
                            mostrar(if (r == VaultTv.Res.OK || r == VaultTv.Res.VAZIO) getString(R.string.vlt_apagado) else textoDe(r))
                            lerCopia()
                        }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun caixaSenha(titulo: String, ok: (String) -> Unit) {
        val campo = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            contentDescription = titulo
        }
        val moldura = FrameLayout(this).apply {
            setPaddingRelative(dp(20), dp(8), dp(20), 0)
            addView(campo, FrameLayout.LayoutParams(-1, -2))
        }
        val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(titulo).setView(moldura)
            .setPositiveButton(android.R.string.ok) { _, _ -> ok(campo.text.toString()) }
            .setNegativeButton(android.R.string.cancel, null).create()
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }

    private fun mostrar(texto: String) {
        CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setMessage(texto)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun dp(v: Int) = Estilo.dp(this, v)
}
