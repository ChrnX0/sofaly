package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.privilege.ServidorShizuku
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME
import br.paulo.tvlauncher.privilege.LendRequestCard

/**
 * Pedido de um app para usar o shell emprestado (servidor do Shizuku embutido, ver ShizukuEmbutido).
 *
 * Quem abre esta tela é o servidor `shizuku_server`, quando um app chama `Shizuku.requestPermission()`. Ele manda
 * uid, pid, requestCode e o ApplicationInfo do app. A resposta volta ao servidor por
 * `Shizuku.dispatchPermissionConfirmationResult` — e o servidor só aceita essa resposta vinda do gerente (este app).
 *
 * Operável pelo controle: o foco começa em "Negar" (o seguro), ◀ ▶ trocam, OK confirma. Voltar = negar.
 * Se o protetor de tela entrar, o pedido continua esperando (não nega sozinho).
 * "Permitir sempre" pede o PIN do painel (15/11/2026, decisão do Paulo: poder emprestado só com PIN) e fica gravado no
 * servidor; o painel mostra quem tem e revoga. Sem PIN definido não dá para permitir (avisa onde definir).
 * O PIN tem a mesma espera crescente das Configurações (TentativasPin, preferência "config_pin").
 */
class PedidoShizukuActivity : Activity() {
    private var respondido = false
    private var uid = -1
    private var pid = -1
    private var requestCode = -1
    // Espera do binder (09/12/2026): o ouvinte fica na lista ESTÁTICA do Shizuku e o prazo na fila da tela; os dois
    // seguravam a tela fechada (voltar, recriar) até os 8 s. Guardados aqui para o onDestroy tirar.
    @Volatile private var chegou: Shizuku.OnBinderReceivedListener? = null
    @Volatile private var prazo: Runnable? = null

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        uid = intent.getIntExtra("uid", -1)
        pid = intent.getIntExtra("pid", -1)
        requestCode = intent.getIntExtra("requestCode", -1)
        val ai: ApplicationInfo? = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra("applicationInfo", ApplicationInfo::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra("applicationInfo")
        Log.i(ServidorShizuku.TAG, "pedido de permissao: uid=$uid pid=$pid requestCode=$requestCode pacote=${ai?.packageName}")
        if (uid < 0 || pid < 0 || ai == null) {
            Log.w(ServidorShizuku.TAG, "pedido invalido; fechando")
            return finish()
        }
        // 15/11/2026 (visto na Sala, modo sob demanda): o servidor recém-subido entrega o binder ao app cliente ANTES
        // de o launcher (gerente) receber o dele; o pedido chegava, pingBinder dava falso e a tela negava sozinha em
        // 50 ms. Agora espera o binder até 8 s.
        if (Shizuku.pingBinder()) montar(ai) else {
            val ouvinte = object : Shizuku.OnBinderReceivedListener {
                override fun onBinderReceived() {
                    parar()
                    runOnUiThread { if (!isFinishing && !isDestroyed) montar(ai) }
                }
            }
            val fim = Runnable {
                parar()
                if (!Shizuku.pingBinder()) { Log.w(ServidorShizuku.TAG, "servidor fora do ar; fechando"); finish() }
            }
            chegou = ouvinte; prazo = fim
            Shizuku.addBinderReceivedListenerSticky(ouvinte)
            window.decorView.postDelayed(fim, 8_000)
        }
    }

    /** Tira o ouvinte do binder e o prazo (chamado de qualquer thread: o ouvinte pode vir na do binder). */
    private fun parar() {
        chegou?.let { Shizuku.removeBinderReceivedListener(it) }
        prazo?.let { window.decorView.removeCallbacks(it) }
        chegou = null; prazo = null
    }

    private fun montar(ai: ApplicationInfo) = LendRequestCard.mostrar(this, ai,
        getString(R.string.emp_pedido_titulo, ai.loadLabel(packageManager).toString()), getString(R.string.emp_pedido_texto),
        listOf(getString(R.string.emp_negar) to { responder(false) }, getString(R.string.emp_permitir) to { conferirPinEPermitir() }),
        largura = 640, folgaBotao = 28, entreBotoes = 16)

    /** "Permitir sempre": só com o PIN do painel certo (PinNaTela). */
    // Só o OK de um controle de verdade confirma (lending-F1, 02/12/2026): um app com o shell emprestado injeta teclas.
    private fun conferirPinEPermitir() = PinNaTela.pedir(this, getString(R.string.emp_pin_titulo), soControle = true) { if (!respondido) responder(true) }

    private fun responder(permitido: Boolean) {
        if (respondido) return
        respondido = true
        val dados = Bundle().apply {
            putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, permitido)
            putBoolean(REQUEST_PERMISSION_REPLY_IS_ONETIME, false)
        }
        try {
            Shizuku.dispatchPermissionConfirmationResult(uid, pid, requestCode, dados)
            ServidorShizuku.anotar(this, "[emprestimo] pedido uid=$uid: ${if (permitido) "PERMITIDO" else "negado"}")
        } catch (e: Throwable) {
            Log.w(ServidorShizuku.TAG, "dispatchPermissionConfirmationResult falhou: ${e.safeSummary()}")
        }
        finish()
    }

    // Voltar = negar.
    @Deprecated("API antiga, mas é a que existe em Activity (sem AndroidX)")
    override fun onBackPressed() {
        responder(false)
    }

    // A tela foi fechada sem escolha (ex.: o sistema a destruiu) = negar, para o app que pediu não ficar esperando.
    // NÃO usar onStop para isso: medido em 04/11/2026, o protetor de tela entrou com o pedido aberto, chamou onStop
    // e o pedido foi negado sozinho, sem ninguém ter escolhido. Com o protetor, a tela só fica escondida; ao acordar
    // a TV ela continua lá esperando a resposta.
    override fun onDestroy() {
        super.onDestroy()
        parar()
        if (!respondido && isFinishing) responder(false)
    }
}
