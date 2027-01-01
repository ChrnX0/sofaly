// Módulo :system (refatoração G, 30/11/2026): a camada de sistema da TV sem tela (configuração, privilégios, painel,
// regras de alarme, família, rede e observador). Fica entre os módulos de dados (:weather, :media, :listen) e o :app:
// enxerga eles e o :core, nunca as telas. Mesmos pacotes e nomes de classe: nada muda na TV. O que só existe no app
// (shell, acessibilidade, Device Owner, aviso na tela) chega pelos ganchos do :core (TvShell, TvAccessibility, TvOwner, TvNotice).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")   // JSON tipado (NuvemModels; refatoração G)
}

android {
    namespace = "br.paulo.tvlauncher.systemmodule"
    compileSdk = 37
    defaultConfig { minSdk = 29 }
    buildFeatures { buildConfig = false; resValues = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":resources"))
    implementation(project(":weather"))
    implementation(project(":media"))
    implementation(project(":listen"))
    // Mesmas versões do :app (nada novo entra no APK).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")   // JSON tipado (NuvemModels; refatoração G)
    implementation("androidx.annotation:annotation:1.11.0")
    implementation("com.google.zxing:core:3.6.0")
    // GpuTrim (02/12/2026, veio do :app): solta a memória de GPU da HOME por uma API escondida. Mesma versão do :app.
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")
    // Mídias da rede, etapa 2 (07/11/2026): pasta compartilhada SMB 2/3 (Windows, NAS). Apache-2.0. Traz bcprov e slf4j;
    // o R8 corta o que não é usado.
    api("com.hierynomus:smbj:0.15.0") {
        // O smbj traz o bcprov-jdk18on; o projeto já tem o bcprov-jdk15to18 (mesmas classes, versão mais nova). Dois = build quebra.
        exclude(group = "org.bouncycastle")
    }
    // "Na rede" com mais protocolos (14/11/2026): FTP/FTPS (Apache Commons Net, Apache-2.0) e SFTP (JSch, fork mantido
    // por mwiede, licença BSD; sem dependências). NFS é código nosso (Nfs.kt), sem biblioteca.
    api("commons-net:commons-net:3.13.0")
    api("com.github.mwiede:jsch:2.28.10")
}

// Relay do api.sofaly.tv (26/11/2026): a parte pura (criptografia, envelopes, WebSocket) mora em relay-core/ e é compilada
// aqui (refatoração G, 01/12/2026: o relay da TV mora no :system; o :app a enxerga por este módulo) e no app do celular,
// para os dois lados nunca divergirem. Usa o bcprov declarado acima, na mesma versão do :app.
android.sourceSets["main"].java.srcDir(rootProject.file("relay-core/src/main/kotlin"))
