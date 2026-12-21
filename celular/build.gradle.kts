// App de celular do One TV (ideia 101, 14/11/2026): casca fina que embute o painel web da TV. Nada de telas
// duplicadas: o painel continua sendo o da TV (app/src/main/assets/painel). O que só o app faz:
//  1. acha as TVs da casa sozinho (mDNS "_tvlauncher._tcp", o mesmo anúncio do PainelVizinhos da TV);
//  2. pareia lendo o QR da TV uma vez e FIXA o certificado https dela (impressão SHA-256 que vem no QR): sem instalar
//     certificado no celular, e nunca aceita outro depois (mais rígido que confiar numa CA; ver Pareamento.kt);
//  3. botões de volume do celular = volume da TV; 4. "Compartilhar" do Android manda para a TV; 5. várias TVs.
// applicationId próprio: NUNCA o do launcher (tv.sofaly.launcher), que é o Device Owner das TVs.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.paulo.onetv.celular"
    compileSdk = 36
    testOptions { unitTests.isIncludeAndroidResources = true }   // o Robolectric precisa dos textos e cores (telas/)

    defaultConfig {
        // Família tv.sofaly.* (a TV é tv.sofaly.launcher). Paulo, 19/11 e 23/11/2026: pacote público sem o nome dele. O
        // namespace (nome do código) fica, como no launcher.
        applicationId = "tv.sofaly.phone"
        minSdk = 29          // SslCertificate.getX509Certificate (fixar o certificado da TV) é do Android 10
        targetSdk = 35
        // Mesmo relógio do launcher (app/build.gradle.kts): cresce a cada compilação. No Release vem pronto em
        // `-PversionCode=N`, o MESMO número do launcher: calcular aqui de novo dava 1 minuto a mais quando o relógio virava
        // entre o `date` do release.yml e a configuração do Gradle, e a conferência do Release parava (27/11/2026).
        versionCode = (project.findProperty("versionCode") as String?)?.toInt()
            ?: ((System.currentTimeMillis() - 1_767_225_600_000L) / 60_000L).toInt()
        versionName = "1.0"
    }

    // A mesma chave do launcher no "Build e Release" (variáveis de ambiente do release.yml); fora dele, a debug.
    val keystoreDoAmbiente = System.getenv("ASSINATURA_ARQUIVO")?.takeIf { it.isNotBlank() }
    signingConfigs {
        create("release") {
            if (keystoreDoAmbiente != null) {
                storeFile = file(keystoreDoAmbiente)
                storePassword = System.getenv("ASSINATURA_SENHA")?.trim()?.takeIf { it.isNotBlank() } ?: "android"
                keyAlias = System.getenv("ASSINATURA_ALIAS")?.trim()?.takeIf { it.isNotBlank() } ?: "androiddebugkey"
                keyPassword = System.getenv("ASSINATURA_SENHA_CHAVE")?.trim()?.takeIf { it.isNotBlank() } ?: storePassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keystoreDoAmbiente != null) "release" else "debug")
        }
    }
    // Tamanho do APK (07/12/2026; antes 854.315 bytes): só os idiomas do app (o zxing/androidx traziam ~80 locales de
    // textos que nenhuma tela usa), recursos sem uso fora (shrinkResources abaixo) e arquivos de dados que o código
    // nunca lê (mensagens do validador X.509 do bcprov e os .kotlin_builtins da reflexão, que o app não usa).
    androidResources {
        localeFilters += listOf("en", "pt", "pt-rPT", "ar", "cs", "da", "de", "el", "es", "fi", "fr", "hi", "hu", "in", "it", "ja",
            "ko", "nb", "nl", "pl", "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh-rCN")
    }
    packaging {
        resources.excludes += listOf("org/bouncycastle/x509/CertPathReviewerMessages*.properties", "kotlin/**/*.kotlin_builtins",
            "META-INF/versions/**", "META-INF/*.version", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
    }
    // BuildConfig.DEBUG (03/12/2026): liga o StrictMode só no APK de depuração (DebugStrictMode.kt).
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // Leitor de QR (ZXing, Apache-2.0): funciona sem os serviços do Google.
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    // O leitor chama androidx.core (ContextCompat/ActivityCompat, para a permissão da câmera), mas o POM do 4.3.0 não
    // declara essa dependência: sem esta linha o R8 deixava a referência solta e o app FECHAVA ao tocar em "Ler o QR
    // da TV" (NoClassDefFoundError; v475825, Paulo 27/11/2026). ZxingDependenciaTest confere que ela continua aqui.
    implementation("androidx.core:core:1.16.0")
    // Relay do api.sofaly.tv (26/11/2026): Ed25519/X25519/HKDF da relay-core (mesma versão do app da TV).
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")
    testImplementation("junit:junit:4.13.2")
    testImplementation(project(":android-json"))
    // Teste de telas do celular (02/12/2026): o Robolectric desenha as telas (gráficos nativos), como no app da TV.
    // Com o conscrypt do Robolectric: o celular não tem a ponte org/conscrypt do app, e sem ele o Robolectric não sobe.
    testImplementation("org.robolectric:robolectric:4.18.1")
}

// As telas (pasta telas/) só rodam com -Ptelas (workflow telas.yml), como no app da TV: baixam o Android do Robolectric.
tasks.withType<Test>().configureEach {
    // O HttpURLConnection do Java descarta em silêncio o cabeçalho Origin (lista de "restritos"); o do Android (OkHttp)
    // manda. Sem isto, os testes de fluxo (fluxos/) não veriam o Origin que o painel da TV exige num POST (03/12/2026).
    systemProperty("sun.net.http.allowRestrictedHeaders", "true")
    // Pilha inteira de quem falha, sempre: a curta do CI escondia a origem do NPE do FullPanelTest (07/12/2026).
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    if (!project.hasProperty("telas")) exclude("br/paulo/onetv/celular/telas/**")
    else {
        filter { includeTestsMatching("br.paulo.onetv.celular.telas.*") }
        maxHeapSize = "2g"
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
}

// Relay (26/11/2026): a mesma parte pura que o app da TV usa (relay-core/), compilada aqui também.
android.sourceSets["main"].java.srcDir(rootProject.file("relay-core/src/main/kotlin"))

// Leitura de texto de JSON (JsonText.kt): o mesmo arquivo compilado no :core e no celular.
android.sourceSets["main"].java.srcDir(rootProject.file("core/src/shared/kotlin"))
