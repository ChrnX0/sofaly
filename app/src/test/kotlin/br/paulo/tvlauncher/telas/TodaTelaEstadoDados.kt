package br.paulo.tvlauncher.telas

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.view.KeyEvent
import br.paulo.tvlauncher.ConfirmacoesTv
import br.paulo.tvlauncher.CuidarTelaActivity
import br.paulo.tvlauncher.EscolherAppActivity
import br.paulo.tvlauncher.IconPickerActivity
import br.paulo.tvlauncher.LiveTvActivity
import br.paulo.tvlauncher.ModoSeguro
import br.paulo.tvlauncher.ModoSimples
import br.paulo.tvlauncher.OuvirServico
import br.paulo.tvlauncher.SaudeAvisoActivity
import br.paulo.tvlauncher.backup.MudarDeTvRegras
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.listen.PodcastFeed
import br.paulo.tvlauncher.mcp.PedidoPendente
import br.paulo.tvlauncher.network.UnifiCliente
import br.paulo.tvlauncher.player.ContinuarOutraTv
import br.paulo.tvlauncher.player.ElencoTmdb
import br.paulo.tvlauncher.player.InfoExternaCache
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.ServicosContas
import br.paulo.tvlauncher.player.ServicosFilmes
import br.paulo.tvlauncher.player.SessaoJunto
import br.paulo.tvlauncher.settings.Extras
import org.robolectric.Shadows.shadowOf

/**
 * Dados de exemplo para o [TodaTelaEstadoTest] (09/12/2026): as telas que, abertas sem nada, fecham na hora (não têm
 * porquê sem um pedido, um convite ou uma fila). Aqui cada uma ganha o que a TV daria a ela, para passar pelos mesmos
 * três testes (memória, recriação, processo morto). Fixtures copiadas de TelasComDadosTest, JuntoTelaTest,
 * CuidarTelaTest, PodcastPlayerScreenTest e FilaEModoSeguroFluxoTest.
 *
 * Dados só na memória (convite da Sessão junto, "continuar" de outra TV, pergunta na TV, roteador esperando, elenco no
 * cache): no teste eles continuam vivos depois do "processo morto" (mesma JVM). Na TV morrem junto com o processo e a
 * tela fecha ao voltar, como fecha aberta sem dados (sem cair: é o caso "sem dados" que o teste já cobre).
 */
object TodaTelaEstadoDados {

    /** Telas que não dá para testar aqui, com o porquê. */
    val SEM_TESTE = mapOf(
        "AtalhoVozActivity" to "não desenha: faz o comando de voz e fecha (sem estado para guardar)",
        "PedidoShizukuActivity" to "pedido de outro app pelo binder do servidor Shizuku, que não existe no teste; " +
            "se o processo morre, o pedido morre junto e o app cliente pede de novo",
        "PedidoDhizukuActivity" to "pedido de outro app pelo binder da Dhizuku-API e só abre sendo Device Owner com plano; " +
            "se o processo morre, o pedido morre junto e o app cliente pede de novo",
    )

    /**
     * Telas cujo pedido mora só na memória de quem pergunta: quando o processo morre, quem esperava a resposta morre junto e
     * a tela, ao voltar, fecha (sem cair). Aqui fechar depois do "processo morto" é o certo.
     */
    val FECHA_COM_O_PROCESSO = mapOf(
        "PerguntaTvActivity" to "a thread que espera a resposta (ConfirmacoesTv) morre com o processo: a pergunta deixou de existir",
    )

    private val apps = listOf(
        "com.exemplo.videos" to "Vídeos", "com.exemplo.noticias" to "Notícias 24h", "com.exemplo.musica" to "Música",
        "com.exemplo.fotos" to "Fotos da família", "com.exemplo.receitas" to "Receitas", "com.exemplo.icones" to "Ícones Arredondados",
    )

    /** Apps de TV falsos (escolha do botão do controle, pacote de ícones, modo simples, lista da HOME segura). */
    fun instalarApps(ctx: Context) {
        val pm = shadowOf(ctx.packageManager)
        apps.forEachIndexed { i, (pacote, nome) ->
            val ai = ApplicationInfo().apply { packageName = pacote; nonLocalizedLabel = nome; uid = 10_100 + i; flags = ApplicationInfo.FLAG_INSTALLED }
            pm.installPackage(PackageInfo().apply { packageName = pacote; applicationInfo = ai })
            val c = ComponentName(pacote, "$pacote.Principal")
            pm.addActivityIfNotPresent(c)
            pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        }
    }

    /** O que desfazer depois da tela (o que ficaria valendo para as telas seguintes). */
    private val desfazer = ArrayList<() -> Unit>()

    fun limpar() { desfazer.forEach { runCatching { it() } }; desfazer.clear() }

    private fun ep(guid: String, titulo: String) = PodcastFeed.Episodio(guid, titulo, "", 1_763_000_000_000L, 46 * 60,
        "https://exemplo.invalid/$guid.mp3", "audio/mpeg", 0, "", false, 0, 0, emptyList(), "")

    /**
     * Prepara os dados de [nome] (nome simples da Activity) e devolve o Intent que a abre, ou null quando a tela abre
     * sem nada (a maioria). Chamar [limpar] depois da tela.
     */
    fun preparar(ctx: Context, nome: String, cls: Class<*>): Intent? {
        val i = Intent(ctx, cls)
        return when (nome) {
            "ConfirmarIaActivity" -> i.putExtra(PedidoPendente.EXTRA_TARDIO, true)
                .putExtra(PedidoPendente.EXTRA_FRASE, "Abre o YouTube e baixa o volume para 20")
                .putExtra(PedidoPendente.EXTRA_ORIGEM, "claude").putExtra(PedidoPendente.EXTRA_ACOES, "{\"acoes\":[]}")
                .putExtra(PedidoPendente.EXTRA_DESCRICOES, arrayOf("Abrir o app Vídeos", "Volume em 20"))
            "ConfirmarRoteadorActivity" -> {
                val f = UnifiCliente::class.java.getDeclaredField("estadoReconectar").apply { isAccessible = true }
                f.set(null, UnifiCliente.EstadoReconectar.ESPERANDO_TV)
                desfazer += { f.set(null, UnifiCliente.EstadoReconectar.NADA) }
                i
            }
            "ContinuarActivity" -> {
                ContinuarOutraTv.paraTeste(JuntoRegras.Continuar("Férias em família 2025.mkv", "arquivo:Ferias.mkv", 3_723_000,
                    "smb://nas/videos/Ferias.mkv", "onetv-sala"))
                desfazer += { ContinuarOutraTv.paraTeste(null) }
                i
            }
            "CuidarTelaActivity" -> {
                CuidarDeLongeTv.mudar(ctx) {
                    CuidarDeLonge.consentir(CuidarDeLonge.Config(nome = "Ana Beatriz", aparelhos = listOf("abc"),
                        avisos = CuidarDeLonge.Aviso.values().toSet(),
                        lembretes = listOf(CuidarDeLonge.Lembrete(1, 20, 0, CuidarDeLonge.TODO_DIA, "Remédio da pressão"))), 1L)
                }
                i.putExtra(CuidarTelaActivity.EXTRA_MODO, CuidarTelaActivity.MODO_LEMBRETE).putExtra(CuidarTelaActivity.EXTRA_CHAVE, "1@20261115")
                    .putExtra(CuidarTelaActivity.EXTRA_TEXTO, "Remédio da pressão").putExtra(CuidarTelaActivity.EXTRA_MOMENTO, 1L)
            }
            "DocumentPickerActivity" -> i.setAction(Intent.ACTION_OPEN_DOCUMENT_TREE)
            "ElencoActivity" -> {
                @Suppress("UNCHECKED_CAST")
                val pedidos = InfoExternaCache::class.java.getDeclaredField("pedidos").apply { isAccessible = true }
                    .get(InfoExternaCache) as MutableMap<String, Any>
                val pessoas = listOf("Elijah Wood" to "Frodo", "Ian McKellen" to "Gandalf", "Viggo Mortensen" to "Aragorn",
                    "Sean Astin" to "Sam", "Cate Blanchett" to "Galadriel", "Orlando Bloom" to "Legolas")
                    .mapIndexed { n, (pessoa, papel) -> ElencoTmdb.Pessoa(1000 + n, pessoa, papel, "") }
                synchronized(pedidos) {
                    pedidos["elenco:false:120"] = pessoas
                    pessoas.forEach { pedidos["pessoa:${it.id}"] = ElencoTmdb.Creditos(emptySet(), emptySet()) }
                }
                i.putExtra("tmdb", 120).putExtra("serie", false).putExtra("nome", "O Senhor dos Anéis")
            }
            "EscolherAppActivity" -> i.putExtra(EscolherAppActivity.EXTRA_TECLA, KeyEvent.KEYCODE_BUTTON_3)
            "FilaAppsActivity" -> {
                val fila = listOf(MudarDeTvRegras.App("com.netflix.ninja", "Netflix"), MudarDeTvRegras.App("com.globo.play", "Globoplay"),
                    MudarDeTvRegras.App("com.spotify.tv.android", "Spotify"))
                ctx.getSharedPreferences("mudar_tv", Context.MODE_PRIVATE).edit()
                    .putString("fila", MudarDeTvRegras.appsParaJson(fila)).putStringSet("pulados", emptySet()).commit()
                desfazer += { ctx.getSharedPreferences("mudar_tv", Context.MODE_PRIVATE).edit().clear().commit() }
                i
            }
            "HomeSeguraActivity" -> { ModoSeguro.ligarParaTeste(ctx); desfazer += { ModoSeguro.sair(ctx) }; i }
            // Com previsão (a mesma do ClimaTelaTest): sem ela a tela mostra só o erro e o carrossel de 3 telas fica de fora.
            "PrevisaoActivity" -> {
                br.paulo.tvlauncher.PrevisaoActivity.dadosDeTeste = ClimaTelaTest().previsao()
                desfazer += { br.paulo.tvlauncher.PrevisaoActivity.dadosDeTeste = null }; i
            }
            "IconPickerActivity" -> i.putExtra(IconPickerActivity.EXTRA_APP, "com.exemplo.videos")
                .putExtra(IconPickerActivity.EXTRA_PACOTE, "com.exemplo.icones").putExtra(IconPickerActivity.EXTRA_NOME, "Vídeos")
            "LiveTvActivity" -> i.putExtra(LiveTvActivity.EXTRA_CANAL, "tv-aparecida") // canal que embute: SBT abre direto no app do YouTube (10/12/2026)
            "ModoSimplesActivity" -> {
                Extras.definir(ctx, Extras.Chave.MODO_SIMPLES, true)
                ModoSimples.definirEscolhidos(ctx, listOf("com.exemplo.videos", "com.exemplo.noticias", "com.exemplo.musica", "com.exemplo.fotos"))
                desfazer += { Extras.definir(ctx, Extras.Chave.MODO_SIMPLES, false) }
                i
            }
            "PerguntaTvActivity" -> {
                // A pergunta espera a resposta (bloqueia): fica numa thread; a tela lê a pergunta aberta.
                Thread { ConfirmacoesTv.perguntarSempre(ctx, "Instalar app pelo painel", "Instalar \"Receitas\" (12 MB)", "Celular da Ana") }
                    .apply { isDaemon = true; start() }
                repeat(30) { if (ConfirmacoesTv.atual() == null) Thread.sleep(100) }
                desfazer += { ConfirmacoesTv.atualId()?.let { ConfirmacoesTv.responder(it, false) } }
                i
            }
            "PodcastPlayerActivity" -> i.putExtra("ep",
                OuvirServico.EpisodioTocando("https://exemplo.invalid/feed.xml", "Ciência em casa", "", ep("a", "O que é um buraco negro")).paraJson())
            "SaudeAvisoActivity" -> i.putExtra(SaudeAvisoActivity.EXTRA_SHELL, true).putExtra(SaudeAvisoActivity.EXTRA_TUNEL, true)
                .putExtra(SaudeAvisoActivity.EXTRA_MINUTOS, 25)
            "SessaoJuntoActivity" -> {
                SessaoJunto.conviteParaTeste(JuntoRegras.Convite("0123456789abcdef0123456789abcdef", "onetv-quarto-dos-pais",
                    "O Senhor dos Anéis", "tmdb:filme:120", System.currentTimeMillis()))
                desfazer += { SessaoJunto.conviteParaTeste(null) }
                i
            }
            "SincronizarActivity" -> {
                // Sem conta a tela avisa e fecha (depois de ler em fundo): entra com uma conta Trakt de mentira.
                ChaveiroDeTeste.instalar()
                ServicosContas.definir(ctx, ServicosFilmes.Servico.TRAKT, ServicosFilmes.Conta("acesso-de-teste", usuario = "ana"))
                desfazer += { ServicosContas.definir(ctx, ServicosFilmes.Servico.TRAKT, null) }
                i.putExtra("servico", "trakt")
            }
            else -> null
        }
    }
}
