import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing is supplied outside version control. The public test key is never a fallback:
// a release build without these inputs fails before an APK can be produced.
val releaseSigningPropertiesPath: String =
    System.getenv("RELEASE_SIGNING_PROPERTIES") ?: "/tmp/signing.properties"
val releaseKeystorePath: String =
    System.getenv("RELEASE_KEYSTORE_PATH") ?: "/tmp/xed.keystore"
val skipReleaseSigning: Boolean =
    providers.gradleProperty("skipReleaseSigning").orNull == "true"

val releaseSigningProperties: Properties? = File(releaseSigningPropertiesPath)
    .takeIf { it.isFile && it.length() > 0 }
    ?.let { file ->
        runCatching {
            Properties().apply { file.inputStream().use { load(it) } }
        }.getOrNull()
    }

val releaseSigningConfigured: Boolean =
    releaseSigningProperties != null &&
        !releaseSigningProperties.getProperty("keyAlias").isNullOrBlank() &&
        !releaseSigningProperties.getProperty("keyPassword").isNullOrBlank() &&
        !releaseSigningProperties.getProperty("storePassword").isNullOrBlank() &&
        File(releaseKeystorePath).isFile

android {
    namespace = "dev.nightshell.app"
    compileSdk = 37


    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    
    signingConfigs {
        create("release") {
            val signingProperties = releaseSigningProperties
            if (releaseSigningConfigured && signingProperties != null) {
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
                storeFile = File(releaseKeystorePath)
                storePassword = signingProperties.getProperty("storePassword")
            }
        }
        getByName("debug") {
            storeFile = file(layout.buildDirectory.dir("../testkey.keystore"))
            storePassword = "testkey"
            keyAlias = "testkey"
            keyPassword = "testkey"
        }
    }
    
    
    buildTypes {
        release{
            isMinifyEnabled = true
            isCrunchPngs = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"
            )
            // A CI-only validation build may pass -PskipReleaseSigning=true. It is never used by
            // the release workflow, which requires the production signing material below.
            signingConfig = if (skipReleaseSigning) null else signingConfigs.getByName("release")
            resValue("string","app_name","NightShell")
        }
        debug{
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-DEBUG"
            resValue("string","app_name","NightShell-Debug")
        }
        // Same package and test key as debug, so it installs over the debug build and keeps app
        // data, but non-debuggable and shrunk with R8. This is the delivery/benchmark build.
        create("perf") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-PERF"
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"
            )
            resValue("string","app_name","NightShell-Perf")
            matchingFallbacks += listOf("release")
        }
    }

    
    defaultConfig {
        applicationId = "dev.nightshell.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "0.1.2-beta"
        vectorDrawables {
            useSupportLibrary = true
        }
    }


    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    
    buildFeatures {
        viewBinding = true
        compose = true
        resValues = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

val releaseTaskRequested = gradle.startParameter.taskNames.any {
    it.contains("release", ignoreCase = true)
}
if (releaseTaskRequested && !skipReleaseSigning && !releaseSigningConfigured) {
    throw GradleException(
        "Release signing is required. Provide $releaseSigningPropertiesPath and the keystore at " +
            "$releaseKeystorePath (or set RELEASE_SIGNING_PROPERTIES and RELEASE_KEYSTORE_PATH). " +
            "The public test key is not a valid release key."
    )
}

dependencies {
    implementation(project(":core:main"))
}
