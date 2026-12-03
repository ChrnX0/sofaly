package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvNotice
import android.app.Activity
import android.content.Context
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.settings.Extras

/**
 * O lado Android do [PerfilCrianca] (ideia 11): a marca de criança por conta, a troca de perfil com PIN e o liga/volta do
 * modo infantil e da hora de dormir. Usa só as APIs que já existem: PlayerArmazem.parental/definirParental (modo
 * infantil) e Extras.alternar (hora de dormir, com os mesmos efeitos de ligar pelas Configurações).
 *
 * Guarda tudo nas preferências "launcher" (vão nos dois backups): "perfis_crianca" = as contas marcadas (chave de
 * [PerfilDados.sanitizar]) e "crianca_antes" = como estavam o modo infantil e a hora de dormir antes de entrar.
 * Quem chama é sempre o processo do launcher (painel rápido): o ":player" não lê nada disto.
 */
object PerfilCriancaTv {
    private const val PREFS = Prefs.LAUNCHER
    private const val CHAVE_CRIANCAS = "perfis_crianca"
    private const val CHAVE_ANTES = "crianca_antes"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun criancas(ctx: Context): Set<String> = HashSet(prefs(ctx).getStringSet(CHAVE_CRIANCAS, emptySet()) ?: emptySet())

    fun eCrianca(ctx: Context, conta: String?): Boolean = conta != null && PerfilDados.sanitizar(conta) in criancas(ctx)

    private fun agora(ctx: Context) =
        PerfilCrianca.Estado(PlayerArmazem.parental(ctx).infantil, Extras.ligado(ctx, Extras.Chave.HORA_DORMIR))

    private fun aplicar(ctx: Context, e: PerfilCrianca.Estado) {
        val r = PlayerArmazem.parental(ctx)
        if (r.infantil != e.infantil) PlayerArmazem.definirParental(ctx, r.copy(infantil = e.infantil))
        if (Extras.ligado(ctx, Extras.Chave.HORA_DORMIR) != e.dormir) Extras.alternar(ctx, Extras.Chave.HORA_DORMIR)
    }

    /** Entrou num perfil de criança: guarda o estado de agora (se ainda não guardado) e liga os dois. */
    private fun entrar(ctx: Context) {
        val p = prefs(ctx)
        p.edit().putString(CHAVE_ANTES, PerfilCrianca.guardar(p.getString(CHAVE_ANTES, null), agora(ctx))).commit()
        aplicar(ctx, PerfilCrianca.LIGADO)
    }

    /** Saiu do perfil de criança (já com o PIN): volta ao estado guardado e esquece o guardado. */
    private fun sair(ctx: Context) {
        val p = prefs(ctx)
        aplicar(ctx, PerfilCrianca.aoSair(p.getString(CHAVE_ANTES, null), agora(ctx)))
        p.edit().remove(CHAVE_ANTES).commit()
    }

    /**
     * Troca o perfil ativo para [para] (vindo de [de]). Saindo de um perfil de criança pede o PIN dos pais; sem PIN certo
     * não troca. [aoFim] recebe true se trocou. Mostra o aviso curto da troca.
     */
    fun trocar(act: Activity, de: String?, para: String, aoFim: (Boolean) -> Unit) {
        val criancas = criancas(act)
        val t = PerfilCrianca.decidir(de?.let(PerfilDados::sanitizar), PerfilDados.sanitizar(para), criancas, PainelArmazem.temPin(act))
        // A troca grava com commit, copia os dados do perfil e mexe nas regras do player (Keystore): no fundo, em ordem;
        // o aviso e o [aoFim] voltam à thread da tela (caça 03/12/2026).
        val app = act.applicationContext
        val efetuar = {
            Fundo.rodar("perfil-trocar") {
                Perfil.definirAtiva(app, para)
                if (t.restaurar) sair(app)
                if (t.ligar) entrar(app)
                val nome = Perfil.nome(app, para)
                act.runOnUiThread {
                    TvNotice.quick(app, act.getString(R.string.perfil_aviso_titulo, nome),
                        act.getString(if (para.let(PerfilDados::sanitizar) in criancas) R.string.perfil_aviso_crianca else R.string.perfil_aviso_texto), 5)
                    aoFim(true)
                }
            }
            Unit
        }
        if (!t.pedePin) { efetuar(); return }
        pedirPinPais(act, act.getString(R.string.perfil_pin_sair)) { certo -> if (certo) efetuar() else aoFim(false) }
    }

    /**
     * Troca pela agenda da família (AgendaPerfisTv, degrau 2): sem PIN, porque quem marcou o horário foi o adulto,
     * atrás do PIN. Entra/sai das regras de criança como a troca à mão e mostra o mesmo aviso curto.
     */
    fun trocarSemPin(ctx: Context, de: String?, para: String) {
        val criancas = criancas(ctx)
        val t = PerfilCrianca.decidir(de?.let(PerfilDados::sanitizar), PerfilDados.sanitizar(para), criancas, PainelArmazem.temPin(ctx))
        Perfil.definirAtiva(ctx, para)
        if (t.restaurar) sair(ctx)
        if (t.ligar) entrar(ctx)
        TvNotice.quick(ctx, ctx.getString(R.string.perfil_aviso_titulo, Perfil.nome(ctx, para)),
            ctx.getString(if (PerfilDados.sanitizar(para) in criancas) R.string.perfil_aviso_crianca else R.string.perfil_aviso_texto), 5)
    }

    /**
     * Acerta o perfil ativo antes de apagar o perfil local [id] (PR 6; o PIN e a confirmação já vieram). [restantes] = os
     * perfis que sobram, na ordem de [Perfil.perfis] (sem o [id]). Regra pura em [PerfilCrianca.aoApagar]:
     *  - [id] não é o ativo: nada muda;
     *  - sobra outro perfil: troca para ele sem PIN ([trocarSemPin], que já devolve o modo infantil e a hora de dormir
     *    de antes se o apagado era de criança);
     *  - não sobra nenhum (0 Google e era o único local): sai do modo criança direto e esvazia o "perfil_ativo".
     * Chamar ANTES de tirar a marca de criança (o plano de apagar tira "perfis_crianca"): a decisão precisa dela.
     */
    fun aoApagarPerfil(ctx: Context, id: String, restantes: List<String>) {
        val a = PerfilCrianca.aoApagar(id, Perfil.ativa(ctx), restantes.firstOrNull { it != id }, criancas(ctx))
        val para = a.trocarPara
        when {
            para != null -> trocarSemPin(ctx, id, para)
            a.limparAtiva -> {
                if (a.restaurar) sair(ctx)
                Perfil.limparAtiva(ctx)
            }
        }
    }

    /**
     * Liga/desliga a marca de criança de [conta] (pede o PIN dos pais; sem PIN definido, só avisa como definir). Se a
     * conta é a ativa, aplica na hora (marcar = entrar; desmarcar = sair). [aoFim] recebe a marca nova (ou a de antes).
     */
    fun alternarMarca(act: Activity, conta: String, ativa: String?, aoFim: (Boolean) -> Unit) {
        val chave = PerfilDados.sanitizar(conta)
        if (!PerfilCrianca.podeMarcar(PainelArmazem.temPin(act))) {
            TvNotice.quick(act, act.getString(R.string.perfil_crianca), act.getString(R.string.perfil_crianca_sem_pin), 6)
            aoFim(chave in criancas(act)); return
        }
        pedirPinPais(act, act.getString(R.string.perfil_pin_marcar)) { certo ->
            if (!certo) { aoFim(chave in criancas(act)); return@pedirPinPais }
            val novas = PerfilCrianca.alternar(criancas(act), chave)
            val marcada = chave in novas
            val app = act.applicationContext
            Fundo.rodar("perfil-marca") {   // commit + regras do player: fora da thread da tela (caça 03/12/2026)
                prefs(app).edit().putStringSet(CHAVE_CRIANCAS, novas).commit()
                if (conta == ativa) { if (marcada) entrar(app) else sair(app) }
                act.runOnUiThread { aoFim(marcada) }
            }
        }
    }

    /**
     * O PIN do painel (o dos pais; o das crianças não vale aqui), com as mesmas tentativas das Configurações
     * (TentativasPin, preferências "config_pin"): do 5º erro em diante, espera crescente. Também pula a pausa do modo
     * infantil (KidsBreakTv.pular). Quem conta os erros é o [PinTv.pedir] (caça 02/12/2026: um contador só para toda
     * caixa de PIN); aqui fica o "espere" antes de abrir, porque quem chama espera a resposta (false).
     */
    fun pedirPinPais(act: Activity, titulo: String, resultado: (Boolean) -> Unit) {
        val espera = PinTv.esperaMs(act)
        if (espera > 0) {
            TvNotice.quick(act, titulo, act.getString(R.string.player_pin_espere, TentativasPin.minutos(espera)), 5)
            resultado(false); return
        }
        PinTv.pedir(act, titulo, familia = false) { certo ->
            // Errou e entrou na espera: o PinTv já avisa quanto falta.
            if (!certo && PinTv.esperaMs(act) == 0L) TvNotice.quick(act, titulo, act.getString(R.string.player_pin_errado), 4)
            resultado(certo)
        }
    }
}
