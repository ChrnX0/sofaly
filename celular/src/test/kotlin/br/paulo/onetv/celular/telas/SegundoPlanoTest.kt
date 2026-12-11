package br.paulo.onetv.celular.telas

import android.app.Application
import org.robolectric.RuntimeEnvironment
import br.paulo.onetv.celular.ApiTv
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * O trabalho de fundo do app do celular não derruba o app (09/12/2026, caça a becos sem saída).
 * Porquê: [ApiTv.emSegundoPlano] era uma Thread solta; uma exceção dentro dela matava o processo, e a tela que esperava a
 * resposta nunca saía de "procurando". Aqui um bloco que lança tem de ser engolido, registrado e avisado uma vez.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SegundoPlanoTest {
    @Test fun blocoQueLancaNaoDerrubaEAvisa() {
        val app = RuntimeEnvironment.getApplication()
        ApiTv.iniciar(app)
        val soltas = AtomicInteger()
        val antes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> soltas.incrementAndGet() }
        try {
            val fim = CountDownLatch(1)
            ApiTv.emSegundoPlano { try { throw IllegalStateException("falha de teste") } finally { fim.countDown() } }
            assertTrue("o bloco não rodou", fim.await(5, TimeUnit.SECONDS))
            val limite = System.currentTimeMillis() + 3000
            while (ShadowToast.getTextOfLatestToast() == null && System.currentTimeMillis() < limite) {
                shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20)
            }
        } finally { Thread.setDefaultUncaughtExceptionHandler(antes) }
        assertEquals("a exceção escapou da thread", 0, soltas.get())
        assertEquals(app.getString(br.paulo.onetv.celular.R.string.cel_erro_generico), ShadowToast.getTextOfLatestToast())
    }

    @Test fun filaDeTeclasTambemNaoDerruba() {
        val app = RuntimeEnvironment.getApplication()
        ApiTv.iniciar(app)
        val soltas = AtomicInteger()
        val antes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> soltas.incrementAndGet() }
        try {
            val fim = CountDownLatch(2)
            ApiTv.emOrdem { try { throw IllegalStateException("falha de teste") } finally { fim.countDown() } }
            ApiTv.emOrdem { fim.countDown() }   // a fila segue viva depois da falha
            assertTrue("a fila parou", fim.await(5, TimeUnit.SECONDS))
        } finally { Thread.setDefaultUncaughtExceptionHandler(antes) }
        assertEquals("a exceção escapou da fila", 0, soltas.get())
    }

    @Test fun blocoQueFuncionaNaoAvisa() {
        val app = RuntimeEnvironment.getApplication()
        ApiTv.iniciar(app)
        var avisos = 0
        ApiTv.protegido({ }, { _, _ -> avisos++ })
        assertEquals(0, avisos)
    }

    /** Viés #27: falha de rede (mesmo embrulhada) diz o que fazer; o resto fica no genérico. */
    @Test fun falhaDeRedeDizOQueFazer() {
        assertEquals(br.paulo.onetv.celular.R.string.cel_ctrl_sem_tv, ApiTv.textoDoErro(java.net.SocketTimeoutException("t")))
        assertEquals(br.paulo.onetv.celular.R.string.cel_ctrl_sem_tv, ApiTv.textoDoErro(RuntimeException(java.net.ConnectException("c"))))
        assertEquals(br.paulo.onetv.celular.R.string.cel_erro_generico, ApiTv.textoDoErro(IllegalStateException("x")))
    }
}
