package br.paulo.tvlauncher

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

/** SHA-256 em hexadecimal minúsculo (refatoração G, 01/12/2026): o mesmo "%02x" que estava copiado em vários arquivos. */
object Sha256 {
    fun hex(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun hex(s: String): String = hex(s.toByteArray())

    /**
     * A impressão digital (SHA-256) do certificado que assina o app [pacote]; null se não instalado ou com mais de um
     * assinante (aí não dá para fixar um só). É o que os plugins guardam para não aceitar outro app com o mesmo nome.
     */
    fun signingCert(ctx: Context, pacote: String): String? = runCatching {
        val info = ctx.packageManager.getPackageInfo(pacote, PackageManager.GET_SIGNING_CERTIFICATES)
        val s = info.signingInfo ?: return null
        if (s.hasMultipleSigners()) return null
        val cert = s.signingCertificateHistory?.lastOrNull() ?: return null
        hex(cert.toByteArray())
    }.getOrNull()
}
