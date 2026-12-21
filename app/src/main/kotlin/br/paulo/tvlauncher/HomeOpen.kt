package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.privilege.GuardiaoShizuku

/*
 * O que a HOME abre (refatoração G, frente A passo 5, 03/12/2026: saiu da MainActivity só mudando de arquivo): a
 * previsão do tempo, a busca (por voz e por texto), o assistente antigo, os catálogos e a TV ao vivo. Extensões da
 * MainActivity no mesmo pacote.
 */

/** Abre a tela da previsao (ver PrevisaoActivity.kt); leva a temperatura do topo para as duas telas baterem. */
internal fun MainActivity.abrirPrevisao() {
    startActivity(Intent(this, PrevisaoActivity::class.java)
        .putExtra(PrevisaoActivity.EXTRA_TEMP, climaEstado.ultimaTemp ?: Int.MIN_VALUE)
        .putExtra(PrevisaoActivity.EXTRA_CHOVENDO, climaEstado.ultimoChovendo)
        .putExtra(PrevisaoActivity.EXTRA_CODIGO, climaEstado.ultimoCodigo)
        .putExtra(PrevisaoActivity.EXTRA_UMIDADE, br.paulo.tvlauncher.weather.SavedWeather.humidity(this)))
}

/**
 * "Diga o que quer ver": abre o Gemini, igual ao botão do microfone do controle.
 *
 * Por que pelo shell (medido na Sala, 10/11/2026): o microfone do controle manda a tecla ASSIST, e o Android abre a
 * sessão do serviço de voz (katniss = Gemini). Já a Intent ACTION_ASSIST que um app consegue mandar cai em outra porta
 * do mesmo app, a SearchActivityTrampoline, que é a tela do assistente ANTIGO. App comum não tem como abrir a sessão
 * do serviço de voz; o shell (uid 2000) tem: injeta a mesma tecla do controle. Sem shell, cai no caminho antigo.
 */
internal fun MainActivity.abrirBuscaPorVoz() {
    Fundo.rodar {
        // A fila do shell pode estar ocupada; 5 s bastam para uma tecla.
        val ok = GuardiaoShizuku.comando(this, "input keyevent KEYCODE_ASSIST", 5_000) != null
        if (!ok) runOnUiThread { abrirAssistenteAntigo() }
    }
}

/** Plano B sem shell: o assistente pela Intent pública (abre a tela antiga do Google, mas abre). */
internal fun MainActivity.abrirAssistenteAntigo() {
    val tentativas = listOf(
        Intent(Intent.ACTION_ASSIST),
        Intent("android.intent.action.VOICE_ASSIST"),
        Intent("android.search.action.GLOBAL_SEARCH"),
    )
    for (i in tentativas) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: Exception) { /* este intent não tem quem atenda: tenta o próximo; se nenhum, avisa abaixo */ }
    }
    AvisoTv.rapido(this, getString(R.string.home_busca_voz), getString(R.string.home_voz_indisponivel), 4)
}

/** A busca única roda no processo da HOME (só lê os caches). */
internal fun MainActivity.abrirBusca() {
    try { startActivity(Intent(this, BuscaActivity::class.java)) }
    catch (e: Exception) { android.util.Log.w("TvLauncher.Busca", "não abriu: ${e.javaClass.simpleName}") }
}

/** Abre só um catálogo do player (Séries ou Filmes), no processo dele; o VOLTAR de lá cai de novo na HOME. */
internal fun MainActivity.abrirCatalogo(tela: Class<out Activity>, paraVer: Boolean = false) {
    try { startActivity(Intent(this, tela).apply { if (paraVer) putExtra(br.paulo.tvlauncher.player.ParaVer.EXTRA_INTERESSES, true) }) }
    catch (e: Exception) { android.util.Log.w("TvLauncher.Player", "não abriu ${tela.simpleName}: ${e.javaClass.simpleName}") }
}

/** Abre o player (processo próprio, ver PlayerActivity) no último canal assistido. */
internal fun MainActivity.abrirTv() {
    try { startActivity(Intent(this, PlayerActivity::class.java)) }
    catch (e: Exception) { android.util.Log.w("TvLauncher.Player", "não abriu o player: ${e.javaClass.simpleName}") }
}
