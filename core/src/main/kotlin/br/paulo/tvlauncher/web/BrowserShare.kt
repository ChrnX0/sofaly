package br.paulo.tvlauncher.web

/**
 * "Mandar para o celular" (item 4 da fila do navegador, 02/12/2026): o caminho do celular para a TV já existe (o
 * "compartilhar" do celular, Compartilhar.kt, ideia 55); este é o caminho de volta.
 *
 * Porquê: a TV é ruim para ler matéria longa, preencher formulário ou copiar um endereço. Para quê: a página aberta na
 * TV vira um QR code; a pessoa aponta a câmera do celular e a mesma página abre lá, sem digitar nada e sem a TV
 * mandar o endereço para servidor nenhum (o QR é desenhado na hora, na própria TV). Como: [qrText] devolve o endereço
 * que vai no código, ou null se não dá (não é http/https, ou é longo demais para um QR que a câmera leia a 3 m).
 */
object BrowserShare {
    /** Acima disso o QR fica denso demais para ler da poltrona. */
    const val MAX = 600

    fun qrText(url: String?): String? {
        val u = url?.trim().orEmpty()
        return u.takeIf { BrowserRules.allowed(it) && it.length <= MAX }
    }
}
