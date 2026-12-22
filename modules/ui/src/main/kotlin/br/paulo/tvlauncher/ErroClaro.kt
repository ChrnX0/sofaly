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

    /**
     * Frases que o código devolve em português (o painel web usa o texto como chave de tradução, por isso não mudam).
     * Na TV viram a frase no idioma do app. Exato ou por prefixo.
     */
    private val FRASES_EXATAS = mapOf(
        "a chave da API tem só letras e números (16 a 64)" to R.string.em_chave_api,
        "falta usuário ou senha" to R.string.em_falta_login,
        "no máximo 3 servidores reserva" to R.string.em_max_reservas,
        "o link da lista precisa começar com http:// ou https://" to R.string.em_link_http,
        "o link do guia precisa começar com http:// ou https://" to R.string.em_link_http,
        "o link do guia extra precisa começar com http:// ou https://" to R.string.em_link_http,
        "servidor inválido" to R.string.em_servidor_invalido,
        "a conta não existe mais" to R.string.em_conta_sumiu,
        "é o mesmo endereço" to R.string.em_mesmo_endereco,
        "aceite os termos das listas na TV antes de cadastrar" to R.string.em_aceite_termos,
        "já há 8 contas; apague uma antes" to R.string.em_limite_contas,
        "nome de cidade inválido" to R.string.em_cidade_invalida,
        "cidade não encontrada" to R.string.em_cidade_nao_achada,
        "não achei essa cidade na lista" to R.string.em_cidade_nao_achada,
        "número inválido" to R.string.em_numero_invalido,
        "CEP não encontrado (ou sem internet)" to R.string.em_cep_nao_achado,
        "não achei esse endereço no mapa" to R.string.em_endereco_nao_achado,
        "o endereço do Home Assistant não existe na rede: confira o endereço" to R.string.em_ha_endereco,
        "a TV está sem rede: confira o Wi-Fi" to R.string.em_ha_sem_rede,
        "o Home Assistant demorou demais para responder: confira se ele está ligado" to R.string.em_ha_demorou,
        "o Home Assistant não atendeu: confira se ele está ligado e se o endereço está certo" to R.string.em_ha_nao_atendeu,
        "não consegui abrir a conexão segura com o Home Assistant: confira o endereço" to R.string.em_ha_segura,
        "o Home Assistant recusou a chave de acesso: crie outra nele e salve de novo" to R.string.em_ha_chave,
        "não consegui gravar" to R.string.erro_gravacao,
        "não consegui gravar a legenda" to R.string.erro_gravacao,
        "não consegui gravar a legenda original" to R.string.erro_gravacao,
    )
    private val FRASES_PREFIXO = listOf(
        "servidor reserva inválido" to R.string.em_servidor_invalido,
        "CEP inválido" to R.string.em_cep_invalido,
    )

    /**
     * O motivo de uma falha para mostrar na TV: a frase conhecida no idioma do app; senão o motivo geral de [texto].
     * Nunca devolve mensagem crua de exceção, nem "null" quando a exceção não tem mensagem.
     */
    fun mensagem(ctx: Context, e: Throwable): String {
        val m = e.message?.trim().orEmpty()
        val id = FRASES_EXATAS[m] ?: FRASES_PREFIXO.firstOrNull { m.startsWith(it.first) }?.second
        return if (id != null) ctx.getString(id) else texto(ctx, e)
    }
}
