package br.paulo.tvlauncher.telas

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ProviderInfo
import android.os.Looper
import br.paulo.tvlauncher.CodeSource
import br.paulo.tvlauncher.CrossProcessPrefs
import br.paulo.tvlauncher.PrefsProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * Preferências entre o processo principal e o `:player` pelo dono (CrossProcessPrefs.kt, 27/11/2026). Sem dois
 * processos no teste, o "principal" é o SharedPreferences normal (o dono, que grava no disco) e o "`:player`" é o
 * RemotePrefs, com uma cópia local separada que imita a memória do outro processo. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class CrossProcessPrefsTest {
    private lateinit var ctx: Context
    private lateinit var dono: SharedPreferences

    @Before fun montar() {
        ctx = RuntimeEnvironment.getApplication()
        CrossProcessPrefs.resetForTest()
        Robolectric.buildContentProvider(PrefsProvider::class.java)
            .create(ProviderInfo().apply { authority = CrossProcessPrefs.authority(ctx) })
        dono = ctx.getSharedPreferences(NOME, Context.MODE_PRIVATE)
        dono.edit().clear().commit()
    }
    @After fun limpar() = CrossProcessPrefs.resetForTest()

    /** O `:player`: lê e grava pelo dono; a cópia "local" (outro arquivo) nunca deve ser usada para este tamanho. */
    private fun player(): SharedPreferences =
        CrossProcessPrefs.prefs(ctx, NOME, { ctx.getSharedPreferences("$NOME-local", Context.MODE_PRIVATE) }, here = true)

    @Test fun naoPerdeGravacaoDeNenhumDosDois() {
        dono.edit().putInt("telas", 1).commit()                       // Configurações, processo principal
        val p = player()
        assertEquals(1, p.getInt("telas", -1))
        assertTrue(p.edit().putLong("atraso:x", 250L).commit())       // o :player salva o atraso da legenda
        dono.edit().putInt("telas", 2).commit()                       // as Configurações mudam de novo
        // O defeito antigo: a cópia velha de um processo, gravada inteira, apagava a gravação do outro.
        assertEquals("a gravação do :player ficou no dono", 250L, dono.getLong("atraso:x", -1))
        assertEquals(2, dono.getInt("telas", -1))
        assertEquals("o :player vê o que o principal mudou, sem reabrir", 2, p.getInt("telas", -1))
        assertEquals(250L, p.getLong("atraso:x", -1))
        assertTrue("nada foi para a cópia local", ctx.getSharedPreferences("$NOME-local", Context.MODE_PRIVATE).all.isEmpty())
        // E no disco: um leitor novo do arquivo vê as duas gravações.
        val xml = File(ctx.applicationInfo.dataDir, "shared_prefs/$NOME.xml").readText()
        assertTrue(xml, "atraso:x" in xml && "\"telas\" value=\"2\"" in xml)
    }

    @Test fun applyChegaNaOrdemEQuemGravouLeNaHora() {
        val p = player()
        p.edit().putInt("n", 1).apply()
        assertEquals("quem gravou lê o valor novo na hora", 1, p.getInt("n", -1))
        p.edit().putInt("n", 2).apply()
        p.edit().putString("s", "a").apply()
        assertTrue(p.edit().putBoolean("fim", true).commit())        // commit espera os apply de antes
        assertEquals(2, dono.getInt("n", -1))
        assertEquals("a", dono.getString("s", null))
        assertTrue(dono.getBoolean("fim", false))
    }

    @Test fun removerLimparEConjuntos() {
        dono.edit().putString("a", "1").putStringSet("set", setOf("x", "y")).putFloat("f", 1.5f).commit()
        val p = player()
        assertEquals(setOf("x", "y"), p.getStringSet("set", null))
        assertEquals(1.5f, p.getFloat("f", 0f))
        p.edit().remove("a").putStringSet("set", setOf("z")).commit()
        assertNull(dono.getString("a", null))
        assertEquals(setOf("z"), dono.getStringSet("set", null))
        assertFalse(p.contains("a"))
        p.edit().clear().putInt("so", 7).commit()
        assertEquals(mapOf("so" to 7), dono.all)
        assertEquals(mapOf("so" to 7), p.all)
    }

    @Test fun ouvinteDoPlayerSabeQuandoOPrincipalMuda() {
        val p = player()
        p.getInt("telas", 0)
        val vistos = ArrayList<String?>()
        val ouvinte = SharedPreferences.OnSharedPreferenceChangeListener { _, k -> vistos += k }
        p.registerOnSharedPreferenceChangeListener(ouvinte)
        dono.edit().putInt("telas", 3).commit()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("telas"), vistos)
        assertEquals(3, p.getInt("telas", -1))
        p.unregisterOnSharedPreferenceChangeListener(ouvinte)
    }

    @Test fun wrapSoMudaNoPlayer() {
        assertTrue("fora do :player é o próprio contexto", CrossProcessPrefs.wrap(ctx, here = false) === ctx)
        val w = CrossProcessPrefs.wrap(ctx, here = true)
        dono.edit().putInt("k", 9).commit()
        assertEquals(9, w.getSharedPreferences(NOME, Context.MODE_PRIVATE).getInt("k", -1))
        assertFalse("fora do :player não faz nada", CrossProcessPrefs.inPlayer)
    }

    /**
     * A cópia remota vive o processo inteiro (fica em `remotos`): pedida por uma tela, não pode guardar a tela.
     * Defeito real (heap dump do `:player`, 09/12/2026): o arquivo local capturava o ContextImpl da SeriesActivity e
     * ela ficava viva depois de fechada, com 175 Views.
     */
    @Test fun copiaRemotaNaoSeguraATela() {
        val tela = Robolectric.buildActivity(android.app.Activity::class.java).create().get()
        dono.edit().putInt("k", 4).commit()
        val p = CrossProcessPrefs.wrap(tela, here = true).getSharedPreferences(NOME, Context.MODE_PRIVATE)
        assertEquals(4, p.getInt("k", -1))
        val caminho = alcanca(p, tela)
        assertNull("a cópia remota alcança a tela por: $caminho", caminho)
    }

    /**
     * Procura [alvo] pelos campos de [de], até 6 passos. Devolve o caminho, ou null. Só entra em objetos nossos: o
     * Android guarda a tela da frente no contexto do app (ContextImpl.mAutofillClient) e isso não é vazamento nosso.
     * Achar [alvo] direto num campo nosso basta: no defeito, o Wrapped guardava a tela em mBase.
     */
    private fun alcanca(de: Any, alvo: Any): String? {
        val vistos = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        var nivel = listOf(de to de.javaClass.simpleName)
        repeat(6) {
            val proximo = ArrayList<Pair<Any, String>>()
            for ((o, rota) in nivel) {
                if (o === alvo) return rota
                if (!vistos.add(o) || !nosso(o.javaClass.name)) continue
                var c: Class<*>? = o.javaClass
                while (c != null && !c.name.startsWith("java.") && !c.name.startsWith("kotlin.")) {
                    for (f in c.declaredFields) {
                        if (f.type.isPrimitive || java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                        // A fila de avisos da thread principal é do processo, não da tela: não leva a ela.
                        if (android.os.Handler::class.java.isAssignableFrom(f.type)) continue
                        val v = runCatching { f.isAccessible = true; f.get(o) }.getOrNull() ?: continue
                        proximo += v to "$rota.${f.name}"
                    }
                    c = c.superclass
                }
            }
            nivel = proximo
        }
        return null
    }

    private fun nosso(classe: String) = classe.startsWith("br.paulo.tvlauncher.")

    /**
     * 24/12/2026: a cópia do :player era mudada no lugar enquanto outra thread lia sem trava. Entre o clear e o put da
     * MESMA gravação a chave sumia e a leitura devolvia o padrão; e copiar tudo (getAll) no meio quebrava.
     */
    @Test fun quemLeNuncaVeOMeioDeUmaGravacao() {
        dono.edit().putInt("fixa", 1).commit()
        val p = player()
        assertEquals(1, p.getInt("fixa", -1))
        val fim = java.util.concurrent.atomic.AtomicBoolean(false)
        val erro = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val leitor = Thread {
            while (!fim.get() && erro.get() == null) runCatching {
                if (p.getInt("fixa", -1) != 1) erro.compareAndSet(null, "leu o padrão no meio da gravação")
                if (p.all["fixa"] != 1) erro.compareAndSet(null, "getAll sem a chave")
            }.onFailure { erro.compareAndSet(null, it.toString()) }
        }.apply { start() }
        for (i in 0 until 3000) {
            if (erro.get() != null) break
            p.edit().clear().putInt("fixa", 1).apply { for (k in 0 until 40) putInt("n$i-$k", k) }.apply()
        }
        fim.set(true); leitor.join()
        // A fila de gravações é do processo: espera a última chegar ao dono, senão o resto cai em cima do próximo teste.
        p.edit().putInt("ultima", 1).apply()
        val limite = System.nanoTime() + 60_000_000_000L
        while (!dono.contains("ultima") && System.nanoTime() < limite) Thread.sleep(5)
        assertTrue("as gravações chegaram ao dono", dono.contains("ultima"))
        assertNull(erro.get(), erro.get())
    }

    @Test fun arquivoGrandeFicaLocal() {
        val grande = "x".repeat((CrossProcessPrefs.MAX_BYTES + 10).toInt())
        dono.edit().putString("cache", grande).commit()
        val local = ctx.getSharedPreferences("$NOME-local", Context.MODE_PRIVATE)
        local.edit().putString("cache", "local").commit()
        assertEquals("cache grande não viaja entre processos", "local", player().getString("cache", null))
    }

    @Test fun soArquivosPequenosViajam() {
        assertFalse(CrossProcessPrefs.tooBig(CrossProcessPrefs.MAX_BYTES))
        assertTrue(CrossProcessPrefs.tooBig(CrossProcessPrefs.MAX_BYTES + 1))
        assertTrue("o PrefsProvider usa a mesma regra", CodeSource.file("PrefsProvider.kt").readText().contains("CrossProcessPrefs.tooBig("))
    }

    private companion object { const val NOME = "prefs_teste" }
}
