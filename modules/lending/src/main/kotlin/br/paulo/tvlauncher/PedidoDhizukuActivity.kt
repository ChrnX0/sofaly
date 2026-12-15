package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.privilege.DonoEmprestado
import br.paulo.tvlauncher.privilege.RegrasDono
import com.rosan.dhizuku.aidl.IDhizukuRequestPermissionListener
import com.rosan.dhizuku.shared.DhizukuVariables
import br.paulo.tvlauncher.privilege.LendRequestCard

/**
 * Pedido de um app para usar o Device Owner emprestado (Dhizuku, ver DonoEmprestado). Quem abre é o próprio app, com
 * `Dhizuku.requestPermission()`: manda o uid dele e um binder para a resposta. O uid vem do app e não dá para provar
 * quem abriu a tela, então o que se autoriza é o app MOSTRADO (nome e ícone daquele uid), igual ao Dhizuku oficial.
 *
 * Negar (foco inicial, o seguro), Permitir (só o DevicePolicyManager, filtrado) ou Poder total (aviso no título do
 * PIN: o app passa a rodar como o launcher e ler os dados dele). Os dois pedem o PIN do painel (PinNaTela).
 * A Dhizuku-API 2.7 desiste em 15 s: se o PIN demorar mais, a autorização fica gravada e vale na próxima vez que o app pedir.
 */
class PedidoDhizukuActivity : Activity() {
    private var respondido = false
    /** A autorização está sendo gravada em Fundo: a resposta vem de lá. */
    private var autorizando = false
    private var ouvinte: IDhizukuRequestPermissionListener? = null


    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        val extras = intent.extras
        val uid = extras?.getInt(DhizukuVariables.PARAM_CLIENT_UID, -1) ?: -1
        val b: IBinder? = extras?.getBinder(DhizukuVariables.PARAM_CLIENT_REQUEST_PERMISSION_BINDER)
        ouvinte = b?.let { IDhizukuRequestPermissionListener.Stub.asInterface(it) }
        val pacotes = if (uid >= 0) packageManager.getPackagesForUid(uid) else null
        val pacote = pacotes?.singleOrNull()
        // uid de sistema (shell 2000 etc.) nunca: autorizar "com.android.shell" daria o dono a todo processo do adb e do
        // shell emprestado (Shizuku). Só apps de verdade (uid >= FIRST_APPLICATION_UID).
        if (uid < android.os.Process.FIRST_APPLICATION_UID) return responder(false)
        if (pacote == null || pacote == packageName || DonoEmprestado.parado(this) != RegrasDono.Parado.NAO) return responder(false)
        if (DonoEmprestado.porUid(this, uid) != null) return responder(true)   // já autorizado: sem tela
        val ai = try { packageManager.getApplicationInfo(pacote, 0) } catch (_: Exception) { return responder(false) }
        // Só o OK de um controle de verdade confirma (lending-F1, 02/12/2026): um app com o shell emprestado injeta teclas.
        fun permitir(total: Boolean) = PinNaTela.pedir(this,
            getString(if (total) R.string.emd_pin_total else R.string.emp_pin_titulo), soControle = true) {
            if (respondido || autorizando) return@pedir
            // Gravar a autorização (prefs com commit, que tem de estar no disco antes da resposta) e o log: em Fundo
            // (03/12/2026, era na thread da tela). Enquanto grava, voltar ou fechar não responde "negado" por cima.
            autorizando = true
            val app = applicationContext
            Fundo.rodar("dono-autorizar") {
                val ok = runCatching { DonoEmprestado.autorizar(app, pacote, uid, total) }.isSuccess
                runOnUiThread { autorizando = false; responder(ok) }
            }
        }
        LendRequestCard.mostrar(this, ai, getString(R.string.emd_pedido_titulo, ai.loadLabel(packageManager).toString()),
            getString(R.string.emd_pedido_texto),
            listOf(getString(R.string.emp_negar) to { if (!autorizando) responder(false) }, getString(R.string.emp_permitir) to { permitir(false) },
                getString(R.string.emd_total) to { permitir(true) }),
            largura = 700, folgaBotao = 24, entreBotoes = 12)
    }

    private fun responder(permitido: Boolean) {
        if (!respondido) {
            respondido = true
            try {
                ouvinte?.onRequestPermission(if (permitido) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED)
            } catch (_: Throwable) {} // enfeite do pedido (ícone/rótulo); a decisão com PIN não depende dele
        }
        if (!isFinishing) finish()
    }

    @Deprecated("API antiga, mas é a que existe em Activity (sem AndroidX)")
    override fun onBackPressed() { if (!autorizando) responder(false) }

    // Mesma regra do PedidoShizukuActivity: o protetor de tela chama onStop sem ninguém escolher; só negar ao destruir.
    override fun onDestroy() {
        super.onDestroy()
        if (!respondido && !autorizando && isFinishing) responder(false)
    }
}
