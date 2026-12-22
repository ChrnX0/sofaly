package br.paulo.tvlauncher.panel

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.FilmesActivity
import br.paulo.tvlauncher.SeriesActivity
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Uso
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.HomeApps
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.home.ProgressRules
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.player.temVod
import br.paulo.tvlauncher.screensaver.SleepingIsland
import java.io.File
import java.util.Calendar
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Hoje na TV" no controle do celular (proposta B dos vieses, Paulo 15/12/2026: "Concordo com o 'hj na tv'").
 *
 * Porquê: quem pega o celular para escolher o que ver tinha só setas; o que a HOME já sabe (o que estava passando, os apps
 * de sempre, o compromisso de hoje) ficava só na tela. Para quê: uma folha no celular com as mesmas quatro coisas da HOME,
 * e um toque abre o item na TV (menos idas e vindas no controle, Hick: poucas escolhas já ordenadas).
 * Como: lê os MESMOS dados que a HOME lê (PlayerArmazem, prefs "cruz_apps", Agenda, a fila da ilha) e aplica as mesmas
 * travas (controle parental, modo infantil, modo visita e apps escondidos); a escolha e a ordem estão em [TodayRules].
 * Só devolve dados crus (tipo + títulos): os rótulos ficam no celular, então nenhum texto novo precisa das 26 línguas aqui.
 *
 * Rotas: GET /api/today, POST /api/today/open {id}. O convidado (ou o Modo Visita na TV) vê e abre (é o controle), mas
 * sem a agenda da família, sem os apps escondidos da visita e com a ilha só no que não é pessoal ([TodayRules.ILHA_DO_CONVIDADO]).
 */
object TodayOnTv {
    fun rotear(app: Context, metodo: String, rota: String, corpo: JSONObject?, convidado: Boolean, ip: String,
               viewer: HiddenApps.Viewer? = null): Pair<Int, JSONObject>? = when {
        metodo == "GET" && rota == "" -> 200 to hoje(app, convidado, viewer)
        metodo == "POST" && rota == "/open" -> abrir(app, corpo?.optText("id"), ip)
        else -> null
    }

    fun hoje(app: Context, convidado: Boolean, viewer: HiddenApps.Viewer? = null): JSONObject {
        val esconderPessoal = TodayRules.esconderPessoal(convidado, ModoVisita.ativo(app))
        return JSONObject()
            .put("continue", JSONArray().also { a -> runCatching { continuar(app) }.getOrDefault(emptyList()).forEach { c ->
                a.put(JSONObject().put("id", c.id).put("kind", c.tipo).put("title", c.titulo).put("subtitle", c.detalhe)
                    .also { o -> c.progresso?.let { o.put("progress", it.toDouble()) } })
            } })
            .put("apps", JSONArray().also { a -> runCatching { apps(app) }.getOrDefault(emptyList()).forEach { (pkg, nome) ->
                a.put(JSONObject().put("id", "app:$pkg").put("title", nome))
            } })
            .put("agenda", JSONArray().also { a -> if (!esconderPessoal) runCatching { agenda(app) }.getOrDefault(emptyList()).forEach { e ->
                a.put(JSONObject().put("title", e.titulo).put("start", e.inicio).put("end", e.fim).put("allDay", e.diaInteiro))
            } })
            .put("island", JSONObject().put("itens", JSONArray().also { a ->
                runCatching { BarraIlha.fila(SleepingIsland.ler(app, viewer = viewer).estado) }.getOrDefault(emptyList()).forEach { e ->
                    val tipo = e.tipo.name.lowercase()
                    if (TodayRules.ilhaPodeVer(tipo, esconderPessoal))
                        a.put(JSONObject().put("tipo", tipo).put("texto", e.texto).put("atencao", e.atencao).put("tocando", e.tocando))
                }
            }))
    }

    /** O Continuar da HOME (HomeContinueLoad): TV ao vivo, série e filme, com as mesmas travas. */
    internal fun continuar(app: Context): List<TodayRules.Continuar> {
        if (!PlayerArmazem.temContas(app)) return emptyList()
        val agora = System.currentTimeMillis()
        val itens = ArrayList<TodayRules.Continuar>()
        PlayerArmazem.ultimo(app)?.takeIf { liberado(app, it) }?.let { u ->
            val prog = TodayRules.programaAgora(u.programas.map { Triple(it.inicio, it.fim, it.titulo) }, agora)
            val quando = runCatching { File(File(app.filesDir, "player"), "ultimo.json").lastModified() }.getOrDefault(0L)
            itens += TodayRules.Continuar("tv", "tv", u.nome, prog?.third ?: "",
                prog?.let { TodayRules.progressoPrograma(it.first, it.second, agora, CruzLogica.PROGRAMA_LONGO_MS) }, quando)
        }
        // Séries e filmes somem no modo infantil (a HOME faz igual: o catálogo não passou pelas categorias dos pais).
        val infantil = runCatching { PlayerArmazem.parental(app).infantil }.getOrDefault(true)
        if (!infantil && PlayerCarga.temVod(app)) {
            val posicoes = PlayerArmazem.posicoes(app)
            for (serie in listOf(true, false)) {
                val f = PlayerArmazem.capaHome(app, serie).ficha ?: continue
                val p = posicoes[f.chave]
                if (!serie && !Vod.deveRetomar(p)) continue   // filme só aparece se ainda vale retomar
                itens += TodayRules.Continuar(if (serie) "serie" else "filme", if (serie) "series" else "movie",
                    f.titulo, f.episodio, p?.let { ProgressRules.fraction(it.ms, it.duracao) }, p?.quando ?: 0L)
            }
        }
        return TodayRules.ordenar(itens)
    }

    /** O canal pode aparecer? (HomeContinueLoad.ultimoLiberado, sem a memória). Na dúvida, esconde. */
    private fun liberado(app: Context, u: PlayerArmazem.Ultimo): Boolean = runCatching {
        val parental = PlayerArmazem.parental(app)
        if (!parental.ativo) return@runCatching true
        val canais = PlayerCarga.canaisDoCache(app)
        val ocultas = PlayerFiltro.ocultasEfetivas(canais, PlayerArmazem.gruposEscondidos(app), PlayerArmazem.gruposLiberados(app))
        PlayerFiltro.ultimoPodeAparecer(u.id, canais.firstOrNull { it.id == u.id }, ocultas, parental)
    }.getOrDefault(false)

    /** Os apps da HOME na mesma ordem (fixados, frequência, último uso), respeitando ocultos e Modo Visita, até [TodayRules.MAX_APPS]. */
    internal fun apps(app: Context): List<Pair<String, String>> {
        val pm = app.packageManager
        val nomes = HashMap<String, String>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0).forEach { ri ->
                val pkg = ri.activityInfo.packageName
                if (!HomeApps.isOurs(app, pkg) && pkg !in nomes)
                    nomes[pkg] = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            }
        }
        // Sem runCatching nas travas (21/12): se a leitura falhar, a lista inteira falha (quem chama devolve vazio) em vez
        // de mostrar tudo como se não houvesse trava.
        val visita = ModoVisita.ativo(app)
        val daVisita = if (visita) ModoVisita.apps(app) else emptySet()
        val ocultos = Organizacao.ocultos(app)
        val prefs = app.getSharedPreferences("cruz_apps", Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        val freq = prefs.all.mapNotNull { (k, v) ->
            if (!k.startsWith("f:")) return@mapNotNull null
            val (pontos, desde) = TodayRules.frequencia(v as? String)
            k.substring(2) to CruzLogica.frequenciaAgora(pontos, desde, agora)
        }.toMap()
        val fixados = prefs.getString("fixados", null)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        val base = TodayRules.filtrarApps(nomes.keys, ocultos, visita, daVisita).sortedBy { nomes[it]!!.lowercase() }
        return CruzLogica.ordenarApps(base, Uso.ultimoUso(app), freq, fixados).take(TodayRules.MAX_APPS).map { it to nomes[it]!! }
    }

    /** Compromissos de hoje que ainda não acabaram (somem no Modo Visita, como na HOME). */
    internal fun agenda(app: Context): List<Agenda.Evento> {
        if (ModoVisita.ativo(app)) return emptyList()
        val agora = System.currentTimeMillis()
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val de = c.timeInMillis
        c.add(Calendar.DAY_OF_MONTH, 1)
        return Agenda.eventosDaTv(app, de, c.timeInMillis).filter { it.fim > agora }.sortedBy { it.inicio }
    }

    private fun abrir(app: Context, id: String?, ip: String): Pair<Int, JSONObject> {
        val alvo = TodayRules.alvo(id) ?: return erro(400, "item desconhecido")
        val falha = lancar(app, alvo)
        val rotulo = when (alvo) { is TodayRules.Alvo.App -> if (ChecagensPainel.pacoteValido(alvo.pacote)) alvo.pacote else "?"; else -> id }
        PainelArmazem.registrar(app, ip, "hoje na tv: abrir $rotulo", falha ?: "ok")
        return if (falha == null) 200 to JSONObject().put("ok", true) else erro(409, falha)
    }

    /**
     * Abre um item do Hoje na TV na própria TV; devolve o motivo da falha ou null. O mesmo caminho serve ao celular
     * (POST /api/today/open) e à Busca da TV (caixa vazia), para os dois abrirem igual.
     */
    internal fun lancar(app: Context, id: String): String? {
        val alvo = TodayRules.alvo(id) ?: return "item desconhecido"
        return lancar(app, alvo)
    }

    private fun lancar(app: Context, alvo: TodayRules.Alvo): String? {
        val infantil = (alvo == TodayRules.Alvo.Serie || alvo == TodayRules.Alvo.Filme) &&
            runCatching { PlayerArmazem.parental(app).infantil }.getOrDefault(true)
        val visita = alvo is TodayRules.Alvo.App && ModoVisita.ativo(app)
        val daVisita = if (visita) ModoVisita.apps(app) else emptySet()
        if (!TodayRules.podeAbrir(alvo, infantil, visita, daVisita)) return "indisponível neste modo"
        return when (alvo) {
            is TodayRules.Alvo.App -> if (!ChecagensPainel.pacoteValido(alvo.pacote)) "pacote inválido" else PainelControle.abrir(app, alvo.pacote)
            else -> runCatching {
                val i = when (alvo) {
                    TodayRules.Alvo.Tv -> TvScreens.intent(app, TvScreens.PLAYER)
                    TodayRules.Alvo.Serie -> Intent(app, SeriesActivity::class.java)
                    else -> Intent(app, FilmesActivity::class.java)
                }
                app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                null
            }.getOrElse { "não abriu" }
        }
    }

    private fun erro(codigo: Int, msg: String) = codigo to JSONObject().put("erro", msg)
}
