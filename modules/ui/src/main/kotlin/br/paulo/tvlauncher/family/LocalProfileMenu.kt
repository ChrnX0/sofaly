package br.paulo.tvlauncher.family

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.AgendaPerfisTv
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.CampoTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Gatilhos
import br.paulo.tvlauncher.SoSe
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.home.MidiaRecente
import br.paulo.tvlauncher.observer.AppProfileTv
import br.paulo.tvlauncher.observer.SofyHabitsTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.ServicosSync
import br.paulo.tvlauncher.resources.R
import java.io.File

/**
 * Criar, renomear e apagar um perfil local pela TV (plano de 01/12/2026, PR 5 + PR 6, que saem na mesma Release: ninguém
 * cria um perfil que não consegue apagar). Quem chama é a linha de perfis do painel rápido:
 *  - o "+" abre [mais]: "Adicionar pessoa" (o nome pelo teclado) ou "Adicionar conta Google" (as Configurações, como antes);
 *  - OK longo numa bolinha de perfil local, ou a linha visível "Editar perfil" (o controle do Chromecast não tem tecla
 *    Menu), abre [editar]: "Renomear" e "Apagar".
 *
 * Referências de desenho (consultadas antes, regra de 19/11/2026): "Quem está assistindo?" da Netflix, Disney+, Paramount+
 * e Google TV (bolinhas com o nome embaixo, o "+" como mais uma bolinha, "Editar perfis" à parte e visível) e o seletor
 * de perfis do tvOS. Aqui fica o visual de cruz que já existe: a lista é a [Estilo.lista], o nome e a confirmação são a
 * [CaixaTv] (o mesmo diálogo do RadioActivity.pedirNome), sem cor própria por perfil (só a inicial na paleta grafite).
 *
 * Travas: em modo visita não se cria nem renomeia; com perfil de criança ativo ou a HOME trancada, pede o PIN dos pais
 * (regra pura [LocalProfiles.createGate]). Apagar pede sempre o PIN dos pais quando há PIN, e depois a confirmação.
 */
object LocalProfileMenu {
    /** O "+" da linha de perfis. [contaGoogle] = o caminho de antes (Configurações > Contas); [aoCriar] recebe o id novo. */
    fun mais(act: Activity, contaGoogle: () -> Unit, aoCriar: (String) -> Unit): Dialog =
        Estilo.lista(act, act.getString(R.string.pp_adicionar),
            listOf(act.getString(R.string.pp_adicionar_pessoa), act.getString(R.string.pp_adicionar_google))) { i ->
            if (i == 0) adicionarPessoa(act, aoCriar) else contaGoogle()
        }

    /** O menu de um perfil local: "Renomear" e "Apagar". [aoMudar] recebe o id a focar depois (null = o perfil sumiu). */
    fun editar(act: Activity, id: String, aoMudar: (String?) -> Unit): Dialog? {
        if (!Perfil.ehLocal(id)) return null
        return Estilo.lista(act, Perfil.nome(act, id),
            listOf(act.getString(R.string.pp_renomear), act.getString(R.string.pp_apagar))) { i ->
            if (i == 0) renomear(act, id) { aoMudar(id) } else apagar(act, id) { aoMudar(null) }
        }
    }

    // ---------------------------------------------------------------- criar e renomear

    private fun gate(act: Activity): LocalProfiles.Gate = LocalProfiles.createGate(
        visita = ModoVisita.ativo(act),
        criancaAtiva = PerfilCriancaTv.eCrianca(act, Perfil.ativa(act)),
        homeTrancada = TravaHome.precisaPin(act),
        temPin = PainelArmazem.temPin(act))

    /** Roda [acao] se a [gate] deixa (com o PIN dos pais quando pede); em modo visita só avisa. */
    private fun liberar(act: Activity, acao: () -> Unit) {
        when (gate(act)) {
            LocalProfiles.Gate.BLOCKED -> avisar(act, act.getString(R.string.pp_visita))
            LocalProfiles.Gate.PIN -> PerfilCriancaTv.pedirPinPais(act, act.getString(R.string.pp_pin_mudar)) { certo -> if (certo) acao() }
            LocalProfiles.Gate.FREE -> acao()
        }
    }

    fun adicionarPessoa(act: Activity, aoCriar: (String) -> Unit) = liberar(act) {
        if (!LocalProfiles.canCreate(Perfil.contas(act).size, LocalProfileStore.list(act).size)) {
            avisar(act, act.getString(R.string.pp_cheio)); return@liberar
        }
        pedirNome(act, act.getString(R.string.pp_adicionar_pessoa), "") { nome ->
            val id = LocalProfileStore.add(act, nome)
            if (id == null) avisar(act, act.getString(R.string.pp_nao_criou))
            else { avisar(act, act.getString(R.string.pp_criado, Perfil.nome(act, id))); aoCriar(id) }
        }
    }

    fun renomear(act: Activity, id: String, aoFim: () -> Unit) = liberar(act) {
        pedirNome(act, act.getString(R.string.pp_renomear), Perfil.nomeGuardado(act, id).orEmpty()) { nome ->
            Perfil.definirNome(act, id, nome, manual = true)
            aoFim()
        }
    }

    /**
     * A caixa do nome (o mesmo diálogo de nome do RadioActivity/CuidarDeLongeActivity): campo de uma linha com o teto de
     * [Perfil.MAX_NOME], OK do teclado confirma. Nome vazio (só espaços) não cria nem apaga nada: só fecha.
     */
    fun pedirNome(act: Activity, titulo: String, inicial: String, aoSalvar: (String) -> Unit): CaixaTv.Janela {
        val campo = EditText(act).apply {
            filters = arrayOf(InputFilter.LengthFilter(Perfil.MAX_NOME))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            isSingleLine = true
            hint = act.getString(R.string.pp_nome_titulo)
            setText(inicial); setSelection(text.length)
        }
        val moldura = LinearLayout(act).apply { addView(campo, LinearLayout.LayoutParams(-1, -2)) }
        val d = CaixaTv(act).setTitle(titulo).setView(moldura)
            .setNegativeButton(act.getString(R.string.cl_cancelar), null)
            .setPositiveButton(act.getString(R.string.rot_salvar)) { _, _ ->
                Perfil.limparNome(campo.text.toString())?.let(aoSalvar)
            }.create()
        CampoTv.enterConfirma(campo, d)
        d.setOnShowListener { campo.requestFocus() }
        d.show()
        return d
    }

    // ---------------------------------------------------------------- apagar

    /** Apagar: o PIN dos pais (se há PIN; já com as tentativas do config_pin), a confirmação e o [LocalProfileCleanup]. */
    fun apagar(act: Activity, id: String, aoFim: () -> Unit) {
        if (!Perfil.ehLocal(id)) return
        if (PainelArmazem.temPin(act))
            PerfilCriancaTv.pedirPinPais(act, act.getString(R.string.pp_pin_apagar)) { certo -> if (certo) confirmar(act, id, aoFim) }
        else confirmar(act, id, aoFim)
    }

    /** A confirmação (o botão seguro, Cancelar, começa com o foco). Avisa quantas automações dependem do perfil. */
    fun confirmar(act: Activity, id: String, aoFim: () -> Unit): CaixaTv.Janela {
        val nome = Perfil.nome(act, id)
        val n = automacoes(act, id)
        val texto = act.getString(R.string.pp_apagar_texto) +
            if (n > 0) "\n\n" + act.getString(R.string.pp_apagar_automacoes, n) else ""
        return CaixaTv(act).setTitle(act.getString(R.string.pp_apagar_titulo, nome)).setMessage(texto)
            .setNegativeButton(act.getString(R.string.cl_cancelar), null)
            .setPositiveButton(act.getString(R.string.pp_apagar)) { _, _ ->
                // Fora da tela (09/12/2026): a limpeza lê a pasta de fotos, as capas e as preferências do player e
                // troca o perfil ativo (Keystore do PIN, commit); na thread da tela isso travava o OK.
                val app = act.applicationContext
                Fundo.rodar("perfil-apagar-menu") {
                    val ok = LocalProfileCleanup.run(app, id)
                    act.runOnUiThread {
                        if (act.isDestroyed) return@runOnUiThread
                        if (ok) avisar(act, act.getString(R.string.pp_apagado, nome))
                        aoFim()
                    }
                }
            }.show()
    }

    /** Quantas regras "Só se" (SoSe) usam o perfil [id]. Elas não mudam: uma condição de perfil que não existe nunca casa. */
    fun automacoes(ctx: Context, id: String): Int = runCatching {
        Gatilhos.soSe(ctx).values.count { l -> l.any { it is SoSe.Condicao.Perfil && it.conta == id } }
    }.getOrDefault(0)

    private fun avisar(act: Activity, texto: String) {
        TvNotice.quick(act, act.getString(R.string.pr_perfis), texto, 5)
    }
}

/**
 * Executa o plano de apagar um perfil local ([LocalProfiles.cleanupPlan], PR 6). Nesta ordem:
 *  1. acerta o perfil ativo ([PerfilCriancaTv.aoApagarPerfil]: troca para outro sem PIN, ou sai do modo criança e
 *     esvazia o ativo) — antes de tudo, porque a decisão precisa da marca de criança que o plano tira;
 *  2. tira o perfil do registro, na hora (a HOME para de vê-lo e não o reativa);
 *  3. o resto (arquivos, preferências, fichas) fora da tela, pelo [Fundo].
 * Contas Google nunca passam por aqui (o plano de um id que não é local é vazio).
 */
object LocalProfileCleanup {
    private const val TAG = "TvLauncher.Perfil"

    /** true = o perfil existia e foi apagado. */
    fun run(ctx: Context, id: String): Boolean {
        val app = ctx.applicationContext
        if (!LocalProfiles.isLocal(id) || id !in LocalProfileStore.list(app)) return false
        val chave = PerfilDados.sanitizar(id)
        val conhecidos = LocalProfiles.Known(
            covers = runCatching { MidiaRecente.nomesCapas(app) }.getOrDefault(emptyList()),
            photos = app.getExternalFilesDir(null)?.list()?.toList().orEmpty(),
            playerKeys = app.getSharedPreferences(LocalProfiles.PLAYER_PREFS, Context.MODE_PRIVATE).all.keys)
        val plano = LocalProfiles.cleanupPlan(id, chave, conhecidos)
        if (plano.isEmpty()) return false
        PerfilCriancaTv.aoApagarPerfil(app, id, Perfil.perfis(app).filter { it != id })
        LocalProfileStore.remove(app, id)
        val capas = plano.filterIsInstance<LocalProfiles.Target.DeleteFile>()
            .filter { it.place == LocalProfiles.Place.COVERS }.map { it.name }
        Fundo.rodar("perfil-apagar") {
            var falhas = 0
            for (t in plano) runCatching { aplicar(app, t, capas) }.onFailure { falhas++ }
            Log.i(TAG, "perfil local apagado: ${plano.size} alvos" + if (falhas > 0) ", $falhas falharam" else "")
        }
        return true
    }

    private fun aplicar(app: Context, t: LocalProfiles.Target, capas: List<String>) {
        when (t) {
            is LocalProfiles.Target.DeleteFile -> when (t.place) {
                LocalProfiles.Place.PLAYER_FILES -> File(PlayerArmazem.pasta(app), t.name).delete()
                LocalProfiles.Place.COVERS -> Unit   // junto com os registros do Continuar (RECENT_MEDIA), na mesma trava
                LocalProfiles.Place.PHOTOS -> app.getExternalFilesDir(null)?.let { File(it, t.name).delete() }
            }
            is LocalProfiles.Target.RemoveKey ->
                app.getSharedPreferences(t.prefs, Context.MODE_PRIVATE).edit().remove(t.key).commit()
            is LocalProfiles.Target.RemoveFromSet -> {
                val p = app.getSharedPreferences(t.prefs, Context.MODE_PRIVATE)
                val s = HashSet(p.getStringSet(t.key, emptySet()) ?: emptySet())   // cópia: o Android proíbe mexer no original
                if (s.remove(t.value)) p.edit().putStringSet(t.key, s).commit()
            }
            is LocalProfiles.Target.Forget -> when (t.store) {
                LocalProfiles.Store.RECENT_MEDIA -> MidiaRecente.esquecerPerfil(app, t.key, capas)
                LocalProfiles.Store.APP_PROFILE -> AppProfileTv.forgetProfile(app, t.key)
                LocalProfiles.Store.SOFY_HABITS -> SofyHabitsTv.forgetProfile(app, t.key)
                LocalProfiles.Store.FAMILY_SCHEDULE -> AgendaPerfisTv.esquecerPerfil(app, t.key)
                LocalProfiles.Store.MOVIE_SYNC -> ServicosSync.esquecerPerfil(app, t.key)
                LocalProfiles.Store.REGISTRY -> LocalProfileStore.remove(app, t.key)   // já feito acima; aqui não acha nada
            }
        }
    }
}
