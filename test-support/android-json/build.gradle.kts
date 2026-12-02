// O org.json do próprio Android (libcore do android14-release, Apache-2.0, ver NOTICE.md), só para os testes do computador
// (refatoração G, 02/12/2026). Por quê: o org.json do android.jar é só casca nos testes ("Stub!"), e o da Maven ou o
// jar antigo da vaadin (2013) diferem do que a TV roda: ordem das chaves, "/" escapado, "[1,]", \u inválido.
// Como: as 6 classes copiadas sem mudar uma linha de lógica; só saíram as anotações internas do Android
// (@UnsupportedAppUsage, @SystemApi, @NonNull/@Nullable do libcore), que não existem fora do sistema.
plugins { `java-library` }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
