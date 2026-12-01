package br.paulo.tvlauncher.privilege

import rikka.shizuku.Shizuku

/**
 * Quem pode usar o shell emprestado (servidor do Shizuku embutido). Porte do AuthorizationManager do app Shizuku (fork thedjchi):
 * a decisão fica guardada NO SERVIDOR (shizuku_server), como flags por uid; o launcher, como gerente, só lê e muda.
 *
 * Tudo aqui fala com o binder do servidor; só funciona com `Shizuku.pingBinder() == true`.
 */
object AutorizacoesShizuku {
    // Mesmos valores do servidor (ShizukuConfig): o "permitido" e o "negado" ficam em bits de uma flag por uid.
    private const val FLAG_ALLOWED = 1 shl 1
    private const val FLAG_DENIED = 1 shl 2
    private const val MASK_PERMISSION = FLAG_ALLOWED or FLAG_DENIED

    fun permitido(uid: Int): Boolean = (Shizuku.getFlagsForUid(uid, MASK_PERMISSION) and FLAG_ALLOWED) == FLAG_ALLOWED

    fun permitir(uid: Int) = Shizuku.updateFlagsForUid(uid, MASK_PERMISSION, FLAG_ALLOWED)

    /** Revoga: o app volta a "nunca perguntado" (ele pode pedir de novo, e a tela de pedido reaparece). */
    fun revogar(uid: Int) = Shizuku.updateFlagsForUid(uid, MASK_PERMISSION, 0)
}
