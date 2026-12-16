// Módulo :ui (refatoração G, 30/11/2026): a base visual da TV (Estilo, tokens de design, peças da home e das
// configurações) fora do :app. Enxerga :core, :resources, os módulos de dados e o :system; nunca o :app.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.paulo.tvlauncher.uimodule"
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
    implementation(project(":system"))
    // Mesmas versões do :app (nada novo entra no APK).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.annotation:annotation:1.11.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("com.google.zxing:core:3.5.4")
    // Cobrança da Play (16/11/2026, CobrancaPlay.kt; veio do :app na refatoração G, 02/12/2026): só é usada no build
    // -Pplay; no APK do site o cliente nunca liga. A Play exige a versão 8 ou mais nova da biblioteca nos apps novos.
    implementation("com.android.billingclient:billing:9.1.0")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
}
