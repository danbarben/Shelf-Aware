plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "com.continuara.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.continuara.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "1.8.1"
    }
    signingConfigs {
        // Clave propia del proyecto: con otra, Android no deja actualizar sin desinstalar.
        // No está en el repositorio: sin ella se firma con la clave de desarrollo de cada equipo.
        val key = rootProject.file("firma/debug.keystore")
        if (key.exists()) getByName("debug") { storeFile = key }
    }
    // Las bibliotecas traen decenas de idiomas: con solo los nuestros no se mezclan en pantalla.
    androidResources { localeFilters += listOf("en", "es") }
    buildTypes {
        release {
            // El traductor pesa 17 MB por arquitectura: solo las de los móviles.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            isMinifyEnabled = false
            // Uso personal: la misma firma que en debug.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxParallelForks = 3 } } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("dev.chrisbanes.haze:haze:1.6.2")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    testImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
