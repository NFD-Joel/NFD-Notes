import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appConfig = Properties().apply {
    rootProject.file("app.properties").reader(Charsets.UTF_8).use { load(it) }
}
fun config(key: String): String =
    appConfig.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: error("app.properties: '$key' fehlt")

val keystorePath: String? = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val buildNumber: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    // Paket des Quellcodes. Bleibt in jeder App gleich, nach außen zählt nur die applicationId.
    namespace = "com.xaytag.app"
    compileSdk = 35

    defaultConfig {
        applicationId = config("id")
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = "${config("version")}.$buildNumber"
        manifestPlaceholders["appName"] = config("name")
    }

    signingConfigs {
        if (keystorePath != null) {
            create("own") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "app"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Ohne eigenen Schlüssel nur Testbuild mit dem Debug-Schlüssel, daraus entsteht kein Release.
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "own" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    testImplementation("junit:junit:4.13.2")
}
