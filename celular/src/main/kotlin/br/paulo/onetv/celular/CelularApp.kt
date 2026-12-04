package br.paulo.onetv.celular

import android.app.Application

/** Só para o [ApiTv] ter um Context em qualquer ponto de entrada (tela, notificação, bloco rápido, compartilhar). */
class CelularApp : Application() {
    /** StrictMode só no APK de depuração (DebugStrictMode.kt), antes de tudo. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        DebugStrictMode.install()
    }

    override fun onCreate() {
        super.onCreate()
        ApiTv.iniciar(this)
    }
}
