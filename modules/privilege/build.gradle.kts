// Módulo :privilege (refatoração G, 02/12/2026, passo 4 do plano do privilégio): o Device Owner em processo
// (PrivilegioDO: esconder apps, dar permissões, HOME persistente, VPN sempre ligada, reiniciar) e, desde o passo 5, o
// guardião do shell próprio (GuardiaoShizuku, fila única com autocura), o pareamento sem PC (AutoPairing,
// PareamentoNaTv, PareamentoReceiver, TecladoCelular), a compilação AOT (CompilarAot), a migração de pacote
// (PackageMigration, MigrationProvider) e os comandos do adb (ControleShizukuReceiver, ComandosExtras). Fica logo abaixo do
// :app e enxerga tudo o que o :app enxerga, menos as classes do próprio :app (MainActivity vai pelo nome, TvScreens).
// Mesmo pacote e nome de classe: nada muda na TV. AdminReceiver e as declarações do manifesto continuam no :app.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.paulo.tvlauncher.privilegemodule"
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
    implementation(project(":ui"))
    implementation(project(":adb"))
    implementation(project(":lending"))
    // Mesmas versões do :app, que continua declarando todas (o APK não muda).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.annotation:annotation:1.11.0")
    // CompilarAot confere o perfil de inicialização que o profileinstaller instala (baseline-prof.txt do :app).
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
