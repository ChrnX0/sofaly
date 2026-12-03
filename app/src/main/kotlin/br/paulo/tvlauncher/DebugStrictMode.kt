package br.paulo.tvlauncher

import android.os.StrictMode

/**
 * StrictMode só no APK de depuração (03/12/2026, caça de trabalho na thread da tela). Por quê: disco, rede e chamadas
 * lentas na thread da tela viravam travadinhas na HOME que só apareciam medindo à mão. Para quê: num build debug cada
 * caso sai no logcat (`adb logcat -s StrictMode`) com a pilha de quem chamou, e rede na thread da tela derruba o app na
 * hora (já era assim pelo padrão do Android; a política nova mantém).
 * Como: [install] roda no começo de cada processo do launcher (LauncherApp.attachBaseContext: principal, :player,
 * :browser, :migration), antes até dos ContentProviders. No release [BuildConfig.DEBUG] é a constante false: o Kotlin a
 * copia no código, o `return` vira incondicional e o R8 corta o resto (DebugStrictModeGateTest confere a guarda).
 * Fora de propósito: detectCleartextNetwork (o painel na 8080, o MTP, o SSDP e as listas IPTV em http são texto puro na
 * rede de casa por desenho; a regra é do uid inteiro no netd e só encheria o log) e detectNonSdkApiUsage (o shell próprio
 * e o Shizuku usam APIs escondidas de propósito).
 */
object DebugStrictMode {
    /** Liga as políticas na thread que chamou (a da tela) e no processo. No release não faz nada. */
    fun install(processName: String?) {
        if (!BuildConfig.DEBUG) return
        // ":dhizuku_usuario" roda código de OUTRO app (UserService do Dhizuku): nada nosso para vigiar lá.
        if (processName?.endsWith(":dhizuku_usuario") == true) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectNetwork()
                .detectDiskReads()
                .detectDiskWrites()
                .detectCustomSlowCalls()
                .detectResourceMismatches()
                .penaltyLog()
                .penaltyDeathOnNetwork()   // rede na thread da tela tem de cair no debug, para ser vista
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build()
        )
    }
}
