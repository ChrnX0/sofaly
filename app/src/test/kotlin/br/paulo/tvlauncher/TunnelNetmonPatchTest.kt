package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * O remendo do netmon do túnel (tunel/_patches/netmon/polling.go, 09/12/2026) substitui um arquivo do Tailscale no build.
 * Se alguém subir a versão do Tailscale no go.mod, este teste falha: confira se o polling.go novo ainda casa com o remendo
 * e atualize a versão aqui, no cabeçalho do remendo e o hash em compilarTunel (app/build.gradle.kts).
 */
class TunnelNetmonPatchTest {
    private val tunel = File(CodeSource.repo, "tunel")
    private val remendo = File(tunel, "_patches/netmon/polling.go").readText()

    @Test fun remendoFeitoParaAVersaoDoGoMod() {
        val versao = Regex("""require tailscale\.com (v[\d.]+)""").find(File(tunel, "go.mod").readText())?.groupValues?.get(1)
        assertEquals("v1.104.6", versao)
        assertTrue("cabeçalho do remendo cita outra versão", "tailscale.com $versao" in remendo)
    }

    @Test fun buildAplicaORemendo() {
        val gradle = File(CodeSource.repo, "app/build.gradle.kts").readText()
        assertTrue("_patches/netmon/polling.go" in gradle)
        assertTrue("-mod=vendor" in gradle)
        // A sonda barata não pode tocar no que o SELinux nega (netlink, /proc/net/route): só UDP.
        val sonda = remendo.substringAfter("func outboundProbe()").substringBefore("\n}\n")
        assertTrue("net.Dial(" in sonda)
        assertTrue("netlink" !in sonda && "/proc" !in sonda)
    }
}
