import java.io.ByteArrayOutputStream
import java.io.File

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

val gitCommitHash: Provider<String> =
    providers.exec { commandLine("git", "rev-parse", "--short=8", "HEAD") }.standardOutput.asText.map { it.trim() }

val fullGitCommitHash: Provider<String> =
    providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.map { it.trim() }

val gitCommitDate: Provider<String> =
    providers.exec { commandLine("git", "show", "-s", "--format=%cI", "HEAD") }.standardOutput.asText.map { it.trim() }

/**
 * The Discord Social SDK is optional. It is consumed from an AAR supplied outside the repository
 * (proprietary, not redistributable), and the Android application ID is supplied the same way.
 * Without both, the feature stays hidden and no native code is built or packaged.
 */
val discordSdkAar: File? = providers.gradleProperty("discordSdkAar")
    .orElse(providers.environmentVariable("DISCORD_SDK_AAR"))
    .orNull
    ?.let { file(it) }
    ?.takeIf { it.isFile }

val discordApplicationId: String = providers.gradleProperty("discordApplicationId")
    .orElse(providers.environmentVariable("DISCORD_APPLICATION_ID"))
    .orNull
    ?.trim()
    .orEmpty()

val escapedDiscordApplicationId: String =
    discordApplicationId.replace("\\", "\\\\").replace("\"", "\\\"")

val discordApplicationIdValid: Boolean =
    discordApplicationId.isNotEmpty() &&
        discordApplicationId.length <= 20 &&
        discordApplicationId.all { it in '0'..'9' } &&
        (discordApplicationId.toULongOrNull() ?: 0UL) != 0UL

val discordBuildEnabled: Boolean = discordSdkAar != null && discordApplicationIdValid



android {
    namespace = "dev.nightshell.terminal"
    android.buildFeatures.buildConfig = true
    compileSdk = 37

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")

        buildConfigField("String", "DISCORD_APPLICATION_ID", "\"$escapedDiscordApplicationId\"")
        buildConfigField("Boolean", "DISCORD_RICH_PRESENCE_AVAILABLE", "$discordBuildEnabled")

        if (discordBuildEnabled) {
            externalNativeBuild {
                cmake {
                    cppFlags("")
                }
            }
        }
    }

    if (discordBuildEnabled) {
        ndkVersion = "29.0.13846066"
    }

    buildTypes {
        release {
            buildConfigField("String", "GIT_COMMIT_HASH", "\"${fullGitCommitHash.get()}\"")
            buildConfigField("String", "GIT_SHORT_COMMIT_HASH", "\"${gitCommitHash.get()}\"")
            buildConfigField("String", "GIT_COMMIT_DATE", "\"${gitCommitDate.get()}\"")

            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"
            )
        }
        debug{
            buildConfigField("String", "GIT_COMMIT_HASH", "\"${fullGitCommitHash.get()}\"")
            buildConfigField("String", "GIT_SHORT_COMMIT_HASH", "\"${gitCommitHash.get()}\"")
            buildConfigField("String", "GIT_COMMIT_DATE", "\"${gitCommitDate.get()}\"")
        }
    }


    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        compose = true
        if (discordBuildEnabled) {
            prefab = true
        }
    }

    if (discordBuildEnabled) {
        externalNativeBuild {
            cmake {
                path("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }




}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.utilcode)
    implementation(libs.anrwatchdog)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.core.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.coil.gif)
    implementation(libs.androidx.exifinterface)

    implementation(project(":core:resources"))
    implementation(project(":core:components"))
    implementation(project(":core:proot"))
    implementation("com.github.termux.termux-app:terminal-view:v0.118.3")
    implementation("com.github.termux.termux-app:terminal-emulator:v0.118.3")

    if (discordBuildEnabled) {
        val aar = requireNotNull(discordSdkAar)
        implementation(files(aar))
    }

    testImplementation(libs.junit)
}
