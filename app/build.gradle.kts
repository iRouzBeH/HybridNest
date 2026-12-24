import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

abstract class VerifyReleaseSigningConfigTask : DefaultTask() {
    @get:Input
    abstract val allowUnsigned: Property<Boolean>

    @get:Input
    abstract val signingError: Property<String>

    @TaskAction
    fun verify() {
        if (allowUnsigned.get()) {
            logger.lifecycle(
                "HybridNest: unsigned release qualification mode enabled (-Phybridnest.allowUnsignedRelease=true); outputs are UNSIGNED and NOT distributable."
            )
            return
        }
        val error = signingError.get()
        if (error.isNotEmpty()) {
            throw GradleException(error)
        }
    }
}

val allowUnsignedRelease = providers.gradleProperty("hybridnest.allowUnsignedRelease")
    .map { it.trim().equals("true", ignoreCase = false) }
    .orElse(false)
    .get()

val keystorePropertiesPathOverride = providers.gradleProperty("hybridnest.keystorePropertiesFile")
    .orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }

val keystorePropertiesFile = if (keystorePropertiesPathOverride != null) {
    val candidate = File(keystorePropertiesPathOverride)
    if (candidate.isAbsolute) candidate else rootProject.file(keystorePropertiesPathOverride)
} else {
    rootProject.file("keystore.properties")
}

val keystoreProperties = Properties()
var releaseSigningError: String? = null
var resolvedReleaseStoreFile: File? = null

if (!allowUnsignedRelease) {
    if (!keystorePropertiesFile.isFile) {
        releaseSigningError =
            "Release signing configuration missing: '${keystorePropertiesFile.name}' was not found. " +
                "Provide valid release signing properties, or for local non-distributable R8 qualification " +
                "pass -Phybridnest.allowUnsignedRelease=true. Refusing to fall back to debug signing."
    } else {
        val loaded = try {
            FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
            true
        } catch (_: IOException) {
            releaseSigningError =
                "Release signing configuration unreadable: failed to read '${keystorePropertiesFile.name}'. " +
                    "Refusing to fall back to debug signing."
            false
        }
        if (loaded) {
            val requiredKeys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
            val missingKeys = requiredKeys.filter { keystoreProperties.getProperty(it).isNullOrBlank() }
            if (missingKeys.isNotEmpty()) {
                releaseSigningError =
                    "Release signing configuration incomplete in '${keystorePropertiesFile.name}': " +
                        "missing or blank properties [${missingKeys.joinToString(", ")}]. " +
                        "Refusing to fall back to debug signing."
            } else {
                val rawStoreFile = keystoreProperties.getProperty("storeFile").trim()
                val candidateStoreFile = File(rawStoreFile).let {
                    if (it.isAbsolute) it else File(keystorePropertiesFile.parentFile ?: rootProject.projectDir, rawStoreFile)
                }
                if (!candidateStoreFile.isFile) {
                    releaseSigningError =
                        "Release keystore file specified by 'storeFile' in '${keystorePropertiesFile.name}' " +
                            "does not exist or is not a file (${candidateStoreFile.name}). " +
                            "Refusing to fall back to debug signing."
                } else {
                    resolvedReleaseStoreFile = candidateStoreFile
                }
            }
        }
    }
}

android {
    namespace = "dev.rouzbeh.hybridvpn"
    compileSdk = 37
    ndkVersion = "26.3.11579264"

    defaultConfig {
        applicationId = "dev.rouzbeh.hybridvpn"
        minSdk = 24
        //noinspection OldTargetApi
        targetSdk = 36
        versionCode = 5
        versionName = "1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                // Force 16KB Page Alignment for Android 15/16 compatibility
                arguments("-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384")
                arguments("-DCMAKE_EXE_LINKER_FLAGS=-Wl,-z,max-page-size=16384")
            }
        }
    }

    signingConfigs {
        if (!allowUnsignedRelease && releaseSigningError == null && resolvedReleaseStoreFile != null) {
            create("release") {
                storeFile = resolvedReleaseStoreFile
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias").trim()
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (!allowUnsignedRelease && releaseSigningError == null) {
                signingConfigs.getByName("release")
            } else {
                null
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

val verifyReleaseSigningConfig = tasks.register<VerifyReleaseSigningConfigTask>("verifyReleaseSigningConfig") {
    group = "verification"
    description = "Verifies release signing configuration is complete unless explicit unsigned qualification is requested."
    allowUnsigned.set(allowUnsignedRelease)
    signingError.set(releaseSigningError ?: "")
}

tasks.configureEach {
    if (name in setOf(
            "packageRelease",
            "packageReleaseUniversalApk",
            "assembleRelease",
            "bundleRelease",
            "packageReleaseBundle",
            "signReleaseBundle"
        )
    ) {
        dependsOn(verifyReleaseSigningConfig)
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)

    // Room Components
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // ML Kit Barcode Scanning
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // Real org.json for JVM unit tests (the Android SDK stub throws "not mocked").
    // Test classpath only; the app binary keeps using the platform implementation.
    testImplementation("org.json:json:20240303")
}
