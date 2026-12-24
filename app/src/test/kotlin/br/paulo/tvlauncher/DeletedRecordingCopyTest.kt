package br.paulo.tvlauncher

import android.app.Application
import android.os.Environment
import android.os.storage.StorageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.player.CloudCopyRules
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.GravacaoRegras
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.RecordingCloudCopy
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.StorageVolumeBuilder

/** O Robolectric não tem o volume de que o Android tira esta resposta (estoura): aqui o acesso a todos os arquivos está dado. */
@Implements(Environment::class)
class AllFilesAccess : ShadowEnvironment() {
    companion object { @JvmStatic @Implementation fun isExternalStorageManager(): Boolean = true }
}

/**
 * Apagar uma gravação que esperava a cópia para a nuvem (achado na Sala, 24/12/2026): a tela seguia com "1 na fila", porque
 * nada tirava a parte da fila até a próxima rodada de cópias (TV reiniciada, outra gravação).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [AllFilesAccess::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
class DeletedRecordingCopyTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val pen = File(app.cacheDir, "pen")
    private val pasta = File(pen, GravacaoRegras.PASTA)
    private val nome = "2026-12-24 21h00 Globo.ts"
    private val outra = CloudCopyRules.Copia("conta:9", "2026-12-23 21h00 SBT.ts", RecordingCloudCopy.DRIVE, false)
    private fun copia(tentativas: Int = 0) = CloudCopyRules.Copia("usb:" + pen.absolutePath, nome, RecordingCloudCopy.DRIVE, false, tentativas)
    private fun naFila(vararg c: CloudCopyRules.Copia) = File(app.filesDir, "gravacoes_copias.json").writeText(CloudCopyRules.paraJson(c.toList()))
    private val armazem get() = shadowOf(app.getSystemService(StorageManager::class.java))

    private var instalouChaveiro = false

    @Before fun prepara() {
        // O chaveiro de mentira vale para a JVM inteira: quem o instalou o tira no fim (outros testes contam com a falta dele).
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar()
        AppContext.app = app
        pasta.mkdirs(); File(pasta, nome).writeBytes(ByteArray(1000))
        armazem.addStorageVolume(StorageVolumeBuilder("pen", pen, "Pendrive", android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED)
            .setIsRemovable(true).setFsUuid("1234-ABCD").build())
    }

    @After fun desfaz() {
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
        armazem.resetStorageVolumeList(); pen.deleteRecursively(); File(app.filesDir, "gravacoes_copias.json").delete()
    }

    private fun vistas(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { vistas(v.getChildAt(it)) } else emptyList()
    private fun textos(v: View) = vistas(v).filterIsInstance<TextView>().map { it.text.toString() }
    private fun esperar(cond: () -> Boolean): Boolean {
        repeat(200) { ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS); if (cond()) return true; Thread.sleep(20) }
        return false
    }

    @Test fun apagarNaTelaTiraDaFila() {
        naFila(copia(), outra)
        val c = Robolectric.buildActivity(GravacoesActivity::class.java).setup()
        val raiz = c.get().window.decorView
        fun linha() = vistas(raiz).firstOrNull { (it.tag as? String)?.startsWith("gr:") == true }
        fun fila(n: Int) = textos(raiz).any { app.getString(R.string.grv_na_fila, n) in it }
        assertTrue("a gravação aparece: ${textos(raiz)}", esperar { linha() != null })
        assertTrue("as duas esperam: ${textos(raiz)}", fila(2))
        linha()!!.performLongClick()
        ShadowLooper.idleMainLooper()
        val caixa = ShadowDialog.getLatestDialog().window!!.decorView
        generateSequence(vistas(caixa).filterIsInstance<TextView>().first { it.text.toString() == app.getString(R.string.grv_apagar) } as View) { it.parent as? View }
            .first { it.hasOnClickListeners() }.performClick()
        assertTrue("a gravação saiu da tela", esperar { linha() == null })
        assertFalse(File(pasta, nome).exists())
        assertEquals("só a outra gravação espera a cópia", listOf(outra), RecordingCloudCopy.fila(app))
        assertTrue("a tela diz 1: ${textos(raiz)}", fila(1))
        c.pause().stop().destroy()
    }

    /** Apagada com a cópia em curso: a falha que vem depois não a devolve à fila. */
    @Test fun apagarDuranteACopiaNaoDevolveAFila() {
        app.getSharedPreferences(PREFS_DRIVE, 0).edit().putString("drive_email", "a@exemplo.invalid").putString("drive_token_dados", "x").commit()
        naFila(copia())
        var vezes = 0
        val ficaram = RecordingCloudCopy.processar(app, { vezes >= 1 }) { vezes++; RecordingCloudCopy.esquecer(app, copia().destino, nome) }
        assertEquals("a cópia começou", 1, vezes)
        assertEquals(0, ficaram)
    }

    /**
     * Uma nuvem de mentira que recebe a gravação de 3 pedaços; [noPrimeiro] roda quando o 1º pedaço chega. Devolve quantos
     * pedaços ela recebeu e se o envio foi fechado (é o que faz o arquivo aparecer lá).
     */
    private fun enviar(tipo: String, noPrimeiro: () -> Unit): Pair<Int, Boolean> {
        val conta = MidiaArmazem.salvar(app, ContaMidia("nuvem-$tipo", tipo, "Nuvem", "nuvem.invalid", token = "r", usuarioId = "id"))!!
        RandomAccessFile(File(pasta, nome), "rw").use { it.setLength(CloudCopyRules.PEDACO * 2 + 100) }
        naFila(copia().copy(alvo = "conta:" + conta.id))
        var pedacos = 0; var fechou = false
        RedeDeTeste.ligarServidor { metodo, u ->
            when {
                "token" in u -> 200 to """{"access_token":"a","expires_in":3600}"""
                "createUploadSession" in u -> 200 to """{"uploadUrl":"https://envio.invalid/s"}"""
                u.endsWith("/start") -> 200 to """{"session_id":"s"}"""
                u.endsWith("/finish") -> { fechou = true; 200 to "{}" }
                metodo == "PUT" || u.endsWith("/append_v2") -> {
                    if (++pedacos == 1) noPrimeiro()
                    if (pedacos == 3 && tipo == ContaMidia.ONEDRIVE) fechou = true   // no OneDrive o último pedaço fecha
                    202 to "{}"
                }
                else -> error("pedido inesperado: $metodo $u")
            }
        }
        try { RecordingCloudCopy.processar(app, { false }) {} } finally { RedeDeTeste.desligar() }
        return pedacos to fechou
    }

    /** O arquivo aberto segue legível depois de apagado: a gravação subia inteira mesmo assim. */
    @Test fun apagadaNoMeioDoEnvioNaoChegaANuvem() {
        for (tipo in listOf(ContaMidia.ONEDRIVE, ContaMidia.DROPBOX)) {
            assertEquals("$tipo sem apagar: sobe tudo", 3 to true, enviar(tipo) {})
            assertEquals("$tipo apagada na tela", 1 to false,
                enviar(tipo) { File(pasta, nome).delete(); RecordingCloudCopy.esquecer(app, copia().destino, nome) })
            assertEquals("$tipo apagada por fora", 1 to false, enviar(tipo) { File(pasta, nome).delete() })
            assertEquals("saiu da fila", emptyList<CloudCopyRules.Copia>(), RecordingCloudCopy.fila(app))
        }
    }

    /** Tirar o pendrive no meio some com o arquivo, mas a gravação existe: a cópia espera na fila. */
    @Test fun pendriveTiradoNoMeioNaoTiraDaFila() {
        assertEquals(1 to false, enviar(ContaMidia.ONEDRIVE) { armazem.resetStorageVolumeList(); pen.deleteRecursively() })
        assertEquals(listOf(nome to 1), RecordingCloudCopy.fila(app).map { it.arquivo to it.tentativas })
    }

    @Test fun naRedeArquivoApagadoNaoEFalhaDeRede() {
        val erro = IOException("STATUS_OBJECT_NAME_NOT_FOUND")
        assertEquals(7L, GravacaoRegras.sizeOrGone("a.ts", { 7L }) { error("não precisa listar") })
        assertThrows(FileNotFoundException::class.java) { GravacaoRegras.sizeOrGone("a.ts", { throw erro }) { listOf("b.ts") } }
        assertSame("está lá: o erro é outro", erro, runCatching { GravacaoRegras.sizeOrGone("a.ts", { throw erro }) { listOf("a.ts") } }.exceptionOrNull())
        assertSame("a rede caiu: não dá para saber", erro, runCatching { GravacaoRegras.sizeOrGone("a.ts", { throw erro }) { throw IOException("fora") } }.exceptionOrNull())
    }

    private companion object { const val PREFS_DRIVE = "backup_noturno" }
}
