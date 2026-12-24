package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.dp
import android.app.Activity
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.text.format.DateUtils
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.AjustarNoCelular
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.network.AdGuardDns
import br.paulo.tvlauncher.network.AdGuardStore
import br.paulo.tvlauncher.network.AdGuardTv
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A conta AdGuard DNS do dono, configurada na própria TV (21/12/2026; Paulo, 14/12: "nada o que eu faça no celular pode
 * faltar na TV"). Antes a chave, a ligação, o controle dos pais e o desligar só existiam no cartão do painel web.
 * Usa as MESMAS funções do painel (AdGuardStore/AdGuardTv) e as mesmas regras (PanelAdGuard.kt): a chave é conferida com
 * uma leitura antes de guardar e nunca aparece inteira; quem tem PIN dos pais digita o PIN antes de entrar.
 * Tudo que lê o disco ou usa a rede roda no Fundo; a tela só recebe o resultado pronto.
 */
object AdGuardOnTv {
    enum class Acao { CHAVE, LIGAR, PAUSAR, RETOMAR, PAIS, DIA, DESLIGAR }

    /** O controle dos pais como está na tela, antes de salvar. Cada OK gera uma cópia nova: sair sem salvar não muda nada. */
    data class Familia(val ligada: Boolean, val youtube: Boolean, val busca: Boolean, val adulto: Boolean, val servicos: Set<String>)

    data class Estado(
        val chave: String?, val ligada: Boolean, val dnsAtivo: Boolean, val pausaAte: Long?,
        val familia: Familia, val familiaFalhou: Boolean,
    ) {
        val pausado: Boolean get() = ligada && pausaAte != null
    }

    /** O que aparece em cada situação, com o próximo passo em cima (as mesmas condições dos botões do painel). */
    fun acoes(e: Estado): List<Acao> = buildList {
        if (e.chave == null) { add(Acao.CHAVE); return@buildList }
        if (e.pausado) add(Acao.RETOMAR)
        else if (!(e.ligada && e.dnsAtivo)) add(Acao.LIGAR)
        if (e.ligada) add(Acao.PAIS)
        if (e.ligada && e.dnsAtivo && !e.pausado) add(Acao.PAUSAR)
        if (e.ligada) add(Acao.DIA)
        add(Acao.CHAVE)
        add(Acao.DESLIGAR)
    }

    /** Os já bloqueados primeiro (a lista do AdGuard é longa para o controle remoto), depois em ordem alfabética. */
    fun ordenar(todos: List<AdGuardDns.Servico>, marcados: Set<String>): List<AdGuardDns.Servico> =
        todos.sortedWith(compareBy({ it.id !in marcados }, { it.nome.lowercase() }))

    fun alternar(marcados: Set<String>, id: String): Set<String> = if (id in marcados) marcados - id else marcados + id

    /** FORA da thread da tela: lê o disco e o DNS do sistema. */
    internal fun ler(ctx: Context) = Estado(
        AdGuardStore.finalDaChave(ctx), AdGuardStore.ligada(ctx), AdGuardTv.dnsAtivo(ctx), AdGuardStore.pausaAte(ctx),
        Familia(AdGuardStore.familiaLigada(ctx), AdGuardStore.youtubeSeguro(ctx), AdGuardStore.buscaSegura(ctx),
            AdGuardStore.bloquearAdulto(ctx), AdGuardStore.servicos(ctx)),
        AdGuardStore.ultimaSincronia(ctx).let { it != null && it.second != "ok" })

    fun textoErro(e: AdGuardDns.Erro): Int = when (e) {
        AdGuardDns.Erro.CHAVE_RECUSADA -> R.string.adgt_err_chave
        AdGuardDns.Erro.PLANO_NAO_PERMITE -> R.string.adgt_err_plano
        AdGuardDns.Erro.LIMITE_DA_CONTA -> R.string.adgt_err_limite
        AdGuardDns.Erro.MUITOS_PEDIDOS -> R.string.adgt_err_espere
        AdGuardDns.Erro.SERVIDOR_NAO_E_NOSSO -> R.string.adgt_err_servidor
        AdGuardDns.Erro.REDE -> R.string.adgt_err_rede
        AdGuardDns.Erro.OUTRO -> R.string.adgt_err_outro
    }

    /** Um pedido por vez: ligar leva até ~30 s, e um 2º OK nesse meio-tempo começaria outra troca de DNS. */
    internal val ocupado = AtomicBoolean(false)
}

private const val TITULO = "AdGuard DNS"   // marca: igual em todas as línguas

private fun Activity.avisoAdGuard(texto: String, segundos: Int = 6) = TvNotice.quick(this, TITULO, texto, segundos)

/**
 * Roda [trabalho] fora da tela e entrega o resultado em [depois], já na tela. Erro do AdGuard vira aviso com a causa e
 * [seFalhar] (em geral, voltar ao menu). [aviso] aparece enquanto espera.
 */
private fun <T> Activity.noAdGuard(aviso: Int?, seFalhar: () -> Unit, trabalho: (Context) -> T, depois: (T) -> Unit) {
    if (!AdGuardOnTv.ocupado.compareAndSet(false, true)) { avisoAdGuard(getString(R.string.live_checking)); return }
    if (aviso != null) avisoAdGuard(getString(aviso), if (aviso == R.string.adgt_ligando) 30 else 4)
    val app = applicationContext
    Fundo.rodar("adguard-tv") {
        val r = try { Result.success(trabalho(app)) } catch (e: Exception) { Result.failure(e) }
        finally { AdGuardOnTv.ocupado.set(false) }
        runOnUiThread {
            if (isDestroyed || isFinishing) return@runOnUiThread
            r.fold(depois) { e ->
                avisoAdGuard(getString(AdGuardOnTv.textoErro((e as? AdGuardDns.Falha)?.erro ?: AdGuardDns.Erro.OUTRO)))
                seFalhar()
            }
        }
    }
}

/** Abre a conta AdGuard. [aoMudar]: a tela de baixo (DNS) relê o servidor em uso. */
internal fun Activity.adguardNaTv(aoMudar: () -> Unit) {
    noAdGuard(null, {}, { PainelArmazem.temPin(it) }) { temPin ->
        if (!temPin) menuAdGuard(aoMudar)
        else PinTv.pedir(this, getString(R.string.cl_pin_painel)) { certo ->
            if (certo) menuAdGuard(aoMudar) else avisoAdGuard(getString(R.string.trava_home_errado), 4)
        }
    }
}

private fun Activity.menuAdGuard(aoMudar: () -> Unit): Unit = noAdGuard(null, {}, AdGuardOnTv::ler) { e ->
    val voltar = { menuAdGuard(aoMudar) }
    val mudou = { aoMudar(); menuAdGuard(aoMudar) }
    val opcoes = AdGuardOnTv.acoes(e).map { a ->
        when (a) {
            AdGuardOnTv.Acao.CHAVE -> OpcaoTv(getString(R.string.tvc_un_chave), e.chave ?: getString(R.string.adgt_dica_chave)) { chaveAdGuard(voltar) }
            AdGuardOnTv.Acao.LIGAR -> OpcaoTv(getString(R.string.adgt_ligar)) {
                noAdGuard(R.string.adgt_ligando, voltar, { AdGuardTv.ligar(it) }) { resolveu ->
                    avisoAdGuard(getString(if (resolveu) R.string.adgt_ativo else R.string.adgt_voltou)); mudou()
                }
            }
            AdGuardOnTv.Acao.PAUSAR -> OpcaoTv(getString(R.string.adg_pausar), getString(R.string.adg_pausar_det)) {
                noAdGuard(R.string.live_checking, voltar, { AdGuardTv.pausar(it) }) { ate ->
                    if (ate == null) avisoAdGuard(getString(R.string.adg_falhou)); mudou()
                }
            }
            AdGuardOnTv.Acao.RETOMAR -> OpcaoTv(getString(R.string.adg_retomar)) {
                // Pausa que sumiu sem o bloqueio voltar = a pessoa trocou o DNS à mão: não é falha (como no Diagnóstico).
                noAdGuard(R.string.live_checking, voltar, { AdGuardTv.retomar(it) || AdGuardStore.pausaAte(it) == null }) { ok ->
                    if (!ok) avisoAdGuard(getString(if (AdGuardTv.ultimaFalhaFoiRede) R.string.adg_sem_rede else R.string.adg_volta_falhou))
                    mudou()
                }
            }
            AdGuardOnTv.Acao.PAIS -> OpcaoTv(getString(R.string.adgt_pais),
                getString(if (e.familia.ligada) R.string.al_ligado else R.string.al_desligado)) { familiaAdGuard(e.familia, 0, voltar) }
            AdGuardOnTv.Acao.DIA -> OpcaoTv(getString(R.string.adgt_dia)) { diaAdGuard(voltar) }
            AdGuardOnTv.Acao.DESLIGAR -> OpcaoTv(getString(R.string.adgt_desligar), getString(R.string.adgt_desligar_det)) { desligarAdGuard(voltar, mudou) }
        }
    }
    listaNaTv(TITULO, opcoes, mensagemAdGuard(e),
        neutro = getString(R.string.cfg_no_celular) to { AjustarNoCelular.abrir(this, DestinoPainel.ADGUARD, TITULO) })
}

/** Uma frase com a situação de agora; sem chave, o que a TV faz com ela. */
private fun Activity.mensagemAdGuard(e: AdGuardOnTv.Estado): String {
    val ate = e.pausaAte
    val situacao = when {
        e.chave == null -> getString(R.string.adgt_sobre)
        !e.ligada -> getString(R.string.adgt_falta_ligar)
        ate != null && ate <= System.currentTimeMillis() -> getString(R.string.adg_tentando)
        ate != null -> getString(R.string.adg_pausado, DateUtils.formatDateTime(this, ate, DateUtils.FORMAT_SHOW_TIME))
        e.dnsAtivo -> getString(R.string.adgt_ativo)
        else -> getString(R.string.adgt_fora)
    }
    return if (e.ligada && e.familiaFalhou) situacao + "\n" + getString(R.string.adgt_nao_gravou) else situacao
}

private fun Activity.chaveAdGuard(voltar: () -> Unit) {
    val nome = getString(R.string.tvc_un_chave)
    val campo = EditText(this).apply {
        hint = nome
        contentDescription = nome   // o leitor de tela diz o nome do campo (SenhaTemNomeTest)
        setSingleLine()
        filters = arrayOf(InputFilter.LengthFilter(256))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    CaixaTv(this)
        .setTitle(nome)
        .setMessage(getString(R.string.adgt_dica_chave))
        .setView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(24), dp(8), dp(24), 0)
            addView(campo)
        })
        .setPositiveButton(getString(R.string.rot_salvar)) { _, _ ->
            val c = AdGuardDns.chaveValida(campo.text.toString())
            if (c == null) { avisoAdGuard(getString(R.string.adgt_chave_invalida)); voltar(); return@setPositiveButton }
            // Lê a conta antes de guardar: chave errada é recusada aqui, não dias depois.
            noAdGuard(R.string.live_checking, voltar, { AdGuardDns.Api(c).servidores(); AdGuardStore.definirChave(it, c) }) { guardou ->
                avisoAdGuard(getString(if (guardou) R.string.tvc_salvo else R.string.adgt_nao_guardou)); voltar()
            }
        }
        .setNeutralButton(getString(R.string.cfg_no_celular)) { _, _ -> AjustarNoCelular.abrir(this, DestinoPainel.ADGUARD, TITULO) }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> voltar() }
        .show()
    campo.requestFocus()
}

/** OK liga e desliga cada item (a lista reabre no mesmo lugar); só "Salvar" grava e manda para o AdGuard. */
private fun Activity.familiaAdGuard(f: AdGuardOnTv.Familia, foco: Int, voltar: () -> Unit) {
    val marcas = listOf(f.ligada, f.youtube, f.busca, f.adulto)
    val servicos = getString(R.string.adgt_servicos)
    Estilo.lista(this, getString(R.string.adgt_pais),
        listOf(getString(R.string.al_ligado), getString(R.string.adgt_youtube), getString(R.string.adgt_busca),
            getString(R.string.adgt_adulto), servicos, getString(R.string.adgt_salvar_pais)),
        marcadas = marcas.indices.filter { marcas[it] }, focoInicial = foco, entrar = false, separarUltimo = true, aoVoltar = voltar,
        valores = listOf(null, null, null, null, "${f.servicos.size} ›", null)) { i ->
        when (i) {
            0 -> familiaAdGuard(f.copy(ligada = !f.ligada), i, voltar)
            1 -> familiaAdGuard(f.copy(youtube = !f.youtube), i, voltar)
            2 -> familiaAdGuard(f.copy(busca = !f.busca), i, voltar)
            3 -> familiaAdGuard(f.copy(adulto = !f.adulto), i, voltar)
            4 -> noAdGuard(R.string.live_checking, { familiaAdGuard(f, i, voltar) }, { AdGuardOnTv.ordenar(AdGuardTv.servicos(it), f.servicos) }) { todos ->
                servicosAdGuard(todos, f, 0, voltar)
            }
            else -> noAdGuard(R.string.live_checking, voltar, { ctx ->
                // "dormir" não tem botão nem no painel: fica como está.
                AdGuardStore.guardarFamilia(ctx, f.ligada, AdGuardStore.dormirNoDns(ctx), f.youtube, f.busca, f.adulto, f.servicos)
                AdGuardTv.sincronizarFamilia(ctx, forcar = true)?.let { throw AdGuardDns.Falha(it) }
            }) { avisoAdGuard(getString(R.string.tvc_salvo), 4); voltar() }
        }
    }
}

/** VOLTAR leva de volta ao controle dos pais com as marcas feitas aqui (ainda por salvar). */
private fun Activity.servicosAdGuard(todos: List<AdGuardDns.Servico>, f: AdGuardOnTv.Familia, foco: Int, voltar: () -> Unit) {
    Estilo.lista(this, getString(R.string.adgt_servicos), todos.map { it.nome },
        marcadas = todos.indices.filter { todos[it].id in f.servicos }, focoInicial = foco, entrar = false,
        aoVoltar = { familiaAdGuard(f, 4, voltar) }) { i ->
        servicosAdGuard(todos, f.copy(servicos = AdGuardOnTv.alternar(f.servicos, todos[i].id)), i, voltar)
    }
}

private fun Activity.diaAdGuard(voltar: () -> Unit): Unit =
    noAdGuard(R.string.live_checking, voltar, { AdGuardTv.resumo(it) }) { r ->
        if (r == null) { voltar(); return@noAdGuard }
        val linhas = listOf(getString(R.string.diag_adguard, r.consultas, r.bloqueadas, r.porcentoBloqueado), "") +
            r.dominios.take(8).map { getString(R.string.adgt_dominio, it.nome, it.consultas, it.bloqueadas) }
        CaixaTv(this).setTitle(TITULO).setMessage(linhas.joinToString("\n").trim())
            .setPositiveButton("OK") { _, _ -> voltar() }
            .setOnCancelListener { voltar() }
            .show()
    }

private fun Activity.desligarAdGuard(voltar: () -> Unit, mudou: () -> Unit) {
    CaixaTv(this)
        .setTitle(getString(R.string.adgt_desligar_q))
        .setMessage(getString(R.string.adgt_desligar_msg))
        .setPositiveButton(getString(R.string.famc_desligar)) { _, _ ->
            noAdGuard(R.string.live_checking, voltar, { AdGuardTv.desligar(it) }) { mudou() }
        }
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> voltar() }
        .show()
}
