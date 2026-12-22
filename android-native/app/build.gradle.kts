plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

val releaseKeystorePath = System.getenv("FLUSSO_KEYSTORE_PATH")?.trim().orEmpty()
val releaseKeystorePassword = System.getenv("FLUSSO_KEYSTORE_PASSWORD").orEmpty()
val releaseKeyAlias = System.getenv("FLUSSO_KEY_ALIAS")?.trim().orEmpty()
val releaseKeyPassword = System.getenv("FLUSSO_KEY_PASSWORD").orEmpty()

val missingReleaseSigningVars = buildList {
    if (releaseKeystorePath.isBlank()) add("FLUSSO_KEYSTORE_PATH")
    if (releaseKeystorePassword.isBlank()) add("FLUSSO_KEYSTORE_PASSWORD")
    if (releaseKeyAlias.isBlank()) add("FLUSSO_KEY_ALIAS")
    if (releaseKeyPassword.isBlank()) add("FLUSSO_KEY_PASSWORD")
}
val hasReleaseKeystoreFile = releaseKeystorePath.isNotBlank() && file(releaseKeystorePath).isFile
val hasCompleteReleaseSigning = missingReleaseSigningVars.isEmpty() && hasReleaseKeystoreFile

val requestedTestSuite = providers.gradleProperty("testSuite").orNull

android {
    namespace = "com.flusso.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.flusso.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasCompleteReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasCompleteReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                null
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.all { test ->
            when (requestedTestSuite) {
                "functional" -> test.useJUnit {
                    excludeCategories("com.flusso.app.BenchmarkTest")
                }
                "benchmark" -> {
                    test.useJUnit {
                        includeCategories("com.flusso.app.BenchmarkTest")
                    }
                    test.testLogging {
                        showStandardStreams = true
                    }
                }
            }
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/versions/**",
                "DebugProbesKt.bin"
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

val verifyReleaseSigning = tasks.register("verifyReleaseSigning") {
    val missing = missingReleaseSigningVars
    val keystoreExists = hasReleaseKeystoreFile
    doLast {
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Release signing credentials are missing (${missing.joinToString(", ")}). " +
                    "Configure FLUSSO_KEYSTORE_PATH, FLUSSO_KEYSTORE_PASSWORD, FLUSSO_KEY_ALIAS, and FLUSSO_KEY_PASSWORD before building a distributable release."
            )
        }
        if (!keystoreExists) {
            throw GradleException(
                "Release keystore file not found at FLUSSO_KEYSTORE_PATH."
            )
        }
    }
}

val releaseDistributionTasks = setOf(
    "preReleaseBuild",
    "assembleRelease",
    "bundleRelease",
    "packageRelease",
    "packageReleaseBundle",
    "signReleaseBundle",
    "createReleaseApkListingFileRedirect"
)
tasks.configureEach {
    if (name in releaseDistributionTasks) {
        dependsOn(verifyReleaseSigning)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    // Room (SQLite local-first storage)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Network, Images, HTML parsing, Background Sync & Custom Tabs
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.jsoup)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.coroutines.android)

    // [PODCASTS-MODULE:BEGIN]
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.okhttp)
    // [PODCASTS-MODULE:END]

    // Unit Testing & Benchmarking
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("net.sf.kxml:kxml2:2.3.0")

    // Instrumentation Smoke Tests (supports minified release variant with CI test key)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core.ktx)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)

    debugImplementation(libs.androidx.ui.tooling)
}
