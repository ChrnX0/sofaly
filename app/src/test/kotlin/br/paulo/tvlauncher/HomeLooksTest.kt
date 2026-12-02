package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeLooks
import br.paulo.tvlauncher.home.HomeLooks.Look
import br.paulo.tvlauncher.home.StripBackground
import br.paulo.tvlauncher.home.StripHome
import br.paulo.tvlauncher.settings.FocusStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Visuais prontos (onda B, 25/11/2026): o de fábrica bate com os padrões de cada peça, e o "Como estava" volta igual. */
class HomeLooksTest {
    @Test fun tvNovaApareceComoSofaly() = assertEquals(Look.SOFALY, HomeLooks.Rules.atual { null })

    @Test fun sofalyEhOPadraoDeCadaPeca() {
        val d = StripHome.DEFAULT
        val v = Look.SOFALY.valores
        assertEquals(StripBackground.resolve(-1).ordinal, v[StripBackground.KEY])
        assertEquals(d.format.ordinal, v[StripHome.KEY_FORMAT]); assertEquals(d.size.ordinal, v[StripHome.KEY_SIZE])
        assertEquals(d.gap.ordinal, v[StripHome.KEY_GAP]); assertEquals(d.corners.ordinal, v[StripHome.KEY_CORNERS])
        assertEquals(if (d.glass) 1 else 0, v[StripHome.KEY_GLASS]); assertEquals(if (d.name) 1 else 0, v[StripHome.KEY_NAME])
        assertEquals(d.own.ordinal, v[StripHome.KEY_OWN]); assertEquals(d.mood.ordinal, v[StripHome.KEY_MOOD])
        assertEquals(d.worldAnim.ordinal, v[StripHome.KEY_WORLD_ANIM])
        // O foco sem escolha agora vem do tema do sistema (SystemLook, 28/11/2026); o visual Sofaly da cruz segue com o anel.
        assertEquals(FocusStyle.RING.ordinal, v[FocusStyle.KEY])
    }

    @Test fun cadaVisualMexeNasMesmasChavesEEhDiferente() {
        for (l in Look.entries) assertEquals(l.name, HomeLooks.CHAVES, l.valores.keys)
        assertEquals(Look.entries.size, Look.entries.map { it.valores }.toSet().size)
    }

    @Test fun reconheceCadaVisualGravado() {
        for (l in Look.entries) assertEquals(l, HomeLooks.Rules.atual { l.valores[it] })
    }

    @Test fun umaPecaMexidaAMaoNaoEhNenhumVisual() {
        val v = Look.NIGHT.valores + (StripHome.KEY_SIZE to StripHome.Size.LARGE.ordinal)
        assertNull(HomeLooks.Rules.atual { v[it] })
    }

    @Test fun fotoGuardaChaveQueNuncaFoiGravada() {
        val gravado = mapOf(StripHome.KEY_OWN to 1)
        val f = HomeLooks.Rules.foto { gravado[it] }
        assertEquals(1, f[StripHome.KEY_OWN]); assertNull(f[StripBackground.KEY]); assertEquals(HomeLooks.CHAVES, f.keys)
    }

    /** Com perfil ativo, a foto guarda também o foco próprio dele, para o "Como estava" devolver (caça 02/12/2026). */
    @Test fun fotoGuardaOFocoDoPerfil() {
        val gravado = mapOf(FocusStyle.chaveDoPerfil("ana") to FocusStyle.LINE.ordinal)
        val f = HomeLooks.Rules.foto("ana") { gravado[it] }
        assertEquals(HomeLooks.CHAVES + "focus_style@ana", f.keys)
        assertEquals(FocusStyle.LINE.ordinal, f["focus_style@ana"])
        assertNull(HomeLooks.Rules.foto("bia") { gravado[it] }["focus_style@bia"])   // nunca escolheu: o desfazer apaga
    }

    /** No perfil com foco próprio, o visual atual é o do foco que vale nele, não o da chave de todos (caça 02/12/2026). */
    @Test fun atualUsaOFocoDoPerfil() {
        val ana = FocusStyle.chaveDoPerfil("ana")
        // Todos no Fácil (quadro); a Ana escolheu o Fio, que é o foco do Mínimo.
        val gravado = Look.MINIMAL.valores + (FocusStyle.KEY to FocusStyle.BOX.ordinal) + (ana to FocusStyle.LINE.ordinal)
        assertEquals(Look.MINIMAL, HomeLooks.Rules.atual("ana") { gravado[it] })
        assertNull(HomeLooks.Rules.atual { gravado[it] })   // sem perfil vale o quadro de todos: nenhum visual
        // -1 ou sem chave = herda o de todos.
        val herda = Look.EASY.valores + (ana to -1)
        assertEquals(Look.EASY, HomeLooks.Rules.atual("ana") { herda[it] })
        assertEquals(Look.EASY, HomeLooks.Rules.atual("bia") { herda[it] })
        // "O do tema" (DO_TEMA) não é escolha de visual nenhum.
        assertNull(HomeLooks.Rules.atual("ana") { (Look.EASY.valores + (ana to FocusStyle.DO_TEMA))[it] })
    }

    /** Perfil trocado depois da 1ª foto: o foco do perfil novo entra com o valor de agora; o que já estava não muda. */
    @Test fun completarFotoJuntaOFocoDoPerfilNovo() {
        val foto = HomeLooks.Rules.foto("ana") { if (it == "focus_style@ana") FocusStyle.LINE.ordinal else null }
        val agora = mapOf("focus_style@bia" to FocusStyle.BOX.ordinal, "focus_style@ana" to FocusStyle.RING.ordinal)
        val f = HomeLooks.Rules.completarFoto(foto, "bia") { agora[it] }
        assertEquals(FocusStyle.BOX.ordinal, f["focus_style@bia"])
        assertEquals(FocusStyle.LINE.ordinal, f["focus_style@ana"])   // a da Ana fica como estava na 1ª foto
        val semChave = HomeLooks.Rules.completarFoto(foto, "caio") { null }
        assertEquals(true, "focus_style@caio" in semChave); assertNull(semChave["focus_style@caio"])   // o desfazer apaga
        assertEquals(foto, HomeLooks.Rules.completarFoto(foto, "") { agora[it] })
    }
}
