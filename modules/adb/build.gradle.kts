// Módulo :adb (refatoração G, 02/12/2026, passo 2 do plano do privilégio): o transporte do shell próprio (uid 2000), isto é,
// o cliente adb que pareia e conecta na própria TV (AdbConnectionManager), o executor e o registro do shell
// (ServidorShizuku) e o vídeo da tela pelo adb (VideoAoVivo). Só enxerga o :core. Mesmos pacotes e nomes de classe:
// nada muda na TV. A fila com autocura (GuardiaoShizuku) continua acima e usa este módulo.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.paulo.tvlauncher.adbmodule"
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
    // api: o GuardiaoShizuku (no :app) chama os métodos que o AdbConnectionManager herda da libadb. Mesmas versões do
    // :app, que continua declarando as duas (o APK não muda).
    api("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("com.github.MuntashirAkon:sun-security-android:1.1")
}
