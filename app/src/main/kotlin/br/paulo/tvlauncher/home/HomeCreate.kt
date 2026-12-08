package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.DesfazerRegras
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.MainActivity.Companion.splashBootDecidido
import br.paulo.tvlauncher.TesteHome
import br.paulo.tvlauncher.idiomaAtual
import br.paulo.tvlauncher.image.ImageLedger
import br.paulo.tvlauncher.montarTela
import br.paulo.tvlauncher.observer.DesempenhoTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.WallpaperPlugins
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.settings.VigiaDesfazer

/**
 * A HOME sendo criada: [montarHome] é o onCreate depois do desvio para o modo seguro (desfazer, régua das imagens, tema e
 * aparência, tela, logo do boot, ouvintes da janela, medição, teste da HOME e serviços). Saiu de MainActivity.kt em
 * 08/12/2026 sem mudar nada (só `aplicarTeste` passou de private a internal, para ser chamada daqui).
 */
internal fun MainActivity.montarHome() {
    // Elevação 2.11: só a organização (ordem, pilhas, ocultos); o resto que a HOME grava é estado da tela.
    VigiaDesfazer.ligar(this, getString(R.string.desf_rot_organizar), setOf(DesfazerRegras.Categoria.ORGANIZACAO))
    DesempenhoTv.criou()   // guarda de desempenho (12/11/2026): o 1º quadro depois disto dá o tempo de abertura
    mapasNaRegua()
    tema = Tema.atual(this)
    aparencia.assinaturaFundo = FundoMeuDados.assinatura(this) + "|" + WallpaperPlugins.escolhidoId(this)
    aparencia.idiomaMontado = idiomaAtual()
    aparencia.assinaturaLayout = assinaturaDoLayout()
    br.paulo.tvlauncher.settings.Extras.ouvir(this, tarefasPrevia.ouvinteAjuste)   // prévia ao vivo do Ajuste fino (FineTuneActivity)
    br.paulo.tvlauncher.observer.StartupTrace.marcar("home_antes_da_tela")
    setContentView(montarTela())
    br.paulo.tvlauncher.observer.StartupTrace.marcar("home_tela_montada")
    // Logo Sofaly ao ligar (18/11/2026): no boot, uma vez por processo, por cima da HOME já montada (SplashRules).
    if (!splashBootDecidido) {
        splashBootDecidido = true
        if (SplashRules.onBoot(SplashOverlay.enabled(this), android.os.SystemClock.elapsedRealtime())) SplashOverlay.show(this)
    }
    ouvintesJanela.focus { _, novo ->
        if (novo != null && novo !== bolinhaPerfil) voltarAoPerfil = false
    }
    // Medição da HOME (EXTRAS home_pecas, 03/12/2026): desliga peças do desenho ou liga reduções para medir uma por vez
    // na Sala. Antes de cada quadro, porque o foco troca a sombra dos cards sem novo layout. Com as listas vazias (o
    // normal) o aplicar volta na hora, sem percorrer nada.
    ouvintesJanela.preDraw { br.paulo.tvlauncher.home.HomeDrawDebug.aplicar(window.decorView); true }
    val eu = java.lang.ref.WeakReference(this)   // fraca: a HOME recriada põe a dela, a velha não fica presa aqui
    br.paulo.tvlauncher.home.HomeDrawDebug.aoMudar = { eu.get()?.let { a -> a.runOnUiThread { a.recriar("home_pecas") } } }
    TesteHome.aplicar = aplicarTesteHome
    aplicarTeste()
    // Foco no topo (hora, pílulas, perfil): a capa fica com o último card em foco, para o meio da tela
    // não ficar vazio (visto na Sala, 06/11); a legenda apaga (ver posicionarDestaque). Só o card "Ocultos" os apaga (ver mostrarCapa).
    window.setBackgroundDrawable(null)   // a janela não pinta o fundo padrão do tema por baixo de tudo (ver montarTela)
    servicosAoAbrir()   // acessibilidade, dono, painel, relay, vigias, shell e assistentes (HomeStartupWork)
    br.paulo.tvlauncher.observer.StartupTrace.marcar("home_onCreate_fim")
}

// Régua (`EXTRAS --es o leveza`, imagens.caches; refatoração G etapa 5, 02/12/2026): quanto cada mapa de imagens da HOME
// segura. O livro guarda esta tela numa referência fraca e as medidas não a capturam (usam o parâmetro): não prende a tela.
private fun MainActivity.mapasNaRegua() {
    ImageLedger.registerCache("MainActivity.capas", this) { a -> ImageLedger.sizeOf(a.capasDaHome.porPacote.values) }
    ImageLedger.registerCache("MainActivity.iconeCruzApp", this) { a -> ImageLedger.sizeOf(a.iconesDaCruz.bitmapApp.values) }
    ImageLedger.registerCache("MainActivity.bannersTodos", this) { a -> ImageLedger.sizeOf(a.bannersTodos.values) }
    ImageLedger.registerCache("MainActivity.arteAtalho", this) { a -> ImageLedger.sizeOf(a.capasDaHome.arteAtalho.values) }
    ImageLedger.registerCache("MainActivity.imagensPlugin", this) { a -> ImageLedger.sizeOf(a.deFora.imagensPlugin.values) }
}
