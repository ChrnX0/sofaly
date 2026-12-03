package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.Planos.Plano
import br.paulo.tvlauncher.settings.Planos.Recurso
import br.paulo.tvlauncher.settings.Tema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlanosTest {
    @Test fun vendaDesligadaNaoBloqueiaNada() = assertFalse("ligar a venda é decisão do Paulo", Planos.VENDA_ATIVA)

    /** A venda só liga com a build da Play E a chave -Pvenda; a Play de hoje (teste fechado) sai sem venda. */
    @Test fun vendaPrecisaDaPlayEDaChave() {
        assertFalse(Planos.vendaLigada(play = true, venda = false))
        assertFalse(Planos.vendaLigada(play = false, venda = true))
        assertFalse(Planos.vendaLigada(play = false, venda = false))
        assertTrue(Planos.vendaLigada(play = true, venda = true))
    }

    /** Sem a chave -Pvenda o BuildConfig sai com VENDA_PLAY = false (a chave é lida em resources/build.gradle.kts). */
    @Test fun chaveDaVendaNasceDesligada() {
        val g = java.io.File(br.paulo.tvlauncher.CodeSource.repo, "resources/build.gradle.kts").readText()
        assertTrue(g.contains("\"VENDA_PLAY\", \"boolean\" to (play && project.hasProperty(\"venda\")).toString()"))
    }

    @Test fun ultraTemTudoEBasicoNadaPago() {
        Recurso.values().forEach { assertTrue(Planos.permite(Plano.ULTRA, it)); assertFalse(it.name, Planos.permite(Plano.BASICO, it)) }
    }

    @Test fun divisaoDoDoc() {
        assertTrue(Planos.permite(Plano.PRO, Recurso.IPTV_VARIAS_LISTAS))
        assertFalse(Planos.permite(Plano.PRO, Recurso.CLIMA_3_MODELOS))
        assertFalse(Planos.permite(Plano.BASICO, Recurso.FICHAS_TMDB))
        assertEquals(1, Planos.listasIptv(Plano.BASICO)); assertEquals(3, Planos.tvsPorCompra(Plano.ULTRA))
        assertEquals(Recurso.values().size, Planos.MINIMO.size)   // todo recurso tem dono
    }

    /** Degraus 3 e 4 (Paulo, 17/11/2026): Pro o que a TV faz sozinha; Ultra o que tem custo no servidor. */
    @Test fun divisaoDosDegraus3e4() {
        for (r in listOf(Recurso.FAMILIA_LINK, Recurso.RECADO_VIDEO, Recurso.SOM_NO_FONE, Recurso.CONTINUAR_OUTRA_TV, Recurso.PLUGINS))
            assertEquals(r.name, Plano.PRO, Planos.MINIMO[r])
        for (r in listOf(Recurso.VARIAS_CASAS, Recurso.SESSAO_JUNTO, Recurso.SERVIDOR_SOFALY))
            assertEquals(r.name, Plano.ULTRA, Planos.MINIMO[r])
    }

    /** Fontes de dados (Paulo, 19/11/2026): grátis no Básico, pago a partir do Pro, o mais especial no Ultra. */
    @Test fun fontesPagas() {
        for (r in listOf(Recurso.FICHAS_TMDB, Recurso.CLIMA_PRO, Recurso.SIMKL_NOTA_TODOS)) assertEquals(r.name, Plano.PRO, Planos.MINIMO[r])
        assertEquals(Plano.ULTRA, Planos.MINIMO[Recurso.CLIMA_3_MODELOS])
    }

    /** Meu fundo (foto, GIF ou vídeo da pessoa) é do Básico (Paulo, 01/12/2026); o plugin de fundo segue Pro. */
    @Test fun meuFundoNoBasico() {
        assertTrue(Tema.MEU.name in Planos.TEMAS_BASICO)
        assertFalse(Tema.PLUGIN.name in Planos.TEMAS_BASICO)
        assertEquals(Plano.PRO, Planos.MINIMO[Recurso.PLUGINS])
    }

    /** TEMAS_BASICO guarda o tema pelo nome (Planos mora no :system, abaixo do :ui do Tema): cada nome tem que existir. */
    @Test fun temasDoBasicoExistem() {
        for (t in Planos.TEMAS_BASICO) assertTrue("tema $t não existe em Tema", Tema.values().any { it.name == t })
    }

    /**
     * A promessa pública do Paulo (01/12/2026): "o que é grátis continua grátis". Esta é a lista do que o Básico tem
     * hoje; nada dela pode passar para o Pro ou o Ultra. Se este teste falhou porque um item saiu do Básico, a mudança
     * quebra a promessa: desfaça. Se falhou porque o Básico GANHOU algo, acrescente aqui (a lista só cresce).
     */
    @Test fun promessaDoBasico() {
        val promessa = "promessa do Paulo de 01/12/2026: o que é grátis continua grátis, nada do Básico vai para um plano pago"
        val temasHoje = setOf("ESCURO", "GALERIA", "CEU", "MEU")
        // Recursos com plano mínimo Básico (ou sem linha em MINIMO) em 01/12/2026: nenhum ainda. O resto do Básico
        // (tela inicial, protetor, despertador, player, rádios...) nem passa por Planos.Recurso.
        val recursosHoje = emptySet<String>()
        for (t in temasHoje) assertTrue("tema $t saiu do Básico: $promessa", t in Planos.TEMAS_BASICO)
        for (r in recursosHoje) {
            val rec = Recurso.values().firstOrNull { it.name == r }
            assertTrue("recurso $r sumiu: $promessa", rec != null)
            assertTrue("recurso $r saiu do Básico: $promessa", Planos.permite(Plano.BASICO, rec!!))
        }
        assertTrue("o Básico tem 1 lista de IPTV: $promessa", Planos.listasIptv(Plano.BASICO) >= 1)
        // A lista só cresce: o que entrar no Básico entra aqui também, para ficar protegido.
        val temasAgora = Planos.TEMAS_BASICO - temasHoje
        assertTrue("o Básico ganhou $temasAgora: acrescente em temasHoje", temasAgora.isEmpty())
        val recursosAgora = Recurso.values().filter { Planos.permite(Plano.BASICO, it) }.map { it.name }.toSet() - recursosHoje
        assertTrue("o Básico ganhou $recursosAgora: acrescente em recursosHoje", recursosAgora.isEmpty())
    }

    /** Toda função paga dos degraus 3 e 4 que já existe na TV tem a trava ligada em algum lugar do código. */
    @Test fun travasLigadas() {
        val codigo = CodeSource.all().filter { it.name != "Planos.kt" }
            .joinToString("\n") { it.readText() }
        for (r in listOf(Recurso.FAMILIA_LINK, Recurso.RECADO_VIDEO, Recurso.SOM_NO_FONE, Recurso.CONTINUAR_OUTRA_TV,
            Recurso.PLUGINS, Recurso.SESSAO_JUNTO))
            assertTrue("sem trava: ${r.name}", codigo.contains("Planos.Recurso.${r.name}"))
    }

    /**
     * Paulo (01/12/2026): o que está na tabela mas nenhuma tela confere fica marcado "ainda não aplicado". Este teste
     * mantém a marca honesta: recurso conferido no código sai da lista; recurso novo sem conferência entra nela.
     */
    @Test fun naoAplicadoBateComOCodigo() {
        val codigo = CodeSource.all().filter { it.name != "Planos.kt" }.joinToString("\n") { it.readText() }
        val conferido = Recurso.values().filter { Regex("""\bRecurso\.${it.name}\b""").containsMatchIn(codigo) }.toSet()
        assertEquals(Recurso.values().toSet() - conferido, Planos.NAO_APLICADO)
        assertTrue("texto do adb mostra a marca", Planos.texto(Plano.BASICO).contains("TEMAS_TODOS: PRO ainda não aplicado"))
    }
}
