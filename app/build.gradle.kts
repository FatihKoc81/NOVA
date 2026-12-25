plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val novaVersionCode = providers.gradleProperty("NOVA_VERSION_CODE").orNull?.toIntOrNull() ?: 13
val novaVersionName = providers.gradleProperty("NOVA_VERSION_NAME").orNull ?: "0.5.7-test"
android {
    namespace = "com.nova.translator"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.nova.translator.test"
        minSdk = 26
        targetSdk = 35
        versionCode = novaVersionCode
        versionName = novaVersionName
    }
    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("NOVA_KEYSTORE_PATH") ?: "keystore/nova-release.jks"
            val storePass = System.getenv("NOVA_KEYSTORE_PASSWORD")
                ?: error("NOVA_KEYSTORE_PASSWORD GitHub secret is required")
            val aliasValue = "nova-release"
            val keyPass = storePass
            storeFile = file(keystorePath)
            storePassword = storePass
            keyAlias = aliasValue
            keyPassword = keyPass
        }
    }
    val internetUpdates = providers.gradleProperty("NOVA_PLAY_BUILD").orNull != "true"
    defaultConfig {
        buildConfigField("boolean", "INTERNET_UPDATES", internetUpdates.toString())
    }
    sourceSets.getByName("main").manifest.srcFile(
        if (internetUpdates) "src/main/AndroidManifest.xml" else "src/play/AndroidManifest.xml"
    )
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}
dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}