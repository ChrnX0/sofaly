package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.image.SampleSize
import br.paulo.tvlauncher.settings.Tema

/**
 * "Meu fundo" (degrau 1 contra o Projectivy, 15/11/2026): a pessoa põe a própria foto, GIF ou vídeo atrás da HOME, com
 * brilho e contraste. É um terceiro tema ([Tema.MEU]); os outros dois continuam iguais.
 *
 * Só as contas puras (testadas em FundoMeuRegrasTest). A tela é [FundoMeu]; a escolha do arquivo, as Configurações.
 */
object FundoMeuRegras {
    enum class Tipo { IMAGEM, ANIMADA, VIDEO }

    /** Pastas onde procurar (relativas à memória interna), na ordem em que aparecem na lista. */
    val PASTAS = listOf("Fundo", "Pictures", "DCIM", "Movies", "Download")
    const val MAX_ARQUIVOS = 60

    /** Tipo pelo nome do arquivo. Null = não serve de fundo. */
    fun tipo(nome: String): Tipo? = when (nome.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "webp", "heic", "heif" -> Tipo.IMAGEM
        "gif" -> Tipo.ANIMADA
        "mp4", "webm", "mkv", "m4v", "mov" -> Tipo.VIDEO
        else -> null
    }

    /** Degraus do brilho e do contraste (em %), na volta do OK. 0 = como o arquivo é. */
    val DEGRAUS = listOf(0, 20, 40, -40, -20)

    fun proximoDegrau(atual: Int): Int = DEGRAUS[(DEGRAUS.indexOf(atual).coerceAtLeast(0) + 1) % DEGRAUS.size]   // estranho = vale 0

    /**
     * Matriz de cor 4x5 do Android (ColorMatrix) para [brilho] e [contraste] em % (-100..100).
     * Contraste c: escala (1 + c/100) em volta do cinza médio (128). Brilho b: soma b% de 255 depois.
     * Null quando os dois são 0: sem filtro, a GPU não gasta nada.
     */
    fun matriz(brilho: Int, contraste: Int): FloatArray? {
        if (brilho == 0 && contraste == 0) return null
        val k = 1f + contraste.coerceIn(-100, 100) / 100f
        val soma = 128f * (1f - k) + 255f * brilho.coerceIn(-100, 100) / 100f
        return floatArrayOf(
            k, 0f, 0f, 0f, soma,
            0f, k, 0f, 0f, soma,
            0f, 0f, k, 0f, soma,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Teto do fundo na memória: 1920x1080, mesmo numa tela maior (a TV escala; 4K inteiro não cabe numa de 32 bits). */
    const val TETO_LARGURA = 1920
    const val TETO_ALTURA = 1080
    fun alvo(larguraTela: Int): Int = larguraTela.coerceIn(1, TETO_LARGURA)
    fun alvoAlt(alturaTela: Int): Int = alturaTela.coerceIn(1, TETO_ALTURA)

    /**
     * A ordem das mídias do descanso. Antes era tudo embaralhado junto: com 1 vídeo entre 40 fotos, em 15 min (uma troca
     * por minuto) ele aparecia em menos da metade das vezes, e quem mandou o vídeo achava que não funcionava (Sala
     * 02/12/2026). Agora, havendo vídeo, o primeiro item é um vídeo e depois vem um a cada [CADA] itens; o resto são fotos
     * (e GIFs). Cada grupo continua embaralhado. Pura (FundoMeuRegrasTest).
     */
    const val CADA = 3
    fun ordemDoPalco(imagens: List<java.io.File>, videos: List<java.io.File>, aleatorio: java.util.Random = java.util.Random()): List<java.io.File> {
        val fotos = imagens.shuffled(aleatorio).iterator()
        val clipes = videos.shuffled(aleatorio)
        if (clipes.isEmpty()) return fotos.asSequence().toList()
        val saida = ArrayList<java.io.File>(imagens.size + clipes.size)
        var v = 0
        // vídeo, 2 fotos, vídeo, 2 fotos...; acabando as fotos os vídeos que sobram vão no fim, e vice-versa
        while (v < clipes.size || fotos.hasNext()) {
            if (v < clipes.size) saida += clipes[v++]
            repeat(CADA - 1) { if (fotos.hasNext()) saida += fotos.next() }
            if (v >= clipes.size) { while (fotos.hasNext()) saida += fotos.next() }
        }
        return saida
    }

    /**
     * O mesmo arquivo vindo por mais de um caminho (pendrive e cópia interna, o mesmo disco por dois pontos de montagem, ou
     * a mesma foto em "Meu fundo") entra no palco uma vez só: Sala, 02/12/2026, "9 fotos" com 5 arquivos; e 03/12 a
     * "Black texture 02" repetiu com só 2 fotos no meio porque a cópia tinha OUTRO tamanho (reencodada), então nome+tamanho
     * não pegava. Agora vale o nome (sem diferenciar maiúsculas): a primeira fonte da lista ganha. É o mesmo critério do
     * [FotosProtetor.listar]; o custo é que duas fotos DIFERENTES com o mesmo nome em pastas diferentes (IMG_0001.jpg) viram
     * uma. No descanso isso é aceitável; ler o conteúdo de dezenas de fotos a cada vez custaria mais. Mantém a ordem. Pura.
     */
    fun semRepetidas(l: List<java.io.File>): List<java.io.File> =
        l.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.path) }
            .distinctBy { it.name.lowercase() }

    /** Fator de redução (potência de 2) para decodificar uma imagem [w]x[h] perto de [alvoW]x[alvoH] sem estourar memória. */
    fun amostragem(w: Int, h: Int, alvoW: Int, alvoH: Int): Int = SampleSize.of(w, h, alvoW, alvoH, SampleSize.Mode.BOTH_SIDES_HALF)
}
