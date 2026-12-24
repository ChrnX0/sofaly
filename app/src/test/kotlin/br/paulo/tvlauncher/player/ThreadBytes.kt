package br.paulo.tvlauncher.player

/**
 * Quantos bytes a thread atual aloca ao rodar um bloco. Serve para comparar o TRABALHO de dois caminhos (24/12/2026): o
 * relógio depende da carga da máquina (na CI a cópia binária já "levou" 296 ms contra 129 do JSON, com o mesmo código);
 * a alocação é da própria thread e sai igual com a máquina livre ou ocupada. Por reflexão, porque o
 * java.lang.management não entra no classpath dos testes do Android.
 */
object ThreadBytes {
    private val mx = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
    private val metodo = Class.forName("com.sun.management.ThreadMXBean")
        .getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)

    private fun agora() = metodo.invoke(mx, Thread.currentThread().id) as Long

    fun de(bloco: () -> Unit): Long {
        val antes = agora()
        bloco()
        return agora() - antes
    }
}
