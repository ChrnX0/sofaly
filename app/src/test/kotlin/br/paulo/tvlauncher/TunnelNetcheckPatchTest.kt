package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * O remendo do netcheck do túnel (tunel/_patches/netcheck/netcheck.go, 10/12/2026) substitui um arquivo do Tailscale no
 * build. Sem UDP (todo o tráfego sai pelo proxy CONNECT do app), cada netcheck media todas as regiões DERP por HTTPS:
 * 85% da CPU do túnel no perfil da Sala. Se alguém subir a versão do Tailscale no go.mod, este teste falha: confira se o
 * netcheck.go novo ainda casa com o remendo e atualize a versão aqui, no cabeçalho do remendo e o hash em remendosTunel
 * (app/build.gradle.kts).
 */
class TunnelNetcheckPatchTest {
    private val tunel = File(CodeSource.repo, "tunel")
    private val remendo = File(tunel, "_patches/netcheck/netcheck.go").readText()

    @Test fun remendoFeitoParaAVersaoDoGoMod() {
        val versao = Regex("""require tailscale\.com (v[\d.]+)""").find(File(tunel, "go.mod").readText())?.groupValues?.get(1)
        assertEquals("v1.104.6", versao)
        assertTrue("cabeçalho do remendo cita outra versão", "tailscale.com $versao" in remendo)
    }

    @Test fun buildAplicaORemendo() {
        val gradle = File(CodeSource.repo, "app/build.gradle.kts").readText()
        assertTrue("\"net/netcheck/netcheck.go\" to" in gradle)
        assertTrue("\"net/netmon/polling.go\" to" in gradle)
    }

    @Test fun varreduraCompletaSoDeTempoEmTempo() {
        assertTrue("httpsSweepInterval = 30 * time.Minute" in remendo)
        // Entre varreduras só a região de casa entra; sem casa (preferredDERP 0) varre tudo de novo.
        val bloco = remendo.substringAfter("if !rs.anyUDP()").substringBefore("wg.Wait()")
        assertTrue("preferredDERP == 0" in bloco)
        assertTrue("!sweepAll && tailcfg.DERPRegionID(rid) != preferredDERP" in bloco)
    }
}
