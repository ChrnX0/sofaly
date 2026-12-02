package br.paulo.tvlauncher

import android.service.notification.NotificationListenerService

/**
 * O "ouvinte de notificações" do launcher. Dois usos:
 * - deixar o launcher ver as sessões de mídia (MediaSessionManager.getActiveSessions exige um ouvinte ligado);
 * - mostrar as notificações no protetor de tela ([NotificacoesTv], 10/11/2026). Ficam só na memória do processo, nunca
 *   em disco nem fora da TV.
 * Ligar: chave [Extras.Chave.TOCANDO_AGORA] ou o protetor Galeria, que rodam `cmd notification allow_listener` pelo
 * shell próprio.
 */
class OuvinteNotificacoes : NotificationListenerService() {
    override fun onListenerConnected() {
        conectado = true; instancia = this
        try { activeNotifications?.forEach { adiarAvisoDepuracao(it) } } catch (_: Exception) {}
        releia()
    }
    override fun onListenerDisconnected() { conectado = false; instancia = null; NotificacoesTv.trocar(emptyList()) }
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn != null) adiarAvisoDepuracao(sbn)
        releia()
    }
    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) = releia()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = releia()

    private fun releia() {
        val lista = try { activeNotifications?.toList().orEmpty() } catch (e: Exception) { emptyList() }
        val ranking = try { currentRanking } catch (e: Exception) { null }
        NotificacoesTv.trocar(lista.mapNotNull { NotificacoesTv.converter(this, it, ranking) })
    }

    /**
     * "Depuração por Wi-Fi conectada" (11/11/2026, dono: tirar do painel). É do próprio Android (pacote "android", canal
     * DEVELOPER_IMPORTANT) e nenhuma configuração a desliga (AdbDebuggingManager.showAdbConnectedNotification não
     * consulta chave nenhuma). A depuração é o nosso shell próprio, que fica sempre ligado, então o aviso é ruído fixo.
     * Adiar (snooze) a tira da tela sem desligar nada; quando o prazo acaba ela volta, passa por aqui e é adiada de novo.
     * Medido na Sala: `cmd notification snooze` tirou o aviso do painel do Google.
     */
    private fun adiarAvisoDepuracao(sbn: android.service.notification.StatusBarNotification) {
        if (sbn.packageName != "android" || sbn.notification?.channelId != "DEVELOPER_IMPORTANT" || !sbn.isOngoing) return
        try { snoozeNotification(sbn.key, ADIAR_MS) } catch (_: Exception) {}
    }

    companion object {
        /** O Android ligou o ouvinte. Mora no :core (TvNotifications.connected), onde os módulos também leem. */
        var conectado: Boolean
            get() = TvNotifications.connected
            set(v) { TvNotifications.connected = v }
        /** O ouvinte ligado agora (o painel rápido abre e dispensa notificações por ele), ou null. */
        @Volatile var instancia: OuvinteNotificacoes? = null
        private const val ADIAR_MS = 24 * 60 * 60 * 1000L

        /**
         * Abre a notificação [chave] como o painel do Google faz: dispara a ação dela (contentIntent) e, se ela pede
         * para sumir ao ser tocada (FLAG_AUTO_CANCEL), apaga. Devolve false se não deu (ouvinte desligado, já sumiu).
         * Android 14: quem dispara precisa ceder a própria licença de abrir tela (o painel está na frente), senão o
         * sistema barra a tela do app que criou a notificação, que está em segundo plano.
         */
        fun abrir(chave: String): Boolean {
            val o = instancia ?: return false
            val sbn = try { o.activeNotifications?.firstOrNull { it.key == chave } } catch (_: Exception) { null } ?: return false
            val n = sbn.notification ?: return false
            val acao = n.contentIntent ?: return false
            return try {
                val opcoes = if (android.os.Build.VERSION.SDK_INT >= 34) android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle() else null
                acao.send(o, 0, null, null, null, null, opcoes)
                if ((n.flags and android.app.Notification.FLAG_AUTO_CANCEL) != 0) o.cancelNotification(chave)
                true
            } catch (_: Exception) { false }
        }

        /** Dispensa a notificação [chave] (como deslizar no celular). As fixas o Android não deixa: nem aparecem no painel. */
        fun dispensar(chave: String): Boolean {
            val o = instancia ?: return false
            return try { o.cancelNotification(chave); true } catch (_: Exception) { false }
        }
    }
}
