package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.family.UsoLocal
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.settings.AjudaQr
import br.paulo.tvlauncher.settings.HelpText
import br.paulo.tvlauncher.settings.Manual

/**
 * Um assunto do manual (14/11/2026), aberto pela aba "Ajuda" das Configurações. Tela de LER a 3 m do sofá: letra
 * maior que a das listas (20 sp, e cresce com o "Tamanho do texto"), ◀ ▶ trocam de assunto sem voltar ao menu e
 * ▲ ▼ rolam. Os assuntos e as regras estão em [Manual]; os títulos e resumos, em res/values(-pt)/strings_ajuda.xml, e o corpo, em assets/help/ (HelpText).
 */
class AjudaActivity : Activity() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt). */
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))
    companion object {
        const val EXTRA_TOPICO = "topico"   // índice em Manual.topicos(BuildConfig.PLAY)

        /**
         * O texto de [id]/[parte] no idioma da TV. O ManualTest garante que o texto existe nos dois idiomas. Na versão
         * da Play, os assuntos de [Manual.PLAY_TEXT] usam o texto sem autoatualização nem APK.
         */
        fun texto(ctx: Context, id: String, parte: Manual.Parte): String {
            val nome = Manual.recurso(id, parte, BuildConfig.PLAY)
            // O corpo mora em assets/help/ (fora do resources.arsc, HelpText.kt); título e resumo seguem nos recursos.
            if (parte == Manual.Parte.TEXTO) {
                val corpo = HelpText.escolher(nome, corpos(ctx, ctx.getString(R.string.aj_lingua)), corpos(ctx, "values") ?: emptyMap())
                // {@cfgg_g5} e afins: o nome do menu vem do mesmo recurso que o menu usa.
                return HelpText.referencias(corpo) { r ->
                    val id = ctx.resources.getIdentifier(r, "string", ctx.packageName)
                    if (id != 0) ctx.getString(id) else ""
                }
            }
            val res = ctx.resources.getIdentifier(nome, "string", ctx.packageName)
            return if (res != 0) ctx.getString(res) else ""
        }

        /** Corpos já lidos, por pasta ("values-pt"): cada arquivo tem uns 45 KB e só é lido quando a Ajuda abre. */
        private val lidos = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

        /** Os corpos da pasta [pasta], ou null se não houver arquivo dela (aí vale o inglês, como num recurso sem tradução). */
        private fun corpos(ctx: Context, pasta: String): Map<String, String>? = lidos[pasta] ?: runCatching {
            ctx.assets.open(HelpText.arquivo(pasta)).bufferedReader().use { it.readText() }
        }.getOrNull()?.let { HelpText.ler(it) }?.also { lidos[pasta] = it }
    }

    private var atual = 0
    /** Os assuntos desta versão (na Play, sem a TV ao vivo: Manual.PLAY_HIDDEN). */
    private val topicos = Manual.topicos(BuildConfig.PLAY)
    private lateinit var tTitulo: TextView
    private lateinit var tResumo: TextView
    private lateinit var tCorpo: TextView
    private lateinit var rolagem: ScrollView
    private lateinit var qr: android.widget.ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        atual = (savedInstanceState?.getInt(EXTRA_TOPICO) ?: intent.getIntExtra(EXTRA_TOPICO, 0)).coerceIn(0, topicos.size - 1)
        fun dp(v: Int) = Estilo.dp(this, v)
        // Mesmas margens, fundo e título das outras telas (sistema de design), como a de Licenças.
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL - 7))
        }
        tTitulo = Estilo.tituloTela(this, "")
        tResumo = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { setPaddingRelative(0, dp(4), 0, 0) }
        // Título no lugar padrão das telas (o QR ao lado empurrava o título para baixo e batia na data do relógio).
        raiz.addView(tTitulo)
        raiz.addView(tResumo)
        // Corpo: cor cheia (não a apagada das legendas) e entrelinha folgada, para ler de longe.
        tCorpo = Estilo.texto(this, Estilo.Papel.CORPO).apply {
            textSize = 20f
            setTextColor(Estilo.TEXTO)
            setLineSpacing(0f, 1.3f)
            setPaddingRelative(dp(28), dp(20), dp(28), dp(24))
        }
        // A ScrollView recebe o foco: ▲ ▼ rolam; ◀ ▶ trocam o assunto (dispatchKeyEvent); VOLTAR fecha.
        rolagem = ScrollView(this).apply {
            isFocusable = true; isVerticalScrollBarEnabled = true; isSmoothScrollingEnabled = true
            background = Estilo.superficie(context, false)
            addView(tCorpo)
        }
        // Ajuda por QR (degrau 2): à direita do texto, alinhado ao topo do cartão (crítica de design 19/11/2026: no canto
        // de cima ele colidia com a data do relógio).
        qr = android.widget.ImageView(this)
        val ladoQr = dp(104)
        val meio = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        meio.addView(rolagem, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        meio.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL
            addView(qr, LinearLayout.LayoutParams(ladoQr, ladoQr))
            addView(Estilo.texto(this@AjudaActivity, Estilo.Papel.LEGENDA, getString(R.string.ajq_celular)).apply {
                gravity = android.view.Gravity.CENTER; setPaddingRelative(0, dp(4), 0, 0)
            // Largura fixa (24/11/2026): solta, a legenda era medida numa linha e desenhada em duas; em alemão, russo e
            // outras línguas longas a 2ª linha ("Handy") ficava fora da coluna. Com a largura certa, a altura sai certa.
            }, LinearLayout.LayoutParams(ladoQr + dp(24), ViewGroup.LayoutParams.WRAP_CONTENT))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(Estilo.E3) })
        raiz.addView(meio, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(Estilo.E2) })
        raiz.addView(Estilo.barraDicas(this, "◀ ▶" to getString(R.string.aj_dica_assunto), "▲ ▼" to getString(R.string.aj_dica_rolar),
            getString(R.string.cl_tecla_voltar) to getString(R.string.cl_dica_sair)).apply { setPaddingRelative(0, dp(12), 0, 0) })
        setContentView(raiz)
        mostrar()
        rolagem.requestFocus()
    }

    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        estado.putInt(EXTRA_TOPICO, atual)
    }

    private fun mostrar() {
        val id = topicos[atual]
        tTitulo.text = texto(this, id, Manual.Parte.TITULO)
        tResumo.text = getString(R.string.aj_posicao, atual + 1, topicos.size) + "  ·  " + texto(this, id, Manual.Parte.RESUMO)
        Estilo.marcadores(tCorpo, texto(this, id, Manual.Parte.TEXTO))
        qr.setImageBitmap(QrCodigo.bitmap(AjudaQr.link(this, id), Estilo.dp(this, 104)))
        rolagem.scrollTo(0, 0)
        UsoLocal.contar(this, "ajuda:$id")   // ideia 67: que assuntos são lidos (só nesta TV)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        // Folhear é na ordem de leitura: no árabe o próximo assunto fica para a ◀ (Rtl.tecla).
        val tecla = Rtl.tecla(e.keyCode, window.decorView)
        if (e.action == KeyEvent.ACTION_DOWN) when (tecla) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                atual = Manual.vizinho(atual, if (tecla == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, topicos.size)
                mostrar()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                // Rola um pedaço de cada vez (40% da altura), em vez de linha a linha: menos cliques para ler tudo.
                val passo = (rolagem.height * 0.4f).toInt().coerceAtLeast(Estilo.dp(this, 120))
                rolagem.smoothScrollBy(0, if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) -passo else passo)
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }
}
