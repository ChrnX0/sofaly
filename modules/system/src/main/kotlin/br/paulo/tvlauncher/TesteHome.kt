package br.paulo.tvlauncher

/** Partes da HOME que o adb pode esconder para medir a GPU (ver HOME_TESTE no ControleShizukuReceiver). Volta tudo ao reiniciar. */
object TesteHome {
    @Volatile var capa = true
    @Volatile var fundo = true
    @Volatile var capaAnima = true    // false: a capa troca sem o esmaecer de 260 ms
    @Volatile var capaCamada = true   // false: a capa sem camada de hardware
    /** true: a barra única inteira numa camada de hardware (protótipo da #714: um quadro que só muda um ícone deixa de
     *  refazer todas as operações da barra). Desligado por padrão; só para medir na Sala. */
    @Volatile var barraCamada = false
    @Volatile var aplicar: (() -> Unit)? = null
}
