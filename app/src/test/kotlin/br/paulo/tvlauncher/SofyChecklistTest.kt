package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.observer.ObserverBaseline
import br.paulo.tvlauncher.observer.ObserverCore
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.observer.SofyAi
import br.paulo.tvlauncher.observer.SofyAiRules
import br.paulo.tvlauncher.observer.SofyHabits
import br.paulo.tvlauncher.observer.SofyHabitsTv
import br.paulo.tvlauncher.observer.SofyNorms
import br.paulo.tvlauncher.observer.SofyNormsTv
import br.paulo.tvlauncher.observer.SofyRules
import br.paulo.tvlauncher.observer.SofyRulesTv
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import org.w3c.dom.Element

/**
 * Rodada da Sofy e do Assistente (checklist 03/12/2026): o que dá para provar sem a TV.
 *  - Atalhos do Assistente (itens 116 a 118): cada alias do manifesto dos "Avisar em N minutos", da Ampulheta, do "Não
 *    avisar", do "Bom dia" e do "Boletim do Tempo" aponta para a tela certa, é exportado, aparece no menu da TV e tem o
 *    nome falável nos dois idiomas; os minutos de cada alias batem com o nome.
 *  - "Desligar em N minutos" (119): marcar, trocar (não soma), cancelar e o que o reinício faz com um timer vencido.
 *  - "O que a Sofy sabe" (77 e 221): Esquecer apaga de verdade cada memória (contagem volta a 0 e a cópia gravada some).
 *  - "IA da Sofy" e "IA reserva" (364 e 365): a chave nunca volta para o painel; trocar de provedor ou endereço sem
 *    chave nova apaga a guardada; a reserva é independente da principal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SofyChecklistTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    // ---------------------------------------------------------------- Atalhos do Assistente

    private val android = "http://schemas.android.com/apk/res/android"
    private fun arquivo(rel: String): File = listOf("src/main/$rel", "app/src/main/$rel").map(::File).first { it.isFile }

    private fun aliasesDe(tela: String): List<Element> {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = f.newDocumentBuilder().parse(arquivo("AndroidManifest.xml"))
        val nos = doc.getElementsByTagName("activity-alias")
        return (0 until nos.length).map { nos.item(it) as Element }.filter { it.getAttributeNS(android, "targetActivity") == tela }
    }

    private fun nome(e: Element) = e.getAttributeNS(android, "name").removePrefix(".")

    private fun strings(pasta: String): Map<String, String> {
        val dir = arquivo("res/$pasta/strings.xml").absoluteFile.parentFile!!
        return dir.listFiles { a -> a.name.endsWith(".xml") }!!.flatMap { a ->
            Regex("""<string\s+name="([^"]+)"[^>]*>([^<]*)</string>""").findAll(a.readText()).map { it.groupValues[1] to it.groupValues[2] }.toList()
        }.toMap()
    }

    private fun confereAlias(e: Element, en: Map<String, String>, pt: Map<String, String>) {
        val n = nome(e)
        assertEquals("$n exported", "true", e.getAttributeNS(android, "exported"))
        val rotulo = e.getAttributeNS(android, "label").removePrefix("@string/")
        assertTrue("$n sem rótulo em inglês", !en[rotulo].isNullOrBlank())
        assertTrue("$n sem rótulo em português", !pt[rotulo].isNullOrBlank())
        val filtro = e.toString() + e.getElementsByTagName("action").let { a -> (0 until a.length).map { (a.item(it) as Element).getAttributeNS(android, "name") } }
        assertTrue("$n sem action MAIN", filtro.contains("android.intent.action.MAIN"))
        val cats = e.getElementsByTagName("category").let { c -> (0 until c.length).map { (c.item(it) as Element).getAttributeNS(android, "name") } }
        assertTrue("$n fora do menu de apps da TV (LEANBACK_LAUNCHER)", "android.intent.category.LEANBACK_LAUNCHER" in cats)
        // O nome falável evita "timer" e "contagem" (o Gemini os leva para o app de relógio dele).
        for (t in listOf(en[rotulo]!!, pt[rotulo]!!)) {
            assertFalse("$n: o nome '$t' tem 'timer'", t.contains("timer", ignoreCase = true))
            assertFalse("$n: o nome '$t' tem 'contagem'", t.contains("contagem", ignoreCase = true))
        }
    }

    @Test fun avisarAmpulhetaENaoAvisarSaoAtalhosDeVozCompletos() {
        val en = strings("values"); val pt = strings("values-pt")
        val aliases = aliasesDe(".TimerActivity")
        val nomes = aliases.map(::nome)
        assertEquals("alias repetido", nomes.size, nomes.toSet().size)
        assertEquals(setOf("Avisar5", "Avisar10", "Avisar15", "Avisar20", "Avisar30", "Ampulheta", "NaoAvisar"), nomes.toSet())
        aliases.forEach { confereAlias(it, en, pt) }
        // Os minutos de cada "Avisar em N" batem com o número do nome (e com o rótulo falado).
        assertEquals(setOf("Avisar5", "Avisar10", "Avisar15", "Avisar20", "Avisar30"), TimerActivity.ATALHOS.keys)
        for ((alias, min) in TimerActivity.ATALHOS) {
            assertEquals(alias.removePrefix("Avisar").toInt(), min)
            val rotulo = aliases.first { nome(it) == alias }.getAttributeNS(android, "label").removePrefix("@string/")
            assertTrue("$alias: o rótulo em inglês não fala $min", en[rotulo]!!.contains("$min"))
            assertTrue("$alias: o rótulo em português não fala $min", pt[rotulo]!!.contains("$min"))
        }
        // A tela trata "NaoAvisar" (cancela) e os demais aliases pelo nome do componente.
        val fonte = CodeSource.file("TimerActivity.kt").readText()
        assertTrue(fonte.contains("alias == \"NaoAvisar\""))
        assertTrue(fonte.contains("alias in ATALHOS"))
    }

    @Test fun bomDiaEBoletimAbremAPrevisaoELeemEmVozAlta() {
        val en = strings("values"); val pt = strings("values-pt")
        val aliases = aliasesDe(".PrevisaoActivity")
        assertEquals(setOf("BomDia", "BoletimDoTempo"), aliases.map(::nome).toSet())
        aliases.forEach { confereAlias(it, en, pt) }
        // Quem lê em voz alta: o alias BomDia liga o "Bom dia"; o MAIN (Boletim) liga a voz.
        val fonte = CodeSource.file("PrevisaoActivity.kt").readText()
        assertTrue(fonte.contains("className?.endsWith(\".BomDia\")"))
        assertTrue(fonte.contains("intent.action == Intent.ACTION_MAIN"))
    }

    // ---------------------------------------------------------------- Desligar em N minutos

    @Test fun desligarMarcaTrocaECancela() {
        val c = ctx
        Desligamento.cancelar(c)
        assertNull(Desligamento.marcado(c))
        val antes = System.currentTimeMillis()
        Desligamento.agendar(c, 30)
        val em = Desligamento.marcado(c)
        assertNotNull(em)
        assertTrue("marcou para daqui a 30 min", em!! in (antes + 30 * 60_000L)..(System.currentTimeMillis() + 30 * 60_000L))
        assertEquals(30, Desligamento.escolhido(c))
        // Marcar de novo SUBSTITUI (não soma).
        Desligamento.agendar(c, 60)
        assertEquals(60, Desligamento.escolhido(c))
        assertTrue(Desligamento.marcado(c)!! < System.currentTimeMillis() + 61 * 60_000L)
        // Cancelar diz que havia algo; cancelar de novo, que não.
        assertTrue(Desligamento.cancelar(c))
        assertNull(Desligamento.marcado(c))
        assertNull(Desligamento.escolhido(c))
        assertFalse(Desligamento.cancelar(c))
        ShadowLooper.idleMainLooper()   // o SonoSuave posta no looper principal: não deixa nada para o teste seguinte
    }

    @Test fun reinicioLimpaTimerVencidoEMantemOFuturo() {
        val c = ctx
        val p = c.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
        p.edit().putLong(Desligamento.CHAVE, System.currentTimeMillis() - 5_000L).putInt(Desligamento.CHAVE_MIN, 30).commit()
        Desligamento.reagendar(c)
        assertFalse("o timer que venceu com a TV fora é limpo", p.contains(Desligamento.CHAVE))
        assertFalse(p.contains(Desligamento.CHAVE_MIN))
        p.edit().putLong(Desligamento.CHAVE, System.currentTimeMillis() + 20 * 60_000L).putInt(Desligamento.CHAVE_MIN, 30).commit()
        Desligamento.reagendar(c)
        assertNotNull("o timer no futuro segue marcado", Desligamento.marcado(c))
        Desligamento.cancelar(c)
        ShadowLooper.idleMainLooper()
    }

    // ---------------------------------------------------------------- O que a Sofy sabe

    @Test fun esquecerApagaCadaMemoriaDeVerdade() {
        val c = ctx
        // Regras que a Sofy aprendeu.
        val regra = SofyRules.Rule("r1", SofyRules.Kind.FORBIDDEN, "Home", "null", state = SofyRules.State.ACTIVE)
        c.getSharedPreferences("sofy_repair", Context.MODE_PRIVATE).edit().putString("ai_rules", SofyRules.toJson(listOf(regra))).commit()
        assertEquals(1, SofyRulesTv.liveCount(c))
        SofyRulesTv.forget(c)
        assertEquals(0, SofyRulesTv.liveCount(c))
        assertFalse(c.getSharedPreferences("sofy_repair", Context.MODE_PRIVATE).contains("ai_rules"))

        // Normal da casa (dias de história).
        val livro = SofyNorms.Book(days = listOf(SofyNorms.Day(1, mapOf("memoria" to 100.0)), SofyNorms.Day(2, mapOf("memoria" to 110.0))))
        val pn = c.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
        pn.edit().putString("norms_book", SofyNorms.toJson(livro)).commit()
        assertEquals(2, SofyNormsTv.daysKnown(c))
        SofyNormsTv.forget(c)
        assertEquals(0, SofyNormsTv.daysKnown(c))

        // Horas de uso e sinais de rede.
        ObserverStore.habitCache = null
        ObserverStore.learning(c).edit().remove("habit").commit()
        ObserverStore.habit(c).learn(10, true)
        assertEquals(1, ObserverTv.knownUseHours(c))
        ObserverTv.forgetUseHours(c)
        assertEquals(0, ObserverTv.knownUseHours(c))
        assertFalse(ObserverStore.learning(c).contains("habit"))

        val base = ObserverBaseline().also { it.learn(ObserverCore.Signal.MEMORY_AVAILABLE_MB, 800L, 5, 5) }
        ObserverStore.base = base
        c.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).edit().putString("baseline", base.toJson().toString()).commit()
        assertTrue(ObserverTv.knownNetworkSignals(c) > 0)
        ObserverTv.forgetNetworkNormal(c)
        assertEquals(0, ObserverTv.knownNetworkSignals(c))
        assertFalse(c.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).contains("baseline"))

        // Pessoas (hábitos por perfil).
        val pessoa = SofyHabits.Person().also { SofyHabits.noteVolume(it, 20, 30) }
        ObserverStore.learning(c).edit().putString("habits", SofyHabits.toJson(hashMapOf("_" to pessoa)).toString()).commit()
        SofyHabitsReset.recarregar()
        assertEquals(1, SofyHabitsTv.peopleCount(c))
        SofyHabitsTv.forget(c)
        assertEquals(0, SofyHabitsTv.peopleCount(c))
        assertFalse(ObserverStore.learning(c).contains("habits"))
    }

    @Test fun esquecerPedeOPinQuandoACasaTem() {
        val fonte = CodeSource.file("SofyMemoryActivity.kt").readText()
        val esquecer = fonte.substringAfter("private fun esquecer(").substringBefore("/** [valor]")
        assertTrue(esquecer.contains("PainelArmazem.temPin(this)"))
        assertTrue(esquecer.contains("PinTv.pedir("))
        assertTrue("o PIN errado não esquece", esquecer.contains("if (certo) feito()"))
        // O "Esquecer tudo" leva TODAS as memórias.
        assertTrue(fonte.contains("esquecer(memorias, memorias.size)"))
    }

    // ---------------------------------------------------------------- IA da Sofy e IA reserva

    @Test fun chaveDaIaNuncaVoltaParaOPainel() {
        val c = ctx
        val p = c.getSharedPreferences(SofyAi.PREFS, Context.MODE_PRIVATE)
        val claude = SofyAiRules.Provider.CLAUDE.code
        val openai = SofyAiRules.Provider.OPENAI.code
        p.edit().clear()
            .putString("provider", claude).putString("model", "claude-haiku-5-5").putString("key", "SEGREDO-PRINCIPAL").putString("iv", "IV1")
            .putString(SofyAi.BACKUP + "provider", openai).putString(SofyAi.BACKUP + "key", "SEGREDO-RESERVA").putString(SofyAi.BACKUP + "iv", "IV2")
            .commit()
        val j = SofyAi.json(c)
        val texto = j.toString()
        assertFalse("a chave principal voltou para o painel", texto.contains("SEGREDO-PRINCIPAL"))
        assertFalse("a chave da reserva voltou para o painel", texto.contains("SEGREDO-RESERVA"))
        assertTrue(j.getBoolean("has_key"))
        assertTrue(j.getJSONObject("backup").getBoolean("has_key"))

        // Salvar sem mandar chave, no mesmo provedor e endereço: a guardada fica.
        SofyAi.save(c, claude, null, "claude-haiku-5-5", null)
        assertTrue(SofyAi.json(c).getBoolean("has_key"))

        // Trocar de provedor sem chave nova: a chave NÃO segue para o destino novo (revisão de segurança 02/12/2026).
        SofyAi.save(c, openai, null, "gpt-4o", null)
        assertFalse(SofyAi.json(c).getBoolean("has_key"))
        // A reserva é independente: a troca da principal não mexeu nela.
        assertTrue(SofyAi.json(c).getJSONObject("backup").getBoolean("has_key"))

        // Chave vazia apaga a da reserva; a principal (já sem chave) não é afetada.
        SofyAi.save(c, openai, null, null, "", SofyAi.BACKUP)
        assertFalse(SofyAi.json(c).getJSONObject("backup").getBoolean("has_key"))
    }
}

/** Zera o cache em memória das fichas de pessoas (o teste grava as prefs direto). */
private object SofyHabitsReset {
    fun recarregar() {
        val campo = SofyHabitsTv::class.java.declaredFields.first { it.name == "people" }
        campo.isAccessible = true
        campo.set(SofyHabitsTv, null)
    }
}
