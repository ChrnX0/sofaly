package br.paulo.tvlauncher.home

import android.view.View
import br.paulo.tvlauncher.FineTuneActivity

/**
 * A HOME só se mexe sozinha quando está na frente (Sala, 23/12/2026).
 *
 * Porquê: com o menu do OK longo aberto, o ícone do mundo e a descrição que rola continuavam pedindo quadros. A cada um a
 * tela inteira era refeita atrás do menu, e o menu perdia até 36% dos quadros; com a HOME parada, cerca de 1%.
 * Como: qualquer janela que toma o foco (menu, caixa, painel do sistema) pausa os movimentos contínuos no lugar em que
 * estão, e eles seguem dali quando ela fecha. Exceção: o Ajuste fino, que mostra a HOME se mexendo de propósito.
 */
internal fun View.naFrente(): Boolean = hasWindowFocus() || FineTuneActivity.aberto
