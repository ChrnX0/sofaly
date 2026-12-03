package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.AppFailureReason.Kind
import br.paulo.tvlauncher.listen.Podcasts
import org.junit.Assert.assertEquals
import org.junit.Test
import br.paulo.tvlauncher.panel.AppFailureReason

/**
 * Caça 02/12/2026 (ângulo idiomas): os motivos em português de ocultar/desinstalar um app e de seguir um podcast viram
 * um tipo que a TV mostra no idioma dela. Cada texto que o código devolve hoje tem de cair no tipo certo.
 */
class AppFailureReasonTest {
    @Test
    fun cadaMotivoDoPainelAppsTemTipo() {
        val casos = mapOf(
            "app não encontrado" to Kind.NOT_FOUND,
            "este app não pode ser ocultado (o sistema ou o launcher dependem dele)" to Kind.PROTECTED,
            "este app não pode ser desinstalado (é do sistema ou protegido)" to Kind.PROTECTED,
            "este app criou a rede Wi-Fi salva da casa: ocultar apagaria a rede" to Kind.WIFI,
            "o Android recusou" to Kind.REFUSED,
            "o Android recusou (sem Device Owner, precisa do shell próprio pareado)" to Kind.NO_OWNER_NOR_SHELL,
            "o launcher não é mais o dono do aparelho (Device Owner)" to Kind.NO_OWNER,
            "o Android pediu confirmação na TV (o launcher deixou de ser Device Owner?)" to Kind.NO_OWNER,
            "o Android não respondeu em 60 s" to Kind.NO_ANSWER,
            "o Android recusou: status 1" to Kind.REFUSED,
            "erro: SecurityException" to Kind.REFUSED,
        )
        casos.forEach { (texto, tipo) -> assertEquals(texto, tipo, AppFailureReason.kind(texto)) }
    }

    @Test
    fun cadaMotivoDoPodcastTemTipo() {
        val casos = mapOf(
            "endereço inválido" to (Podcasts.Falha.ENDERECO to null),
            "endereço não existe" to (Podcasts.Falha.ENDERECO to null),
            "endereço da própria TV não é aceito" to (Podcasts.Falha.ENDERECO to null),
            "redirecionamento sem destino" to (Podcasts.Falha.ENDERECO to null),
            "redirecionamentos demais" to (Podcasts.Falha.ENDERECO to null),
            "o servidor respondeu 404" to (Podcasts.Falha.SERVIDOR to 404),
            "o servidor demorou demais" to (Podcasts.Falha.REDE to null),
            "não é um feed de podcast" to (Podcasts.Falha.NAO_E_FEED to null),
            "a conexão caiu no meio do feed" to (Podcasts.Falha.REDE to null),
            "UnknownHostException" to (Podcasts.Falha.REDE to null),
            "limite de 200 podcasts" to (Podcasts.Falha.LIMITE to 200),
            "sem resposta" to (Podcasts.Falha.REDE to null),
        )
        casos.forEach { (texto, esperado) -> assertEquals(texto, esperado, Podcasts.falha(texto)) }
        assertEquals(Podcasts.Falha.REDE to null, Podcasts.falha(null))
    }
}
