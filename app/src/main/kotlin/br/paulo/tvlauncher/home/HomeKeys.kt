package br.paulo.tvlauncher.home

import android.content.Intent
import android.view.KeyEvent
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.centralAoSegurarCima

/**
 * Teclas da HOME antes do caminho normal das views: o "Todos os apps" (Voltar fecha, OK segurado = opções) e ▲ segurado
 * na cruz. Saiu do dispatchKeyEvent da MainActivity (G, 08/12/2026), que só chama isto e, se ninguém pegou, o super.
 * true = a tecla foi usada aqui.
 */
internal fun MainActivity.teclaDaHome(event: KeyEvent): Boolean {
    if (dimmer.key(event)) return true   // home escurecida: a 1ª tecla só acorda
    // Tecla durante a abertura com a logo: a logo sai na hora e a tecla segue para a HOME.
    if (event.action == KeyEvent.ACTION_DOWN && SplashOverlay.showing(this)) SplashOverlay.dismiss(this)
    // Quem já apertou uma tecla escolheu onde está: o foco inicial na cruz (1º desenho, que chega depois dos apps)
    // não tira o foco de onde a pessoa foi (25/11/2026, TodoBotaoFazAlgoTest: "Buscar" perdia o foco para a cruz).
    if (event.action == KeyEvent.ACTION_DOWN) focoInicialNaTv = false
    if (teclaEngolida(event)) return true
    if (voltarDuplo(event)) return true   // Voltar duas vezes = protetor de tela (bloco 7 do clone)
    // Voltar no "Todos os apps" volta para a cruz (na cruz, Voltar não faz nada).
    // Com uma pasta aberta, Voltar fecha só a pasta (as prateleiras voltam com o foco nela).
    if (todosAbertos && event.keyCode == KeyEvent.KEYCODE_BACK) {
        if (event.action == KeyEvent.ACTION_UP) todosEstado.pastaAberta?.let { id -> todosEstado.pastaAberta = null; montarTodos(id) } ?: fecharTodos()
        return true
    }
    if (todosAbertos && telaTodos?.key(event) == true) return true   // OK curto abre, OK segurado = opções
    if (centralAoSegurarCima(event)) return true
    if (zapearRadio(event)) return true
    // Guiado (molde do Projectivy, 26/11/2026): a tecla MENU do controle abre as Configurações, como no dele.
    if (event.keyCode == KeyEvent.KEYCODE_MENU && ScreenStyle.guided(this)) {
        if (event.action == KeyEvent.ACTION_UP) startActivity(Intent(this, ConfigLauncherActivity::class.java))
        return true
    }
    return false
}

/**
 * Rádio na HOME (#1584, PLUI 2.26.10): com a NOSSA rádio tocando e o foco na pílula "Tocando agora", Esquerda/Direita trocam
 * para a favorita anterior/seguinte (Radios.vizinha) sem abrir a tela. Só consome a tecla nesse caso (podcast, apps de
 * terceiros, pílula sem foco e rádio sem favoritas seguem o D-pad normal). Por que: zapear de fundo como no rádio de carro.
 * Liga-se a: favoritas, OuvirServico (a mesma chamada do cartão da cruz; trocar de estação zera o atraso) e à pílula, que
 * muda de título pelo aviso da sessão. O leitor de tela ouve a estação nova (announceForAccessibility).
 */
internal fun MainActivity.zapearRadio(event: KeyEvent): Boolean {
    val passo = when (event.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> return false }
    if (!tocando.nosso || tocando.tipoNosso != "radio" || !tocando.pilula.hasFocus()) return false
    val favoritas = br.paulo.tvlauncher.listen.Radios.favoritas(this)
    val nova = br.paulo.tvlauncher.listen.Radios.vizinha(favoritas, tocando.titulo.text?.toString(), passo)
    if (favoritas.isEmpty() || nova == null) return false
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
        br.paulo.tvlauncher.OuvirServico.tocarRadio(this, nova)
        tocando.pilula.announceForAccessibility(getString(br.paulo.tvlauncher.resources.R.string.ra_zapear, nova.nome))
    }
    return true   // o ACTION_UP e a repetição também são engolidos: o foco não pula para o vizinho
}
