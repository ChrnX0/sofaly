package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.NotificationConsent
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.view.KeyEvent
import br.paulo.tvlauncher.alarm.TocandoAgora
import br.paulo.tvlauncher.listen.OuvirEstado
import br.paulo.tvlauncher.screensaver.Protetor
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import br.paulo.tvlauncher.TvNotifications
import br.paulo.tvlauncher.TvShell

/**
 * Tocando agora (10/11/2026, 2ª leva das ideias; li no Home Deck): título, artista e app do que está tocando (Spotify,
 * YouTube Music, o nosso player...) e controles tocar/pausar/próxima. Painel, tela Extras e adb. Desde a ideia 75
 * (14/11/2026), também uma pílula na barra do topo da HOME ([paraHome]).
 *
 * O NOSSO som (rádio do [OuvirServico], 17/11/2026) vem primeiro e por outro caminho ([OuvirEstado]): aparece na HOME,
 * no protetor e no painel mesmo com a chave do Tocando agora desligada e sem o ouvinte de notificações. A sessão de
 * mídia que o serviço também publica fica de fora da lista das outras (senão a rádio apareceria duas vezes).
 */
object TocandoAgoraTv {
    private fun componente(ctx: Context) = TvNotifications.component(ctx)
    private fun alvo(ctx: Context) = "${ctx.packageName}/${TvNotifications.className()}"

    /** Liga ou desliga o acesso do ouvinte pelo shell próprio. Fora da thread da tela (o shell espera até 40 s). */
    fun ajustar(ctx: Context, ligar: Boolean): String =
        // Na Play o ouvinte só liga depois do aviso com "Concordo" (NotificationConsent); sem ele, nada é ligado.
        if (ligar && !NotificationConsent.given(ctx)) "precisa do aviso (a pessoa ainda não concordou)" else
        // O protetor Galeria (notificações na tela), o "Tocando agora" do descanso e a legenda das telas de lista também
        // usam o ouvinte: desligar a pílula da HOME não o desliga enquanto um deles está ligado.
        if (!ligar && TocandoAgora.ouvinteNecessario(Extras.ligado(ctx, Extras.Chave.TOCANDO_AGORA), Protetor.estilo(ctx) == Protetor.GALERIA,
                br.paulo.tvlauncher.screensaver.SleepingHome.nowPlaying(ctx), br.paulo.tvlauncher.home.Moldura.tocandoLigado(ctx)))
            "ok (o protetor de tela continua usando)"
        else TvShell.run(ctx, "cmd notification ${if (ligar) "allow_listener" else "disallow_listener"} ${alvo(ctx)}")
            ?.trim()?.ifEmpty { "ok" } ?: "sem shell (o adb próprio está desligado?)"

    private fun controladores(ctx: Context): List<MediaController> = try {
        ctx.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(componente(ctx)).orEmpty()
            .filter { it.packageName != ctx.packageName }   // a nossa sessão: ver [nosso]
    } catch (e: SecurityException) { emptyList() }

    /** A sessão de mídia ativa do app [pacote] (menu do card: tocar/pausar, próxima, anterior), ou null. */
    fun controlador(ctx: Context, pacote: String): MediaController? = controladores(ctx).firstOrNull { it.packageName == pacote }

    /** O nosso som (rádio), ou null. Leve: um arquivo pequeno e a lista de processos do app. */
    private fun nosso(ctx: Context): OuvirEstado.Estado? = runCatching { OuvirEstado.ler(ctx) }.getOrNull()
    private fun rotuloNosso(ctx: Context, e: OuvirEstado.Estado) = ctx.getString(when (e.tipo) {
        "podcast" -> R.string.pod_titulo
        "ruido" -> R.string.sn_shelf   // ruído para dormir (SleepNoise, 01/12/2026)
        else -> R.string.ra_coluna
    })
    private fun jsonNosso(ctx: Context, e: OuvirEstado.Estado): JSONObject = JSONObject().put("app", rotuloNosso(ctx, e))
        .put("pacote", ctx.packageName).put("titulo", e.titulo).put("artista", e.detalhe).put("tocando", e.tocando)
        .put("nosso", true).put("tipo", e.tipo)

    private fun atual(ctx: Context): MediaController? {
        val cs = controladores(ctx)
        val escolhida = TocandoAgora.escolher(cs.map {
            TocandoAgora.Sessao(it.packageName, it.playbackState?.state == PlaybackState.STATE_PLAYING,
                it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(), it.playbackState?.lastPositionUpdateTime ?: 0L)
        }) ?: return null
        return cs.firstOrNull { it.packageName == escolhida.pacote }
    }

    /** De quem é o som agora, com a chave da HOME ligada ou não: o mesmo app que [controlar] e a ilha usam. */
    fun currentPackage(ctx: Context): String? = if (nosso(ctx) != null) ctx.packageName else atual(ctx)?.packageName

    fun json(ctx: Context): JSONObject {
        nosso(ctx)?.let { return jsonNosso(ctx, it).put("ligado", true) }
        if (!Extras.ligado(ctx, Extras.Chave.TOCANDO_AGORA)) return JSONObject().put("ligado", false)
        val c = atual(ctx) ?: return JSONObject().put("ligado", true).put("nada", true).put("acesso", TvNotifications.connected)
        val m = c.metadata
        val rotulo = try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(c.packageName, 0)).toString() }
            catch (e: Exception) { c.packageName }
        val estado = c.playbackState
        val tocando = estado?.state == PlaybackState.STATE_PLAYING
        // Celular (15/12/2026, cartão "Tocando agora"): quanto falta e a capa. Duração 0 ou ausente = não se sabe (live).
        val duracao = m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: -1L
        val posicao = if (estado == null || estado.position == PlaybackState.PLAYBACK_POSITION_UNKNOWN) -1L
            else TocandoAgora.posicaoAgora(estado.position, estado.lastPositionUpdateTime, estado.playbackSpeed, tocando, duracao,
                android.os.SystemClock.elapsedRealtime())
        return JSONObject().put("ligado", true).put("app", rotulo).put("pacote", c.packageName)
            .put("titulo", m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty())
            .put("artista", (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty())
            .put("tocando", tocando)
            .put("posicao_ms", posicao).put("duracao_ms", duracao)
            .put("capa", capaBitmap(m) != null)
    }

    /** A arte da sessão (capa do álbum, pôster do episódio, ícone do conteúdo), na ordem em que os apps costumam pôr. */
    private fun capaBitmap(m: MediaMetadata?) = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    /**
     * A capa do que está tocando em JPEG pequeno ([TocandoAgora.CAPA_LADO] no lado maior), para o cartão do celular.
     * Null = sem capa (nada tocando, chave desligada, a nossa rádio, ou o app não publica arte).
     */
    fun capa(ctx: Context): ByteArray? {
        if (nosso(ctx) != null || !Extras.ligado(ctx, Extras.Chave.TOCANDO_AGORA)) return null
        val b = capaBitmap(atual(ctx)?.metadata) ?: return null
        if (b.isRecycled || b.width <= 0 || b.height <= 0) return null
        val lado = TocandoAgora.CAPA_LADO
        val escala = minOf(1f, lado.toFloat() / maxOf(b.width, b.height))
        val pequena = if (escala >= 1f) b else br.paulo.tvlauncher.image.Images.scaled("listen/TocandoAgoraTv",
            b, maxOf(1, (b.width * escala).toInt()), maxOf(1, (b.height * escala).toInt()), true)
        return java.io.ByteArrayOutputStream().use { out ->
            if (pequena.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)) out.toByteArray() else null
        }
    }

    /** O que está tocando, para o painel rápido (vale mesmo com a chave do Tocando agora desligada): null = nada. */
    fun paraPainel(ctx: Context): JSONObject? {
        nosso(ctx)?.let { return jsonNosso(ctx, it) }
        val c = atual(ctx) ?: return null
        val m = c.metadata
        val titulo = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (titulo.isBlank()) return null
        val rotulo = try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(c.packageName, 0)).toString() }
            catch (e: Exception) { c.packageName }
        return JSONObject().put("app", rotulo).put("pacote", c.packageName).put("titulo", titulo)
            .put("artista", (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty())
            .put("tocando", c.playbackState?.state == PlaybackState.STATE_PLAYING)
    }

    /** Ideia 75: o que a pílula da HOME mostra. [capa] = a arte que o app mandou (null: a HOME usa o ícone do app). */
    class Pilula(val pacote: String, val titulo: String, val subtitulo: String, val tocando: Boolean, val capa: android.graphics.Bitmap?,
                 val nosso: Boolean = false, val tipoNosso: String = "")

    /**
     * Para a pílula "Tocando agora" da HOME. Null = não mostrar: chave desligada, nada tocando, sem título ou pausado há
     * mais de [TocandoAgora.PAUSADA_MAX_MS]. Fora da thread da tela (são chamadas ao sistema).
     */
    fun paraHome(ctx: Context): Pilula? = pilula(ctx, exigeChave = true, comCapa = true)

    /**
     * Para o "Tocando agora" do descanso (a linha do Clássico e a fila da ilha, SleepingIsland) e para a legenda das telas
     * de lista (Moldura): cada um tem a opção dele, que é a chave, então vale sem a chave da pílula da HOME (caça r25:
     * com só a opção do descanso ligada, Spotify e YouTube Music nunca apareciam; caça r29: o mesmo na ilha e na legenda).
     * Sem a capa, que nenhum deles mostra (a capa inteira vinha pelo binder a cada leitura). [exigeChave] = a música de
     * outro app só com a chave da pílula da HOME (a ilha do descanso com a opção dele desligada); a nossa rádio vale sempre.
     */
    fun paraDescanso(ctx: Context, exigeChave: Boolean = false): Pilula? = pilula(ctx, exigeChave = exigeChave, comCapa = false)

    private fun pilula(ctx: Context, exigeChave: Boolean, comCapa: Boolean): Pilula? {
        // A rádio: nome da rádio no título (é o que se reconhece de longe), a música (ou "Rádio") ao lado.
        nosso(ctx)?.let { e ->
            return Pilula(ctx.packageName, TocandoAgora.tituloPilula(e.titulo), TocandoAgora.subtitulo(e.detalhe, rotuloNosso(ctx, e)),
                e.tocando, null, nosso = true, tipoNosso = e.tipo)
        }
        if (exigeChave && !Extras.ligado(ctx, Extras.Chave.TOCANDO_AGORA)) return null
        val c = atual(ctx) ?: return null
        val m = c.metadata
        val titulo = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val estado = c.playbackState
        val tocando = estado?.state == PlaybackState.STATE_PLAYING
        // lastPositionUpdateTime está no relógio desde o boot: para uma sessão pausada, é quando ela pausou.
        val desde = estado?.lastPositionUpdateTime ?: 0L
        val pausadaHa = if (desde > 0) android.os.SystemClock.elapsedRealtime() - desde else -1L
        if (!TocandoAgora.mostrarPilula(titulo, tocando, pausadaHa)) return null
        val rotulo = try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(c.packageName, 0)).toString() }
            catch (e: Exception) { c.packageName }
        val artista = (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
        val capa = if (!comCapa) null else m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        return Pilula(c.packageName, TocandoAgora.tituloPilula(titulo), TocandoAgora.subtitulo(artista, rotulo), tocando, capa)
    }

    /**
     * Avisa [aoMudar] quando o que toca muda (sessão nova, play/pausa, outro título), sem ficar perguntando a cada
     * segundo: cada pergunta traria a capa inteira pelo binder. Só enquanto a HOME está na frente ([ligar]/[desligar]).
     * Sem acesso às sessões (ouvinte desligado), não faz nada. [exigeChave] false: vale sem a chave da pílula da HOME
     * (a linha do descanso, que tem a opção dela e antes perguntava a cada 20 s).
     */
    class Vigia(private val ctx: Context, private val exigeChave: Boolean = true, aoMudar: () -> Unit) {
        /** Solto em [soltar]: um binder nosso que o sistema ainda guarde não segura mais quem pediu o aviso. */
        @Volatile private var aoMudar: (() -> Unit)? = aoMudar
        private val ui = android.os.Handler(android.os.Looper.getMainLooper())
        private var vigiados: List<MediaController> = emptyList()
        private val avisar = Runnable { this.aoMudar?.invoke() }
        private val prazo = Runnable { this.aoMudar?.invoke() }
        private fun pedir() { ui.removeCallbacks(avisar); ui.postDelayed(avisar, 250) }   // junta rajadas de eventos
        private val cb = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                pedir()
                // Pausou: confere de novo quando passar o prazo, para a pílula sumir sozinha.
                ui.removeCallbacks(prazo)
                if (state?.state != PlaybackState.STATE_PLAYING) ui.postDelayed(prazo, TocandoAgora.PAUSADA_MAX_MS + 1000)
            }
            override fun onMetadataChanged(metadata: MediaMetadata?) = pedir()
            override fun onSessionDestroyed() = pedir()
        }
        private val sessoes = MediaSessionManager.OnActiveSessionsChangedListener { l -> trocar(l.orEmpty()); pedir() }
        /** O nosso som avisa por broadcast ([OuvirEstado.ACAO_MUDOU]); vale com ou sem o Tocando agora ligado. */
        private val nossoMudou = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) {
                if (!ativo) return   // fica registrado entre as voltas à HOME (ver [ligar]); parado = não avisa
                pedir()
                // Pausou: confere de novo depois do prazo (a pílula some sozinha, como a dos outros apps).
                ui.removeCallbacks(prazo); ui.postDelayed(prazo, TocandoAgora.PAUSADA_MAX_MS + 1000)
            }
        }
        private var nossoLigado = false
        /** Entre [ligar] e [desligar]: o receiver do nosso som fica registrado, mas só avisa enquanto isto vale. */
        @Volatile private var ativo = false
        /**
         * As chamadas às sessões de mídia (addOnActiveSessionsChangedListener, getActiveSessions, registerCallback de cada
         * uma) iam na thread da tela a cada volta à HOME (atrace da Sala, 09/12/2026). Uma fila por vigia: ligar e
         * desligar chegam ao sistema na ordem em que foram pedidos.
         */
        private val fila = br.paulo.tvlauncher.Fundo.Fila("tocando-vigia")

        @Synchronized private fun trocar(l: List<MediaController>) {
            vigiados.forEach { runCatching { it.unregisterCallback(cb) } }
            vigiados = l
            l.forEach { runCatching { it.registerCallback(cb, ui) } }
        }

        fun ligar() {
            ativo = true
            // Registrado uma vez e solto só em [soltar]: registerReceiver a cada volta à HOME era outra chamada ao sistema
            // na thread da tela (atrace da Sala, 09/12/2026).
            if (!nossoLigado) runCatching {
                val f = android.content.IntentFilter(OuvirEstado.ACAO_MUDOU)
                if (android.os.Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(nossoMudou, f, Context.RECEIVER_NOT_EXPORTED)
                else ctx.registerReceiver(nossoMudou, f)
                nossoLigado = true
            }
            if (exigeChave && !Extras.ligado(ctx, Extras.Chave.TOCANDO_AGORA)) { aoMudar?.invoke(); return }
            fila.rodar {
                if (!ativo) return@rodar   // desligou antes de a fila chegar aqui
                try {
                    val m = ctx.getSystemService(MediaSessionManager::class.java) ?: return@rodar
                    m.addOnActiveSessionsChangedListener(sessoes, componente(ctx), ui)
                    trocar(m.getActiveSessions(componente(ctx)).orEmpty())
                } catch (e: SecurityException) { /* sem acesso às notificações: fica sem "tocando agora", avisar() mostra o estado */ }
                ui.post(avisar)
            }
        }

        fun desligar() {
            ativo = false
            ui.removeCallbacks(avisar); ui.removeCallbacks(prazo)
            fila.rodar {
                runCatching { ctx.getSystemService(MediaSessionManager::class.java)?.removeOnActiveSessionsChangedListener(sessoes) }
                trocar(emptyList())
            }
        }

        /** Para sempre: desliga e esquece o aviso (onDestroy de quem criou: o binder que o sistema guardar segura só um objeto vazio). */
        fun soltar() {
            desligar()
            if (nossoLigado) { runCatching { ctx.unregisterReceiver(nossoMudou) }; nossoLigado = false }
            aoMudar = null
        }
    }

    fun texto(ctx: Context): String = json(ctx).let {
        when {
            !it.optBoolean("ligado") -> ctx.getString(R.string.ta_desligado, ctx.getString(R.string.extras_tocando), ctx.getString(R.string.extras_titulo))
            it.optBoolean("nada") -> ctx.getString(if (it.optBoolean("acesso")) R.string.ta_nada else R.string.ta_sem_acesso)
            else -> "${if (it.optBoolean("tocando")) "▶" else "⏸"} ${it.optText("titulo")} — ${it.optText("artista")} (${it.optText("app")})"
        }
    }

    /**
     * Pausa o que o app [pacote] está tocando (hora de dormir, 24/12/2026), e só ele. No nosso pacote o vídeo para
     * sozinho ao sair da tela; rádio e podcast seguiriam no fundo e pausam aqui; o ruído para dormir fica. Para outro
     * app, pela sessão de mídia dele; sem o ouvinte de notificações não dá para saber de quem é a sessão, então vai a
     * tecla de pausa (como o fone que caiu, HeadphonesGuard), menos com o nosso som tocando: a tecla cairia nele.
     */
    fun pausarApp(ctx: Context, pacote: String) {
        val nosso = nosso(ctx)?.takeIf { it.tocando }
        if (pacote == ctx.packageName) {
            if (nosso != null && nosso.tipo != "ruido") OuvirEstado.comandar(ctx, OuvirEstado.PAUSAR)
            return
        }
        if (TvNotifications.connected) {
            controlador(ctx, pacote)?.takeIf { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.transportControls?.pause()
            return
        }
        val am = ctx.getSystemService(android.media.AudioManager::class.java) ?: return
        if (nosso != null || !am.isMusicActive) return
        val t = android.os.SystemClock.uptimeMillis()
        for (acao in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, acao, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
    }

    /** "alternar" (tocar/pausar), "proxima", "anterior". */
    fun controlar(ctx: Context, acao: String): Boolean {
        // A rádio não tem próxima/anterior: só tocar/pausar. O podcast: próxima = +30 s, anterior = -15 s.
        nosso(ctx)?.let { e -> return when (acao) {
            "alternar" -> OuvirEstado.comandar(ctx, OuvirEstado.ALTERNAR)
            "proxima" -> e.tipo == "podcast" && OuvirEstado.comandar(ctx, OuvirEstado.AVANCAR)
            "anterior" -> e.tipo == "podcast" && OuvirEstado.comandar(ctx, OuvirEstado.VOLTAR)
            else -> false
        } }
        val c = atual(ctx) ?: return false
        val t = c.transportControls
        when (acao) {
            "alternar" -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            "proxima" -> t.skipToNext()
            "anterior" -> t.skipToPrevious()
            else -> return false
        }
        return true
    }
}
