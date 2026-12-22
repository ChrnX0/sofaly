package br.paulo.tvlauncher.privilege

import br.paulo.tvlauncher.safeSummary
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.ProtectedApps
import br.paulo.tvlauncher.TvOwner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Apaga os dados de um app (login, configurações, downloads dele), como "Limpar dados" nas Configurações. Sem volta.
 * Só pelo Device Owner (DevicePolicyManager.clearApplicationUserData). Refatoração G, 02/12/2026: era
 * PainelControle.limparDados; desceu para o :system porque a saída do hóspede (ModoHospede) também usa.
 */
object AppDataClear {
    private val executor by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "Limpar-dados") } }

    /** null = limpou; senão o motivo, para o painel mostrar. Só app instalado. */
    fun clear(ctx: Context, pacote: String, deSistemaTambem: Boolean = false): String? {
        if (ProtectedApps.isProtected(ctx, pacote)) return "este app é protegido"
        val ai = try { ctx.packageManager.getApplicationInfo(pacote, 0) } catch (e: Exception) { return "app não encontrado" }
        // [deSistemaTambem]: a saída do hóspede limpa YouTube/Netflix de fábrica (são apps de sistema no Google TV);
        // o painel continua recusando. ProtectedApps acima segura os essenciais nos dois casos.
        if (!deSistemaTambem && ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0) return "app do sistema: limpe pelas Configurações da TV"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return "Android antigo demais"
        if (!TvOwner.isOwner(ctx)) return "o Sofaly não é mais o dono do aparelho (Device Owner)"
        val pronto = CountDownLatch(1)
        var ok = false
        try {
            ctx.getSystemService(DevicePolicyManager::class.java).clearApplicationUserData(
                AppIdentity.admin(ctx), pacote, executor
            ) { _, sucesso -> ok = sucesso; pronto.countDown() }
        } catch (e: Exception) { android.util.Log.w("AppDataClear", "clearApplicationUserData recusado: ${e.safeSummary()}"); return "o Android recusou" }
        if (!pronto.await(30, TimeUnit.SECONDS)) return "o Android não respondeu em 30 s"
        return if (ok) null else "o Android recusou"
    }
}
