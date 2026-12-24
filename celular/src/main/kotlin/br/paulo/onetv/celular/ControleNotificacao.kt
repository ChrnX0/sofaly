package br.paulo.onetv.celular

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService

/**
 * Controle fora do app (estudo global 20/11/2026, ideia 16).
 *
 * Por quê: para pausar ou baixar o volume, era preciso desbloquear, abrir o app e achar o botão.
 * Para quê: pausar e mudar o volume da TV direto da notificação, inclusive com o celular bloqueado, ou pelo bloco
 * "Controle da TV" nas Configurações rápidas do Android.
 * Como: depois de abrir o controle uma vez, fica uma notificação discreta (sem som, a pessoa pode deslizar para tirar)
 * com ⏯, Vol − e Vol +; cada botão manda a tecla pela [ApiTv] para a TV do título.
 */
object ControleNotificacao {
    private const val CANAL = "controle"
    const val ID = 1
    const val ACAO = "br.paulo.onetv.celular.TECLA"
    const val EXTRA_TECLA = "tecla"
    /** A TV do título: os botões são dela, mesmo que outra tenha sido usada depois (24/12/2026). */
    const val EXTRA_CHAVE = "chave"

    fun mostrar(ctx: Context, tv: Pareamento.Tv) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CANAL, ctx.getString(R.string.cel_notif_canal), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        // Um desenho por botão (24/12/2026): recolhida, a notificação mostra só o ícone, e os três eram o mesmo controle remoto.
        fun acao(icone: Int, rotulo: Int, tecla: String, req: Int) = Notification.Action.Builder(
            Icon.createWithResource(ctx, icone), ctx.getString(rotulo),
            PendingIntent.getBroadcast(ctx, req, Intent(ctx, TeclaRecebedor::class.java).setAction(ACAO).putExtra(EXTRA_TECLA, tecla)
                .putExtra(EXTRA_CHAVE, Pareamento.chave(tv)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
        val abrir = PendingIntent.getActivity(ctx, 0, Intent(ctx, ControleActivity::class.java)
            .putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_controle)
            .setContentTitle(tv.nome.ifEmpty { tv.ip })
            .setContentText(ctx.getString(R.string.cel_notif_texto))
            .setContentIntent(abrir)
            .setVisibility(Notification.VISIBILITY_PUBLIC)   // tela bloqueada: os botões aparecem (nada secreto nela)
            .setColor(DesignTokens.ORANGE)                  // a cor da marca no ícone (o único laranja: marca)
            .setOnlyAlertOnce(true)
            .addAction(acao(R.drawable.ic_vol_menos, R.string.cel_ctrl_vol_menos, "volume-", 1))
            .addAction(acao(R.drawable.ic_tocar_pausar, R.string.cel_ctrl_play, "play", 2))
            .addAction(acao(R.drawable.ic_vol_mais, R.string.cel_ctrl_vol_mais, "volume+", 3))
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
        runCatching { nm.notify(ID, n) }   // sem a permissão de notificação (Android 13+), simplesmente não aparece
    }
}

/** Os botões da notificação chegam aqui; a tecla vai em segundo plano (goAsync segura o processo até terminar). */
class TeclaRecebedor : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != ControleNotificacao.ACAO) return
        val tecla = i.getStringExtra(ControleNotificacao.EXTRA_TECLA) ?: return
        if (tecla !in setOf("play", "volume+", "volume-", "mudo")) return   // só as teclas que a notificação oferece
        val tv = Tvs.porChave(ctx, i.getStringExtra(ControleNotificacao.EXTRA_CHAVE)) ?: ApiTv.ultima(ctx) ?: return
        val fim = goAsync()
        // Na mesma fila das teclas do controle (caça 03/12/2026): uma Thread por toque deixava "Vol −, ⏯, Vol +" chegar
        // trocado na TV quando os toques vinham seguidos.
        // Tecla que esperou demais na fila (TV fora do ar: cada envio pode levar ~20 s) não vale mais e é jogada fora,
        // para o goAsync nunca passar do prazo do Android (60 s) com vários toques seguidos.
        val pedidaEm = android.os.SystemClock.elapsedRealtime()
        ApiTv.emOrdem {
            try {
                if (android.os.SystemClock.elapsedRealtime() - pedidaEm <= ESPERA_MAX_MS) {
                    // Caça 09/12/2026: sessão caída (401) deixava o botão mudo; agora um aviso diz que é preciso entrar de novo.
                    // O mesmo para a TV que não respondeu e para o certificado trocado (24/12/2026).
                    val aviso = when (ApiTv.tecla(tv, tecla).codigo) {
                        401 -> R.string.cel_ctrl_entrar
                        0, ApiTv.DEMOROU -> R.string.cel_ctrl_sem_tv
                        ApiTv.CERTIFICADO_TROCOU -> R.string.cel_ctrl_cert_novo
                        else -> 0
                    }
                    if (aviso != 0) {
                        val app = ctx.applicationContext
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            android.widget.Toast.makeText(app, app.getString(aviso), android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } finally { fim.finish() }
        }
    }

    companion object {
        /** Quanto uma tecla da notificação pode esperar na fila antes de virar velha (5 s). */
        const val ESPERA_MAX_MS = 5_000L
    }
}

/** O bloco "Controle da TV" nas Configurações rápidas: um toque abre o controle nativo da última TV. */
class ControleBloco : TileService() {
    override fun onStartListening() {
        qsTile?.apply { label = getString(R.string.cel_bloco); state = android.service.quicksettings.Tile.STATE_INACTIVE; updateTile() }
    }

    // O lint não enxerga o "if SDK >= 34": no 14+ já usamos o PendingIntent; o Intent só roda no Android 10 a 13.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        // Sem TV ainda (primeiro uso): a lista de TVs, não um controle que fecha na hora.
        val destino = if (ApiTv.ultima(this) == null) TvsActivity::class.java else ControleActivity::class.java
        val i = Intent(this, destino).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}
