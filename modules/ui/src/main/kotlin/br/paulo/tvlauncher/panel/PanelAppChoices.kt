package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.family.HospedeRegras
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.HomeApps
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.privilege.DelegacaoDono
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: listas de apps por modo (a mesma função da tela AppsEscolhaActivity nos 5 modos: ocultos da tela
 * inicial, modo visita, área Jogar, limpeza do modo hóspede e delegação de escopos do Device Owner).
 * Rotas /api/app-choices e /api/app-choices/toggle (nomes novos em inglês). Escritas exigem PIN elevado, exceto
 * revogar delegação de dono (igual à tela da TV e ao empréstimo de shell).
 */
object PanelAppChoices {
    enum class Mode(val id: String) {
        HIDDEN("hidden"),
        VISIT("visit"),
        GAMES("games"),
        GUEST("guest"),
        DELEGATE("delegate");

        companion object {
            fun from(id: String?): Mode? = entries.firstOrNull { it.id == id }
        }
    }

    data class Entry(val pkg: String, val name: String, val marked: Boolean)

    private fun pin() = 403 to JSONObject().put("erro", "confirme o PIN").put("precisaPin", true)
    private fun err(code: Int, msg: String) = code to JSONObject().put("erro", msg)

    private fun loadApps(app: Context, mode: Mode): List<Pair<String, String>> = try {
        val pm = app.packageManager
        HomeApps.launcherActivities(app)
            .filter {
                val pkg = it.activityInfo.packageName
                !HomeApps.isOurs(app, pkg) &&
                    (if (mode == Mode.GUEST) HomeApps.installedByUser(it) || pkg !in HospedeRegras.PROTEGIDOS
                    else HomeApps.shows(it))
            }
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    } catch (_: Exception) {
        emptyList()
    }

    /** Ordena os apps como na AppsEscolhaActivity: marcados primeiro em hidden, games e delegate. Pura. */
    fun orderEntries(mode: Mode, entries: List<Entry>): List<Entry> =
        if (mode == Mode.HIDDEN || mode == Mode.GAMES || mode == Mode.DELEGATE) entries.sortedByDescending { it.marked }
        else entries

    fun state(app: Context, modeId: String?): Pair<Int, JSONObject> {
        val mode = if (modeId.isNullOrBlank()) Mode.HIDDEN else Mode.from(modeId) ?: return err(400, "modo inválido")
        val raw = loadApps(app, mode)
        val delegateAvailable = DelegacaoDono.disponivel(app)
        val hiddenSet = if (mode == Mode.HIDDEN) Organizacao.ocultos(app) else emptySet()
        val guestSet = if (mode == Mode.GUEST) (ModoHospede.escolhidos(app) ?: ModoHospede.paraLimpar(app).toSet()) else emptySet()
        val entries = raw.map { (pkg, name) ->
            val marked = when (mode) {
                Mode.HIDDEN -> pkg in hiddenSet
                Mode.VISIT -> ModoVisita.escondeNaVisita(app, pkg)
                Mode.GAMES -> JogosTv.ehJogo(app, pkg)
                Mode.GUEST -> pkg in guestSet
                Mode.DELEGATE -> delegateAvailable && DelegacaoDono.delegado(app, pkg)
            }
            Entry(pkg, name, marked)
        }
        val ordered = orderEntries(mode, entries)
        return 200 to JSONObject()
            .put("mode", mode.id)
            .put("delegateAvailable", delegateAvailable)
            .put("apps", JSONArray().also { a ->
                ordered.forEach { e ->
                    a.put(JSONObject().put("pkg", e.pkg).put("name", e.name).put("marked", e.marked))
                }
            })
    }

    private fun isMarked(app: Context, mode: Mode, pkg: String): Boolean = when (mode) {
        Mode.HIDDEN -> pkg in Organizacao.ocultos(app)
        Mode.VISIT -> ModoVisita.escondeNaVisita(app, pkg)
        Mode.GAMES -> JogosTv.ehJogo(app, pkg)
        Mode.GUEST -> pkg in (ModoHospede.escolhidos(app) ?: ModoHospede.paraLimpar(app).toSet())
        Mode.DELEGATE -> DelegacaoDono.delegado(app, pkg)
    }

    /**
     * "marked" = como a pessoa quer que fique. Com a lista do navegador atrasada (a TV ou outro celular mudou antes), só
     * inverter fazia o contrário do toque: "Revogar" delegava de novo. Sem "marked" (página antiga aberta), inverte.
     */
    fun toggle(app: Context, body: JSONObject?, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        val o = body ?: return err(400, "JSON inválido")
        val mode = Mode.from(o.optText("mode")) ?: return err(400, "modo inválido")
        val pkg = o.optText("pkg").trim()
        if (!ChecagensPainel.pacoteValido(pkg) || HomeApps.isOurs(app, pkg)) return err(400, "pacote inválido")

        if (o.has("marked") && o.optBoolean("marked") == isMarked(app, mode, pkg)) return state(app, mode.id)

        if (mode == Mode.DELEGATE) {
            val already = DelegacaoDono.delegado(app, pkg)
            if (!already && !elevated) return pin()
            val r = if (already) DelegacaoDono.revogar(app, pkg) else DelegacaoDono.delegar(app, pkg)
            return when (r) {
                DelegacaoDono.Resultado.FEITO -> {
                    PainelArmazem.registrar(app, ip, "apps de escolha (delegar)", "$pkg -> ${if (already) "revogado" else "delegado"}")
                    state(app, mode.id)
                }
                DelegacaoDono.Resultado.SEM_DONO -> err(403, "Esta TV não tem a Sofaly como Device Owner, então não há o que delegar.")
                DelegacaoDono.Resultado.NOSSO_PACOTE -> err(400, "pacote inválido")
                DelegacaoDono.Resultado.FALHOU -> err(500, "O Android recusou a mudança.")
            }
        }

        if (!elevated) return pin()
        when (mode) {
            Mode.HIDDEN -> if (pkg in Organizacao.ocultos(app)) Organizacao.mostrar(app, pkg) else Organizacao.ocultar(app, pkg)
            Mode.VISIT -> ModoVisita.alternar(app, pkg)
            Mode.GAMES -> JogosTv.escolher(app, pkg, if (JogosTv.ehJogo(app, pkg)) Jogos.FORA else Jogos.grupo(pkg, emptyMap()).name)
            Mode.GUEST -> ModoHospede.alternarApp(app, pkg)
            Mode.DELEGATE -> Unit
        }
        PainelArmazem.registrar(app, ip, "apps de escolha (${mode.id})", pkg)
        return state(app, mode.id)
    }
}
