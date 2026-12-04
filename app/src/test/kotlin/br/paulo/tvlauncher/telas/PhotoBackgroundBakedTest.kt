package br.paulo.tvlauncher.telas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import br.paulo.tvlauncher.home.PhotoBackground
import br.paulo.tvlauncher.home.StripBackground
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Fundo da HOME (barra única) pintado uma vez numa imagem pronta (30/11/2026, otimização geral): o quadro desenha a
 * imagem pronta esticada; aqui ele é comparado com o desenho direto (foto + véus a cada quadro, como era antes).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PhotoBackgroundBakedTest {

    /** Uma "foto" com detalhe (degradê + xadrez), 16:9 como as da barra, em RGB_565 como o PhotoBackground lê. */
    private fun foto(): Bitmap {
        val w = 320; val h = 180
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val xadrez = if ((x / 9 + y / 7) % 2 == 0) 40 else 0
            val r = (x * 255 / w + xadrez).coerceAtMost(255); val g = (y * 255 / h); val b = ((x + y) * 3 % 256)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.RGB_565, false)
    }

    private fun fundo(w: Int, h: Int): PhotoBackground {
        // Sem ler o arquivo (no Robolectric a leitura do asset não chega à view): a foto entra direto no campo.
        val v = PhotoBackground(RuntimeEnvironment.getApplication(), StripBackground.Choice.THEME) { }
        PhotoBackground::class.java.getDeclaredField("foto").apply { isAccessible = true }.set(v, foto())
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return v
    }

    /** Quanto o pixel novo sai da faixa [menor, maior] dos 9 vizinhos no desenho direto (reamostragem de fração de pixel). */
    private fun diferencaVizinha(novo: Bitmap, velho: Bitmap): Pair<Int, String> {
        var pior = 0; var onde = ""
        for (y in 1 until novo.height - 1) for (x in 1 until novo.width - 1) {
            val p = novo.getPixel(x, y)
            for (s in intArrayOf(16, 8, 0)) {
                var lo = 255; var hi = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val v = (velho.getPixel(x + dx, y + dy) shr s) and 0xFF
                    if (v < lo) lo = v
                    if (v > hi) hi = v
                }
                val c = (p shr s) and 0xFF
                val d = maxOf(0, lo - c, c - hi)
                if (d > pior) { pior = d; onde = "($x,$y) novo=#%06X direto=#%06X".format(p and 0xFFFFFF, velho.getPixel(x, y) and 0xFFFFFF) }
            }
        }
        return pior to onde
    }

    /**
     * "Com o tempo" (plano "Clima", PR 4 + revisões do #825 e do #827): a primeira foto sai do clima salvo; sem dado, de
     * noite, o sol decide (Noite); "Novo fundo agora" não troca. E o que só a entrada única e a cena guardada garantem:
     * a barra recebe um código diferente do salvo (o do descanso, cru do modelo) e mesmo assim mostra a foto do salvo; o
     * clima salvo muda um minuto depois e o vidro/painel ([StripBackground.fotoAgora]) e uma tela nova (outro processo,
     * que só tem as prefs) seguem a cena guardada pela barra, em vez de trocar na hora. Sem a cena guardada nas prefs,
     * ou com a barra lendo o código de [br.paulo.tvlauncher.home.EstadoCeu], as afirmações marcadas falham. As de
     * "entrada única" rodam onde a espera de 15 min não esconde nada: com a cena vazia (sai dela na hora) e depois de
     * cumprida a espera (revisão do #827: antes a espera segurava a foto qualquer que fosse a entrada).
     */
    @Test fun comOTempoSegueACena() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences(br.paulo.tvlauncher.Prefs.CLIMA, android.content.Context.MODE_PRIVATE)
        val cena = app.getSharedPreferences(StripBackground.PREFS_SCENE, android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit(); cena.edit().clear().commit()
        val antes = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        val W = StripBackground.Choice.WEATHER
        val VALE = StripBackground.Choice.VALE
        val SERRA = StripBackground.Choice.SERRA
        val NOITE = StripBackground.Choice.NOITE
        try {
            val meioDia = java.time.Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
            val meiaNoite = java.time.Instant.parse("2026-03-20T00:00:00Z").toEpochMilli()
            org.junit.Assert.assertEquals("sem clima salvo, de dia: Vale", VALE, StripBackground.fotoAgora(app, W, meioDia))
            val noite = PhotoBackground(app, W) { }
            noite.atualizar(br.paulo.tvlauncher.home.EstadoCeu(meiaNoite, 0.0, 0.0, -1, false))
            org.junit.Assert.assertEquals("sem dado, de noite: o sol decide (Noite)", NOITE, noite.fotoMostrada)
            org.junit.Assert.assertEquals("o vidro e o painel mostram a mesma foto da barra", noite.fotoMostrada, StripBackground.fotoAgora(app, W, meiaNoite))
            org.junit.Assert.assertTrue("novo fundo agora não troca a foto do tempo", !noite.proximo())
            org.junit.Assert.assertEquals("outras escolhas não mudam", SERRA, StripBackground.fotoAgora(app, SERRA))
            org.junit.Assert.assertEquals("do tema não é foto", null, StripBackground.fotoAgora(app, StripBackground.Choice.THEME))

            // TV nova (prefs da cena vazias, de dia), salvo = chuva; a barra recebe o código cru do modelo (céu limpo).
            cena.edit().clear().commit()
            prefs.edit().putInt("codigo", 61).putBoolean("chovendo", true).putLong("em", meioDia).putFloat("lat", 0f).putFloat("lon", 0f).commit()
            org.junit.Assert.assertEquals("a primeira foto sai do clima salvo com chuva: Serra", SERRA, StripBackground.fotoAgora(app, W, meioDia))
            // (a view lê a hora real do teste, quando este clima salvo já é velho: quem segura a Serra é a cena guardada)
            val barra = PhotoBackground(app, W) { }
            org.junit.Assert.assertEquals("a barra abre com a cena guardada: Serra", SERRA, barra.fotoMostrada)
            // Cena vazia: a primeira oferta troca na hora, então só a entrada decide. Lendo o código de quem chama
            // (1, céu limpo) a barra iria para o Vale.
            cena.edit().clear().commit()
            barra.atualizar(br.paulo.tvlauncher.home.EstadoCeu(meioDia, 0.0, 0.0, 1, false))
            org.junit.Assert.assertEquals("entrada única: o código de quem chama (limpo) não vira Vale", SERRA, barra.fotoMostrada)
            org.junit.Assert.assertEquals("e a cena gravada é a do salvo", "OVERCAST_DAY", cena.getString("scene", null))

            // Um minuto depois a chuva para no clima salvo: o painel e uma tela nova seguem a Serra guardada.
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(1))
            val depois = meioDia + 60_000L
            prefs.edit().putInt("codigo", 0).putBoolean("chovendo", false).putLong("em", depois).commit()
            org.junit.Assert.assertEquals("sem a cena guardada este clima daria Vale (o teste prova algo)", VALE,
                StripBackground.photoFromSaved(0, false, true, 0.0, 0.0, depois, depois))
            org.junit.Assert.assertEquals("o painel segue a cena da barra: Serra", SERRA, StripBackground.fotoAgora(app, W, depois))
            val outraTela = PhotoBackground(app, W) { }   // o :player só tem as prefs: a cena guardada
            org.junit.Assert.assertEquals("uma tela nova (outro processo) segue a Serra", SERRA, outraTela.fotoMostrada)
            barra.atualizar(br.paulo.tvlauncher.home.EstadoCeu(depois, 0.0, 0.0, 0, false))
            org.junit.Assert.assertEquals("a barra segura a Serra 15 min", SERRA, barra.fotoMostrada)
            org.junit.Assert.assertEquals("a cena fica gravada nas prefs (o :player lê dali)", "OVERCAST_DAY", cena.getString("scene", null))

            // Passada a espera a troca é livre: a chuva voltou no clima salvo e a barra recebe céu limpo (1) antes de
            // qualquer outro oferecer. Lendo o código de quem chama, ela iria agora para o Vale.
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS))
            val fim = depois + br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS
            prefs.edit().putInt("codigo", 61).putBoolean("chovendo", true).putLong("em", fim).commit()
            barra.atualizar(br.paulo.tvlauncher.home.EstadoCeu(fim, 0.0, 0.0, 1, false))
            org.junit.Assert.assertEquals("entrada única, espera cumprida: o salvo (chuva) manda, Serra", SERRA, barra.fotoMostrada)
            // A chuva para no clima salvo: quem chamar primeiro troca (a Serra já está há mais de 15 min), e todos veem o Vale.
            prefs.edit().putInt("codigo", 0).putBoolean("chovendo", false).putLong("em", fim).commit()
            org.junit.Assert.assertEquals("o painel troca: Vale", VALE, StripBackground.fotoAgora(app, W, fim))
            barra.atualizar(br.paulo.tvlauncher.home.EstadoCeu(fim, 0.0, 0.0, 61, true))
            org.junit.Assert.assertEquals("e a barra segue a cena guardada", VALE, barra.fotoMostrada)
        } finally {
            java.util.TimeZone.setDefault(antes)
            prefs.edit().clear().commit(); cena.edit().clear().commit()
        }
    }

    /**
     * Revisão do #827: com o descanso no ar a HOME está pausada e não renova o clima salvo. Chuva salva às 08:00 (Serra),
     * o céu abre e o descanso segue buscando a previsão: passadas as 3 h do salvo, a cena ficava sem dado (UNKNOWN) e a
     * Serra presa até o pôr do sol. A leitura da previsão do descanso ([StripBackground.saveForecastReading]) entra na
     * mesma entrada única e a mais nova vale: a foto vai para o Vale, igual para a barra, o vidro e o painel.
     */
    @Test fun descansoRenovaAEntradaDaCena() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences(br.paulo.tvlauncher.Prefs.CLIMA, android.content.Context.MODE_PRIVATE)
        val cena = app.getSharedPreferences(StripBackground.PREFS_SCENE, android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit(); cena.edit().clear().commit()
        val antes = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            val meioDia = java.time.Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
            val manha = meioDia - StripBackground.CLIMA_VALE_MS - 60 * 60_000L   // salvo há 4 h: já não vale
            val segura = br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS
            prefs.edit().putInt("codigo", 61).putBoolean("chovendo", true).putLong("em", manha).putFloat("lat", 0f).putFloat("lon", 0f).commit()
            // A Serra de manhã, há bem mais de 15 min (relógio monotônico).
            cena.edit().putString("scene", "OVERCAST_DAY").putLong("since_mono", 0L).commit()
            org.junit.Assert.assertEquals("sem a leitura do descanso o salvo velho não decide e a Serra fica (o caso do achado)",
                StripBackground.Choice.SERRA, StripBackground.fotoAgora(app, StripBackground.Choice.WEATHER, meioDia, 10 * segura))
            StripBackground.saveForecastReading(app, 1, false, meioDia - 5 * 60_000L)   // a previsão do descanso: céu limpo
            org.junit.Assert.assertEquals("com a previsão do descanso a cena anda: Vale",
                StripBackground.Choice.VALE, StripBackground.fotoAgora(app, StripBackground.Choice.WEATHER, meioDia, 10 * segura + 1_000L))
            // A HOME volta e salva um clima mais novo (chuva): ele vence a leitura do descanso.
            prefs.edit().putInt("codigo", 61).putBoolean("chovendo", true).putLong("em", meioDia).commit()
            org.junit.Assert.assertEquals("a leitura mais nova vale (a da HOME, depois da espera): Serra",
                StripBackground.Choice.SERRA, StripBackground.fotoAgora(app, StripBackground.Choice.WEATHER, meioDia, 12 * segura))
        } finally {
            java.util.TimeZone.setDefault(antes)
            prefs.edit().clear().commit(); cena.edit().clear().commit()
        }
    }

    @Test fun prontaIgualAoDesenhoDireto() {
        for ((w, h) in listOf(480 to 270, 400 to 300)) {
            val v = fundo(w, h)
            val novo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val direto = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            v.desenharDireto(Canvas(direto))   // antes do draw: depois da pronta a foto é largada
            v.draw(Canvas(novo))
            // a foto precisa ter carregado: sem ela os dois seriam só o Noite e o teste não provaria nada
            val centro = direto.getPixel(w / 2, h / 3) and 0xFFFFFF
            assertTrue("foto não carregou ($w x $h)", centro != (br.paulo.tvlauncher.DesignTokens.NIGHT and 0xFFFFFF))
            val (pior, onde) = diferencaVizinha(novo, direto)
            assertTrue("$w x $h: diferença $pior em $onde", pior <= 8)
        }
    }

    @Test fun prontaFeitaUmaVez() {
        val v = fundo(480, 270)
        val campo = PhotoBackground::class.java.getDeclaredField("pronta").apply { isAccessible = true }
        v.draw(Canvas(Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)))
        val primeira = campo.get(v)
        v.draw(Canvas(Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)))
        assertTrue("pronta depois do 1º quadro", primeira != null)
        assertTrue("2º quadro reaproveita a imagem", campo.get(v) === primeira)
    }

    /** Depois da imagem pronta a foto é largada (04/12/2026): a pronta já tem tudo, a foto só ocupava memória. */
    @Test fun fotoLargadaDepoisDaPronta() {
        val v = fundo(480, 270)
        val foto = PhotoBackground::class.java.getDeclaredField("foto").apply { isAccessible = true }
        val pronta = PhotoBackground::class.java.getDeclaredField("pronta").apply { isAccessible = true }
        val antes = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(antes))
        assertTrue("a pronta existe", pronta.get(v) != null)
        assertTrue("a foto foi largada", foto.get(v) == null)
        val depois = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(depois))
        assertTrue("sem a foto o 2º quadro sai igual", antes.sameAs(depois))
        v.soltar()
        assertTrue("soltar larga a pronta também", pronta.get(v) == null)
    }

    /** Fundo opaco (04/12/2026): a imagem pronta sai marcada opaca e com a mesma cara do desenho direto. */
    @Test fun fundoOpacoMesmaCara() {
        val campo = PhotoBackground::class.java.getDeclaredField("pronta").apply { isAccessible = true }
        val novo = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        val direto = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        val v = fundo(480, 270); v.desenharDireto(Canvas(direto)); v.draw(Canvas(novo))
        assertTrue("a imagem pronta é opaca", !(campo.get(v) as Bitmap).hasAlpha())
        val (pior, onde) = diferencaVizinha(novo, direto)
        assertTrue("mesma cara: diferença $pior em $onde", pior <= 8)
        for (y in 0 until 270 step 7) for (x in 0 until 480 step 7) assertTrue("pixel opaco", (novo.getPixel(x, y) ushr 24) == 0xFF)
    }

    /**
     * Pronta na placa de vídeo (04/12/2026): só com aceleração. Num Canvas de software (o teste de telas, e qualquer
     * desenho sem placa) uma imagem HARDWARE derruba o app; aqui a view não é acelerada, então nem pede a cópia e a pronta
     * continua de software, desenhando igual nos quadros seguintes.
     */
    @Test fun semAceleracaoNaoVaiParaAPlaca() {
        var pedidos = 0
        val v = PhotoBackground(RuntimeEnvironment.getApplication(), StripBackground.Choice.THEME) { pedidos++ }
        val antesDoDesenho = pedidos
        PhotoBackground::class.java.getDeclaredField("foto").apply { isAccessible = true }.set(v, foto())
        v.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(270, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 480, 270)
        assertTrue("o teste desenha sem placa", !v.isHardwareAccelerated)
        val a = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888); v.draw(Canvas(a))
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        val b = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        assertTrue("nenhuma cópia pedida ao desenhar", pedidos == antesDoDesenho)
        val pronta = PhotoBackground::class.java.getDeclaredField("pronta").apply { isAccessible = true }.get(v) as Bitmap
        assertTrue("a pronta segue de software", pronta.config != Bitmap.Config.HARDWARE)
        assertTrue("2º quadro igual", a.sameAs(b))
    }
}
