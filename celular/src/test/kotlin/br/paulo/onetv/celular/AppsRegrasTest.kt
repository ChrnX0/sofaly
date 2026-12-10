package br.paulo.onetv.celular

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsRegrasTest {
    private val amostra = JSONObject("""{"apps":[
        {"pacote":"com.netflix.ninja","nome":"Netflix","abrivel":true,"oculto":false,"desativado":false},
        {"pacote":"org.exemplo.agua","nome":"Água","abrivel":true},
        {"pacote":"com.google.settings","nome":"Config","abrivel":false},
        {"pacote":"com.exemplo.escondido","nome":"Escondido","abrivel":true,"oculto":true},
        {"pacote":"com.exemplo.off","nome":"Off","abrivel":true,"desativado":true},
        {"pacote":"com.exemplo.semnome","abrivel":true},
        {"pacote":"ruim/../pacote","nome":"Ruim","abrivel":true},
        {"pacote":"com.exemplo.zebra","nome":"zebra","abrivel":true}
    ]}""")

    @Test fun mantemSoOQueAbreEOrdenaSemAcentoNemCaixa() {
        val nomes = AppsRegras.lista(amostra).map { it.nome }
        assertEquals(listOf("Água", "com.exemplo.semnome", "Netflix", "zebra"), nomes)
    }

    @Test fun respostaVaziaOuSemListaDaListaVazia() {
        assertTrue(AppsRegras.lista(null).isEmpty())
        assertTrue(AppsRegras.lista(JSONObject("{}")).isEmpty())
    }

    @Test fun buscaPorParteDoNomeSemAcento() {
        val todos = AppsRegras.lista(amostra)
        assertEquals(listOf("Água"), AppsRegras.buscar(todos, "agu").map { it.nome })
        assertEquals(listOf("Netflix"), AppsRegras.buscar(todos, " NETF ").map { it.nome })
        assertEquals(todos.size, AppsRegras.buscar(todos, "").size)
    }

    @Test fun pacoteInvalidoNaoVaiParaOCaminho() {
        assertTrue(AppsRegras.pacoteValido("tv.sofaly.launcher"))
        assertTrue(!AppsRegras.pacoteValido("a/b") && !AppsRegras.pacoteValido("a b") && !AppsRegras.pacoteValido(""))
    }

    @Test fun cadaTextoNovoTemTraducaoEmTodasAsLinguasDoApp() {
        val chaves = listOf("cel_ctrl_apps", "cel_apps_buscar", "cel_apps_carregando", "cel_apps_vazio", "cel_apps_so_em_casa")
        val res = listOf(File("src/main/res"), File("celular/src/main/res")).first { it.isDirectory }
        val pastas = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") && File(f, "strings.xml").isFile }!!
        assertTrue(pastas.size >= 15)
        for (p in pastas) { val t = File(p, "strings.xml").readText(); for (c in chaves) assertTrue("${p.name} sem $c", "name=\"$c\"" in t) }
    }

    @Test fun voltarComListaVaziaCarregaDeNovo() {
        val raiz = listOf(java.io.File(".."), java.io.File(".")).first { java.io.File(it, "celular/src/main/kotlin").isDirectory }
        val f = java.io.File(raiz, "celular/src/main/kotlin/br/paulo/onetv/celular/AppsActivity.kt").readText()
        val r = f.substring(f.indexOf("override fun onResume("), f.indexOf("override fun onPause("))
        org.junit.Assert.assertTrue(r.contains("todos.isEmpty()") && r.contains("carregar()"))
    }
}
