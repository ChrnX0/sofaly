pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        // Plugin do Shizuku (gera as "pontes" para APIs escondidas do Android); usado pelos módulos em shizuku/.
        id("dev.rikka.tools.refine") version "4.4.0"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
    // Catálogo com os mesmos nomes que o Shizuku usa nos build.gradle dele (libs.hidden.stub etc.).
    versionCatalogs {
        create("libs") {
            version("hidden-api", "4.4.0")
            library("hidden-compat", "dev.rikka.hidden", "compat").versionRef("hidden-api")
            library("hidden-stub", "dev.rikka.hidden", "stub").versionRef("hidden-api")
            version("refine", "4.4.0")
            library("refine-runtime", "dev.rikka.tools.refine", "runtime").versionRef("refine")
            library("refine-annotation", "dev.rikka.tools.refine", "annotation").versionRef("refine")
            library("refine-annotation-processor", "dev.rikka.tools.refine", "annotation-processor").versionRef("refine")
        }
    }
}

rootProject.name = "sofaly"
include(":app")
// Refatoração G (27/11/2026): lógica pura sem tela, R nem BuildConfig (ver core/build.gradle.kts).
include(":core")
include(":resources")   // refatoração G: recursos do app (a pasta continua em app/src/main/res)
// Refatoração G, etapa 5: módulos por área, na pasta modules/ (nomes em inglês). Clima primeiro.
include(":weather")
project(":weather").projectDir = file("modules/weather")
include(":media")
project(":media").projectDir = file("modules/media")
include(":listen")
project(":listen").projectDir = file("modules/listen")
include(":system")
project(":system").projectDir = file("modules/system")
include(":ui")
project(":ui").projectDir = file("modules/ui")
include(":adb")   // 02/12/2026: transporte do shell próprio (cliente adb), plano do privilégio
project(":adb").projectDir = file("modules/adb")
include(":lending")   // passo 3 do privilégio (02/12/2026): empréstimo do shell e do dono a outros apps
project(":lending").projectDir = file("modules/lending")
include(":privilege")   // passo 4 do privilégio (02/12/2026): Device Owner em processo, logo abaixo do :app
project(":privilege").projectDir = file("modules/privilege")
include(":android-json")   // só testes: o org.json do próprio Android (test-support/android-json/NOTICE.md)
project(":android-json").projectDir = file("test-support/android-json")
include(":celular")   // ideia 101: app de celular (casca fina do painel)
include(":extras")    // plugin Sofaly Extras (16/11/2026): app separado do site, ver extras/build.gradle.kts
// Refatoração G (27/11/2026): partes baixadas sob demanda. Só no build com partes (-Psplits); no build de sempre o app
// leva tudo dentro, como antes (ver app/build.gradle.kts).
if (providers.gradleProperty("splits").isPresent) {
    include(":translate", ":tunnel")
    project(":translate").projectDir = file("features/translate")
    project(":tunnel").projectDir = file("features/tunnel")
}

// Servidor do Shizuku embutido (fork thedjchi, ver shizuku/NOTICE.md). Saiu em 12/11/2026 (o APK definia as permissões
// do Shizuku e não instalava onde o app Shizuku existia) e voltou em 15/11/2026 SEM definir permissão nenhuma: o
// launcher empresta o shell a outros apps, com autorização por PIN. Os nomes dos projetos são os mesmos da origem
// (":server", ":aidl"...) porque os build.gradle deles se referenciam assim.
include(":server", ":starter", ":common")
project(":server").projectDir = file("shizuku/server")
project(":starter").projectDir = file("shizuku/starter")
project(":common").projectDir = file("shizuku/common")
for (m in listOf("aidl", "shared", "server-shared", "rish", "provider", "api")) {
    include(":$m")
    project(":$m").projectDir = file("shizuku/api/$m")
}

// Servidor do Dhizuku (Dhizuku-API, MIT, ver dhizuku/NOTICE.md): o launcher, que é o Device Owner, empresta o dono a
// outros apps (15/11/2026). Sem a AndroidAppProcess (LGPL) da origem: DhizukuProcess próprio.
include(":dhizuku-server_api")
project(":dhizuku-server_api").projectDir = file("dhizuku/server_api")

// App de teste do empréstimo de shell (cliente mínimo do Shizuku). Fica fora do build normal (CI e Release):
// ./gradlew -PclienteShizuku :cliente-shizuku:assembleDebug
if (providers.gradleProperty("clienteShizuku").isPresent) {
    include(":cliente-shizuku")
    project(":cliente-shizuku").projectDir = file("ferramentas/cliente-shizuku")
}
