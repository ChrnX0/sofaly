package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.ErroMotivo.Motivo
import br.paulo.tvlauncher.resources.R

/**
 * Motivo em linguagem simples para mostrar na tela no lugar do nome da exceção ("IOException", "FileNotFoundException").
 * Porquê: a tela do backup noturno mostrava "não consegui gravar na TV (IOException)" — ninguém sabe o que fazer com isso.
 * Para quê: quem olha a tela entende se falta espaço, se o pendrive saiu, se faltou permissão ou rede.
 * Como: a classificação é de ErroMotivo (:core, também usada pelo painel); aqui cada motivo vira o texto nas línguas do app.
 * O detalhe técnico continua no Log e no Diagnóstico (RegistroErros), nunca na tela.
 */
object ErroClaro {
    fun classificar(e: Throwable): Motivo = ErroMotivo.classificar(e)

    private fun recurso(m: Motivo) = when (m) {
        Motivo.SEM_ESPACO -> R.string.erro_sem_espaco
        Motivo.SEM_DESTINO -> R.string.erro_sem_destino
        Motivo.SEM_PERMISSAO -> R.string.erro_sem_permissao
        Motivo.SEM_REDE -> R.string.erro_sem_rede
        Motivo.GRAVACAO -> R.string.erro_gravacao
        Motivo.INESPERADO -> R.string.erro_inesperado
    }

    /** O motivo, no idioma do app. */
    fun texto(ctx: Context, e: Throwable): String = ctx.getString(recurso(classificar(e)))
}
