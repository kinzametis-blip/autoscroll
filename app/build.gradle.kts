plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "id.kinzametis.autoscroll"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "id.kinzametis.autoscroll"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug { buildConfigField("boolean", "FAKE_TARGET", "true") }
        release { buildConfigField("boolean", "FAKE_TARGET", "false") }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin.jvmToolchain(17)

    sourceSets.named("main") {
        assets.srcDir(rootProject.layout.projectDirectory.dir(".cache/models"))
    }
    androidResources.noCompress += "onnx"
    packaging.jniLibs.useLegacyPackaging = false

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

val prepareSpeechAssets by tasks.registering(Exec::class) {
    workingDir(rootProject.projectDir)
    commandLine("bash", "scripts/prepare-assets.sh")
    inputs.files(rootProject.file("scripts/prepare-assets.sh"), rootProject.file("scripts/speech-assets.sha256"))
    outputs.dir(rootProject.file(".cache/models"))
    outputs.file(rootProject.file(".cache/downloads/sherpa.aar"))
}
tasks.named("preBuild").configure { dependsOn(prepareSpeechAssets) }

dependencies {
    implementation(files(rootProject.file(".cache/downloads/sherpa.aar")))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
