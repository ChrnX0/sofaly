package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.family.LocalProfiles

/**
 * As regras das rotas de perfil do painel (perfis sem conta Google, plano de 01/12/2026, PR 7), puras e testadas em
 * PanelProfilesTest: o PainelWeb não tem harness de rota, então a decisão (quem passa, quem pede o PIN, quem é recusado e
 * com qual código) mora aqui, e o PainelWeb só executa. Fora do PainelHttp de propósito: o PainelHttp compila sozinho
 * no scripts/testes-puros.sh, e o LocalProfiles traz o PerfilDados, que conhece o Context do Android.
 */
object PanelProfiles {
    /** O que o painel faz com um pedido sobre um perfil ([pedidoApagarPerfil], [pedidoCriarPerfil]). */
    sealed class PedidoPerfil {
        /** Pode seguir. [valor] = o id do perfil (apagar) ou o nome já limpo (criar). */
        data class Ok(val valor: String) : PedidoPerfil()
        /** Recusa com este código HTTP e o motivo (texto do painel, em português: tem linha nos i18n-*.js). */
        data class Recusa(val codigo: Int, val motivo: String) : PedidoPerfil()
        /** Falta a sessão elevada: o painel pede o PIN de novo (precisaPin(), o mesmo do tvApagar). */
        object PrecisaPin : PedidoPerfil()
    }

    const val PERFIL_DESCONHECIDO = "esse perfil não está nesta TV"
    const val PERFIL_SO_LOCAL = "só um perfil sem conta Google pode ser apagado aqui"
    const val PERFIL_VISITA = "em modo visita não se cria perfil"
    const val PERFIL_CHEIO = "a TV já tem o máximo de perfis"
    const val PERFIL_NOME_INVALIDO = "nome inválido"

    /**
     * O perfil que o navegador pediu, como a TV o conhece (null = não é um perfil desta TV). Por quê: o nome do arquivo
     * da foto e as chaves dos dados saem do id, então só um id que já está em [perfis] (Perfil.perfis: contas Google e
     * perfis locais) passa; nada que venha do navegador vira caminho. Como: conta Google sem diferença de maiúsculas
     * (como antes), e devolve o texto da lista, nunca o do pedido; recusa de cara barra, contrabarra e controle.
     */
    fun perfilConhecido(pedido: String?, perfis: Collection<String>): String? {
        val p = pedido?.trim().orEmpty()
        if (p.isEmpty() || p.length > 254 || p.any { it == '/' || it == '\\' || it < ' ' }) return null
        return perfis.firstOrNull { it.equals(p, ignoreCase = true) }
    }

    /**
     * Apagar um perfil pelo painel (POST /api/profile/delete). Nesta ordem: sem a sessão elevada pede o PIN (o mesmo
     * padrão do tvApagar, antes de olhar o pedido); um id que não é desta TV é 404; uma conta Google nunca é apagada
     * aqui (só [LocalProfiles.isLocal]).
     */
    fun pedidoApagarPerfil(pedido: String?, perfis: Collection<String>, elevada: Boolean): PedidoPerfil {
        if (!elevada) return PedidoPerfil.PrecisaPin
        val id = perfilConhecido(pedido, perfis) ?: return PedidoPerfil.Recusa(404, PERFIL_DESCONHECIDO)
        if (!LocalProfiles.isLocal(id)) return PedidoPerfil.Recusa(403, PERFIL_SO_LOCAL)
        return PedidoPerfil.Ok(id)
    }

    /**
     * Renomear pelo painel (POST /api/perfil/nome): o motivo da recusa, ou null = pode guardar. Um perfil local não fica
     * sem nome (como o quadro de renomear da TV): o vazio apagaria o nome guardado e a pessoa sumiria do painel como
     * "“”" (e na TV como "Pessoa"). Numa conta Google o vazio segue valendo: volta ao usuário do e-mail.
     * [nomeLimpo] = o nome já passado pelo Perfil.limparNome (null = vazio).
     */
    fun recusaNome(conta: String, nomeLimpo: String?): String? =
        if (LocalProfiles.isLocal(conta) && nomeLimpo.isNullOrBlank()) PERFIL_NOME_INVALIDO else null

    /**
     * Criar um perfil local pelo painel (POST /api/profile/create), com as mesmas travas da TV ([LocalProfiles.createGate]):
     * modo visita não cria; perfil de criança ativo ou HOME trancada pedem o PIN (aqui: a sessão elevada). [nomeLimpo] =
     * o nome já passado pelo Perfil.limparNome (null = vazio ou inválido). [google]/[locais] = quantos já existem.
     */
    fun pedidoCriarPerfil(nomeLimpo: String?, gate: LocalProfiles.Gate, elevada: Boolean, google: Int, locais: Int): PedidoPerfil {
        if (gate == LocalProfiles.Gate.BLOCKED) return PedidoPerfil.Recusa(409, PERFIL_VISITA)
        if (gate == LocalProfiles.Gate.PIN && !elevada) return PedidoPerfil.PrecisaPin
        if (nomeLimpo.isNullOrBlank()) return PedidoPerfil.Recusa(400, PERFIL_NOME_INVALIDO)
        if (!LocalProfiles.canCreate(google, locais)) return PedidoPerfil.Recusa(409, PERFIL_CHEIO)
        return PedidoPerfil.Ok(nomeLimpo)
    }
}
