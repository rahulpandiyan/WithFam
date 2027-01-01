import java.util.Properties

buildscript {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://maven.mappls.com/repository/mappls/") }
    }
    dependencies {
        classpath("com.mappls.services:mappls-services:1.0.1")
    }
}

plugins {
    id("com.android.application") version "8.13.2"
    kotlin("android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("com.google.gms.google-services") version "4.4.2"
}

val mapProvider = (providers.gradleProperty("withfam.mapProvider").orNull ?: "hybrid").lowercase()
val useMappls = mapProvider == "mappls"
require(mapProvider in setOf("mappls","mapbox","hybrid"))
val usePlaceServices = mapProvider != "mapbox"
val phoneAbisOnly = providers.gradleProperty("withfam.phoneAbisOnly").orNull?.toBoolean() == true
if (usePlaceServices) {
    apply(plugin = "com.mappls.services.android")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val mapboxAccessToken = localProps.getProperty("MAPBOX_ACCESS_TOKEN")
    ?: System.getenv("MAPBOX_ACCESS_TOKEN")
    ?: ""

android {
    namespace = "app.withfam.mobile"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.withfam.mobile"
        minSdk = 26
        targetSdk = 36
        versionCode = 43
        versionName = "0.6.31"
        resValue("string", "mapbox_access_token", mapboxAccessToken)
        buildConfigField("String", "MAP_PROVIDER", "\"$mapProvider\"")
        if (phoneAbisOnly) {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
    }
    sourceSets {
        getByName("main") {
            java.srcDir(if (usePlaceServices) "src/placeServices/kotlin" else "src/noPlaceServices/kotlin")
            java.srcDir(if (useMappls) "src/mappls/kotlin" else "src/mapbox/kotlin")
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("pilot") {
            initWith(getByName("release"))
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("io.github.rabehx:iconsax-compose-android:0.0.5") { isTransitive = false }
    implementation("com.google.ai.edge.litert:litert:1.4.1")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.google.firebase:firebase-auth:23.2.1")
    implementation("com.google.firebase:firebase-firestore:25.1.4")
    implementation("com.google.firebase:firebase-messaging:24.1.1")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    if (usePlaceServices) {
        implementation(platform("com.mappls.sdk:mappls-bom:2.0.4"))
        if (useMappls) implementation("com.mappls.sdk:mappls-android-sdk")
        implementation("com.mappls.sdk:rest-apis")
    }
    if (!useMappls) {
        implementation("com.mapbox.maps:android-ndk27:11.37.1")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.withType<Test> { useJUnitPlatform() }
