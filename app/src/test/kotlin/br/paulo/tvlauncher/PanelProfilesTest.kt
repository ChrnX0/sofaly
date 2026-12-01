package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.LocalProfiles
import br.paulo.tvlauncher.panel.PanelProfiles
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As rotas de perfil do painel (perfis sem conta Google, plano de 01/12/2026, PR 7): id desconhecido, id com "/" e conta
 * Google recusados, apagar sem a sessão elevada pede o PIN, criar com as travas da TV. A checagem do X-Painel no POST já
 * está no PainelSegurancaTest.
 */
class PanelProfilesTest {
    private val perfis = listOf("Ana@Gmail.com", "p-vo-x7k2")

    @Test fun perfilConhecidoSoDaListaDaTv() {
        // Conta Google sem diferença de maiúsculas (como antes), e sempre o texto da lista, nunca o do pedido.
        assertEquals("Ana@Gmail.com", PanelProfiles.perfilConhecido("ana@gmail.com", perfis))
        assertEquals("p-vo-x7k2", PanelProfiles.perfilConhecido(" p-vo-x7k2 ", perfis))
        assertEquals("p-vo-x7k2", PanelProfiles.perfilConhecido("P-VO-X7K2", perfis))
        // Desconhecido, vazio, caminho e controle: recusados (é a proteção do nome do arquivo da foto).
        assertNull(PanelProfiles.perfilConhecido("p-zz-0000", perfis))
        assertNull(PanelProfiles.perfilConhecido(null, perfis))
        assertNull(PanelProfiles.perfilConhecido("", perfis))
        assertNull(PanelProfiles.perfilConhecido("../p-vo-x7k2", perfis))
        assertNull(PanelProfiles.perfilConhecido("p-vo/x7k2", listOf("p-vo/x7k2")))
        assertNull(PanelProfiles.perfilConhecido("p-vo\\x7k2", listOf("p-vo\\x7k2")))
        assertNull(PanelProfiles.perfilConhecido("p-vo-x7k2\u0000", perfis))
        assertNull(PanelProfiles.perfilConhecido("p-vo-x7k2", emptyList()))
    }

    @Test fun apagarPerfilPedeSessaoElevadaAntesDeTudo() {
        // Sem a sessão elevada pede o PIN, mesmo com um id válido ou inválido (o mesmo padrão do tvApagar).
        assertEquals(PanelProfiles.PedidoPerfil.PrecisaPin, PanelProfiles.pedidoApagarPerfil("p-vo-x7k2", perfis, elevada = false))
        assertEquals(PanelProfiles.PedidoPerfil.PrecisaPin, PanelProfiles.pedidoApagarPerfil("x/y", perfis, elevada = false))
    }

    @Test fun apagarPerfilSoLocalEDestaTv() {
        assertEquals(PanelProfiles.PedidoPerfil.Ok("p-vo-x7k2"), PanelProfiles.pedidoApagarPerfil("p-vo-x7k2", perfis, elevada = true))
        // Id que não é desta TV, ou com "/": 404.
        assertEquals(404, (PanelProfiles.pedidoApagarPerfil("p-zz-0000", perfis, true) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        assertEquals(404, (PanelProfiles.pedidoApagarPerfil("p-vo/x7k2", perfis, true) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        assertEquals(404, (PanelProfiles.pedidoApagarPerfil(null, perfis, true) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        // Conta Google nunca é apagada pelo painel.
        val g = PanelProfiles.pedidoApagarPerfil("ana@gmail.com", perfis, true) as PanelProfiles.PedidoPerfil.Recusa
        assertEquals(403, g.codigo)
        assertEquals(PanelProfiles.PERFIL_SO_LOCAL, g.motivo)
        // Um id sem "@" que não tem o formato de perfil local (lista estranha) também não.
        assertEquals(403, (PanelProfiles.pedidoApagarPerfil("ana", listOf("ana"), true) as PanelProfiles.PedidoPerfil.Recusa).codigo)
    }

    @Test fun criarPerfilComAsTravasDaTv() {
        val livre = LocalProfiles.Gate.FREE
        assertEquals(PanelProfiles.PedidoPerfil.Ok("Vó"), PanelProfiles.pedidoCriarPerfil("Vó", livre, elevada = false, google = 1, locais = 0))
        // Modo visita: nunca, nem com a sessão elevada.
        assertEquals(409, (PanelProfiles.pedidoCriarPerfil("Vó", LocalProfiles.Gate.BLOCKED, true, 0, 0) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        // Perfil de criança ativo ou HOME trancada: o PIN de novo; com ele, cria.
        assertEquals(PanelProfiles.PedidoPerfil.PrecisaPin, PanelProfiles.pedidoCriarPerfil("Vó", LocalProfiles.Gate.PIN, false, 0, 0))
        assertEquals(PanelProfiles.PedidoPerfil.Ok("Vó"), PanelProfiles.pedidoCriarPerfil("Vó", LocalProfiles.Gate.PIN, true, 0, 0))
        // Nome vazio (o Perfil.limparNome devolve null).
        assertEquals(400, (PanelProfiles.pedidoCriarPerfil(null, livre, true, 0, 0) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        assertEquals(400, (PanelProfiles.pedidoCriarPerfil("  ", livre, true, 0, 0) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        // Cheio: MAX locais ou MAX_TOTAL no total.
        val cheio = PanelProfiles.pedidoCriarPerfil("Vó", livre, true, 0, LocalProfiles.MAX) as PanelProfiles.PedidoPerfil.Recusa
        assertEquals(PanelProfiles.PERFIL_CHEIO, cheio.motivo)
        assertEquals(409, (PanelProfiles.pedidoCriarPerfil("Vó", livre, true, LocalProfiles.MAX_TOTAL - 1, 1) as PanelProfiles.PedidoPerfil.Recusa).codigo)
        assertTrue(PanelProfiles.pedidoCriarPerfil("Vó", livre, true, LocalProfiles.MAX_TOTAL - 2, 1) is PanelProfiles.PedidoPerfil.Ok)
    }

    @Test fun perfilLocalNaoFicaSemNomePeloPainel() {
        // Revisão do PR 7: o vazio apagava o nome guardado e o "Apagar" mostrava "Apagar o perfil “”?" (sem tradução).
        assertEquals(PanelProfiles.PERFIL_NOME_INVALIDO, PanelProfiles.recusaNome("p-vo-x7k2", null))
        assertEquals(PanelProfiles.PERFIL_NOME_INVALIDO, PanelProfiles.recusaNome("p-vo-x7k2", " "))
        assertNull(PanelProfiles.recusaNome("p-vo-x7k2", "Vó"))
        // Conta Google: o vazio segue valendo (volta ao usuário do e-mail).
        assertNull(PanelProfiles.recusaNome("ana@gmail.com", null))
        assertNull(PanelProfiles.recusaNome("ana@gmail.com", "Ana"))
    }

    @Test fun apagarMostraONomeDaTvNuncaVazio() {
        // O /api/perfil manda "mostrar" (Perfil.nome, "Pessoa" num local sem nome) e o app.js usa no título do apagar.
        fun fonte(vararg c: String) = c.map(::File).first { it.isFile }.readText()
        val web = fonte("src/main/kotlin/br/paulo/tvlauncher/panel/PainelWeb.kt", "app/src/main/kotlin/br/paulo/tvlauncher/panel/PainelWeb.kt")
        val js = fonte("src/main/assets/painel/app.js", "app/src/main/assets/painel/app.js")
        assertTrue("o /api/perfil não manda \"mostrar\"", ".put(\"mostrar\", Perfil.nome(app, c))" in web)
        assertTrue("o /api/perfil/nome não recusa o vazio num perfil local", "PanelProfiles.recusaNome(" in web)
        assertTrue("o título do apagar não usa c.mostrar", "`Apagar o perfil “\${c.mostrar || " in js)
    }

    @Test fun motivosDosPerfisTemTraducaoNoPainel() {
        val en = listOf("src/main/assets/painel/i18n-en.js", "app/src/main/assets/painel/i18n-en.js").map(::File).first { it.isFile }.readText()
        for (m in listOf(PanelProfiles.PERFIL_DESCONHECIDO, PanelProfiles.PERFIL_SO_LOCAL, PanelProfiles.PERFIL_VISITA,
            PanelProfiles.PERFIL_CHEIO, PanelProfiles.PERFIL_NOME_INVALIDO)) assertTrue("sem tradução: $m", "\n\"$m\":" in en)
    }
}
