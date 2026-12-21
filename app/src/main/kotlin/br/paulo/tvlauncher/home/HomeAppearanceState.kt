package br.paulo.tvlauncher.home

import android.widget.ImageView

/**
 * Com o que a HOME foi montada (fundo, idioma, layout) e a prévia ao vivo atrás do painel: o que diz se a tela
 * precisa ser refeita.
 * Refatoração G (04/12/2026): estes campos estavam soltos na MainActivity só para um arquivo alcançar; agora ficam
 * juntos aqui e a MainActivity guarda um só ([br.paulo.tvlauncher.MainActivity.aparencia]). Mesmos tipos e valores
 * iniciais.
 */
internal class HomeAppearanceState {
    var assinaturaFundo = ""   // "Meu fundo": arquivo|brilho|contraste quando a tela foi montada
    var idiomaMontado = ""     // idioma em que a tela foi montada (locale está em configChanges: não recria sozinha)
    var assinaturaLayout = ""  // ajustes da cruz, alto contraste e letra quando a tela foi montada (assinaturaDoLayout)
    var previaLigada = false
    /**
     * HOME congelada atrás do painel (medido na Sala, 25/11/2026: parada, a HOME desenha ~31 quadros/s com as animações;
     * com o vidro borrado por cima, o sistema refaz o borrão a cada quadro e 96% deles atrasavam). Como: uma foto exata da
     * janela (PixelCopy, que pega até o vídeo de fundo numa TextureView) fica por cima e a HOME de verdade fica invisível,
     * então nada se mexe atrás do vidro e o borrão é feito uma vez. A prévia continua: mudar a aparência refaz a HOME, que
     * mostra a mudança e congela de novo. Com SurfaceView (camada à parte, fora da foto) não congela.
     */
    var congelada: ImageView? = null
}
