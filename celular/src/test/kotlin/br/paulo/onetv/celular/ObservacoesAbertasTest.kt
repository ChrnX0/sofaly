package br.paulo.onetv.celular

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Três defeitos achados na caça de 15/12/2026, sem teste de comportamento possível na JVM (Activities): travados pelo
 * código. (1) sessão caída (401) durante "perguntar" não vira "desconhecida" e continua perguntando; (2) o CastSender
 * fecha a thread cast-io quando connect() falha; (3) a lista de apps não dispara dois GET /api/apps ao mesmo tempo.
 */
class ObservacoesAbertasTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/res/values").isDirectory }
    private fun arq(c: String) = File(raiz, c).readText()

    @Test fun sessaoCaidaDuranteAPerguntaPedeOPinNaHora() {
        val t = arq("celular/src/main/kotlin/br/paulo/onetv/celular/TransmitirActivity.kt")
        val p = t.substring(t.indexOf("private fun perguntar"), t.indexOf("private fun mostrarEstado"))
        assertTrue(p.contains("r.codigo == 401") && p.contains("textoDeFalha(TransmitirRegras.envio(401))"))
        assertTrue("o 401 sai antes de agendar a próxima pergunta", p.indexOf("r.codigo == 401") < p.indexOf("postDelayed"))
    }

    @Test fun falhaDeConexaoFechaAThreadCastIo() {
        val s = arq("core/src/main/kotlin/br/paulo/tvlauncher/cast/CastSender.kt")
        val f = s.substring(s.indexOf("l.connect()"), s.indexOf("synchronized(this) { if (!stopped"))
        assertTrue(f.contains("io.shutdown()"))
    }

    @Test fun listaDeAppsCarregaUmPedidoPorVez() {
        val a = arq("celular/src/main/kotlin/br/paulo/onetv/celular/AppsActivity.kt")
        assertTrue(a.contains("if (carregando) return") && a.contains("carregando = false"))
    }
}
