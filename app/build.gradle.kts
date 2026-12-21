import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 04/11/2026: o build não lê mais o local.properties (além do sdk.dir, que o Gradle lê sozinho). As credenciais da
// VPN própria (vpn.* ali dentro) iam em texto puro para o APK via BuildConfig; com a troca para o app AdGuard VPN
// elas saíram do build. O local.properties do dono continua como está.

// Dados pessoais, chaves dos serviços e as outras constantes de build (PLAY, VERSION_CODE...) saíram daqui para o
// resources/build.gradle.kts (refatoração G, 27/11/2026): a classe br.paulo.tvlauncher.BuildConfig é gerada lá, com o
// mesmo nome e as mesmas constantes, para que os módulos de área também a enxerguem.
// Refatoração G (27/11/2026): `-Psplits` monta o app como base + partes baixadas sob demanda (features/translate e
// features/tunnel), num .aab (bundleRelease) que o bundletool parte em APKs. Sem a propriedade, o build é o de sempre:
// um APK por arquitetura com tudo dentro (o que as TVs atuais e o site baixam).
val comPartes = project.hasProperty("splits")

android {
    namespace = "br.paulo.tvlauncher"
    // Ideia 96: o Robolectric precisa dos recursos (textos, cores) para desenhar as telas nos testes.
    testOptions { unitTests.isIncludeAndroidResources = true }
    // 36 (antes 34): veio com o Shizuku embutido em 04/11/2026 (androidx.core 1.16 pede compileSdk >= 35); ficou.
    // Não muda o comportamento na TV: quem manda nisso é o targetSdk, que continua 34.
    // 37 (21/11/2026): a hiddenapibypass 6.2 (#384) exige compilar contra a API 37. Só muda o compilar, não a TV.
    compileSdk = 37

    defaultConfig {
        // 19/11/2026 (decisão do Paulo: nenhum pacote público com o nome dele): o app é tv.sofaly.launcher, no site e na
        // Play. O namespace do código continua br.paulo.tvlauncher (classes não mudam). `-Plegacy` monta a PONTE com o
        // pacote antigo: a versão que as TVs antigas instalam e que passa o Device Owner e os ajustes para o app novo
        // (PackageMigration.kt). Só existe enquanto houver TV no pacote antigo.
        applicationId = if (project.hasProperty("legacy")) "br.paulo.tvlauncher" else "tv.sofaly.launcher"
        minSdk = 29   // Android 10, o mínimo do Google TV (15/11/2026: abaixo disso ~27 chamadas de API 28-29 derrubavam o launcher)
        targetSdk = 34
        // 04/11/2026: a atualização automática (GitHub Releases) precisa de um versionCode que sempre cresce, senão o
        // Android recusa a instalação ("downgrade"). Usamos os minutos desde 01/01/2026 na hora do build, no PC e no
        // GitHub: todo build novo é maior que qualquer um mais antigo, de qualquer branch. Antes era sempre 1.
        // Cabe num Int por uns 4 mil anos.
        // `-PversionCode=N`: o Release monta a ponte e o app novo com o MESMO número (dois builds podem cair em minutos
        // diferentes, e a ponte reconhece o app novo do mesmo Release pela tag).
        // Calculado uma vez só no build.gradle.kts da raiz: o BuildConfig (no :resources) usa o mesmo número.
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: rootProject.extra["sofalyVersionCode"] as Int
        versionName = "1.0"
    }

    // resources.arsc menor (04/12/2026): a TV de 32 bits às vezes não consegue mapear o resources.arsc de ~10 MB no
    // system_server. As bibliotecas (appcompat, material...) traziam textos em ~55 línguas que o app não tem; nelas o
    // Android já mostrava o app em inglês. Ficam só as línguas que o app traduz (as pastas values-*); nenhuma sai.
    // Medido: 10,88 MB -> 9,56 MB. Língua nova no app = entra aqui também (LocaleFiltersTest confere).
    androidResources {
        localeFilters += listOf("en", "ar", "b+tlh", "cs", "da", "de", "el", "es", "fi", "fr", "hi", "hu", "in", "it", "ja", "ko",
            "nb", "nl", "pl", "pt", "pt-rPT", "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh-rCN")
    }

    // Um APK por arquitetura (12/11/2026, pedido do dono: versões de 32 e 64 bits no GitHub).
    // - armeabi-v7a (32 bits): o da Sala. `getprop ro.product.cpu.abilist` na TV = armeabi-v7a,armeabi (lido em
    //   04/11/2026): o Chromecast com Google TV tem processador de 64 bits, mas o Android dele é só de 32.
    // - arm64-v8a (64 bits): aparelhos com Android de 64 bits (e a Play exige 64 bits para TV desde 01/08/2026).
    // Separados, não um universal: o túnel (libtsnet.so) pesa ~8 MB comprimido por arquitetura, e a Sala baixaria os
    // 8 MB do 64 bits a cada atualização sem nunca usar. Saem app-armeabi-v7a-release.apk e app-arm64-v8a-release.apk,
    // com o mesmo versionCode. Só essas duas: x86 e as outras não entram (antes o conscrypt trazia 4 ABIs, ~7 MB à toa).
    splits {
        abi {
            // Com -Psplits quem parte por arquitetura é o .aab (bundle { abi } abaixo); os APKs por ABI daqui quebram as partes.
            isEnable = !comPartes
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }

    buildFeatures {
        buildConfig = false   // a classe BuildConfig vem do :resources (mesmo nome, mesmas constantes)
    }

    // Extrai as .so para a pasta lib/arm do app instalado: o túnel (libtsnet.so) é um executável que o TunelTailscale roda
    // de lá (ver o fim deste arquivo). Até 12/11/2026 servia também à librish.so do Shizuku embutido, que saiu.
    packaging {
        jniLibs { useLegacyPackaging = true }
        // 04/11/2026: tabelas da assinatura pós-quântica "Picnic" do bouncycastle (vem de carona numa dependência da
        // libadb). Eram 1,2 MB comprimidos (~2,3 MB reais) no APK e nada do launcher usa Picnic: o pareamento
        // e o TLS do adb usam SPAKE2 (libspake2) e conscrypt. Medido no release: lowmcL1/L3/L5.bin.properties.
        resources {
            excludes += "org/bouncycastle/pqc/crypto/picnic/**"
            // Manifesto OSGi repetido no JSch e no error_prone_annotations (14/11/2026): metadado de servidor Java, não vai no APK.
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }

    // Chave de assinatura do release (04/11/2026). Se a variável ASSINATURA_ARQUIVO apontar para um keystore (no GitHub
    // ela vem do segredo ASSINATURA_KEYSTORE_B64), assina com ele. Senão, usa a chave debug desta máquina, como sempre.
    // Desde o reset de 10/11/2026 a Sala roda a chave PÚBLICA dos Releases (a "opção A" de 04/11, Sala na chave debug
    // do PC de build, foi trocada pelo dono) e se atualiza pelos Releases. No PC de build, build sem ASSINATURA_* sai com a chave
    // debug e o install -r na Sala falha por assinatura. O segredo do GitHub nunca é o debug.keystore do PC de build.
    val keystoreDoAmbiente = System.getenv("ASSINATURA_ARQUIVO")?.takeIf { it.isNotBlank() }
    signingConfigs {
        create("release") {
            if (keystoreDoAmbiente != null) {
                storeFile = file(keystoreDoAmbiente)
                storePassword = System.getenv("ASSINATURA_SENHA")?.trim()?.takeIf { it.isNotBlank() } ?: "android"           // padrão do keystore debug
                keyAlias = System.getenv("ASSINATURA_ALIAS")?.trim()?.takeIf { it.isNotBlank() } ?: "androiddebugkey"
                keyPassword = System.getenv("ASSINATURA_SENHA_CHAVE")?.trim()?.takeIf { it.isNotBlank() } ?: storePassword
            }
        }
    }

    // Perfil de abertura (04/12/2026): o R8 põe as classes de src/main/baselineProfiles/startup-prof.txt no começo do dex
    // (gerado pelo StartupProfileTest). Abertura a frio lê menos páginas do disco; o código em si não muda.
    experimentalProperties["android.experimental.r8.dex-startup-optimization"] = true

    buildTypes {
        release {
            // Release encolhe o APK e remove código não usado. Assina com a chave debug só para instalar via adb.
            isMinifyEnabled = true
            isShrinkResources = false
            // proguard-rules.pro (04/11/2026): mantém a libadb, o conscrypt e o sun-security, que são achados por nome
            // (reflexão, JNI). Sem elas o release quebrava o shell próprio.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keystoreDoAmbiente != null) "release" else "debug")
        }
    }

    // Build da Play (`./gradlew bundleRelease -Pplay`, 16/11/2026): o produto Sofaly. Package PRÓPRIO, decidido em 16/11/2026
    // e que nunca mais pode mudar depois de publicado; o namespace do código continua br.paulo.tvlauncher e a Sala segue
    // com applicationId br.paulo.tvlauncher (ver CLAUDE.md). Por cima do manifesto principal entra src/play/AndroidManifest.xml
    // (tira as permissões que a loja recusa) e a seção de dados das licenças (src/play/assets). A lista de cidades offline
    // (CidadesOffline.kt) fica em src/main/assets desde 19/11/2026: todo build acha a cidade/CEP sem serviço de fora.
    // Sem flavor de propósito: com flavor todas as tarefas mudariam de nome (assembleRelease, testReleaseUnitTest) e os
    // workflows e scripts da Sala quebrariam.
    if (project.hasProperty("playTest") && !project.hasProperty("play")) throw GradleException("-PplayTest só com -Pplay")
    if (project.hasProperty("play")) {
        if (project.hasProperty("legacy")) throw GradleException("-Pplay e -Plegacy não combinam: a Play é só tv.sofaly.launcher")
        defaultConfig.applicationId = "tv.sofaly.launcher"
        // Cópia de conferência da versão da Play (`-PplayTest`, 03/12/2026, workflow play-test.yml): outro pacote
        // (tv.sofaly.launcher.playtest), para instalar AO LADO do launcher da Sala sem tocar nele. Com o mesmo pacote,
        // a mesma chave substituiria o launcher da Sala (Device Owner incluído) pela versão da Play. Os provedores usam
        // ${applicationId}, então não colidem; a permissão de assinatura MIGRATION repetida vale porque a chave é a mesma.
        if (project.hasProperty("playTest")) defaultConfig.applicationIdSuffix = ".playtest"
        sourceSets.getByName("main").assets.srcDir("src/play/assets")
        sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
        sourceSets.getByName("debug").manifest.srcFile("src/play/AndroidManifest.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    if (comPartes) {
        dynamicFeatures += setOf(":translate", ":tunnel")
        // As mesmas duas arquiteturas dos APKs de sempre (algumas dependências trazem x86, que nenhuma TV nossa usa).
        defaultConfig.ndk.abiFilters += setOf("armeabi-v7a", "arm64-v8a")
        // Partes só por arquitetura: idioma e densidade ficam na base (a TV muda de idioma sem baixar nada).
        bundle {
            language { enableSplit = false }
            density { enableSplit = false }
            abi { enableSplit = true }
        }
    }
}

// Kotlin 2.2 trocou o bloco kotlinOptions { } (dentro de android) por este.
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// Antes eram zero dependências, de propósito (APK menor, menos RAM na TV). Até 03/11/2026 tinha a API do Shizuku
// aqui (app Shizuku desinstalado, dependência removida); hoje só o shell próprio:
dependencies {
    // Refatoração G: a lógica pura mora no módulo :core (mesmos pacotes e nomes de classe; nada muda na TV).
    implementation(project(":core"))
    // Etapa 3: os recursos (R) moram no :resources; a pasta continua em src/main/res, mas quem a compila é ele.
    implementation(project(":resources"))
    implementation(project(":weather"))   // refatoração G, etapa 5: clima, previsão, céu e localização
    implementation(project(":media"))     // refatoração G, etapa 5: dados do player (catálogos, fichas, legendas)
    implementation(project(":listen"))    // refatoração G, etapa 7: dados do Ouvir (rádios, podcasts, transcrição)
    implementation(project(":system"))    // refatoração G, 30/11/2026: camada de sistema sem tela (config, privilégios, regras)
    implementation(project(":ui"))        // refatoração G, 30/11/2026: base visual (Estilo, tokens, peças da home e das configurações)
    implementation(project(":adb"))       // refatoração G, 02/12/2026: transporte do shell próprio (cliente adb, executor, vídeo da tela)
    implementation(project(":lending"))   // refatoração G, 02/12/2026: empréstimo do shell (Shizuku) e do dono (Dhizuku) a outros apps
    implementation(project(":privilege")) // refatoração G, 02/12/2026: Device Owner em processo (PrivilegioDO)
    // Shell proprio MARCO 2: cliente ADB embutido (pareamento + TLS + shell). Licenca Apache-2.0 (opcao da dupla).
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("com.github.MuntashirAkon:sun-security-android:1.1")
    // Relay do api.sofaly.tv (26/11/2026): Ed25519/X25519/HKDF (relay/RelayCrypto.kt). Já vinha no APK pela libadb, mas
    // como "runtime" (fora do classpath de compilação); declarado aqui na MESMA versão, para não entrar uma segunda.
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")

    // Empréstimo de shell (15/11/2026, "poder máximo"): o servidor do Shizuku EMBUTIDO. As classes do servidor
    // precisam estar no APK do launcher, porque o processo shizuku_server é iniciado com
    // `app_process -Djava.class.path=<este APK>`. "provider" + "api" = o lado gerente: recebe o binder do servidor.
    implementation(project(":server"))
    implementation(project(":provider"))
    implementation(project(":api"))
    // Empréstimo do Device Owner (Dhizuku, 15/11/2026): servidor vendorizado (MIT, dhizuku/NOTICE.md) e a HiddenApiBypass
    // (Apache-2.0) só para ler o mapa de métodos do IDevicePolicyManager no filtro (FiltroDpm.kt).
    implementation(project(":dhizuku-server_api"))
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")
    // conscrypt-android SAIU (04/11/2026, -1,28 MB de lib nativa): sem ela a libadb usa o TLS 1.3 do próprio Android
    // (SslUtils: SSLContext.getInstance("TLSv1.3"), Android 10+) e, no pareamento, a exportKeyingMaterial da
    // conscrypt da plataforma. Testado na TV: ver o commit.


    // Perfil de compilação (04/11/2026). Medido na TV: o ArtService do Android 14 força o app de HOME para
    // "speed-profile", seja qual for o -m do `cmd package compile`, e sem perfil isso vira "verify" (o log do artd diz
    // "Merge skipped because there are no existing profiles"). Ou seja: o launcher rodava só interpretado/JIT.
    // O src/main/baseline-prof.txt vai dentro do APK, e este pacote grava o perfil na pasta do app quando ele abre
    // (ou pelo broadcast INSTALL_PROFILE, usado pelo build3.ps1). Depois o compile -m speed-profile passa a valer.
    // Desde 04/12/2026 o arquivo é o uso real da Sala (mais descanso e player inteiros), não o app todo: -14 MB de código
    // na HOME. Como regenerar: docs/real-use-profile.md.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // Corrotinas (21/11/2026, refatoração C): o trabalho de fundo (Fundo.kt) roda nelas. Já vinham no APK por tabela
    // (media3/mlkit puxam a 1.7.3); declarar a MESMA versão deixa explícito sem crescer o APK.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // QR code (login do Tailscale e endereço do MCP na tela da TV e no painel). Só o núcleo, sem câmera.
    implementation("com.google.zxing:core:3.5.4")

    // Player universal (06/11/2026): Media3 (ExoPlayer), o motor de vídeo do Google. "hls" = listas .m3u8, o formato
    // mais comum de canal ao vivo; .ts direto (Xtream) já vem no exoplayer. Sem o media3-ui: a tela é nossa (Views).
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    // Sessão de mídia dos players (SessaoMidia.kt, 17/11/2026): o sistema, o Gemini e o MCP passam a ver o que toca.
    implementation("androidx.media3:media3-session:1.11.1")
    // Ideia 90: tradução de legenda NA TV (ML Kit, offline; modelo de ~30 MB baixado no primeiro uso). +~12 MB no APK.
    // Com -Psplits ele vai para a parte features/translate (baixada sob demanda), não para a base.
    if (!comPartes) implementation("com.google.mlkit:translate:17.0.3")
    // Segurança (04/12/2026): o ML Kit translate 17.0.3 puxa okhttp 3.0.0 e okio 1.6.0 (GHSA-3cqm: certificado errado aceito,
    // corrigido só na linha 4.x; GHSA-w33c no okio). Presentes no APK (strings "okhttp/3.0.0" no dex). Força a linha corrigida;
    // OkHttpPatchGateTest confere os dois arquivos. Teste na TV: ligar a tradução, baixar um modelo novo e traduzir uma legenda.
    constraints {
        implementation("com.squareup.okhttp3:okhttp:4.12.0") { because("GHSA-3cqm-mf7h-prrj, GHSA-4hc2-jh7r-wrc3 (mlkit translate puxa 3.0.0)") }
        implementation("com.squareup.okio:okio:3.9.1") { because("GHSA-w33c-445m-f8w7 (mlkit translate puxa 1.6.0)") }
    }
    // Player completo (15/11/2026): FFmpeg (LGPL-2.1) e libass compilados por nós (nativo/compilar.sh), com cola própria
    // (nativo/cola + FfNativo.kt). Substitui a NextLib (GPL). As .so prontas ficam em nativo/libs (ver sourceSets abaixo).
    // SMB, FTP/FTPS e SFTP: declarados no :system (Ftp/Sftp/Smb moram lá desde 01/12/2026) e expostos por api().

    // Testes que rodam no computador (gradlew testReleaseUnitTest), sem TV: a parte do painel no navegador que não
    // usa o Android (PainelHttp, PainelSeguranca). Não entra no APK.
    testImplementation("junit:junit:4.13.2")
    // Shark (LeakCanary, Apache 2.0), só nos testes: diz quem segura uma tela fechada (HomeRecriadaSoltaTest) e lê o
    // retrato da TV (RetratoVazamentosTest, -Pretrato=<arquivo>). Não entra no APK.
    testImplementation("com.squareup.leakcanary:shark-android:2.14")
    // O org.json do android.jar é só casca nos testes do computador ("Stub!"): a IA (ComandosIa) precisa do de verdade.
    // É o org.json do próprio Android (libcore, Apache-2.0), não o da Maven: os dois diferem ("[1,]", "/" escapado,
    // optString de null), e o teste tem de ver o que a TV roda (refatoração G, 02/12/2026).
    testImplementation(project(":android-json"))
    // A árvore do JSON tipado dos módulos (ApiJson.parse devolve um JsonElement) para o ApiJsonTest comparar o que lê;
    // a mesma versão dos módulos, que já vai no APK (rodada 25, 02/12/2026).
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // Leitor de XML em fluxo para os testes do guia XMLTV (PlayerGuia.kt): na TV o Android já traz um (é o mesmo kxml).
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // Teste de tela por foto (ideia 96, 14/11/2026): o Robolectric desenha as telas de verdade (gráficos nativos) no
    // computador, sem emulador. Só roda com -Ptelas (ver tasks.withType<Test> abaixo): o "Build e Release" não paga isso.
    // Sem o conscrypt do Robolectric: ele é assinado e briga com a ponte nossa em org/conscrypt (mesmo pacote).
    testImplementation("org.robolectric:robolectric:4.18.1") { exclude(group = "org.conscrypt") }
}

// Ideia 96: os testes de tela (pasta telas/) baixam o Android do Robolectric (~150 MB na primeira vez) e levam minutos.
// Ficam fora do testReleaseUnitTest de sempre; rodam com "./gradlew testReleaseUnitTest -Ptelas" (workflow telas.yml).
tasks.withType<Test>().configureEach {
    if (!project.hasProperty("telas")) exclude("br/paulo/tvlauncher/telas/**")
    else {
        // 04/12/2026: o passo único passava de 28 min no CI. -PtelasSo=A,B roda só essas classes e -PtelasSem=A,B tira
        // essas (nomes simples, dentro de telas/); sem nenhum dos dois roda tudo, como sempre. O telas.yml usa os dois
        // para dividir o app em dois jobs.
        val telasSo = project.findProperty("telasSo")?.toString()?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val telasSem = project.findProperty("telasSem")?.toString()?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        filter {
            if (telasSo.isEmpty()) includeTestsMatching("br.paulo.tvlauncher.telas.*")
            else telasSo.forEach { includeTestsMatching("br.paulo.tvlauncher.telas.$it") }
            telasSem.forEach { excludeTestsMatching("br.paulo.tvlauncher.telas.$it") }
        }
        // 25/11/2026: com -PtelasTodas o TodoBotaoFazAlgoTest abre as 79 telas na mesma JVM e o padrão de 512 MB acabava;
        // o executor morria com "exit value 1" sem relatório. Com 3 GB passa (127 testes); o ubuntu-latest tem 16 GB.
        maxHeapSize = "3g"
        // 04/12/2026 (DiscoNaTelaTest): o Java 21 só deixa o teste pôr um SecurityManager (que vê cada arquivo aberto e
        // cada conexão) com esta opção. Sem ela nada muda; nenhum outro teste instala um.
        jvmArgs("-Djava.security.manager=allow")
    }
    // 27/11/2026: o CicloDeVidaTelaTest falhou uma vez no CI do #537 e o log só dizia "AssertionError at linha 128",
    // sem a lista de telas que deram problema. Com a mensagem inteira no log, a próxima falha já diz qual tela foi.
    // Desde 03/12/2026 vale também fora do -Ptelas: o PinSoControleTest falhou uma vez na main (05916bf) só com
    // "NullPointerException at ShadowImpl.java:12", sem pilha nem artefato para achar a causa.
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    systemProperty("telas.atualizar", project.hasProperty("telasAtualizar").toString())
    systemProperty("telas.todas", project.hasProperty("telasTodas").toString())   // as 26 línguas (24/11/2026)
    systemProperty("telas.auditoria", project.hasProperty("auditoria").toString())
    systemProperty("telas.submenus", project.hasProperty("submenus").toString())   // fotos dos submenus (SubmenusTelasTest)
    systemProperty("telas.submenus.so", (project.findProperty("submenusSo") ?: "").toString())
    systemProperty("telas.comdados", project.hasProperty("comDados").toString())   // telas que só abrem com dados (TelasComDadosTest)
    systemProperty("telas.loja", project.hasProperty("lojaPlay").toString())   // capturas da Play Store com hora real (PlayStoreShotsTest, 03/12/2026)
    systemProperty("telas.recriar", project.hasProperty("recriar").toString())
    systemProperty("retrato", (project.findProperty("retrato") ?: "").toString())   // heap dump da TV (EXTRAS --es o retrato) para o RetratoVazamentosTest   // com -PcomDados: refaz cada tela do estado guardado e solta memória (caça 02/12/2026)
    // Perfil de abertura (04/12/2026, StartupProfileTest): com -Ptelas -PstartupProfile o teste lista as classes que a HOME
    // carregou (log de carga da JVM, -Xlog) e regrava app/src/main/baselineProfiles/.
    systemProperty("perfil.inicio", project.hasProperty("startupProfile").toString())
    systemProperty("perfil.inicio.pasta", file("src/main/baselineProfiles").absolutePath)
    val logCarga = layout.buildDirectory.file("startup-profile/classes.log").get().asFile
    systemProperty("perfil.inicio.log", logCarga.absolutePath)
    systemProperty("perfil.inicio.mapping", layout.buildDirectory.file("outputs/mapping/release/mapping.txt").get().asFile.absolutePath)
    if (project.hasProperty("startupProfile")) {
        logCarga.parentFile.mkdirs()
        jvmArgs("-Xlog:class+load=info:file=${logCarga.absolutePath}")
    }
}

// Túnel para a internet (opção E, 05/11/2026): o programa Go em tunel/ (Tailscale embutido, tsnet) compilado para ARM
// 32 e 64 bits (um por APK, ver splits) e posto no APK como "libtsnet.so". O nome .so é o truque: o Android extrai as libs para a pasta nativa do app
// (useLegacyPackaging acima), que é a única de onde um app pode EXECUTAR um binário. TunelTailscale.kt o roda de lá.
// Sem o Go instalado na máquina (ex.: o PC de build hoje), o build segue sem o túnel e avisa; o resto do launcher não muda.
val pastaTunel = layout.buildDirectory.dir("tunel/jniLibs")
// Pasta de libs do Android -> GOARCH do Go. GOARM=7 só vale para o arm de 32 bits (o Go ignora no arm64).
val arquiteturasTunel = mapOf("armeabi-v7a" to "arm", "arm64-v8a" to "arm64")
// Remendo do netmon (tunel/_patches/netmon/polling.go, 09/12/2026): o túnel é Linux, o monitor de rede do Tailscale cai no
// sondador de 10 s, e cada rodada tenta netlink e /proc/net/route (negados pelo SELinux na TV: 18 negações por minuto o dia
// todo). O build copia o fonte para build/tunel/src, faz `go mod vendor` e troca só esse arquivo. Se o Tailscale mudar o
// arquivo original (hash abaixo), o túnel sai sem o remendo e o build avisa: confira o remendo e atualize o hash.
// Remendo do netcheck (tunel/_patches/netcheck/netcheck.go, 10/12/2026): todo o tráfego do túnel sai pelo proxy CONNECT
// do app, então o UDP nunca passa e cada netcheck media TODAS as ~20 regiões DERP por HTTPS (85% da CPU do túnel no
// perfil da Sala, ~2,9 s de CPU por requisição MCP). Com o remendo, a varredura completa roda no máximo a cada 30 min.
// Remendos: arquivo em vendor/ -> sha256 do original do Tailscale v1.104.6.
val remendosTunel = mapOf(
    "net/netmon/polling.go" to "795da6472af7e93acf8be7aede5e51badb74472d88c1c1d16845e5d915ebe476",
    "net/netcheck/netcheck.go" to "f0f907fde65f477137c67b7dd6841d7feb8bb224c42f8c1606e1e9f2b96fac08",
)
val compilarTunel = tasks.register("compilarTunel") {
    val fonte = rootProject.file("tunel")
    val copia = layout.buildDirectory.dir("tunel/src")
    val saidas = arquiteturasTunel.keys.map { pastaTunel.get().file("$it/libtsnet.so").asFile }
    inputs.dir(fonte)
    outputs.files(saidas)
    doLast {
        // Roda o go na pasta dada; -1 = Go não instalado.
        fun go(pasta: File, env: Map<String, String>, vararg args: String): Pair<Int, String> = try {
            val pb = ProcessBuilder(listOf("go") + args).directory(pasta).redirectErrorStream(true)
            pb.environment().putAll(env)
            val p = pb.start()
            val texto = p.inputStream.bufferedReader().readText()
            p.waitFor() to texto
        } catch (e: java.io.IOException) { -1 to "" }
        val src = copia.get().asFile
        src.deleteRecursively(); src.mkdirs()
        fonte.listFiles()!!.filter { it.isFile && (it.name.endsWith(".go") || it.name == "go.mod" || it.name == "go.sum") }
            .forEach { it.copyTo(File(src, it.name)) }
        val (vend, textoVend) = go(src, emptyMap(), "mod", "vendor")
        if (vend == -1) { logger.warn("túnel: Go não está instalado; o APK sai SEM o túnel para a internet (MCP)"); return@doLast }
        if (vend != 0) { logger.warn("túnel: go mod vendor falhou; o APK sai SEM o túnel:\n$textoVend"); saidas.forEach { it.delete() }; return@doLast }
        for ((caminho, original) in remendosTunel) {
            val alvo = File(src, "vendor/tailscale.com/$caminho")
            val remendo = File(fonte, "_patches/" + caminho.removePrefix("net/"))
            val hash = MessageDigest.getInstance("SHA-256").digest(alvo.readBytes()).joinToString("") { "%02x".format(it) }
            if (hash == original) remendo.copyTo(alvo, overwrite = true)
            else logger.warn("túnel: o $caminho do Tailscale mudou (sha256 $hash); o túnel sai SEM esse remendo. Confira tunel/_patches e atualize remendosTunel")
        }
        for ((abi, goarch) in arquiteturasTunel) {
            val saida = pastaTunel.get().file("$abi/libtsnet.so").asFile
            saida.parentFile.mkdirs()
            val env = mapOf("CGO_ENABLED" to "0", "GOOS" to "linux", "GOARCH" to goarch, "GOARM" to "7")
            val (codigo, texto) = go(src, env, "build", "-mod=vendor", "-trimpath", "-ldflags=-s -w", "-o", saida.absolutePath, ".")
            if (codigo != 0) { logger.warn("túnel ($abi): go build falhou:\n$texto"); saida.delete() }
        }
    }
}
// Com -Psplits o túnel vai para a parte features/tunnel (baixada por quem liga o acesso pela internet).
if (!comPartes) android.sourceSets["main"].jniLibs.srcDir(pastaTunel)
// O motor de tradução (MlKitSubtitles) mora em features/translate; no build de sempre entra no app.
if (!comPartes) android.sourceSets["main"].java.srcDir(rootProject.file("features/translate/src/main/kotlin"))
// Player: FFmpeg, libass e a cola nativa, já compilados (nativo/compilar.sh). O build do app não precisa do NDK.
android.sourceSets["main"].jniLibs.srcDir(rootProject.file("nativo/libs"))
// Refatoração G, etapa 3: src/main/res é compilada pelo módulo :resources (R = br.paulo.tvlauncher.resources.R).
// Se o app também a lesse, cada recurso entraria duas vezes.
android.sourceSets["main"].res.setSrcDirs(emptyList<File>())
// Relay do api.sofaly.tv (26/11/2026): a parte pura (relay-core/) é compilada no :system desde 01/12/2026 (lá mora o
// relay da TV); compilar aqui também poria cada classe duas vezes no APK.
tasks.named("preBuild") { dependsOn(compilarTunel) }

// Refatoração G (27/11/2026): os APKs das partes, para o Atualizador (o site e a Play não usam isto).
// `./gradlew :app:buildPartApks -Psplits` parte o .aab com o bundletool (a mesma versão que o AGP usa) e deixa, por
// arquitetura, em build/outputs/parts/<abi>/: base-master.apk + base-<abi>.apk (o app) e translate-*/tunnel-* (as partes).
// Assina com a chave do Release (ASSINATURA_*) quando existe, senão com a chave debug desta máquina, como o resto do build.
val bundletool by configurations.creating
dependencies { bundletool("com.android.tools.build:bundletool:1.18.3") }
if (comPartes) {
    val pastaPartes = layout.buildDirectory.dir("outputs/parts")
    val conjunto = layout.buildDirectory.file("outputs/parts/all.apks")
    val apagarSenhas = tasks.register<Delete>("deletePartApkSetPasswords") {
        delete(layout.buildDirectory.file("tmp/buildPartApkSet/ks"), layout.buildDirectory.file("tmp/buildPartApkSet/key"))
    }
    val montarConjunto = tasks.register<JavaExec>("buildPartApkSet") {
        dependsOn("bundleRelease")
        classpath = bundletool
        mainClass.set("com.android.tools.build.bundletool.BundleToolMain")
        val aab = layout.buildDirectory.file("outputs/bundle/release/app-release.aab")
        inputs.file(aab)
        outputs.file(conjunto)
        doFirst {
            conjunto.get().asFile.delete()
            val ks = System.getenv("ASSINATURA_ARQUIVO")?.takeIf { it.isNotBlank() }
            // O bundletool 1.18.1 só aceita "pass:" ou "file:" (o "env:" derrubou o Release de 27/11/2026). "pass:" poria a
            // senha na linha de comando (o Gradle a mostra com --info), então ela vai num arquivo só do dono, apagado pelo finalizador abaixo.
            fun senhaEmArquivo(nome: String, senha: String): String {
                val f = File(temporaryDir, nome)
                f.delete(); f.createNewFile()
                f.setReadable(false, false); f.setReadable(true, true); f.setWritable(false, false); f.setWritable(true, true)
                f.writeText(senha)
                return "file:${f.absolutePath}"
            }
            // Senhas e alias saem da própria signingConfig "release" (mesmo trim e mesmos padrões "android"/
            // "androiddebugkey"): antes o ASSINATURA_SENHA vazio ia vazio para cá, o APK assinava com "android" e o
            // bundletool caía com senha errada, derrubando o Release (02/12/2026).
            val rel = android.signingConfigs.getByName("release")
            val chave = if (ks != null) listOf("--ks=$ks",
                "--ks-pass=" + senhaEmArquivo("ks", rel.storePassword ?: "android"),
                "--ks-key-alias=" + (rel.keyAlias ?: "androiddebugkey"),
                "--key-pass=" + senhaEmArquivo("key", rel.keyPassword ?: rel.storePassword ?: "android"))
            // Sem a chave real (PR): a mesma chave de debug com que o AGP acabou de assinar o .aab. O caminho vem da
            // configuração "debug" do AGP (no runner do GitHub não é ~/.android, e o PR #639 caiu nisso).
            else android.signingConfigs.getByName("debug").let { d ->
                listOf("--ks=${d.storeFile!!.absolutePath}", "--ks-pass=pass:${d.storePassword}",
                    "--ks-key-alias=${d.keyAlias}", "--key-pass=pass:${d.keyPassword}")
            }
            // O jar do bundletool no Maven não traz o aapt2: usa o do SDK (a versão de build-tools que o AGP usa).
            val aapt2 = android.sdkDirectory.resolve("build-tools/${android.buildToolsVersion}/aapt2")
            args = listOf("build-apks", "--bundle=${aab.get().asFile}", "--output=${conjunto.get().asFile}", "--aapt2=$aapt2") + chave
        }
        // Apaga os arquivos de senha também quando o bundletool falha: um finalizador roda mesmo se a task cair.
        finalizedBy(apagarSenhas)
    }
    val abis = mapOf("armeabi-v7a" to 34, "arm64-v8a" to 34)
    val extrair = abis.keys.map { abi ->
        tasks.register<JavaExec>("extractPartApks-$abi") {
            dependsOn(montarConjunto)
            classpath = bundletool
            mainClass.set("com.android.tools.build.bundletool.BundleToolMain")
            val saida = pastaPartes.get().dir(abi).asFile
            val spec = layout.buildDirectory.file("outputs/parts/spec-$abi.json").get().asFile
            doFirst {
                saida.deleteRecursively(); saida.mkdirs()
                spec.writeText("""{"supportedAbis":["$abi"],"supportedLocales":["en"],"screenDensity":320,"sdkVersion":${abis[abi]}}""")
                args = listOf("extract-apks", "--apks=${conjunto.get().asFile}", "--output-dir=$saida",
                    "--device-spec=$spec", "--modules=_ALL_")
            }
        }
    }
    tasks.register("buildPartApks") { dependsOn(extrair) }
}
