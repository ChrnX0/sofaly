package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.player.ServidorSaude
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Fundo
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.alarm.FeriadosTv
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.Planos
import java.time.LocalDate
import java.time.LocalTime
import java.util.Calendar
import java.util.Currency
import java.util.Locale

/**
 * A parte Android dos cartões próprios da tela inicial ([HomeCards]): onde as listas moram, o texto de cada pílula, a
 * busca da cotação e o teste dos serviços. Tudo que bloqueia (rede, disco) roda FORA da thread da tela (Fundo.rodar).
 *
 * Listas nas prefs "extras" (já vão no backup completo), editadas pelo painel (cartão "Cartões da tela inicial") ou pelo
 * adb (`EXTRAS --es o cartoes`). As chaves liga/desliga são [Extras.Chave].CARTAO_*. Modo visita: nada aparece.
 */
object HomeCardsTv {
    private const val TAG = "TvLauncher.Cartoes"
    const val CHAVE_CONTAGENS = "cartao_contagens"
    const val CHAVE_LEMBRETES = "cartao_lembretes_casa"
    const val CHAVE_SERVICOS = "cartao_servicos"
    const val CHAVE_MOEDAS = "cartao_moedas"
    private const val CHAVE_COTACOES = "cartao_cotacoes_cache"
    private const val CHAVE_COTACOES_EM = "cartao_cotacoes_em"
    private const val CHAVE_AVISADOS = "cartao_lembretes_avisados"
    /** Intervalo do teste dos serviços (a cada volta à HOME, no máximo uma vez neste tempo). */
    const val TESTE_SERVICOS_MS = 5 * 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cartoes_cache", Context.MODE_PRIVATE)

    /** A chave está ligada e o plano deixa (o Pro). */
    fun ligado(ctx: Context, c: Extras.Chave): Boolean =
        Extras.ligado(ctx, c) && Planos.permite(ctx, Planos.Recurso.CARTOES_HOME) && !ModoVisita.ativo(ctx)

    private fun hoje() = LocalDate.now()

    // ---------------------------------------------------------------- listas

    fun contagens(ctx: Context) = HomeCards.contagensDeJson(Extras.texto(ctx, CHAVE_CONTAGENS, "[]"))
    /**
     * Os lembretes vistos como [HomeCards.LembreteCasa]. Desde 26/11/2026 moram na lista única do Cuidar de longe
     * ([CuidarDeLongeTv.lembretes]); [CHAVE_LEMBRETES] é só a lista antiga, que a migração esvazia. [todos] false = só
     * os sem "Feito" (os com Feito têm a tela grande deles, no CuidarDeLongeTv).
     */
    fun lembretes(ctx: Context, todos: Boolean = false): List<HomeCards.LembreteCasa> =
        CuidarDeLongeTv.lembretes(ctx).filter { todos || !it.feito }.map { CuidarDeLonge.paraCasa(it) }
    fun servicos(ctx: Context) = HomeCards.servicosDeJson(Extras.texto(ctx, CHAVE_SERVICOS, "[]"))

    @Synchronized fun editarContagens(ctx: Context, f: (List<HomeCards.Contagem>) -> List<HomeCards.Contagem>) =
        f(contagens(ctx)).also { Extras.definirTexto(ctx, CHAVE_CONTAGENS, HomeCards.contagensJson(it).toString()) }
    /** O cartão "Lembrete da casa" do painel edita só os sem Feito; os com Feito ficam como estão ([CuidarDeLonge.trocarDaCasa]). */
    fun editarLembretes(ctx: Context, f: (List<HomeCards.LembreteCasa>) -> List<HomeCards.LembreteCasa>) =
        CuidarDeLongeTv.editarLembretes(ctx) { CuidarDeLonge.trocarDaCasa(it, f(it.filterNot { l -> l.feito }.map { l -> CuidarDeLonge.paraCasa(l) })) }
    @Synchronized fun editarServicos(ctx: Context, f: (List<HomeCards.Servico>) -> List<HomeCards.Servico>) =
        f(servicos(ctx)).also { l ->
            Extras.definirTexto(ctx, CHAVE_SERVICOS, HomeCards.servicosJson(l).toString())
            // tirou um serviço: as falhas dele saem junto
            prefs(ctx).edit().apply { prefs(ctx).all.keys.filter { it.startsWith("falhas:") && it.removePrefix("falhas:") !in l.map { s -> s.nome } }.forEach { remove(it) } }.apply()
        }

    fun moedaDaCasa(): String = HomeCards.moedaDaCasa(runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull())
    fun moedas(ctx: Context): List<String> = HomeCards.escolhidas(Extras.texto(ctx, CHAVE_MOEDAS), moedaDaCasa())
    fun definirMoedas(ctx: Context, texto: String) {
        Extras.definirTexto(ctx, CHAVE_MOEDAS, HomeCards.escolhidas(texto, moedaDaCasa()).joinToString(","))
        prefs(ctx).edit().remove(CHAVE_COTACOES_EM).apply()   // busca de novo na próxima volta à HOME
    }

    // ---------------------------------------------------------------- contagem

    /** O próximo feriado nacional a partir de hoje (tabela do APK), dentro da janela da contagem. */
    private fun proximoFeriado(ctx: Context, hoje: LocalDate): LocalDate? =
        (0..HomeCards.JANELA_CONTAGEM).map { hoje.plusDays(it) }.firstOrNull { d ->
            FeriadosTv.hoje(ctx, Calendar.getInstance().apply { set(d.year, d.monthValue - 1, d.dayOfMonth, 12, 0, 0) }.timeInMillis)
        }

    fun textoContagem(ctx: Context): String? {
        if (!ligado(ctx, Extras.Chave.CARTAO_CONTAGEM)) return null
        val h = hoje()
        val f = HomeCards.contagemDaPilula(contagens(ctx), h, proximoFeriado(ctx, h)) ?: return null
        val r = ctx.resources
        return when {
            f.nome == null && f.dias == 0L -> r.getString(R.string.hc_feriado_hoje)
            f.nome == null -> r.getQuantityString(R.plurals.hc_feriado_em, f.dias.toInt(), f.dias.toInt())
            f.dias == 0L -> r.getString(R.string.hc_hoje, f.nome)
            else -> r.getQuantityString(R.plurals.hc_faltam, f.dias.toInt(), f.dias.toInt(), f.nome)
        }
    }

    // ---------------------------------------------------------------- lembrete da casa

    fun textosLembretes(ctx: Context): List<String> {
        if (!ligado(ctx, Extras.Chave.CARTAO_LEMBRETE_CASA)) return emptyList()
        // A pílula mostra a lista inteira de hoje, com e sem Feito: o "remédio às 20h" aparece desde cedo.
        return HomeCards.lembretesDeHoje(lembretes(ctx, todos = true), hoje()).map { l ->
            ctx.getString(R.string.hc_hoje, l.texto) + (l.minuto?.let { " · " + TimeText.minuteOfDay(it) } ?: "")
        }
    }

    /** Mostra na tela os lembretes com hora que chegaram agora (uma vez por dia cada). Chamado na volta à HOME e a cada minuto do relógio. */
    // @Synchronized (caça 02/12/2026): a volta à HOME e o tique do relógio chamam juntos em segundo plano; os dois liam
    // "ainda não avisado" antes de qualquer um gravar, e o mesmo lembrete aparecia duas vezes.
    @Synchronized fun avisarLembretes(ctx: Context) {
        if (!ligado(ctx, Extras.Chave.CARTAO_LEMBRETE_CASA)) return
        val h = hoje()
        val agora = LocalTime.now().let { it.hour * 60 + it.minute }
        val avisados = prefs(ctx).getStringSet(CHAVE_AVISADOS, emptySet())!!.filter { it.startsWith("$h|") }.toSet()
        val novos = HomeCards.lembretesParaAvisar(lembretes(ctx), h, agora, avisados)
        if (novos.isEmpty()) return
        prefs(ctx).edit().putStringSet(CHAVE_AVISADOS, avisados + novos.map { HomeCards.chaveAviso(h, it) }).apply()
        // Lembrete de verdade: com os bipes, na central de avisos e guardado se a tela estiver apagada (o não perturbe segura).
        TvNotice.show(ctx, ctx.getString(R.string.hc_lembrete_rotulo), novos.joinToString("\n") { it.texto }, 15,
            sound = true, keepIfScreenOff = true)
    }

    // ---------------------------------------------------------------- status do serviço

    private fun falhasDe(ctx: Context): Map<String, Int> = servicos(ctx).associate { it.nome to prefs(ctx).getInt("falhas:" + it.nome, 0) }

    /**
     * A pílula "fora do ar" da Ilha: primeiro as contas de TV cujo servidor não responde (ServidorSaude, 07/12/2026; não
     * depende da chave dos cartões), depois os serviços cadastrados (esses sim dependem dela).
     */
    fun textoServicoFora(ctx: Context): String? {
        val listas = runCatching { ServidorSaude.avisos(ctx) }.getOrDefault(emptyList()).map { it.conta }
        val servicosFora = if (ligado(ctx, Extras.Chave.CARTAO_SERVICO)) HomeCards.foraDoAr(servicos(ctx), falhasDe(ctx)) else emptyList()
        val fora = listas + servicosFora
        if (fora.isEmpty()) return null
        return ctx.getString(R.string.hc_servico_fora, fora.first()) + if (fora.size > 1) "  +${fora.size - 1}" else ""
    }

    fun foraDoArTodos(ctx: Context): List<String> = HomeCards.foraDoAr(servicos(ctx), falhasDe(ctx))

    /** Testa cada serviço (bloqueia até ~5 s por serviço: chamar fora da tela). Devolve true se o "fora do ar" mudou. */
    fun testarServicos(ctx: Context, forcar: Boolean = false): Boolean {
        if (!ligado(ctx, Extras.Chave.CARTAO_SERVICO)) return false
        val lista = servicos(ctx)
        if (lista.isEmpty()) return false
        val p = prefs(ctx)
        val agora = System.currentTimeMillis()
        if (!forcar && ClockAge.of(p.getLong("servicos_em", 0), agora) < TESTE_SERVICOS_MS) return false
        p.edit().putLong("servicos_em", agora).apply()
        val antes = HomeCards.foraDoAr(lista, falhasDe(ctx))
        val oks = lista.map { HomeCards.respondeu(codigoHttp(it.url)) }
        if (!HomeCards.rodadaConta(oks, redeValidada(ctx))) return false   // a TV é que está sem internet (#559)
        val e = p.edit()
        lista.forEachIndexed { i, s -> e.putInt("falhas:" + s.nome, HomeCards.falhas(p.getInt("falhas:" + s.nome, 0), oks[i])) }
        e.commit()
        return HomeCards.foraDoAr(lista, falhasDe(ctx)) != antes
    }

    /** A rede ativa tem internet de verdade (validada pelo Android)? Sem como saber, conta como sim. */
    private fun redeValidada(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)

    /** O código HTTP do endereço, ou null (sem resposta, certificado recusado, tempo esgotado). Nunca afrouxa o TLS. */
    private fun codigoHttp(url: String): Int? = runCatching {
        // Sem seguir 3xx: o código do próprio endereço é o que conta. O corpo nem é lido.
        Http.call(Http.Request(url, connectMs = 4_000, readMs = 4_000, redirects = Http.Redirects.None)) { it.code }
    }.onFailure { Log.i(TAG, "serviço sem resposta: ${it.javaClass.simpleName}") }.getOrNull()

    // ---------------------------------------------------------------- cotação

    fun cotacoesGuardadas(ctx: Context): List<HomeCards.Cotacao> {
        val quero = moedas(ctx)
        return HomeCards.cotacoesDeTexto(prefs(ctx).getString(CHAVE_COTACOES, null)).filter { it.codigo in quero }
            .sortedBy { quero.indexOf(it.codigo) }
    }

    /** A pílula ao lado do clima: as duas primeiras ("US$ 5,78 · ₿ 373 mil"). */
    fun textoCotacao(ctx: Context): String? {
        if (!ligado(ctx, Extras.Chave.CARTAO_COTACAO)) return null
        val l = cotacoesGuardadas(ctx).take(2)
        if (l.isEmpty()) return null
        return l.joinToString("  ·  ") { linhaCotacao(ctx, it) }
    }

    fun linhaCotacao(ctx: Context, c: HomeCards.Cotacao): String =
        HomeCards.simbolo(c.codigo) + " " + HomeCards.valorCurto(c.valor, Locale.getDefault(), ctx.getString(R.string.hc_mil), ctx.getString(R.string.hc_milhao))

    /** O aviso do OK na pílula: todas as escolhidas, a moeda da casa e a data de cada uma. */
    fun textoCotacoesCompleto(ctx: Context): String = cotacoesGuardadas(ctx).joinToString("\n") { c ->
        "${linhaCotacao(ctx, c)}  (${c.codigo} → ${moedaDaCasa()}, ${c.data})"
    } + "\n" + ctx.getString(R.string.hc_cotacao_fonte)

    /** Busca na Frankfurter se o cache passou de 3 h (bloqueia até ~8 s: fora da tela). Devolve true se mudou. */
    fun atualizarCotacoes(ctx: Context): Boolean {
        if (!ligado(ctx, Extras.Chave.CARTAO_COTACAO)) return false
        val p = prefs(ctx)
        val agora = System.currentTimeMillis()
        if (ClockAge.of(p.getLong(CHAVE_COTACOES_EM, 0), agora) < HomeCards.VALIDADE_COTACAO_MS) return false
        p.edit().putLong(CHAVE_COTACOES_EM, agora).apply()   // falhou também espera: nada de martelar a fonte sem rede
        val casa = moedaDaCasa()
        val json = runCatching {
            Http.call(Http.Request("https://api.frankfurter.dev/v2/rates?base=$casa&quotes=${moedas(ctx).joinToString(",")}",
                connectMs = 4_000, readMs = 4_000)) { r ->
                // Lê o corpo inteiro, sem teto, como antes.
                if (r.code != 200) null else r.stream()!!.use { it.readBytes().toString(Charsets.UTF_8) }
            }
        }.onFailure { Log.i(TAG, "cotação falhou: ${it.javaClass.simpleName}") }.getOrNull()
        val l = HomeCards.lerCotacoes(json, casa)
        if (l.isEmpty()) return false
        val antes = p.getString(CHAVE_COTACOES, null)
        val novo = HomeCards.cotacoesParaTexto(l)
        p.edit().putString(CHAVE_COTACOES, novo).apply()
        return novo != antes
    }

    // ---------------------------------------------------------------- painel / adb

    fun json(ctx: Context): org.json.JSONObject = org.json.JSONObject()
        .put("permitido", Planos.permite(ctx, Planos.Recurso.CARTOES_HOME))
        .put("contagens", HomeCards.contagensJson(contagens(ctx)))
        // A lista inteira; "feito" true = com Feito (apagar pede o PIN, no Cuidar de longe).
        .put("lembretes", org.json.JSONArray().apply {
            CuidarDeLongeTv.lembretes(ctx).forEach { l ->
                val c = HomeCards.lembretesJson(listOf(CuidarDeLonge.paraCasa(l))).getJSONObject(0)
                put(c.put("feito", l.feito))
            }
        })
        .put("servicos", HomeCards.servicosJson(servicos(ctx), falhasDe(ctx)))
        .put("moedas", org.json.JSONArray(moedas(ctx)))
        .put("moedaCasa", moedaDaCasa())
        .put("ativos", org.json.JSONArray(HomeCards.ATIVOS))
        .put("cotacoes", org.json.JSONArray().apply { cotacoesGuardadas(ctx).forEach { put(org.json.JSONObject().put("codigo", it.codigo).put("valor", it.valor).put("data", it.data)) } })
}
