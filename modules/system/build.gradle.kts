// Módulo :system (refatoração G, 30/11/2026): a camada de sistema da TV sem tela (configuração, privilégios, painel,
// regras de alarme, família, rede e observador). Fica entre os módulos de dados (:weather, :media, :listen) e o :app:
// enxerga eles e o :core, nunca as telas. Mesmos pacotes e nomes de classe: nada muda na TV. O que só existe no app
// (shell, acessibilidade, Device Owner, aviso na tela) chega pelos ganchos do :core (TvShell, TvAccessibility, TvOwner, TvNotice).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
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
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("com.google.zxing:core:3.5.4")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.81")
}
