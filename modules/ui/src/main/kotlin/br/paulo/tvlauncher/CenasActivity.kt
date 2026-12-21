package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.mcp.ComandosIa
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.network.CenasProntas
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.player.CanalBusca
import br.paulo.tvlauncher.settings.OpcaoTv
import br.paulo.tvlauncher.settings.listaNaTv
import br.paulo.tvlauncher.settings.textoNaTv
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tela "Cenas" na TV (14/11/2026, ideia 4). Antes a cena só rodava por link; agora também pelo controle: abre pelo
 * tile Cenas do painel rápido ou por voz ("Ok Google, abrir Cenas", alias VozCenas em AtalhoVozActivity).
 * Uma linha por cena (nome + o que ela faz); OK roda pelo mesmo caminho do link ([Cenas.rodar] → PedidoIa, com as
 * Confirmações e o aviso do que fez) e fecha a tela, para a cena abrir o que precisar por cima da HOME.
 * Criar e apagar também na TV (15/12/2026, Paulo: "nada o que eu faça no celular pode faltar na TV"): nome pelo teclado,
 * até [ComandosIa.MAX_ACOES] ações escolhidas em listas ([montar]); o painel web continua como atalho ("Fazer no celular").
 * Visual igual ao das Rotinas (Estilo), copiado de propósito.
 */
class CenasActivity : Activity() {
    /**
     * Apps instalados (pacote -> nome), lidos uma vez no fundo: queryIntentActivities + loadLabel de cada app travava a
     * thread da tela na TV de 32 bits a cada abertura e a cada ação no montador (revisão da Depuração, 15/12/2026).
     */
    private var apps: Map<String, String>? = null

    /** Roda [f] na thread da tela com os apps; na 1ª vez lê no fundo e volta por runOnUiThread. */
    private fun comApps(f: (Map<String, String>) -> Unit) {
        apps?.let { f(it); return }
        val ctx = applicationContext
        Fundo.rodar("cenas-apps") {
            val m = Cenas.appsInstalados(ctx)
            runOnUiThread { apps = m; if (!isDestroyed && !isFinishing) f(m) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        val cenas = Cenas.lista(this)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        raiz.addView(Estilo.tituloTela(this, getString(R.string.cenas_titulo)))
        raiz.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(if (cenas.isEmpty()) R.string.cenas_vazio else R.string.cenas_det)),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(8), dp(4), dp(8), dp(4)); clipChildren = false; clipToPadding = false }
        // A rolagem não pega o foco (caça de D-pad, 04/12/2026): o 1º item da lista pode ser o título "Cenas prontas", que
        // não é focável, e aí a rolagem ficava com o foco sem destaque. Vai para a 1ª linha de verdade.
        raiz.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFocusable = false; clipChildren = false; addView(lista) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(16) })
        // O que a cena faz, em vez de "3 ações" (Sala, 17/11/2026: as prontas diziam o que faziam e, criadas, viravam um
        // número). As mesmas frases do aviso que a TV mostra ao rodar; sem conseguir ler, fica a contagem.
        // Primeiro a contagem; as frases chegam quando os apps forem lidos no fundo (comApps).
        val linhasCenas = ArrayList<Pair<TextView, Cenas.Cena>>()
        for (c in cenas) {
            val n = Cenas.contarAcoes(c.acoes)
            lista.addView(linha(c.nome, resources.getQuantityString(R.plurals.cenas_acoes, n, n)) {
                Fundo.rodar { Cenas.rodar(applicationContext, c.nome, "tela") }   // lê disco e confere: fora da thread da tela
                finish()
            }.also { linhasCenas += it to c }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        if (cenas.isNotEmpty()) comApps { apps ->
            for ((v, c) in linhasCenas) {
                val faz = try { ComandosIa.conferir(c.acoes, apps).acoes.joinToString(" · ") { it.descricao } } catch (_: Exception) { "" }
                if (faz.isNotEmpty()) trocarDetalhe(v, faz)
            }
        }
        // Degrau 3: as cenas prontas que ainda não existem, com um OK (as que pedem canal perguntam o nome antes).
        val nomes = mapOf(CenasProntas.Modelo.DORMIR to getString(R.string.cpr_dormir),
            CenasProntas.Modelo.NOVELA to getString(R.string.cpr_novela), CenasProntas.Modelo.JOGO to getString(R.string.cpr_jogo))
        val faltam = CenasProntas.faltando(nomes, cenas.map { it.nome })
        if (faltam.isNotEmpty()) lista.addView(Estilo.secao(this, getString(R.string.cpr_secao)))
        for (m in faltam) {
            val det = getString(when (m) { CenasProntas.Modelo.DORMIR -> R.string.cpr_dormir_det
                CenasProntas.Modelo.NOVELA -> R.string.cpr_novela_det; CenasProntas.Modelo.JOGO -> R.string.cpr_jogo_det })
            lista.addView(linha(nomes.getValue(m), det) {
                if (m.pedeCanal) pedirCanal(nomes.getValue(m)) { canal -> criar(m, nomes.getValue(m), canal) } else criar(m, nomes.getValue(m), null)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        // Criar, apagar e o atalho do celular (15/12/2026): tudo o que o painel faz com cenas também pelo controle.
        lista.addView(Estilo.secao(this, getString(R.string.tvm_cena_secao)))
        lista.addView(linha(getString(R.string.tvm_cena_criar), getString(R.string.tvm_cena_criar_det)) { criarNaTv() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        if (cenas.isNotEmpty()) lista.addView(linha(getString(R.string.tvm_cena_apagar), getString(R.string.tvm_cena_apagar_det)) { apagarNaTv() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        lista.addView(linha(getString(R.string.cfg_no_celular), getString(R.string.qrd_cenas_det)) {
            startActivity(TvScreens.intent(this, TvScreens.PANEL_QR)
                .putExtra(TvScreens.PANEL_QR_EXTRA_TARGET, DestinoPainel.CENAS.name)
                .putExtra(TvScreens.PANEL_QR_EXTRA_TITLE, getString(R.string.cenas_titulo)))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        setContentView(raiz)
        (0 until lista.childCount).map { lista.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
    }

    private fun pedirCanal(titulo: String, aoEscolher: (String) -> Unit) {
        val campo = android.widget.EditText(this).apply {
            hint = getString(R.string.cpr_canal_dica); isSingleLine = true
            contentDescription = hint   // o leitor de tela diz o nome do campo (SenhaTemNomeTest)
            filters = arrayOf(android.text.InputFilter.LengthFilter(CanalBusca.MAX_TERMO))
        }
        CaixaTv(this).setTitle(getString(R.string.cpr_canal, titulo))
            .setView(android.widget.FrameLayout(this).apply { setPaddingRelative(dp(20), dp(8), dp(20), 0); addView(campo) })
            .setNegativeButton(getString(R.string.cl_cancelar), null)
            .setPositiveButton("OK") { _, _ -> campo.text.toString().trim().takeIf { it.isNotEmpty() }?.let(aoEscolher) }
            .show()
    }

    /** Cria a cena e reabre a tela (a nova aparece em cima, pronta para o OK). O token do link não é mostrado aqui. */
    private fun criar(m: CenasProntas.Modelo, nome: String, canal: String?) {
        comApps { apps ->
            val r = Cenas.criar(this, nome, CenasProntas.acoes(m, canal), apps)
            if (r.startsWith("erro:")) android.widget.Toast.makeText(this, r.removePrefix("erro:").trim(), android.widget.Toast.LENGTH_LONG).show()
            else recreateOnce()
        }
    }

    /** Pede o nome e abre o montador. Nome repetido é recusado já aqui (o painel também não deixa duas com o mesmo nome). */
    private fun criarNaTv() {
        textoNaTv(getString(R.string.tvm_cena_nome), getString(R.string.tvm_cena_nome), max = 40) { nome ->
            if (Cenas.lista(this).any { it.nome.equals(nome, ignoreCase = true) }) aviso(getString(R.string.tvm_cena_repetida))
            else montar(nome, ArrayList())
        }
    }

    /**
     * O montador: cada ação já escolhida é uma linha (OK tira), depois "Adicionar ação…" e "Salvar". As frases são as do
     * aviso que a TV mostra ao rodar ([ComandosIa.conferir]), já no idioma da TV: o que se vê aqui é o que vai acontecer.
     */
    private fun montar(nome: String, acoes: MutableList<JSONObject>): Unit = comApps { apps ->
        val frases = try { ComandosIa.conferir(json(acoes), apps).acoes.map { it.descricao } } catch (_: Exception) { emptyList() }
        val opcoes = ArrayList<OpcaoTv>()
        acoes.forEachIndexed { i, _ ->
            opcoes += OpcaoTv(frases.getOrElse(i) { "?" }, getString(R.string.tvm_item_apagar)) { acoes.removeAt(i); montar(nome, acoes) }
        }
        if (acoes.size < ComandosIa.MAX_ACOES) opcoes += OpcaoTv(getString(R.string.tvm_cena_add), getString(R.string.tvm_cena_max)) {
            escolherTipo(apps) { nova -> acoes += nova; montar(nome, acoes) }
        }
        opcoes += OpcaoTv(getString(R.string.tvm_cena_salvar), null) {
            if (acoes.isEmpty()) { aviso(getString(R.string.tvm_cena_vazia)); montar(nome, acoes); return@OpcaoTv }
            val r = Cenas.criar(this, nome, json(acoes), apps)
            if (r.startsWith("erro:")) aviso(getString(R.string.tvm_cena_erro, r.removePrefix("erro:").trim())) else recreateOnce()
        }
        listaNaTv(getString(R.string.tvm_cena_nova, nome), opcoes, foco = acoes.size)
    }

    /** Troca a 2ª linha de uma [linha] mantendo as cores do foco. */
    @Suppress("UNCHECKED_CAST")
    private fun trocarDetalhe(v: TextView, detalhe: String) = (v.tag as? (String) -> Unit)?.invoke(detalhe)

    private fun json(acoes: List<JSONObject>) = JSONObject().put("acoes", JSONArray(acoes)).toString()

    /** 1º nível: o tipo de ação. Os tipos são os do catálogo fechado [ComandosIa] (os mesmos do painel). */
    private fun escolherTipo(apps: Map<String, String>, aoEscolher: (JSONObject) -> Unit) {
        fun a(tipo: String) = JSONObject().put("tipo", tipo)
        fun texto(rot: Int, max: Int, montar: (String) -> JSONObject) = OpcaoTv(getString(rot)) {
            textoNaTv(getString(rot), getString(rot), max = max) { aoEscolher(montar(it)) }
        }
        val tipos = listOf(
            OpcaoTv(getString(R.string.tvm_k_app)) {
                escolher(getString(R.string.tvm_k_app), apps.entries.sortedBy { it.value.lowercase() }.map { a("abrir_app").put("pacote", it.key) }, apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_tela)) {
                escolher(getString(R.string.tvm_k_tela), ComandosIa.TELAS.keys.map { a("abrir_tela").put("tela", it) }, apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_volume)) {
                escolher(getString(R.string.tvm_k_volume), listOf(a("volume").put("acao", "subir").put("vezes", 3),
                    a("volume").put("acao", "descer").put("vezes", 3), a("volume").put("acao", "mudo")), apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_midia)) {
                escolher(getString(R.string.tvm_k_midia), ComandosIa.MIDIA.keys.map { a("midia").put("acao", it) }, apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_visita)) {
                escolher(getString(R.string.tvm_k_visita), listOf(true, false).map { a("modo_visita").put("ligado", it) }, apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_filtro)) {
                escolher(getString(R.string.tvm_k_filtro), listOf(true, false).map { a("filtro_noturno").put("ligado", it) }, apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_desligar)) {
                escolher(getString(R.string.tvm_k_desligar), listOf(15, 30, 60, 90, 120, 0).map { a("desligar_em").put("minutos", it) }, apps, aoEscolher)
            },
            OpcaoTv(getString(R.string.tvm_k_timer)) {
                escolher(getString(R.string.tvm_k_timer), listOf(5, 10, 15, 30, 60).map { a("timer").put("minutos", it) }, apps, aoEscolher)
            },
            texto(R.string.tvm_k_recado, 200) { a("recado").put("texto", it) },
            texto(R.string.tvm_k_canal, CanalBusca.MAX_TERMO) { a("tocar_canal").put("canal", it) },
            texto(R.string.tvm_k_compras, 60) { a("mural").put("lista", "compras").put("texto", it) },
            texto(R.string.tvm_k_titulo, ComandosIa.MAX_TITULO) { a("tocar_titulo").put("titulo", it) },
            OpcaoTv(getString(R.string.tvm_k_continuar)) { aoEscolher(a("continuar")) },
        )
        listaNaTv(getString(R.string.tvm_cena_add), tipos)
    }

    /** 2º nível: as opções do tipo, cada uma com a frase que a TV vai dizer. O que o catálogo recusar não aparece. */
    private fun escolher(titulo: String, candidatas: List<JSONObject>, apps: Map<String, String>, aoEscolher: (JSONObject) -> Unit) {
        val opcoes = candidatas.mapNotNull { o ->
            val f = try { ComandosIa.conferir(json(listOf(o)), apps).acoes.firstOrNull()?.descricao } catch (_: Exception) { null }
            f?.let { OpcaoTv(it) { aoEscolher(o) } }
        }
        if (opcoes.isEmpty()) { aviso(getString(R.string.tvm_cena_vazia)); return }
        listaNaTv(titulo, opcoes)
    }

    private fun apagarNaTv() {
        listaNaTv(getString(R.string.tvm_cena_apagar), Cenas.lista(this).map { c ->
            OpcaoTv(c.nome) {
                CaixaTv(this).setTitle(getString(R.string.tvm_cena_apagar_pergunta, c.nome))
                    .setNegativeButton(getString(R.string.cl_cancelar), null)
                    .setPositiveButton(getString(R.string.tvm_cena_apagar_sim)) { _, _ -> if (Cenas.apagar(this, c.nome)) recreateOnce() }
                    .show()
            }
        })
    }

    private fun aviso(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()

    private fun linha(titulo: String, detalheInicial: String, aoClicar: () -> Unit): TextView = TextView(this).apply {
        var detalhe = detalheInicial
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        background = Estilo.superficie(context, false)
        typeface = Estilo.fonte(500)
        setPaddingRelative(dp(20), dp(12), dp(20), dp(12))
        fun pintar(foco: Boolean) {
            val sb = SpannableStringBuilder(titulo)
            sb.setSpan(AbsoluteSizeSpan(dp(20), false), 0, sb.length, 0)
            sb.setSpan(ForegroundColorSpan(if (foco) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO), 0, sb.length, 0)
            val ini = sb.length
            sb.append("\n").append(detalhe)
            sb.setSpan(AbsoluteSizeSpan(dp(18), false), ini, sb.length, 0)
            sb.setSpan(ForegroundColorSpan(if (foco) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_2), ini, sb.length, 0)
            text = sb
        }
        pintar(false)
        tag = { novo: String -> detalhe = novo; pintar(isFocused) }   // trocarDetalhe
        setOnClickListener { aoClicar() }
        setOnFocusChangeListener { v, temFoco ->
            Estilo.focarLinha(v, temFoco)
            pintar(temFoco)   // as cores estão nos spans: refaz com as do foco (texto escuro na pílula branca)
            v.animate().scaleX(if (temFoco) Estilo.ESCALA_LINHA else 1f).scaleY(if (temFoco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
        }
    }

}
