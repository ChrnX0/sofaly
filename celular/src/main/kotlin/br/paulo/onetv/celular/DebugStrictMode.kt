package br.paulo.onetv.celular

import android.os.StrictMode

/**
 * StrictMode só no APK de depuração (03/12/2026), como o do launcher (app/.../DebugStrictMode.kt). Por quê: disco, rede
 * e chamadas lentas na thread da tela travam o app sem aviso. Para quê: num build debug cada caso sai no logcat
 * (`adb logcat -s StrictMode`) com a pilha, e rede na thread da tela derruba o app na hora. No release
 * [BuildConfig.DEBUG] é a constante false e o R8 corta o resto (DebugStrictModeGateTest, no app da TV, confere a guarda).
 * Sem detectCleartextNetwork: a TV sem certificado fixado responde em http na rede de casa (Pareamento.kt), por desenho.
 * As políticas partem das que o Android já pôs (um Builder() vazio apagaria a morte por file:// exposto do targetSdk >= 24).
 */
object DebugStrictMode {
    fun install() {
        if (!BuildConfig.DEBUG) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy())
                .detectNetwork()
                .detectDiskReads()
                .detectDiskWrites()
                .detectCustomSlowCalls()
                .detectResourceMismatches()
                .penaltyLog()
                .penaltyDeathOnNetwork()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder(StrictMode.getVmPolicy())
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build()
        )
    }
}
