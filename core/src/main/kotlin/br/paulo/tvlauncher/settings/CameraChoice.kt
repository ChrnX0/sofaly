package br.paulo.tvlauncher.settings

/**
 * A lista "Câmera da casa como fundo" do Ajuste fino (caça de defeitos, 02/12/2026).
 *
 * Porquê: com a lista de câmeras vazia a tela só avisava "o Home Assistant não tem câmeras" e não abria a lista, e era nela
 * que ficava o "Nenhuma", o único jeito de tirar uma câmera já escolhida. Câmera apagada no HA, ou o HA fora do ar (a busca
 * falha e virava lista vazia), deixava o fundo tentando para sempre uma câmera que não responde.
 * Como: [ids] monta a lista com "Nenhuma" sempre que há algo a limpar, e mantém a câmera escolhida mesmo se o HA não a
 * listou; [problema] separa "o HA não respondeu" de "o HA não tem câmeras". Puro (CameraChoiceTest).
 */
object CameraChoice {
    enum class Problema { NENHUM, SEM_CAMERAS, FORA_DO_AR }

    /** [cameras] = ids das câmeras que o HA listou; null = a busca falhou. */
    fun problema(cameras: List<String>?): Problema = when {
        cameras == null -> Problema.FORA_DO_AR
        cameras.isEmpty() -> Problema.SEM_CAMERAS
        else -> Problema.NENHUM
    }

    /**
     * Os ids da lista, o primeiro "" = Nenhuma. Vazia = não há o que escolher nem o que limpar (só o aviso).
     * A [atual] que o HA não listou (apagada ou HA fora do ar) continua na lista, marcada, para a pessoa ver o que está valendo.
     */
    fun ids(cameras: List<String>?, atual: String): List<String> {
        val lista = cameras.orEmpty().filter { it.isNotEmpty() }.distinct()
        if (lista.isEmpty() && atual.isEmpty()) return emptyList()
        return listOf("") + lista + listOfNotNull(atual.takeIf { it.isNotEmpty() && it !in lista })
    }
}
