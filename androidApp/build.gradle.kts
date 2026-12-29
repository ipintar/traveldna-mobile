plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val apiBaseUrl = providers.gradleProperty("traveldna.apiBaseUrl")
fun String.asBuildConfigString() = "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.traveldna.app"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.traveldna.app"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "API_BASE_URL", apiBaseUrl.orElse("").get().asBuildConfigString())
        buildConfigField("String", "SUPABASE_URL", providers.gradleProperty("traveldna.supabaseUrl").orElse("").get().asBuildConfigString())
        buildConfigField("String", "SUPABASE_KEY", providers.gradleProperty("traveldna.supabasePublishableKey").orElse("").get().asBuildConfigString())
    }
    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL",
                apiBaseUrl.orElse("http://10.0.2.2:8080").get().asBuildConfigString())
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk)
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
}
