package br.paulo.tvlauncher

/** Partes da HOME que o adb pode esconder para medir a GPU (ver HOME_TESTE no ControleShizukuReceiver). Volta tudo ao reiniciar. */
object TesteHome {
    @Volatile var capa = true
    @Volatile var fundo = true
    @Volatile var capaAnima = true    // false: a capa troca sem o esmaecer de 260 ms
    @Volatile var capaCamada = true   // false: a capa sem camada de hardware
    @Volatile var aplicar: (() -> Unit)? = null
}
