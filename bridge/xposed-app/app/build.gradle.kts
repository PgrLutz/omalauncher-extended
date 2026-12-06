import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ksProps =
    rootProject.file("../../keystore.properties")
        .takeIf { it.isFile }
        ?.let { f -> Properties().apply { f.inputStream().use(::load) } }

android {
    namespace = "dev.omalauncher.bridge"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.omalauncher.bridge"
        minSdk = 29
        targetSdk = 35
        versionCode = 61
        versionName = "1.18.2"
    }

    signingConfigs {
        create("release") {
            ksProps?.let {
                val sf = File(it.getProperty("storeFile"))
                storeFile = if (sf.isAbsolute) sf else rootProject.file("../../" + sf.path)
                storePassword = it.getProperty("storePassword")
                keyAlias = it.getProperty("keyAlias")
                keyPassword = it.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (ksProps != null) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    compileOnly(project(":xposed-stubs"))
}
