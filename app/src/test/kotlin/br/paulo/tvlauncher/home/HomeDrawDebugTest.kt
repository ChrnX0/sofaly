package br.paulo.tvlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O comando de medição da HOME (EXTRAS home_pecas): só peças conhecidas entram, e a lista vazia volta tudo. */
class HomeDrawDebugTest {
    @Test fun lePecasConhecidas() {
        assertEquals(setOf("sombra", "recorte"), HomeDrawDebug.ler(" Sombra, recorte ,nada,"))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler(null))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler(""))
    }

    /** As partes de "textos" e a camada do texto da troca de mundo (09/12/2026) chegam pelo adb. */
    @Test fun partesDosTextosECamada() {
        assertEquals(setOf("textos_linha", "textos_cards", "textos_outros"), HomeDrawDebug.ler("textos_linha,textos_cards,textos_outros"))
        assertEquals(setOf("texto_camada"), HomeDrawDebug.ler("texto_camada", HomeDrawDebug.REDUCOES))
    }

    /** Um texto de fora da linha por número (`fora_<n>`, 10/12/2026); só nas peças, não nas reduções. */
    @Test fun textoDeForaPorNumero() {
        assertEquals(setOf("fora_0", "fora_12"), HomeDrawDebug.ler("fora_0, FORA_12, fora_, fora_x, fora_1234"))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler("fora_0", HomeDrawDebug.REDUCOES))
    }

    @Test fun listaVaziaVoltaTudo() {
        var refez = 0
        HomeDrawDebug.aoMudar = { refez++ }
        try {
            assertTrue(HomeDrawDebug.comando("fundo,sombra_texto").startsWith("desligadas=fundo,sombra_texto"))
            assertEquals(setOf("fundo", "sombra_texto"), HomeDrawDebug.desligadas)
            assertTrue(HomeDrawDebug.comando("", "sombra_foco, nada").contains("reducoes=sombra_foco"))
            assertEquals(setOf("sombra_foco"), HomeDrawDebug.reducoes)
            assertTrue(HomeDrawDebug.comando("").startsWith("desligadas=nenhuma"))
            assertEquals(emptySet<String>(), HomeDrawDebug.reducoes)
            assertEquals(emptySet<String>(), HomeDrawDebug.desligadas)
            assertEquals("a HOME se refaz a cada troca", 3, refez)
        } finally { HomeDrawDebug.aoMudar = null; HomeDrawDebug.comando(null) }
    }

    /** A camada dos textos de fora da linha (10/12/2026) é uma redução, não uma peça. */
    @Test fun camadaDosTextosDeFora() {
        assertEquals(setOf("camada_fora"), HomeDrawDebug.ler("camada_fora", HomeDrawDebug.REDUCOES))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler("camada_fora"))
    }

    /** As reduções da rolagem ◀▶ (10/12/2026) são reduções, não peças. */
    @Test fun reducoesDaRolagem() {
        assertEquals(setOf("sem_paralaxe", "capa_sem_zoom", "camada_nomes"),
            HomeDrawDebug.ler("sem_paralaxe,capa_sem_zoom,camada_nomes", HomeDrawDebug.REDUCOES))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler("camada_nomes"))
    }

    /** Os suspeitos do menu de lista (23/12/2026) são reduções, não peças. */
    @Test fun reducoesDoMenuDeLista() {
        val nomes = setOf("lista_sem_sombra", "lista_sem_borda", "lista_camada", "lista_so_muda", "lista_rolar_se_muda")
        assertEquals(nomes, HomeDrawDebug.ler(nomes.joinToString(","), HomeDrawDebug.REDUCOES))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler("lista_camada"))
    }

    /** As reduções de "Todos os apps" (apps_*) saíram em 10/12/2026: chave antiga é ignorada. */
    @Test fun reducoesDosAppsSairam() {
        assertEquals(emptySet<String>(),
            HomeDrawDebug.ler("apps_recorte_antigo,apps_sem_banner,apps_meia_altura", HomeDrawDebug.REDUCOES))
    }

    @Test fun subirCpuEReducao() {
        assertEquals(br.paulo.tvlauncher.observer.RenderHint.SUBIR, "subir_cpu")
        assertEquals(setOf("subir_cpu"), HomeDrawDebug.ler("subir_cpu", HomeDrawDebug.REDUCOES))
        assertEquals(emptySet<String>(), HomeDrawDebug.ler("subir_cpu"))   // não é peça
    }

    /** O período do home_quadros (10/12/2026): 5 s sem pedido, sempre entre 1 e 30. */
    @Test fun fundoMenorEReducao() {
        assertEquals(setOf("fundo_metade", "fundo_quarto"), HomeDrawDebug.ler("fundo_metade,fundo_quarto", HomeDrawDebug.REDUCOES))
        assertEquals(1, HomeDrawDebug.divisorDoFundo(emptySet()))
        assertEquals(2, HomeDrawDebug.divisorDoFundo(setOf("fundo_metade")))
        assertEquals(4, HomeDrawDebug.divisorDoFundo(setOf("fundo_metade", "fundo_quarto")))
    }

    @Test fun periodoDoCensoDeQuadros() {
        assertEquals(5, HomeFrameCensus.segundos(null))
        assertEquals(1, HomeFrameCensus.segundos(0))
        assertEquals(30, HomeFrameCensus.segundos(999))
        assertEquals(8, HomeFrameCensus.segundos(8))
    }
}
