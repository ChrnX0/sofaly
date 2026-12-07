package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable

/**
 * Os ícones da cruz da HOME já feitos, guardados por abertura da HOME (uma MainActivity). Saíram da MainActivity
 * (refatoração G, 07/12/2026) sem mudar nada: os conjuntos escolhidos em Aparência são lidos uma vez (lazy), na 1ª vez
 * que a cruz pede um ícone, como antes. Quem usa: HomeCrossIcons (desenha), HomeAppFill (prepara fora da tela).
 */
internal class HomeCrossIconCache(private val ctx: Context) {
    /** O conjunto de ícones da cruz (Aparência). */
    val estilo by lazy { LayoutHome.iconesCruz(ctx) }
    /** Um desenho por lugar (id): a mesma instância volta a cada atualização (HomeCruz só troca o que mudou). */
    val porLugar = HashMap<String, Drawable>()
    /** Cópia do ícone de um app para a cruz: um Drawable não pode estar em duas views (o card da grade usa o original). */
    val porApp = java.util.WeakHashMap<HomeAppLoader.Item, Drawable>()
    /** Os tipos com desenho trocado à mão (Trocar ícone): vencem o conjunto de Aparência. */
    val trocados by lazy { LayoutHome.iconesTrocados(ctx) }
    /** Como os apps aparecem na cruz (LayoutHome.IconeAppCruz). */
    val estiloApp by lazy { LayoutHome.iconeAppCruz(ctx) }
    /** Ícone de cada app no estilo da cruz, feito na fila dos apps (fora da tela): pacote -> (estilo, bitmap). */
    val bitmapApp = java.util.concurrent.ConcurrentHashMap<String, Pair<LayoutHome.IconeAppCruz, Bitmap>>()
}
