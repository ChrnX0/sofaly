package br.paulo.tvlauncher.home

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R

/**
 * Ícones da tela inicial em cruz (17/11/2026): objeto ou símbolo SOLTO, sem card nem círculo atrás (pedido do dono).
 * Dois estilos, desenhados em código (vetor, sem PNG: nítido em qualquer tamanho e quase sem memória):
 * - [Estilo.OBJETO] (padrão): o objeto ilustrado (uma TV, um rádio, um controle), quadro de 120 x 100;
 * - [Estilo.SIMBOLO]: o símbolo de traço, na cor do grupo, quadro de 24 x 24.
 * Os desenhos vêm da amostra aprovada (home-grupos/amostra-a-b.html). Cores e traço ficam aqui, num lugar só, para o
 * dono refinar depois.
 */
class IconeCruz(val tipo: Tipo, val estilo: Estilo = Estilo.OBJETO) : Drawable() {

    enum class Tipo { CONTINUAR, ASSISTIR, OUVIR, JOGAR, APLICATIVOS, TV, SERIES, FILMES, REDE, ADDONS, RADIO, PODCASTS, JOGOS, SOFA, TODOS_APPS, PLUGIN, DORMIR, CENTRAL,
        // Ferramentas (21/11/2026, Paulo: o mundo que entra no lugar do Continuar). No FIM do enum (o painel guarda pelo nome).
        FERRAMENTAS, DESPERTADOR, CASA, CLIMA, AJUSTE, CONFIG,
        // Painel rápido (22/11/2026, Paulo: usava a mesma engrenagem das Configurações): dois interruptores.
        PAINEL,
        // Ajuda (23/11/2026): o azulejo da aba Ajuda nas Configurações (círculo com ponto de interrogação).
        AJUDA,
        // Navegador (01/12/2026): o globo da entrada do navegador com player, no mundo Ferramentas. No FIM do enum.
        NAVEGADOR }
    /**
     * [DUOTOM] (17/11/2026, 3º estilo embutido): o traço do Símbolo em branco quente sobre um halo suave na cor do grupo.
     * [LINHA] (18/11/2026, PADRÃO): o dono achou os desenhos "infantis". Traço fino de uma cor só (creme), desenho adulto
     * (TV de tela plana, rolo de filme), e só o item escolhido fica na cor da marca. Entrou no FIM do enum: o número já
     * gravado nas Extras (0, 1, 2) continua apontando para o mesmo estilo. Na tela se chama "Essencial" (21/11/2026).
     * [VINTAGE], [JOIA], [FOTO] e [VINTAGE2] (21/11/2026, escolhidos pelo Paulo na amostra): arte pronta em WebP
     * ([pasta] em assets/icon-sets, ver [IconSetArt]), cada uma com a parte que se mexe. Também no FIM do enum.
     * [AZULEJO] (23/11/2026, PADRÃO; Paulo escolheu o caminho B "Azulejos" das 5 propostas com referências do Mobbin:
     * Tide Guide, Halide, Aave). Porquê: o traço fino sozinho some no fundo e cada tela tinha um jeito. Para quê: a
     * categoria se reconhece pela cor do azulejo, de longe e sem ler; a mesma peça se repete nas Configurações, no
     * painel e no celular. Como: o desenho da Linha, em tinta escura, dentro de um quadrado arredondado na cor dele
     * ([corLinha]), com a mesma animação. No FIM do enum (o número gravado nas Extras não muda de sentido).
     */
    enum class Estilo(val pasta: String? = null) {
        OBJETO, SIMBOLO, DUOTOM, LINHA, VINTAGE("vintage"), JOIA("jewel"), FOTO("photoreal"), VINTAGE2("vintage2"), AZULEJO;
        /** Tem animação própria (a Linha desenhada em código; os de arte pela camada que se mexe). */
        val animado: Boolean get() = this == LINHA || this == AZULEJO || pasta != null
    }

    /** Linha: true = item escolhido com a cruz em foco (o ImageView avisa pelo estado "activated"). */
    private var aceso = false

    // ---- animação própria de cada ícone (Linha; 18/11/2026, dono: "sutil, mas atraente; nada de só brilhar, crescer
    // ou girar, mas algo único de cada um"). Toca [DURACAO_MS] e descansa; parada, o desenho é exatamente o estático.
    /** Em ciclo agora (a HomeCruz liga no item escolhido e, devagar, nas categorias dos lados). */
    private var vivo = false
    /** O ciclo está ligado (testes das reduções da HOME). */
    val animando get() = vivo
    private var descansoMs = DESCANSO_ESCOLHIDO_MS
    private var desdeMs = 0L
    /** Fase da passada de desenho atual: 0..1 tocando, -1 parado (desenho estático). */
    internal var fase = -1f
    private val tique = Runnable { invalidateSelf() }

    /**
     * Liga ou desliga o ciclo. [descanso]: pausa entre duas passadas; [atraso]: quando começa a primeira (as categorias
     * dos lados não tocam juntas). Quem chama já confere "Remover animações" (HomeCruz.semAnimacao).
     */
    fun animar(liga: Boolean, descanso: Long = DESCANSO_ESCOLHIDO_MS, atraso: Long = 0L) {
        if (!estilo.animado) return
        if (liga == vivo && (!liga || descanso == descansoMs)) return
        vivo = liga
        descansoMs = descanso
        desdeMs = android.os.SystemClock.uptimeMillis() + atraso
        unscheduleSelf(tique)
        invalidateSelf()
    }

    /** Só para a prévia (teste de telas): desenha sempre nesta fase, sem relógio. */
    var faseFixa: Float? = null

    private fun faseAgora(): Float = faseFixa ?: if (!vivo) -1f else faseEm(android.os.SystemClock.uptimeMillis() - desdeMs, DURACAO_MS, descansoMs)

    /** Próximo quadro: ~30 por segundo tocando; parado no descanso, acorda só quando a próxima passada começa. */
    private fun agendar() {
        if (!vivo || callback == null) return
        val agora = android.os.SystemClock.uptimeMillis()
        unscheduleSelf(tique)
        scheduleSelf(tique, agora + proximoEm(agora - desdeMs, DURACAO_MS, descansoMs))
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        if (!visible) unscheduleSelf(tique) else if (vivo) invalidateSelf()
        return super.setVisible(visible, restart)
    }

    internal val cheio = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    internal val traco = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    internal val p = Path()
    internal val r = RectF()
    internal var corTraco = 0   // cor do símbolo nesta passada (o Duotom desenha duas: o halo na cor do grupo e o traço claro)

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        c.save()
        c.translate(b.left.toFloat(), b.top.toFloat())
        if (estilo == Estilo.AZULEJO) {
            val esc = minOf(b.width(), b.height()) / 24f
            c.translate((b.width() - 24f * esc) / 2f, (b.height() - 24f * esc) / 2f)
            c.scale(esc, esc)
            azulejo(c)
            if (faseFixa == null) agendar()
        } else if (estilo == Estilo.LINHA) {
            val esc = minOf(b.width(), b.height()) / 24f
            c.translate((b.width() - 24f * esc) / 2f, (b.height() - 24f * esc) / 2f)
            c.scale(esc, esc)
            corTraco = corFixa ?: corLinha(tipo)
            fase = faseAgora()
            linhaFina(c)
            if (fase >= 0f) linhaViva(c, fase)
            if (faseFixa == null) agendar()
        } else if (estilo.pasta != null && IconSetArt.camada(estilo.pasta, tipo, false) != null) {
            val esc = minOf(b.width() / 120f, b.height() / 100f)
            c.translate((b.width() - 120f * esc) / 2f, (b.height() - 100f * esc) / 2f)
            c.scale(esc, esc)
            fase = faseAgora()
            arte(c, estilo.pasta, fase)
            if (faseFixa == null) agendar()
        } else if (estilo == Estilo.OBJETO || estilo.pasta != null) {   // sem a arte (arquivo faltando): o Objeto
            // quadro 120 x 100 centrado, sem deformar
            val esc = minOf(b.width() / 120f, b.height() / 100f)
            c.translate((b.width() - 120f * esc) / 2f, (b.height() - 100f * esc) / 2f)
            c.scale(esc, esc)
            objeto(c)
        } else {
            val esc = minOf(b.width(), b.height()) / 24f
            c.translate((b.width() - 24f * esc) / 2f, (b.height() - 24f * esc) / 2f)
            c.scale(esc, esc)
            if (estilo == Estilo.DUOTOM) {
                // Halo: o mesmo símbolo deslocado 1,3 em 8 direções, numa camada com 60% de opacidade (as passadas não
                // somam entre si). É desenhado uma vez por ícone: a cruz anda movendo as views, sem redesenhar o ícone.
                corTraco = corDoGrupo()
                val n = c.saveLayerAlpha(-3f, -3f, 27f, 27f, 150)
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4
                    c.save(); c.translate((1.3 * Math.cos(a)).toFloat(), (1.3 * Math.sin(a)).toFloat()); simbolo(c); c.restore()
                }
                c.restoreToCount(n)
                corTraco = COR_CLARA
            } else corTraco = corDoGrupo()
            simbolo(c)
        }
        c.restore()
    }

    // ------------------------------------------------------------------ azulejo (23/11/2026)

    /** Multiplica o traço da Linha: o Azulejo desenha o símbolo menor, então o traço engrossa para ler igual. */
    internal var escalaTraco = 1f

    /** Cor do azulejo quando o lugar pede outra que não a do tipo (a aba das Configurações usa a cor da área dela). */
    var corAzulejo: Int? = null

    /**
     * Linha numa cor só (padrão dos menus, Paulo 26/11/2026: "grosseira" com azulejos coloridos): traço creme apagado
     * parado e laranja no foco. Null = a cor própria do tipo ([corLinha]).
     */
    var corFixa: Int? = null
        set(v) { field = v; invalidateSelf() }

    /**
     * O quadrado arredondado na cor do tipo (raio de 28%, o "squircle" das referências) e, dentro, o desenho da Linha
     * em tinta noturna, a 62% do quadro. A animação é a mesma da Linha, na mesma tinta.
     */
    private fun azulejo(c: Canvas) {
        cheio.shader = null; cheio.color = corAzulejo ?: corLinha(tipo); cheio.alpha = 255
        r.set(0f, 0f, 24f, 24f); c.drawRoundRect(r, RAIO_AZULEJO, RAIO_AZULEJO, cheio)
        c.save()
        c.scale(ESCALA_SIMBOLO_AZULEJO, ESCALA_SIMBOLO_AZULEJO, 12f, 12f)
        corTraco = TINTA_AZULEJO
        escalaTraco = 1f / ESCALA_SIMBOLO_AZULEJO * 0.95f
        fase = faseAgora()
        linhaFina(c)
        if (fase >= 0f) linhaViva(c, fase)
        escalaTraco = 1f
        c.restore()
    }

    // ------------------------------------------------------------------ arte pronta (Vintage, Joia, Fotorrealista, Vintage 2.0)

    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val quadro = RectF(0f, 0f, 120f, 100f)

    /**
     * A camada parada e, por cima, a que se mexe em [f] (0..1; -1 parada = o desenho exato da amostra). Cada
     * movimento começa e termina no lugar, sem salto: girar dá uma volta inteira com suavidade; balançar e sacudir
     * oscilam e assentam; empurrar, subir e crescer vão e voltam; piscar apaga e acende duas vezes.
     */
    private fun arte(c: Canvas, pasta: String, f: Float) {
        IconSetArt.camada(pasta, tipo, false)?.let { c.drawBitmap(it, null, quadro, pintura) }
        val a = IconSetArt.camada(pasta, tipo, true) ?: return
        val m = IconSetArt.movimento(pasta, tipo)
        if (f < 0f || m == null) { c.drawBitmap(a, null, quadro, pintura); return }
        val px = m.px * 120f
        val py = m.py * 100f
        val onda = kotlin.math.sin(f * Math.PI * 4).toFloat() * (1f - f)   // vai e volta duas vezes, cada vez menos
        c.save()
        when (m.m) {
            "spin" -> c.rotate(360f * easeInOut(f), px, py)
            "swing" -> c.rotate(12f * onda, px, py)
            "wiggle" -> c.rotate(9f * onda, px, py)
            "nudge" -> c.translate(7f * sino(f), 0f)
            "bob" -> c.translate(0f, -6f * sino(f))
            "pulse" -> { val e = 1f + 0.14f * sino(f); c.scale(e, e, px, py) }
            "twinkle" -> pintura.alpha = (255 * (1f - 0.75f * kotlin.math.abs(kotlin.math.sin(f * Math.PI * 2).toFloat()))).toInt()
        }
        c.drawBitmap(a, null, quadro, pintura)
        pintura.alpha = 255
        c.restore()
    }

    // Objeto (120 x 100): os desenhos ilustrados ficam em IconObjects.kt.

    // ------------------------------------------------------------------ símbolo (24 x 24, traço na cor do grupo)

    /**
     * Cor do Símbolo e do Duotom = a MESMA da Linha (crítica de design 19/11/2026, decisão 3): o estilo muda o traço e a
     * luz, nunca o matiz. Antes cada estilo tinha a sua paleta (Ouvir verde-água numa, azul noutra; Jogar violeta ou lavanda).
     */
    private fun corDoGrupo(): Int = corLinha(tipo)

    private fun simbolo(c: Canvas) {
        traco.shader = null; traco.color = corTraco; traco.strokeWidth = 1.5f; traco.pathEffect = null
        cheio.shader = null; cheio.color = corTraco; cheio.alpha = 255
        when (tipo) {
            Tipo.ASSISTIR, Tipo.TV -> IconeApp(IconeApp.Tipo.TV, corTraco).also { it.setBounds(0, 0, 24, 24) }.draw(c)
            Tipo.SERIES -> IconeApp(IconeApp.Tipo.SERIES, corTraco).also { it.setBounds(0, 0, 24, 24) }.draw(c)
            Tipo.FILMES -> IconeApp(IconeApp.Tipo.FILMES, corTraco).also { it.setBounds(0, 0, 24, 24) }.draw(c)
            Tipo.REDE -> IconeApp(IconeApp.Tipo.REDE, corTraco).also { it.setBounds(0, 0, 24, 24) }.draw(c)
            Tipo.JOGAR, Tipo.JOGOS, Tipo.CENTRAL -> IconeApp(IconeApp.Tipo.JOGOS, corTraco).also { it.setBounds(0, 0, 24, 24) }.draw(c)
            Tipo.PODCASTS -> IconeApp(IconeApp.Tipo.MICROFONE, corTraco).also { it.setBounds(0, 0, 24, 24) }.draw(c)
            Tipo.CONTINUAR -> {
                c.drawCircle(12f, 12f, 9f, traco)
                p.reset(); p.moveTo(10f, 8.5f); p.lineTo(10f, 15.5f); p.lineTo(15.5f, 12f); p.close(); c.drawPath(p, cheio)
            }
            Tipo.OUVIR -> {
                r.set(4f, 4f, 20f, 20f); c.drawArc(r, 180f, 180f, false, traco)
                r.set(3f, 12.5f, 7.5f, 19.5f); c.drawRoundRect(r, 2f, 2f, traco)
                r.set(16.5f, 12.5f, 21f, 19.5f); c.drawRoundRect(r, 2f, 2f, traco)
            }
            Tipo.RADIO -> {
                r.set(3f, 8f, 21f, 20f); c.drawRoundRect(r, 2.5f, 2.5f, traco)
                c.drawLine(7f, 8f, 17f, 3.5f, traco)
                c.drawCircle(8.5f, 14f, 2.6f, traco); c.drawLine(13.5f, 12f, 18f, 12f, traco); c.drawLine(13.5f, 15.5f, 18f, 15.5f, traco)
            }
            Tipo.SOFA -> {
                r.set(5f, 7f, 19f, 13.5f); c.drawRoundRect(r, 2f, 2f, traco)
                r.set(2.5f, 11f, 6.5f, 18f); c.drawRoundRect(r, 1.8f, 1.8f, traco)
                r.set(17.5f, 11f, 21.5f, 18f); c.drawRoundRect(r, 1.8f, 1.8f, traco)
                c.drawLine(6.5f, 15f, 17.5f, 15f, traco); c.drawLine(4.5f, 18f, 4.5f, 20.5f, traco); c.drawLine(19.5f, 18f, 19.5f, 20.5f, traco)
            }
            Tipo.ADDONS, Tipo.PLUGIN -> {
                p.reset(); p.moveTo(4f, 7f); p.lineTo(9f, 7f); p.arcTo(RectF(9f, 4.5f, 14f, 9.5f), 180f, 180f); p.lineTo(18f, 7f); p.lineTo(18f, 11f)
                p.arcTo(RectF(15.5f, 11f, 20.5f, 16f), 270f, -180f); p.lineTo(18f, 20f); p.lineTo(4f, 20f); p.close(); c.drawPath(p, traco)
            }
            Tipo.APLICATIVOS, Tipo.TODOS_APPS -> for (x in listOf(4f, 13.5f)) for (y in listOf(4f, 13.5f)) {
                r.set(x, y, x + 6.5f, y + 6.5f); c.drawRoundRect(r, 1.8f, 1.8f, traco)
            }
            Tipo.DORMIR -> {
                // lua crescente: dois arcos que se encontram nas pontas
                p.reset(); p.moveTo(14.5f, 3.6f)
                p.cubicTo(8f, 4.5f, 3.6f, 9.6f, 4.2f, 14.6f); p.cubicTo(4.9f, 19.6f, 10.6f, 22.4f, 16.6f, 19.6f)
                p.cubicTo(11.4f, 18.6f, 8.6f, 14.4f, 9.6f, 10f); p.cubicTo(10.2f, 7.2f, 12f, 5f, 14.5f, 3.6f); p.close()
                c.drawPath(p, traco)
                c.drawLine(17f, 6f, 21f, 6f, traco); c.drawLine(21f, 6f, 17f, 10f, traco); c.drawLine(17f, 10f, 21f, 10f, traco)
            }
            Tipo.FERRAMENTAS, Tipo.DESPERTADOR, Tipo.CASA, Tipo.CLIMA, Tipo.AJUSTE, Tipo.CONFIG, Tipo.PAINEL, Tipo.AJUDA, Tipo.NAVEGADOR -> ferramenta(c, 1.5f)
        }
    }

    /**
     * Os ícones das Ferramentas (21/11/2026), no quadro 24 x 24 com o traço de [larg] na cor [corTraco]: chave
     * (o mundo), despertador, casa, sol com nuvem, controles deslizantes (Ajuste fino) e engrenagem.
     */
    internal fun ferramenta(c: Canvas, larg: Float) {
        traco.shader = null; traco.color = corTraco; traco.strokeWidth = larg; traco.pathEffect = null; traco.alpha = 255
        cheio.shader = null; cheio.color = corTraco; cheio.alpha = 255
        when (tipo) {
            Tipo.FERRAMENTAS -> {   // chave de boca: a cabeça aberta em cima à direita e o cabo descendo
                r.set(12f, 3.5f, 21f, 12.5f); c.drawArc(r, 0f, 270f, false, traco)
                c.drawLine(13.3f, 11.2f, 5f, 19.5f, traco); c.drawCircle(5f, 19.5f, 1.2f, traco)
            }
            Tipo.DESPERTADOR -> {
                c.drawCircle(12f, 13f, 7f, traco)
                c.drawLine(12f, 13f, 12f, 9.3f, traco); c.drawLine(12f, 13f, 14.6f, 14.6f, traco)
                c.drawLine(4.2f, 6.6f, 7.4f, 3.8f, traco); c.drawLine(19.8f, 6.6f, 16.6f, 3.8f, traco)
                c.drawLine(7.4f, 19.2f, 5.8f, 21f, traco); c.drawLine(16.6f, 19.2f, 18.2f, 21f, traco)
            }
            Tipo.CASA -> {
                p.reset(); p.moveTo(3f, 11.5f); p.lineTo(12f, 4f); p.lineTo(21f, 11.5f); c.drawPath(p, traco)
                p.reset(); p.moveTo(5.5f, 9.6f); p.lineTo(5.5f, 20f); p.lineTo(18.5f, 20f); p.lineTo(18.5f, 9.6f); c.drawPath(p, traco)
                r.set(10f, 14f, 14f, 20f); c.drawRoundRect(r, 0.8f, 0.8f, traco)
            }
            Tipo.CLIMA -> {
                c.drawCircle(9f, 9f, 3.3f, traco)
                for (a in 0 until 8) {
                    if (a in 0..1) continue   // os raios de baixo à direita ficam atrás da nuvem
                    val rad = Math.toRadians(a * 45.0 + 22.5)
                    val cs = Math.cos(rad).toFloat(); val sn = Math.sin(rad).toFloat()
                    c.drawLine(9f + 5f * cs, 9f + 5f * sn, 9f + 6.6f * cs, 9f + 6.6f * sn, traco)
                }
                p.reset(); p.moveTo(9.5f, 20f); p.lineTo(19f, 20f); p.quadTo(22f, 20f, 22f, 17f); p.quadTo(22f, 14f, 19f, 14f)
                p.quadTo(18f, 10.5f, 14.5f, 11f); p.quadTo(11.5f, 11.5f, 11.5f, 14.5f); p.quadTo(8f, 14.5f, 8f, 17.3f); p.quadTo(8f, 20f, 9.5f, 20f); p.close()
                c.drawPath(p, traco)
            }
            Tipo.AJUSTE -> for ((y, x) in listOf(6f to 9f, 12f to 15f, 18f to 7f)) {
                c.drawLine(4f, y, x - 2.2f, y, traco); c.drawLine(x + 2.2f, y, 20f, y, traco); c.drawCircle(x, y, 2.2f, traco)
            }
            Tipo.PAINEL -> {   // dois interruptores: o de cima ligado (bolinha à direita), o de baixo desligado
                r.set(3.5f, 4.5f, 20.5f, 11.5f); c.drawRoundRect(r, 3.5f, 3.5f, traco); c.drawCircle(17f, 8f, 1.9f, traco)
                r.set(3.5f, 12.5f, 20.5f, 19.5f); c.drawRoundRect(r, 3.5f, 3.5f, traco); c.drawCircle(7f, 16f, 1.9f, traco)
            }
            Tipo.NAVEGADOR -> {   // globo: círculo, meridiano em elipse e equador
                c.drawCircle(12f, 12f, 8.5f, traco); r.set(8.2f, 3.5f, 15.8f, 20.5f); c.drawOval(r, traco); c.drawLine(3.5f, 12f, 20.5f, 12f, traco)
            }
            Tipo.AJUDA -> {   // círculo com o ponto de interrogação
                c.drawCircle(12f, 12f, 8.5f, traco)
                p.reset(); p.moveTo(9.4f, 9.6f); p.quadTo(9.6f, 6.8f, 12.2f, 6.8f); p.quadTo(14.8f, 6.9f, 14.8f, 9.4f)
                p.quadTo(14.7f, 11f, 12.9f, 11.9f); p.quadTo(12f, 12.4f, 12f, 13.8f); c.drawPath(p, traco)
                c.drawCircle(12f, 16.9f, 0.6f, cheio)
            }
            Tipo.CONFIG -> {
                c.drawCircle(12f, 12f, 3f, traco); c.drawCircle(12f, 12f, 6.6f, traco)
                for (a in 0 until 8) {
                    val rad = Math.toRadians(a * 45.0)
                    val cs = Math.cos(rad).toFloat(); val sn = Math.sin(rad).toFloat()
                    c.drawLine(12f + 6.6f * cs, 12f + 6.6f * sn, 12f + 9f * cs, 12f + 9f * sn, traco)
                }
            }
            else -> {}
        }
    }

    // Linha: o ImageView marca "activated" no item escolhido (HomeCruz.posicionar); desde 18/11/2026 cada ícone já tem
    // a cor dele e o escolhido ganha a animação (ligada pela HomeCruz), então o estado só redesenha.
    override fun isStateful() = estilo == Estilo.LINHA
    override fun onStateChange(state: IntArray): Boolean {
        val novo = estilo == Estilo.LINHA && state.contains(android.R.attr.state_activated)
        if (novo == aceso) return false
        aceso = novo
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) { cheio.alpha = alpha; traco.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { cheio.colorFilter = cf; traco.colorFilter = cf; pintura.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Uma passada da animação, e o descanso entre passadas (item escolhido / categoria dos lados). */
        const val DURACAO_MS = 1500L
        const val DESCANSO_ESCOLHIDO_MS = 2500L
        const val DESCANSO_CATEGORIA_MS = 9000L
        private const val QUADRO_MS = 33L

        /** Fase 0..1 se está tocando em [t] ms desde o começo do ciclo, -1 no descanso ou antes de começar. */
        fun faseEm(t: Long, duracao: Long, descanso: Long): Float {
            if (t < 0) return -1f
            val m = t % (duracao + descanso)
            return if (m < duracao) m.toFloat() / duracao else -1f
        }

        /** Daqui a quantos ms vale redesenhar: um quadro tocando; o fim do descanso (ou do atraso) parado. */
        fun proximoEm(t: Long, duracao: Long, descanso: Long): Long {
            if (t < 0) return -t
            val m = t % (duracao + descanso)
            return if (m < duracao) QUADRO_MS else (duracao + descanso - m).coerceAtLeast(1)
        }

        /** 0 -> 1 -> 0, suave. */
        fun sino(f: Float): Float = if (f <= 0f || f >= 1f) 0f else kotlin.math.sin(f * Math.PI).toFloat()
        internal fun easeOut(f: Float) = 1f - (1f - f) * (1f - f)
        internal fun easeInOut(f: Float) = if (f < 0.5f) 2f * f * f else 1f - 2f * (1f - f) * (1f - f)
        /** Sobe passando um pouco do ponto e assenta (o ponteiro da Central). */
        internal fun voltaComMola(f: Float): Float = 1f + 0.12f * kotlin.math.sin(f * Math.PI * 2).toFloat() * (1f - f) - (1f - f) * (1f - f) * (1f - f)

        /**
         * Linha (18/11/2026, dono: "todos com a mesma cor ficou sem personalidade"): cada ícone com a cor dele, tons
         * adultos (médios, nada saturado de brinquedo, nada rosado) que leem bem no fundo escuro. As categorias e seus
         * itens ficam na mesma família; dentro da coluna, cada item tem o seu tom.
         */
        /**
         * "Cor única" (Aparência > Início > Cores dos ícones, 10/12/2026): quando a casa escolhe um tom só, todo ícone
         * nosso e toda cor de mundo usam ele; null = "Cores do Sofaly", cada mundo com a sua (o padrão). Quem grava é
         * [LayoutHome.aplicarCorIcones], antes de cada tela abrir.
         */
        @Volatile var corUnica: Int? = null

        fun corLinha(t: Tipo): Int = corUnica ?: when (t) {
            Tipo.CONTINUAR -> DesignTokens.WORLD_CONTINUE      // âmbar
            Tipo.ASSISTIR, Tipo.TV -> DesignTokens.WORLD_WATCH   // a família quente da marca
            Tipo.SERIES -> 0xFFF59E5B.toInt()         // laranja claro
            Tipo.FILMES -> 0xFFE6C46A.toInt()         // dourado
            Tipo.REDE -> DesignTokens.WORLD_NETWORK           // verde-água
            Tipo.ADDONS, Tipo.PLUGIN -> 0xFF8FB4F0.toInt()   // azul acinzentado
            Tipo.OUVIR, Tipo.RADIO -> DesignTokens.WORLD_LISTEN   // turquesa
            Tipo.PODCASTS -> 0xFF7FB2FF.toInt()       // azul
            Tipo.JOGAR, Tipo.JOGOS, Tipo.CENTRAL -> DesignTokens.WORLD_PLAY   // violeta-azulado
            Tipo.SOFA -> 0xFFA9B0FF.toInt()
            Tipo.APLICATIVOS, Tipo.TODOS_APPS -> DesignTokens.WORLD_APPS   // verde-folha
            Tipo.DORMIR -> 0xFFB9C6E4.toInt()         // luar
            Tipo.FERRAMENTAS -> DesignTokens.WORLD_CONTINUE   // âmbar (o lugar e a cor que eram do Continuar)
            Tipo.DESPERTADOR -> 0xFFF5C77E.toInt()    // âmbar claro
            Tipo.CASA -> 0xFFE8B48A.toInt()           // terracota claro
            Tipo.CLIMA -> 0xFF8FC8F0.toInt()          // céu
            Tipo.AJUSTE -> 0xFFF59E5B.toInt()         // laranja claro
            Tipo.CONFIG -> 0xFFD9CFC2.toInt()         // cinza quente
            Tipo.PAINEL -> 0xFF8FD3C4.toInt()         // verde-água (interruptor ligado)
            Tipo.AJUDA, Tipo.NAVEGADOR -> 0xFFD9CFC2.toInt()   // cinza quente (técnico, como as Configurações)
        }

        /** Tipos ainda sem arte pronta em cada conjunto (Vintage, Foto...): desenham o traço da Linha (IconSetsTest). A Joia já tem os nove das Ferramentas (02/12/2026). */
        fun semArte(pasta: String): Set<Tipo> =
            if (pasta == "jewel") emptySet()
            else setOf(Tipo.FERRAMENTAS, Tipo.DESPERTADOR, Tipo.CASA, Tipo.CLIMA, Tipo.AJUSTE, Tipo.CONFIG, Tipo.PAINEL, Tipo.AJUDA, Tipo.NAVEGADOR)

        /** A cor clara do traço (Símbolo/Duotom), também nos ícones de app do pacote embutido. */
        const val COR_TRACO = 0xFFFFF3E6.toInt()
        private const val COR_CLARA = 0xFFFFF3E6.toInt()
        /** Azulejo: raio do quadrado (no quadro de 24), tamanho do símbolo dentro dele e a tinta do símbolo. */
        const val RAIO_AZULEJO = 6.8f
        const val ESCALA_SIMBOLO_AZULEJO = 0.62f
        val TINTA_AZULEJO: Int get() = DesignTokens.NIGHT_DEEP
        /** Linha: traço de 1,25 no quadro de 24 (o Símbolo usa 1,5). */
        const val TRACO_FINO = 1.25f
        /** A TV-sofá desenhada menor que o quadro: a barra do programa embaixo do ícone não pode encostar (Paulo, 18/11/2026). */
        const val ESCALA_TV = 0.76f
    }
}
