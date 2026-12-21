package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.resources.R

/**
 * O motivo de [PainelApps.ocultar]/[PainelApps.desinstalar] vem em português porque o painel o traduz do lado dele
 * (i18n-*.js). Na TV ele aparecia cru no meio de uma frase traduzida ("Netflix を凍結できません: o Android recusou";
 * caça 02/12/2026, ângulo idiomas). [kind] classifica o texto (puro, AppFailureReasonTest) e [onTv] devolve o motivo no
 * idioma da TV. Fica fora do PainelApps porque aquele objeto cria um LruCache ao carregar (não roda em teste de JVM).
 */
object AppFailureReason {
    enum class Kind { NOT_FOUND, PROTECTED, WIFI, NO_OWNER, NO_OWNER_NOR_SHELL, NO_ANSWER, REFUSED }

    fun kind(text: String): Kind = when {
        text.startsWith("app não encontrado") -> Kind.NOT_FOUND
        "não pode ser" in text -> Kind.PROTECTED
        "Wi-Fi" in text -> Kind.WIFI
        "acesso avançado" in text -> Kind.NO_OWNER_NOR_SHELL
        "Device Owner" in text -> Kind.NO_OWNER
        "não respondeu" in text -> Kind.NO_ANSWER
        else -> Kind.REFUSED
    }

    fun onTv(ctx: Context, text: String): String = ctx.getString(when (kind(text)) {
        Kind.NOT_FOUND -> R.string.mo_nao_encontrado
        Kind.PROTECTED -> R.string.mo_protegido
        Kind.WIFI -> R.string.mo_wifi
        Kind.NO_OWNER -> R.string.mo_sem_dono
        Kind.NO_OWNER_NOR_SHELL -> R.string.mo_sem_dono_shell
        Kind.NO_ANSWER -> R.string.mo_sem_resposta
        Kind.REFUSED -> R.string.mo_recusou
    })
}
