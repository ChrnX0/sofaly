package br.paulo.tvlauncher.telas

import android.app.Activity
import android.view.View
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowActivity

/**
 * `currentFocus` como na TV (caça 02/12/2026). O Robolectric troca o Activity.getCurrentFocus por um campo que só muda com
 * setCurrentFocus, então nos testes ele era SEMPRE null. A HOME, ao refazer a barra (tique de 1 min, clima chegando), lê
 * "ninguém com o foco" e põe o foco na barra: o teste que tinha acabado de focar Perfil, Gemini ou o relógio via o foco
 * pular ("não pega o foco ... foco agora=null"), só quando o tique caía no meio, por isso ia e voltava no CI. Na TV o
 * PhoneWindow devolve decorView.findFocus(); aqui também. Ligado pelo robolectric.properties deste pacote.
 */
@Implements(Activity::class)
class FocoRealShadow : ShadowActivity() {
    @RealObject private lateinit var atividade: Activity

    @Implementation
    override fun getCurrentFocus(): View? = atividade.window?.decorView?.findFocus()
}
