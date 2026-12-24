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
        // Abertura a frio (09/12/2026, A/B da G na Sala, v492683): o Android liga o ouvinte junto com o processo, e ler e
        // converter as notificações levava 40-80 ms na fila principal antes do 1º quadro da HOME. Agora espera o quadro
        // (ou ESPERA_HOME_MS, se a HOME não desenhar: tela apagada); HOME já desenhada = roda na hora, como antes.
        br.paulo.tvlauncher.observer.AfterFirstFrame.run(ESPERA_HOME_MS) {
            if (instancia !== this) return@run
            Gatilhos.ouvirSessoes(this)   // o acesso pode ter chegado agora: as sessões de mídia passam a valer sem reiniciar
            try { activeNotifications?.forEach { adiarAvisoDepuracao(it) } } catch (_: Exception) {} // adiar avisos antigos é conveniência; os novos são tratados um a um
            releiaAgora()
        }
    }
    override fun onListenerDisconnected() { conectado = false; instancia = null; NotificacoesTv.trocar(emptyList()) }
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn != null) adiarAvisoDepuracao(sbn)
        releia()
    }
    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) = releia()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = releia()

    /** Antes do 1º quadro da HOME, as notificações que chegam viram uma só releitura depois dele. */
    private var releituraMarcada = false
    private fun releia() {
        if (releituraMarcada) return
        releituraMarcada = true
        br.paulo.tvlauncher.observer.AfterFirstFrame.run(ESPERA_HOME_MS) { releituraMarcada = false; if (instancia === this) releiaAgora() }
    }

    private fun releiaAgora() {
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
        try { snoozeNotification(sbn.key, ADIAR_MS) } catch (_: Exception) {} // adiar o aviso é conveniência; se o sistema recusar, ele só aparece
    }

    companion object {
        /** O Android ligou o ouvinte. Mora no :core (TvNotifications.connected), onde os módulos também leem. */
        var conectado: Boolean
            get() = TvNotifications.connected
            set(v) { TvNotifications.connected = v }
        /** O ouvinte ligado agora (o painel rápido abre e dispensa notificações por ele), ou null. */
        @Volatile var instancia: OuvinteNotificacoes? = null
        private const val ADIAR_MS = 24 * 60 * 60 * 1000L
        /** Teto da espera pelo 1º quadro da HOME (o mesmo do serviço de teclas, AutorizaShizukuService.ESPERA_HOME_MS). */
        private const val ESPERA_HOME_MS = 8_000L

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
