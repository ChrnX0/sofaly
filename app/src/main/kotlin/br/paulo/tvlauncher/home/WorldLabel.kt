package br.paulo.tvlauncher.home

/** O desenho de cada mundo (o mesmo da categoria na barra). O lugar do nome (pílula ou coluna) saiu com a cruz, em 01/12/2026. */
object WorldLabel {
    /** O desenho do mundo, o mesmo da categoria na linha da cruz. */
    fun tipo(c: CruzLogica.Categoria): IconeCruz.Tipo = when (c) {
        CruzLogica.Categoria.FERRAMENTAS -> IconeCruz.Tipo.FERRAMENTAS
        CruzLogica.Categoria.CONTINUAR -> IconeCruz.Tipo.CONTINUAR
        CruzLogica.Categoria.ASSISTIR -> IconeCruz.Tipo.ASSISTIR
        CruzLogica.Categoria.OUVIR -> IconeCruz.Tipo.OUVIR
        CruzLogica.Categoria.JOGAR -> IconeCruz.Tipo.JOGAR
        CruzLogica.Categoria.APLICATIVOS -> IconeCruz.Tipo.APLICATIVOS
    }
}
