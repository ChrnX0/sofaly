package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.family.Classificacao
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.IdadesTmdb
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Serie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * Checklist (Filmes e Séries, modo infantil com idade máxima, 03/12/2026), sem a TV: `IdadesTmdb` não tinha teste.
 * É ele que decide o que a criança vê em Filmes e Séries (e na voz, na IA e na busca): idade guardada até o máximo
 * aparece de qualquer categoria; acima do máximo não aparece nem em categoria infantil; sem classificação só vale
 * a categoria marcada como infantil; categoria adulta nunca aparece; sem modo infantil (ou sem idade máxima) o filtro
 * por idade não vale (null).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class IdadesTmdbTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun limpar() {
        File(PlayerArmazem.pasta(ctx), "idades.json").delete()
        PlayerArmazem.definirParental(ctx, ControleParental.Regras())
    }

    private fun idadesGuardadas(json: String) = File(PlayerArmazem.pasta(ctx), "idades.json").writeText(json)

    private fun infantil(max: Int, infantis: Set<String> = setOf("Infantil")) =
        PlayerArmazem.definirParental(ctx, ControleParental.Regras(infantil = true, infantis = infantis, idadeMax = max))

    private fun filme(id: Int, grupo: String) = Filme(id = "$id", fonteId = "c1", nome = "Filme $id", grupo = grupo, tmdb = id)
    private fun serie(id: Int, grupo: String) = Serie(id = "$id", fonteId = "c1", nome = "Série $id", grupo = grupo, tmdb = id)

    @Test fun semArquivoNaoHaIdadesNemContagem() {
        assertTrue(IdadesTmdb.idades(ctx, serie = false).isEmpty())
        assertEquals(0 to 0, IdadesTmdb.contagem(ctx))
    }

    @Test fun leFilmesESeriesSeparadosEIgnoraChaveEstragada() {
        idadesGuardadas("""{"f":{"10":[12,1],"20":[-1,1],"xx":[5,1]},"s":{"10":[16,1]}}""")
        assertEquals(mapOf(10 to 12, 20 to Classificacao.SEM), IdadesTmdb.idades(ctx, serie = false))
        assertEquals(mapOf(10 to 16), IdadesTmdb.idades(ctx, serie = true))
        assertEquals(2 to 1, IdadesTmdb.contagem(ctx))
    }

    @Test fun arquivoEstragadoViraListaVaziaEmVezDeDerrubar() {
        idadesGuardadas("isto não é json")
        assertTrue(IdadesTmdb.idades(ctx, serie = false).isEmpty())
    }

    @Test fun semModoInfantilOuSemIdadeMaximaOFiltroNaoVale() {
        val filmes = listOf(filme(1, "Ação"))
        assertNull(IdadesTmdb.filtro(ctx, listOf("Ação"), serie = false))
        assertNull(IdadesTmdb.filmesVisiveis(ctx, filmes))
        infantil(Classificacao.DESLIGADA)   // só as categorias infantis, como antes: quem filtra é o VodFiltro
        assertNull(IdadesTmdb.filmesVisiveis(ctx, filmes))
        assertNull(IdadesTmdb.seriesVisiveis(ctx, listOf(serie(1, "Ação"))))
    }

    @Test fun filmesAteAIdadeAparecemDeQualquerCategoriaEAcimaNunca() {
        idadesGuardadas("""{"f":{"1":[10,1],"2":[16,1],"3":[-1,1],"5":[0,1]}}""")
        infantil(12)
        val filmes = listOf(
            filme(1, "Ação"),        // 10 anos <= 12: aparece, mesmo fora da categoria infantil
            filme(2, "Infantil"),    // 16 anos > 12: some, mesmo na categoria infantil
            filme(3, "Infantil"),    // sem classificação: vale a categoria infantil
            filme(4, "Ação"),        // nunca classificado, fora da categoria infantil: some
            filme(5, "Ação"),        // Livre (0)
            filme(6, "Adultos +18"), // categoria adulta nunca aparece
        )
        assertEquals(listOf("1", "3", "5"), IdadesTmdb.filmesVisiveis(ctx, filmes)!!.map { it.id })
    }

    @Test fun idadeNoLimiteExatoAindaAparece() {
        idadesGuardadas("""{"f":{"1":[12,1],"2":[13,1]}}""")
        infantil(12)
        assertEquals(listOf("1"), IdadesTmdb.filmesVisiveis(ctx, listOf(filme(1, "Ação"), filme(2, "Ação")))!!.map { it.id })
    }

    @Test fun seriesUsamAsIdadesDeSerieENaoAsDeFilme() {
        idadesGuardadas("""{"f":{"1":[0,1]},"s":{"1":[18,1],"2":[10,1]}}""")
        infantil(12)
        val r = IdadesTmdb.seriesVisiveis(ctx, listOf(serie(1, "Ação"), serie(2, "Ação"), serie(3, "Infantil")))
        assertNotNull(r)
        // a série 1 tem 18 nas séries (mesmo id de um filme Livre): some; a 2 passa; a 3 sem classificação passa pela categoria infantil
        assertEquals(listOf("2", "3"), r!!.map { it.id })
    }

    @Test fun categoriaEscondidaOuBloqueadaPeloControleParentalNuncaApareceMesmoComIdadeBoa() {
        idadesGuardadas("""{"f":{"1":[0,1]}}""")
        infantil(12)
        val fi = IdadesTmdb.filtro(ctx, listOf("Ação", "Adultos +18"), serie = false)!!
        assertEquals(12, fi.max)
        assertTrue("Adultos +18" in fi.duras)
        assertEquals(mapOf(1 to 0), fi.idades)
    }
}
