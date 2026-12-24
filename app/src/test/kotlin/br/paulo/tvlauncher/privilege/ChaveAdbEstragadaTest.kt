package br.paulo.tvlauncher.privilege

import android.content.Context
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * A chave do adb estragada no disco (0 byte: a luz caiu logo depois do primeiro pareamento) não pode travar o shell
 * próprio para sempre (24/12/2026). Antes [ShellProprio.chave] lançava o mesmo erro em toda chamada, e parear de novo
 * passava pela mesma chave.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ChaveAdbEstragadaTest {
    private val ctx: Context = RuntimeEnvironment.getApplication()
    private val priv = File(ctx.filesDir, "adb_key.pk8")
    private val pub = File(ctx.filesDir, "adb_key.x509")

    @After fun limpa() { priv.delete(); pub.delete() }

    @Test fun chaveBoaEhSempreAMesma() {
        val a = ShellProprio.chave(ctx)
        assertArrayEquals(a.public.encoded, ShellProprio.chave(ctx).public.encoded)
        assertArrayEquals(a.private.encoded, ShellProprio.chave(ctx).private.encoded)
    }

    @Test fun chaveEstragadaViraUmaNova() {
        for ((nome, estraga) in listOf<Pair<String, () -> Unit>>(
            "privada vazia" to { priv.writeBytes(ByteArray(0)) },
            "publica vazia" to { pub.writeBytes(ByteArray(0)) },
            "lixo" to { priv.writeBytes(ByteArray(64) { 7 }) })) {
            ShellProprio.chave(ctx)
            estraga()
            val nova = ShellProprio.chave(ctx)
            assertArrayEquals("$nome: a nova ficou gravada", nova.public.encoded, ShellProprio.chave(ctx).public.encoded)
            assertArrayEquals(nome, nova.public.encoded, pub.readBytes())
            assertTrue(nome, priv.length() > 1000)
        }
    }
}
