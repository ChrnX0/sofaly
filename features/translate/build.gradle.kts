// Parte "translate" (refatoração G, 27/11/2026): o motor de tradução de legenda (ML Kit, 5,7 MB no APK de 32 bits).
// Só existe no build com partes (-Psplits): o app vira base + partes e esta é baixada por quem liga a tradução.
// No build de sempre (sem -Psplits) o app compila esta MESMA pasta junto (ver app/build.gradle.kts): um código só.
plugins {
    id("com.android.dynamic-feature")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.paulo.tvlauncher.features.translate"
    compileSdk = 37
    defaultConfig { minSdk = 29 }
    // Lib nativa comprimida no APK e extraída na instalação, como na base (a parte baixa ~metade do tamanho).
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":app"))
    implementation(project(":core"))   // a interface SubtitleEngine (o app a usa como implementation, não passa adiante)
    implementation("com.google.mlkit:translate:17.0.3")
    // Mesma força do app/build.gradle.kts (okhttp 3.0.0 e okio 1.6.0 vindos do ML Kit têm aviso); OkHttpPatchGateTest confere.
    constraints {
        implementation("com.squareup.okhttp3:okhttp:4.12.0") { because("GHSA-3cqm-mf7h-prrj, GHSA-4hc2-jh7r-wrc3") }
        implementation("com.squareup.okio:okio:3.9.1") { because("GHSA-w33c-445m-f8w7") }
    }
}
