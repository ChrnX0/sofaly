package br.paulo.onetv.celular

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * "Transmitir para outra TV" (regras e porquê em [TransmitirRegras]): lista as outras TVs da casa, manda o que toca nesta TV
 * (canal ao vivo, rádio) para a escolhida e deixa parar. Todo o trabalho é da TV (PanelCast); aqui só se escolhe e se conta o
 * resultado. Só em casa: precisa do IP da TV.
 */
class TransmitirActivity : Activity() {
    companion object {
        const val EXTRA_CHAVE = "chave"
        /** De quanto em quanto tempo pergunta o estado depois de enviar, e por quanto tempo (o aparelho leva alguns segundos). */
        private const val PERGUNTA_MS = 2_000L
        private const val PERGUNTAS = 15
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tv: Pareamento.Tv
    private lateinit var situacao: TextView
    private lateinit var lista: LinearLayout
    private lateinit var parar: TextView
    private lateinit var denovo: TextView
    /** Cada envio ou busca nova invalida as respostas atrasadas das anteriores. */
    private var rodada = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Visual.atualizar(this)
        tv = Tvs.porChave(this, intent.getStringExtra(EXTRA_CHAVE)) ?: ApiTv.ultima(this) ?: run { finish(); return }
        window.statusBarColor = Visual.FUNDO; window.navigationBarColor = Visual.FUNDO
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Visual.FUNDO)
            setPadding(Visual.dp(this@TransmitirActivity, 20), Visual.dp(this@TransmitirActivity, 24), Visual.dp(this@TransmitirActivity, 20), Visual.dp(this@TransmitirActivity, 20))
        }
        raiz.addView(Visual.texto(this, getString(R.string.cel_cast_titulo), 24f, negrito = true, cabecalho = true))
        situacao = Visual.texto(this, "", 16f, Visual.TEXTO_2)
            .apply { setPadding(0, Visual.dp(this@TransmitirActivity, 8), 0, Visual.dp(this@TransmitirActivity, 8)) }
        raiz.addView(situacao)
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        raiz.addView(ScrollView(this).apply { addView(lista) }, LinearLayout.LayoutParams(-1, 0, 1f))
        parar = Visual.botao(this, getString(R.string.cel_cast_parar)) { pararTransmissao() }.apply { visibility = View.GONE }
        raiz.addView(parar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Visual.dp(this@TransmitirActivity, 8) })
        denovo = Visual.botao(this, getString(R.string.cel_cast_de_novo), primario = false) { procurar() }.apply { visibility = View.GONE }
        raiz.addView(denovo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Visual.dp(this@TransmitirActivity, 8) })
        setContentView(raiz)
        procurar()
    }

    override fun onDestroy() { rodada++; ui.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun vivo(minha: Int) = !isDestroyed && minha == rodada

    /** A TV procura as outras por até 3 s; o pedido leva um pouco mais. Também pergunta se já há uma transmissão (mostra "Parar"). */
    private fun procurar() {
        val minha = ++rodada
        lista.removeAllViews(); denovo.visibility = View.GONE
        situacao.text = getString(R.string.cel_cast_procurando)
        ApiTv.emSegundoPlano {
            val a = ApiTv.chamar(tv, "GET", TransmitirRegras.APARELHOS)
            val e = if (a.codigo == 200) ApiTv.chamar(tv, "GET", TransmitirRegras.ESTADO) else null
            ui.post {
                if (!vivo(minha)) return@post
                denovo.visibility = View.VISIBLE
                if (a.codigo != 200) { situacao.dizer(textoDeFalha(TransmitirRegras.envio(a.codigo))); return@post }
                val achados = TransmitirRegras.aparelhos(a.json)
                mostrarEstado(TransmitirRegras.estado(e?.json), achados.isEmpty())
                achados.forEach { ap ->
                    lista.addView(Visual.botao(this, ap.nome, primario = false) { enviar(ap) }.apply { gravity = android.view.Gravity.CENTER_VERTICAL },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = Visual.dp(this@TransmitirActivity, 6) })
                }
            }
        }
    }

    private fun enviar(ap: TransmitirRegras.Aparelho) {
        val minha = ++rodada
        situacao.dizer(getString(R.string.cel_cast_enviando, ap.nome))
        // Enviar e parar vão na mesma fila, na ordem do toque: soltos, o "Parar" podia chegar antes do envio e a TV seguia
        // transmitindo com a tela dizendo "parada" (24/12/2026).
        ApiTv.emOrdem {
            val r = ApiTv.chamar(tv, "POST", TransmitirRegras.caminhoEnviar(ap.id))
            ui.post {
                if (!vivo(minha)) return@post
                val e = TransmitirRegras.envio(r.codigo)
                if (e != TransmitirRegras.Envio.OK) { situacao.dizer(textoDeFalha(e)); return@post }
                parar.visibility = View.VISIBLE
                perguntar(minha, ap.nome, PERGUNTAS)
            }
        }
    }

    /** O envio é assíncrono na TV: pergunta o estado até ficar definitivo (tocando, falhou...) ou acabar o prazo. */
    private fun perguntar(minha: Int, nome: String, restantes: Int) {
        ApiTv.emSegundoPlano {
            val r = ApiTv.chamar(tv, "GET", TransmitirRegras.ESTADO)
            val e = TransmitirRegras.estado(if (r.codigo == 200) r.json else null)
            ui.post {
                if (!vivo(minha)) return@post
                // Sessão caída (401): perguntar de novo só repetiria o 401 até o prazo e acabaria em "sem confirmação". Pede o PIN já.
                if (r.codigo == 401) { parar.visibility = View.GONE; situacao.dizer(textoDeFalha(TransmitirRegras.envio(401))); return@post }
                if (TransmitirRegras.definitivo(e.situacao) || restantes <= 1) mostrarEstado(e, false, nome)
                else { situacao.dizer(getString(R.string.cel_cast_enviando, nome)); ui.postDelayed({ if (vivo(minha)) perguntar(minha, nome, restantes - 1) }, PERGUNTA_MS) }
            }
        }
    }

    private fun mostrarEstado(e: TransmitirRegras.Estado, semAparelhos: Boolean, nome: String? = null) {
        val destino = e.destino ?: nome ?: ""
        val tocando = e.situacao == TransmitirRegras.Situacao.TOCANDO
        val semConfirmacao = TransmitirRegras.semConfirmacao(e.situacao, nome != null)
        parar.visibility = if (tocando || semConfirmacao || e.situacao == TransmitirRegras.Situacao.ENVIANDO) View.VISIBLE else View.GONE
        situacao.dizer(when (e.situacao) {
            TransmitirRegras.Situacao.TOCANDO -> getString(R.string.cel_cast_tocando, destino)
            TransmitirRegras.Situacao.ENVIANDO -> getString(R.string.cel_cast_enviando, destino)
            TransmitirRegras.Situacao.FALHOU -> getString(R.string.cel_cast_falhou, destino)
            TransmitirRegras.Situacao.SEM_REDE -> getString(R.string.cel_cast_sem_rede)
            TransmitirRegras.Situacao.NAO_TOCOU -> getString(R.string.cel_cast_nao_tocou, destino)
            TransmitirRegras.Situacao.PERDEU -> getString(R.string.cel_cast_perdeu, destino)
            TransmitirRegras.Situacao.IDENTIDADE -> getString(R.string.cel_cast_identidade)
            TransmitirRegras.Situacao.ACABOU -> getString(R.string.cel_cast_acabou)
            TransmitirRegras.Situacao.DESCONHECIDA -> if (semConfirmacao) getString(R.string.cel_cast_sem_confirmacao, destino) else if (semAparelhos) getString(R.string.cel_cast_nenhuma) else ""
            // Logo depois de enviar (nome != null), "parada" é o fim da transmissão; ao abrir a tela, é só "nada transmitindo".
            TransmitirRegras.Situacao.PARADA -> if (nome != null) getString(R.string.cel_cast_parada) else if (semAparelhos) getString(R.string.cel_cast_nenhuma) else ""
        })
    }

    private fun pararTransmissao() {
        val minha = ++rodada
        ApiTv.emOrdem {
            val r = ApiTv.chamar(tv, "POST", TransmitirRegras.PARAR)
            ui.post {
                if (!vivo(minha)) return@post
                // Parar durante a procura a cancela: sem o botão de volta, a tela ficava sem TVs e sem saída (24/12/2026).
                denovo.visibility = View.VISIBLE
                if (r.codigo in 200..299) { parar.visibility = View.GONE; situacao.dizer(getString(R.string.cel_cast_parada)) }
                else situacao.dizer(textoDeFalha(TransmitirRegras.envio(r.codigo)))
            }
        }
    }

    /** Sessão caída (401): o painel abre para o PIN, igual ao controle (ControleActivity.entrarPrimeiro), uma vez por volta à tela. */
    private var abriuPainel = false
    // Só abre o painel com a tela na frente: a resposta 401 pode chegar depois de a pessoa sair (o pedido leva segundos), e
    // abrir o PIN por cima de outro app é abrir uma tela que ela não pediu (caça de 09/12/2026, igual ao EnviarActivity).
    private var ativo = false
    override fun onResume() { super.onResume(); abriuPainel = false; ativo = true }
    override fun onPause() { ativo = false; super.onPause() }

    private fun textoDeFalha(e: TransmitirRegras.Envio): String {
        if (e == TransmitirRegras.Envio.ENTRAR && !abriuPainel && ativo && !isFinishing) {
            abriuPainel = true
            startActivity(android.content.Intent(this, PainelActivity::class.java)
                .putExtra(PainelActivity.EXTRA_IP, tv.ip).putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv)))
        }
        return textoDaFalha(e)
    }

    private fun textoDaFalha(e: TransmitirRegras.Envio) = getString(when (e) {
        TransmitirRegras.Envio.NADA_TOCANDO -> R.string.cel_cast_nada
        TransmitirRegras.Envio.PROCURE_DE_NOVO -> R.string.cel_cast_nenhuma
        TransmitirRegras.Envio.ENTRAR -> R.string.cel_ctrl_entrar
        TransmitirRegras.Envio.SEM_TV -> R.string.cel_cast_sem_sinal
        else -> R.string.cel_ctrl_recusou
    })
}
