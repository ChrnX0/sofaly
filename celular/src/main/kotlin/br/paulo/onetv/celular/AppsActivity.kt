package br.paulo.onetv.celular

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Os apps da TV para abrir do celular (regras em [AppsRegras]). Só em casa: precisa do IP da TV. */
class AppsActivity : Activity() {
    companion object { const val EXTRA_CHAVE = "chave" }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tv: Pareamento.Tv
    private lateinit var situacao: TextView
    private lateinit var corpo: LinearLayout
    private var todos: List<AppsRegras.App> = emptyList()
    /** O que está digitado na busca: a rotação recria a tela, devolve o texto ao campo (pelo id) e a lista tem de respeitá-lo. */
    private var termo = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Visual.atualizar(this)
        tv = Tvs.porChave(this, intent.getStringExtra(EXTRA_CHAVE)) ?: ApiTv.ultima(this) ?: run { finish(); return }
        window.statusBarColor = Visual.FUNDO; window.navigationBarColor = Visual.FUNDO
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Visual.FUNDO)
            setPadding(Visual.dp(this@AppsActivity, 20), Visual.dp(this@AppsActivity, 24), Visual.dp(this@AppsActivity, 20), Visual.dp(this@AppsActivity, 20))
        }
        raiz.addView(Visual.texto(this, getString(R.string.cel_ctrl_apps), 24f, negrito = true, cabecalho = true))
        val busca = EditText(this).apply {
            id = R.id.cel_apps_busca
            hint = getString(R.string.cel_apps_buscar); setSingleLine()
            setTextColor(Visual.TEXTO); setHintTextColor(Visual.TEXTO_2); textSize = 18f
            background = Visual.cartao(this@AppsActivity)
            val p = Visual.dp(this@AppsActivity, 14); setPadding(p, p, p, p)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { termo = s?.toString().orEmpty(); mostrar(termo) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        raiz.addView(busca, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Visual.dp(this@AppsActivity, 12) })
        situacao = Visual.texto(this, getString(R.string.cel_apps_carregando), 15f, Visual.TEXTO_2)
            .apply { setPadding(0, Visual.dp(this@AppsActivity, 8), 0, Visual.dp(this@AppsActivity, 8)) }
        raiz.addView(situacao)
        corpo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        raiz.addView(ScrollView(this).apply { addView(corpo) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(raiz)
        carregar()
    }

    // Um pedido por vez: voltar à tela (onResume) com a lista ainda vazia disparava um segundo GET enquanto o primeiro corria.
    private var carregando = false
    private fun carregar() {
        if (carregando) return
        carregando = true
        carregarDaTv()
    }

    private fun carregarDaTv() = ApiTv.emOrdem {
        val r = ApiTv.chamar(tv, "GET", "/api/apps")
        val lista = if (r.codigo == 200) AppsRegras.lista(r.json) else emptyList()
        ui.post {
            carregando = false
            if (isDestroyed) return@post
            todos = lista
            situacao.dizer(when {
                r.codigo == 200 && lista.isNotEmpty() -> ""
                r.codigo == 200 -> getString(R.string.cel_apps_vazio)
                r.codigo == 401 -> entrar()
                r.codigo == 0 || r.codigo == ApiTv.DEMOROU -> getString(R.string.cel_apps_so_em_casa)
                else -> getString(ApiTv.motivo(r.codigo))   // a TV está em casa e recusou, ou trocou de certificado
            })
            mostrar(termo)
        }
    }

    private fun mostrar(texto: String) {
        corpo.removeAllViews()
        for (app in AppsRegras.buscar(todos, texto)) {
            corpo.addView(Visual.botao(this, app.nome, primario = false) { abrir(app) }.apply { gravity = android.view.Gravity.CENTER_VERTICAL },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = Visual.dp(this@AppsActivity, 6) })
        }
    }

    private fun abrir(app: AppsRegras.App) {
        situacao.dizer("")
        ApiTv.emOrdem {
            val r = ApiTv.chamar(tv, "POST", "/api/apps/${app.pacote}/abrir")
            ui.post {
                if (isDestroyed) return@post
                when {
                    r.codigo in 200..299 -> finish()
                    r.codigo == 401 -> situacao.dizer(entrar())
                    else -> situacao.dizer(getString(ApiTv.motivo(r.codigo)))
                }
            }
        }
    }

    /** Sessão caída (401): o painel abre para o PIN, igual ao controle, uma vez por volta à tela; o texto diz o que fazer. */
    private var abriuPainel = false
    // Só com a tela na frente: o 401 pode chegar depois de a pessoa sair, e o PIN abriria por cima de outro app (caça 09/12/2026).
    private var ativo = false
    override fun onResume() {
        super.onResume(); abriuPainel = false; ativo = true
        // Caça 10/12/2026: voltar do PIN (ou de uma TV fora do ar) deixava a lista vazia com "Entre no painel" na tela.
        if (jaCarregou && todos.isEmpty()) { situacao.text = getString(R.string.cel_apps_carregando); carregar() }
        jaCarregou = true
    }
    private var jaCarregou = false
    override fun onPause() { ativo = false; super.onPause() }
    private fun entrar(): String {
        if (!abriuPainel && ativo && !isFinishing) {
            abriuPainel = true
            startActivity(android.content.Intent(this, PainelActivity::class.java)
                .putExtra(PainelActivity.EXTRA_IP, tv.ip).putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv)))
        }
        return getString(R.string.cel_ctrl_entrar)
    }
}
