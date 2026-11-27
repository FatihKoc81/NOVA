plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val novaVersionCode = providers.gradleProperty("NOVA_VERSION_CODE").orNull?.toIntOrNull() ?: 8
val novaVersionName = providers.gradleProperty("NOVA_VERSION_NAME").orNull ?: "0.5.2"
android {
    namespace = "com.nova.translator"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.nova.translator"
        minSdk = 26
        targetSdk = 35
        versionCode = novaVersionCode
        versionName = novaVersionName
    }
    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("NOVA_KEYSTORE_PATH")
            val storePass = System.getenv("NOVA_KEYSTORE_PASSWORD")
            val aliasValue = System.getenv("NOVA_KEY_ALIAS")
            val keyPass = System.getenv("NOVA_KEY_PASSWORD")
            if (!keystorePath.isNullOrBlank() && !storePass.isNullOrBlank() && !aliasValue.isNullOrBlank() && !keyPass.isNullOrBlank()) {
                storeFile = file(keystorePath); storePassword = storePass; keyAlias = aliasValue; keyPassword = keyPass
            }
        }
    }
    buildTypes {
        getByName("debug") {
            // Install the preview beside the existing NOVA instead of replacing it.
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
        }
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
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}