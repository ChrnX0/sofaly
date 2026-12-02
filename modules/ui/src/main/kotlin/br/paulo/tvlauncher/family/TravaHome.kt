package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.TvNotice
import android.app.Activity
import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.settings.Extras

/**
 * PIN para mexer na HOME (10/11/2026, ideia N; li no tv-remote, issue #24: "Ask for the PIN to change TV Home", desligado
 * por padrão, vale 10 minutos). Com a chave [Extras.Chave.PIN_HOME] ligada, o menu do OK segurado (mover, ocultar,
 * desinstalar) pede o PIN do painel. Acertou: fica liberado por [LIBERADO_MS]. Sem PIN definido no painel, não pede
 * nada (não dá para travar com uma senha que não existe) e avisa como definir.
 */
object TravaHome {
    const val LIBERADO_MS = 10 * 60_000L
    @Volatile private var liberadoAte = 0L

    /** Regra pura (TravaHomeTest): precisa pedir o PIN agora? */
    fun precisaPin(ligado: Boolean, temPin: Boolean, agora: Long, liberadoAte: Long): Boolean =
        ligado && temPin && agora >= liberadoAte

    fun precisaPin(act: Activity): Boolean =
        precisaPin(Extras.ligado(act, Extras.Chave.PIN_HOME), PainelArmazem.temPin(act), System.currentTimeMillis(), liberadoAte)

    /** Roda [acao] direto se não precisa de PIN; senão pede o PIN e roda se acertar. */
    fun comPin(act: Activity, acao: () -> Unit) {
        if (!precisaPin(act)) { acao(); return }
        PinTv.pedir(act, act.getString(R.string.trava_home_titulo), familia = true) { certo ->
            if (certo) { liberadoAte = System.currentTimeMillis() + LIBERADO_MS; acao() }
            else { TvNotice.quick(act, act.getString(R.string.trava_home_titulo), act.getString(R.string.trava_home_errado), 4) }
        }
    }
}

/**
 * Caixa de PIN reutilizável. [familia] = true para o que se destrava na frente da criança: aí vale também o PIN das
 * crianças (ideia 34, [PainelArmazem.conferirPinFamilia]); false = só o do painel (o que administra a TV).
 * Confere fora da thread da tela: o PBKDF2 passa de 1 s na TV.
 * Conta os erros com a espera crescente das Configurações (TentativasPin, prefs "config_pin"; caça 02/12/2026): antes
 * dava para tentar PINs sem fim nas chaves da família (hora de dormir, tempo de tela, trava da HOME). Um contador só
 * para todos que chamam, com o PIN dos pais ou o da família; só o dos pais zera (o da família passa sem zerar).
 */
object PinTv {
    /** Quanto falta para poder tentar o PIN de novo (0 = pode já). */
    fun esperaMs(ctx: Context): Long = PinCounter.waitMs(ctx, Prefs.CONFIG_PIN)

    private fun avisarEspera(act: Activity, titulo: String, ms: Long) =
        TvNotice.quick(act, titulo, act.getString(R.string.player_pin_espere, TentativasPin.minutos(ms)), 5)

    /**
     * [aoCancelar]: chamado quando a pessoa sai sem digitar (Cancelar ou VOLTAR), para quem esperava a resposta não
     * ficar preso em "Verificando…" (revisão de 01/12/2026), e também quando ainda falta esperar depois de errar
     * demais (avisa e nem abre a caixa). [resultado] só vem quando houve um PIN para conferir.
     */
    fun pedir(act: Activity, titulo: String, familia: Boolean = false, aoCancelar: (() -> Unit)? = null, resultado: (Boolean) -> Unit) {
        val espera = esperaMs(act)
        if (espera > 0) { avisarEspera(act, titulo, espera); aoCancelar?.invoke(); return }
        val campo = EditText(act).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            isSingleLine = true
            contentDescription = titulo   // PIN não é lido: o leitor de tela diz o que se pede
        }
        val conferir = {
            val pin = campo.text.toString()
            Fundo.rodar {
                // O dos pais primeiro: só ele zera o contador (TentativasPin.conferido). O das crianças vale aqui, mas
                // não pode zerar a espera que também protege o PIN dos pais (revisão de 02/12/2026).
                val dosPais = PainelArmazem.conferirPin(act, pin)
                val daFamilia = !dosPais && familia && PainelArmazem.temPinFamilia(act) && PainelArmazem.conferirPinFamilia(act, pin)
                // Grava antes de voltar à tela: fechar a tela logo depois de errar não pode apagar o erro. null = a espera
                // começou depois que a caixa abriu: nenhum PIN vale (nem o certo), e o aviso diz quanto falta.
                val certo = PinCounter.checked(act, Prefs.CONFIG_PIN, dosPais, daFamilia) != null && (dosPais || daFamilia)
                act.runOnUiThread {
                    if (act.isDestroyed) return@runOnUiThread
                    resultado(certo)
                    val falta = esperaMs(act)
                    if (!certo && falta > 0) avisarEspera(act, titulo, falta)   // depois do aviso de quem chamou: fica este
                }
            }
        }
        val moldura = FrameLayout(act).apply {
            val m = (20 * act.resources.displayMetrics.density).toInt()
            setPaddingRelative(m, m / 2, m, 0); addView(campo)
        }
        val d = CaixaTv(act).setTitle(titulo).setView(moldura)
            .setPositiveButton(android.R.string.ok) { _, _ -> conferir() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> aoCancelar?.invoke() }
            .setOnCancelListener { aoCancelar?.invoke() }.create()
        campo.setOnEditorActionListener { _, a, _ ->
            if (a == EditorInfo.IME_ACTION_DONE || a == EditorInfo.IME_ACTION_GO) { d.dismiss(); conferir(); true } else false
        }
        d.setOnShowListener { campo.requestFocus() }
        d.show()
    }
}
