plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}
android {
    namespace = "net.codex.nativeclone"
    compileSdk = 36
    defaultConfig {
        // Kept from 应用双开 so that existing clone shortcuts survive the upgrade.
        applicationId = "net.codex.nativeclone"
        minSdk = 31
        targetSdk = 36
        versionCode = 25
        versionName = "2.0.5"
        check("\"$versionName\"" in file("src/main/java/net/codex/pixel/edgedual/Keys.java").readText()) { "Keys.VERSION differs from versionName" }
        resValue("string", "repo", providers.gradleProperty("repo").getOrElse(""))
    }
    signingConfigs {
        // Pass -Pkeystore=... -PkeystorePassword=... -PkeyAlias=...; never commit them.
        if (providers.gradleProperty("keystore").isPresent) create("release") {
            storeFile = file(providers.gradleProperty("keystore").get())
            storePassword = providers.gradleProperty("keystorePassword").get()
            keyAlias = providers.gradleProperty("keyAlias").get()
            keyPassword = storePassword
        }
    }
    // libsu.so is run as a program, so it has to be unpacked on install.
    packaging { jniLibs { useLegacyPackaging = true } }
    buildFeatures { compose = true }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (providers.gradleProperty("keystore").isPresent) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
dependencies {
    compileOnly(files("libs/xposed-api-82.jar"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3:1.5.0-alpha10")
}

