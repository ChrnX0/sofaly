// Módulo :lending (refatoração G, 02/12/2026, passo 3 do plano do privilégio): o empréstimo de poderes a outros apps,
// isto é, o shell emprestado (servidor do Shizuku embutido: ShizukuEmbutido, AutorizacoesShizuku, ProvedorShizuku,
// PedidoShizukuActivity) e o dono emprestado (servidor do Dhizuku: DonoEmprestado, FiltroDpm, ProvedorDhizuku,
// PedidoDhizukuActivity), mais a parte do painel (PainelShizuku). Mesmos pacotes e nomes de classe: nada muda na TV.
// As declarações continuam no manifesto do :app. Enxerga :core, :resources, :system, :ui e :adb; nunca o :app nem o
// Device Owner (PrivilegioDO): o que precisa dele chama o DevicePolicyManager direto ou o gancho TvShell.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.paulo.tvlauncher.lendingmodule"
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
    implementation(project(":system"))
    implementation(project(":ui"))
    implementation(project(":adb"))
    // API do Shizuku (cliente e provedor) e o servidor do Dhizuku vendorizados. Mesmas linhas do :app, que continua
    // declarando todas (o APK não muda).
    implementation(project(":provider"))
    implementation(project(":api"))
    implementation(project(":dhizuku-server_api"))
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
