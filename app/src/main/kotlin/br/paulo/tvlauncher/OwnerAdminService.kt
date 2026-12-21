package br.paulo.tvlauncher

import android.app.admin.DeviceAdminService

/**
 * Âncora do processo no boot (08/12/2026). Enquanto somos Device Owner, o sistema (DevicePolicyManagerService,
 * `startOwnerService`) liga-se sozinho a este serviço quando o usuário destrava ("unlock-user"), quando o pacote é
 * atualizado ("package-broadcast") e religa se o processo morrer. Medido na Sala (v491939): o usuário destrava em
 * ~30,0 s, o launcherx nasce em 31,66 s e o nosso processo só em 32,01 s (pelo serviço de acessibilidade). Com esta
 * âncora o nosso processo nasce já no destravar, ~1,6 s antes do Google: a cortina e o pedido cedo da HOME
 * (LauncherApp) chegam primeiro.
 *
 * Não é directBootAware de propósito: com o usuário ainda trancado o app não lê as próprias preferências.
 * Não faz nada sozinho: só existir já basta para o sistema subir o processo e mantê-lo em primeiro plano.
 */
class OwnerAdminService : DeviceAdminService() {
    override fun onCreate() {
        super.onCreate()
        br.paulo.tvlauncher.observer.StartupTrace.marcar("dono_servico")
    }
}
