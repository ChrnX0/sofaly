package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.GravacaoCanal
import br.paulo.tvlauncher.player.GravacaoDestino
import br.paulo.tvlauncher.player.GravacaoInicio
import br.paulo.tvlauncher.player.GravacaoRegras
import br.paulo.tvlauncher.player.Gravador
import br.paulo.tvlauncher.player.RecordingCloudCopy
import br.paulo.tvlauncher.player.Gravacoes

/** O alarme de uma gravação agendada. Roda no ":player" (manifest). */
class GravacaoReceiver : BroadcastReceiver() {
    override fun onReceive(raw: Context, intent: Intent) {
        val ctx = CrossProcessPrefs.wrap(raw)   // :player: ajustes pelo dono (CrossProcessPrefs.kt)
        if (intent.action != Gravacoes.ACAO_HORA) return
        // armar lê e grava a lista no disco: fora da thread principal do :player (a do player), segurando o broadcast
        // até acabar (o alarme exato ainda deixa começar o serviço em primeiro plano dentro dele).
        val pendente = goAsync()
        Fundo.rodar("gravacoes-armar") {
            try {
                Gravacoes.armar(ctx)
                // Outro canal gravando nesta hora: antes a agendada sumia sem dizer nada. Se der tempo, começa quando ele acabar.
                Gravacoes.seguradaPorOutra(ctx)?.let { (a, g) ->
                    Avisos.enviar(ctx, Avisos.Tipo.GRAVACAO, ctx.getString(R.string.grv_nao_gravou, a.programa.ifEmpty { a.canalNome }),
                        ctx.getString(R.string.grv_conflito, g.canalNome, TimeText.clock(g.fim)))
                }
            } finally { pendente.finish() }
        }
    }
}

class GravacaoServico : Service() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt). */
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))
    companion object {
        // AGORA, AGENDADA e COPIAR moram no Gravacoes (quem pede); PARAR só este serviço usa.
        const val ACAO_PARAR = "br.paulo.tvlauncher.gravacao.PARAR"
        private const val TAG = "TvLauncher.Gravacao"
        private const val CANAL_NOTIF = "gravacao"
        private const val ID_NOTIF = 4701
    }

    @Volatile private var trava: PowerManager.WakeLock? = null
    @Volatile private var wifi: WifiManager.WifiLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        // O Android exige a notificação logo no começo (5 s), antes de qualquer outra coisa.
        mostrarNotificacao(getString(R.string.grv_preparando))
        when (i?.action) {
            ACAO_PARAR -> { Gravacoes.parar(this); if (Gravacoes.atual == null) encerrar() }
            Gravacoes.ACAO_AGORA -> comecar(i.getStringExtra("canal").orEmpty(), i.getStringExtra("nome").orEmpty(),
                i.getStringExtra("programa").orEmpty(), i.getLongExtra("fim", 0L), null, i.getStringExtra("destino").orEmpty())
            Gravacoes.ACAO_AGENDADA -> {
                // A lista mora no disco: lida no fundo; o começo volta à thread principal (comecando é só dela).
                val id = i.getStringExtra("id")
                val app = applicationContext
                val principal = Handler(Looper.getMainLooper())
                Fundo.rodar("gravacao-agendada") {
                    val a = runCatching { Gravacoes.agendadas(app).firstOrNull { it.id == id } }.getOrNull()
                    principal.post {
                        if (a == null) { if (!Gravacoes.ocupado()) encerrar() } else comecar(a.canal, a.canalNome, a.programa, a.terminaEm, a.id, a.destino)
                        Gravacoes.atual?.let { atualizarNotificacao(it) }
                    }
                }
            }
            Gravacoes.ACAO_COPIAR -> copiarParaNuvem()
            else -> if (!Gravacoes.ocupado()) encerrar()
        }
        // Um pedido que não começou nada (outro canal, já começando) deixava "Preparando" por cima da gravação em curso.
        Gravacoes.atual?.let { atualizarNotificacao(it) }
        return START_NOT_STICKY
    }

    /**
     * Android 15+: dataSync tem 6 h por dia; esgotado, o sistema chama isto e derruba o processo (:player, junto com o
     * player) se o serviço não sair do primeiro plano em segundos. Para a gravação e sai.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "tempo de primeiro plano esgotado (Android): parando a gravação")
        Gravacoes.parar(this)
        runCatching { trava?.release() }; runCatching { wifi?.release() }
        trava = null; wifi = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    /** O canal da gravação que está começando (vale enquanto Gravacoes.iniciando; só a thread da tela mexe). */
    private var comecando: String? = null

    private fun comecar(canalId: String, nome: String, programa: String, fim: Long, agendadaId: String?, destinoId: String) {
        val pedido = Gravacoes.tirarPedido(canalId)   // o canal que o player pediu (a variante que toca), se veio dele
        val ja = Gravacoes.atual
        if (ja != null) {
            // Já grava: o mesmo canal só estica o fim; outro canal fica de fora (1 conexão).
            if (ja.canalId == canalId) { agendadaId?.let { ja.agendadas += it }; ja.fim = maxOf(ja.fim, fim); Gravacoes.escreverEstado(this, ja); atualizarNotificacao(ja); Gravacoes.avisarOuvintes() }
            else {
                Log.w(TAG, "já gravando ${ja.canalNome}: ignorei $nome")
                // A tela que pediu volta ao canal direto já e diz por quê. Antes ela esperava os 20 s parada, e a rede
                // de segurança (que exige nenhuma gravação em curso) nem a soltava.
                Gravacoes.avisarQueNaoComecou(canalId, getString(R.string.grv_ocupado, ja.canalNome))
            }
            return
        }
        if (fim <= System.currentTimeMillis()) {
            Gravacoes.avisarQueNaoComecou(canalId, getString(R.string.grv_nao_comecou))
            encerrar(); return
        }
        if (!Gravacoes.iniciando.compareAndSet(false, true)) {
            Log.w(TAG, "outra gravação está começando: ignorei $nome")
            // O mesmo canal já começando (pedido repetido) não é falha: avisar faria a tela voltar ao canal direto e
            // abrir uma segunda conexão com a lista enquanto o gravador abre a dele.
            if (comecando != canalId) Gravacoes.avisarQueNaoComecou(canalId, getString(R.string.grv_nao_comecou))
            return
        }
        comecando = canalId
        val app = applicationContext
        // Lidos aqui, antes da parte arriscada: a limpeza de uma falha (abaixo) não pode depender de alocar memória.
        val motivoFalha = getString(R.string.grv_nao_comecou)
        val principal = Handler(Looper.getMainLooper())
        Fundo.rodar("gravacao") {
            // Caça 02/12/2026: antes era `catch (e: Exception)`. Um Error (falta de memória, por exemplo) passaria reto
            // por aqui e pelo Fundo e fecharia o ":player" inteiro, com o player junto. Ver GravacaoInicio.
            GravacaoInicio.protegido(inicio@{
                // O canal pela memória (o player já tem): reler o cache inteiro neste processo pesa no heap curto do
                // :player (ver GravacaoInicio).
                val canal = Gravacoes.canalParaGravar(app, canalId, pedido)
                val destino = runCatching { GravacaoDestino.abrir(app, destinoId) }.getOrNull()
                if (canal == null || destino == null) {
                    val motivo = getString(if (canal == null) R.string.grv_sem_canal else R.string.grv_sem_destino)
                    Log.w(TAG, "não gravei $nome: $motivo")
                    Avisos.enviar(app, Avisos.Tipo.GRAVACAO, getString(R.string.grv_nao_gravou, nome), motivo)
                    agendadaId?.let { Gravacoes.concluir(app, it) }
                    runCatching { destino?.close() }
                    Gravacoes.iniciando.set(false)   // antes do encerrar(), que não fecha nada enquanto há gravação começando
                    Gravacoes.avisarQueNaoComecou(canalId, motivo)
                    Handler(Looper.getMainLooper()).post { encerrar() }
                    return@inicio
                }
                gravar(canal, nome, programa, fim, agendadaId, destino)
            }) { e ->
                // Primeiro o que não aloca nada novo: soltar o "começando" (o encerrar() não fecha nada enquanto há
                // gravação começando) e pedir o encerrar(), sem o qual a notificação "Preparando" ficava para sempre.
                // Se a falha veio depois do começo, o gravar() já soltou a sessão (Gravacoes.atual) antes de chegar aqui.
                Gravacoes.iniciando.set(false)
                principal.post { encerrar() }
                // A tela que pediu e ainda espera o começo volta ao canal direto e diz por quê (antes esperava 20 s parada).
                // Se já tinha começado, ela não espera mais nada e ignora.
                Gravacoes.avisarQueNaoComecou(canalId, motivoFalha)
                Log.w(TAG, "gravação de $nome falhou: ${e.javaClass.simpleName}")
            }
            Gravacoes.iniciando.set(false)
        }
    }

    private fun gravar(c: Canal, nome: String, programa: String, fim: Long, agendadaId: String?, destino: GravacaoDestino.Destino) {
        val app = applicationContext
        val inicio = System.currentTimeMillis()
        val s = Gravacoes.Sessao(c.id, nome.ifEmpty { c.nome }, programa, inicio, fim, agendadaId, destino.nome)
        val nomes = ArrayList<String>()   // as partes gravadas (para a cópia na nuvem)
        Gravacoes.atual = s
        Gravacoes.iniciando.set(false)   // daqui em diante quem barra uma segunda gravação é o [atual]
        var vigia: Thread? = null
        // O try começa logo depois de "atual = s" (revisão 02/12/2026): uma falha na trava, na notificação, no Gravador ou
        // no vigia, antes do rodar(), deixava "atual" preso para sempre: ocupado() = true, a tela lendo gravando:// de um
        // cano que ninguém escreve, "Parar gravação" sem efeito e o serviço sem nunca encerrar.
        val r = try {
            Gravacoes.escreverEstado(app, s)
            Gravacoes.avisarOuvintes()
            travar()
            atualizarNotificacao(s)
            Log.i(TAG, "começou: ${s.canalNome} até ${TimeText.clock(fim)} em ${destino.nome}")
            val g = Gravador(
                abrirCanal = { GravacaoCanal.abrir(c.url, c.agenteUsuario).also { s.canal = it } },
                abrirPedaco = { parte ->
                    val n = GravacaoRegras.nomeArquivo(inicio, s.canalNome, programa.ifEmpty { null }, parte)
                    nomes += n
                    destino.abrir(n)
                },
                livre = { destino.livre() },
                relogio = { System.currentTimeMillis() },
                fimMs = Long.MAX_VALUE,   // o fim pode esticar: o laço abaixo confere s.fim
                parar = s.parar,
                aoGravar = { b, n -> s.cano.escrever(b, n); s.bytes += n },
            )
            // O Gravador lê fimMs uma vez; o fim desta sessão pode esticar ("gravar 1 h a mais"): um vigia para no horário.
            vigia = Thread {
                while (!s.parar.get()) {
                    if (System.currentTimeMillis() >= s.fim) { s.parar.set(true); runCatching { s.canal?.close() }; break }
                    try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
                }
            }.apply { isDaemon = true; start() }
            g.rodar()
        } catch (e: Throwable) {
            // Sem isto, "atual" ficava preso: ocupado() = true, o serviço nunca encerrava (trava e Wi-Fi presos) e
            // nenhuma gravação nova começava neste processo. Cada passo isolado: sem memória, um não impede o outro.
            Gravacoes.atual = null
            runCatching { Gravacoes.escreverEstado(app, null) }
            runCatching { Gravacoes.avisarOuvintes() }
            throw e
        } finally {
            vigia?.interrupt()
            runCatching { s.cano.fechar() }   // quem lê gravando:// vê o fim, em vez de esperar um cano que ninguém escreve
            runCatching { destino.close() }
        }
        val porHorario = System.currentTimeMillis() >= s.fim - 2000
        Log.i(TAG, "terminou: ${r.motivo} ${r.bytes} bytes ${r.partes} partes ${r.ms / 1000}s ${r.erro ?: ""}")
        Gravacoes.atual = null
        Gravacoes.escreverEstado(app, null)
        Gravacoes.avisarOuvintes()
        s.agendadas.forEach { Gravacoes.concluir(app, it) }
        // Uma agendada de outro canal cuja hora chegou durante esta gravação ainda pega o resto do programa.
        Gravacoes.armar(app)
        val texto = when {
            r.motivo == Gravador.Motivo.SEM_ESPACO -> getString(R.string.grv_parou_espaco, destino.nome)
            r.motivo == Gravador.Motivo.CONEXAO -> getString(R.string.grv_parou_conexao)
            r.motivo == Gravador.Motivo.DESTINO -> getString(R.string.grv_parou_destino, destino.nome)
            else -> null
        }
        if (texto != null) Avisos.enviar(app, Avisos.Tipo.GRAVACAO, getString(R.string.grv_parou, s.canalNome), texto)
        else if (porHorario) Avisos.enviar(app, Avisos.Tipo.GRAVACAO, getString(R.string.grv_terminou, s.canalNome), programa.ifEmpty { s.canalNome })
        if (r.bytes > 0) runCatching { RecordingCloudCopy.enfileirar(app, destino.id, nomes) }
        copiarAgora()   // já nesta thread de fundo: a gravação acabou
        Handler(Looper.getMainLooper()).post { encerrar() }
    }

    /** Gravacoes.ACAO_COPIAR (fila que ficou de antes): numa thread de fundo, e o serviço encerra no fim. */
    private fun copiarParaNuvem() {
        if (Gravacoes.copiando.get()) return
        Fundo.rodar("gravacao-nuvem") { copiarAgora(); Handler(Looper.getMainLooper()).post { encerrar() } }
    }

    /** Copia a fila para a nuvem (bloqueia). Uma gravação nova que comece tem prioridade: a cópia para entre as partes. */
    private fun copiarAgora() {
        if (!Gravacoes.copiando.compareAndSet(false, true)) return
        try {
            if (runCatching { RecordingCloudCopy.fila(this) }.getOrDefault(emptyList()).isEmpty()) return
            travar()
            RecordingCloudCopy.processar(this, parar = { Gravacoes.atual != null || Gravacoes.iniciando.get() }) { nuvem ->
                Handler(Looper.getMainLooper()).post { if (Gravacoes.atual == null) mostrarNotificacao(getString(R.string.grv_copiando, nuvem)) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cópia para a nuvem parou: ${e.javaClass.simpleName}")
        } finally { Gravacoes.copiando.set(false) }
    }

    private fun travar() {
        if (trava != null) return   // já presa (a cópia para a nuvem logo depois da gravação usa a mesma)
        runCatching {
            trava = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "onetv:gravacao")
                ?.apply { setReferenceCounted(false); acquire(13 * 60 * 60_000L) }
        }
        runCatching {
            @Suppress("DEPRECATION")
            wifi = applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "onetv:gravacao")?.apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun encerrar() {
        if (Gravacoes.ocupado() || Gravacoes.copiando.get()) return
        runCatching { trava?.release() }; runCatching { wifi?.release() }
        trava = null; wifi = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        // O sistema matou o serviço: a gravação para (o que foi escrito fica) e o alarme segue para as próximas.
        Gravacoes.parar(this)
        runCatching { trava?.release() }; runCatching { wifi?.release() }
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notificação

    private fun atualizarNotificacao(s: Gravacoes.Sessao) =
        mostrarNotificacao(getString(R.string.grv_notif, s.canalNome, TimeText.clock(s.fim)))

    private fun mostrarNotificacao(texto: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm?.getNotificationChannel(CANAL_NOTIF) == null)
            nm?.createNotificationChannel(NotificationChannel(CANAL_NOTIF, getString(R.string.grv_canal_notif), NotificationManager.IMPORTANCE_LOW))
        val parar = PendingIntent.getService(this, 1, Intent(this, GravacaoServico::class.java).setAction(ACAO_PARAR),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CANAL_NOTIF) else @Suppress("DEPRECATION") Notification.Builder(this)
        val n = b.setSmallIcon(R.drawable.ic_gravando).setContentTitle(getString(R.string.grv_titulo)).setContentText(texto)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.grv_parar), parar).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID_NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID_NOTIF, n)
    }
}
