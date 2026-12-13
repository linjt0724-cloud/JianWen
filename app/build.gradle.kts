plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// V0.3.0: embed short commit hash so every installed APK is identifiable (task book §13).
fun gitShortHash(): String = try {
    val p = ProcessBuilder("git", "rev-parse", "--short", "HEAD")
        .directory(rootDir).redirectErrorStream(true).start()
    p.inputStream.bufferedReader().readText().trim().also { p.waitFor() }
} catch (_: Exception) {
    "unknown"
}

// Also stamp the full revision so the release gate can verify the actual APK.
fun verifiedBuildCommit(): String = runCatching {
    val p = ProcessBuilder("git", "rev-parse", "HEAD").directory(rootDir).start()
    val hash = p.inputStream.bufferedReader().use { it.readText().trim() }
    if (p.waitFor() == 0 && hash.matches(Regex("[0-9a-f]{40}"))) hash else "unknown"
}.getOrDefault("unknown")

// A manual CI candidate can change its version, but cannot select a signing key.
val ciVersionName = providers.gradleProperty("jianwenVersionName").orNull
val ciVersionCodeText = providers.gradleProperty("jianwenVersionCode").orNull
require((ciVersionName == null) == (ciVersionCodeText == null)) {
    "Specify both JianWen version properties or neither"
}
val ciVersionCode = ciVersionCodeText?.let {
    require(it.matches(Regex("[1-9][0-9]{0,9}"))) { "Invalid JianWen versionCode" }
    (it.toIntOrNull() ?: error("Invalid JianWen versionCode")).also { n ->
        require(n in 21..2100000000) { "JianWen candidate versionCode must exceed the v0.3.6 baseline" }
    }
}
if (ciVersionName != null) {
    require(ciVersionName.matches(Regex("(0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})[.](0|[1-9][0-9]{0,5})"))) {
        "Invalid JianWen versionName"
    }
}

android {
    namespace = "com.ljt.news"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ljt.news"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode ?: 20
        versionName = ciVersionName ?: "0.3.6"
        buildConfigField("String", "GIT_HASH", "\"${gitShortHash()}\"")
        manifestPlaceholders["verifiedBuildCommit"] = verifiedBuildCommit()
    }

    buildTypes {
        debug {
            // Local candidate only: cannot replace the installed production app.
            applicationIdSuffix = ".candidate"
            versionNameSuffix = "-candidate"
        }
        release {
            isMinifyEnabled = false
            // Stable release must be unsigned at build time; a separate verification step gates publishing.
            signingConfig = null
        }
        create("paperPreview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".paper"
            versionNameSuffix = "-paper"
            matchingFallbacks += listOf("release")
        }
        create("candidate") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".foldable"
            versionNameSuffix = "-foldable"
            matchingFallbacks += listOf("debug")
        }
    }
    sourceSets {
        getByName("paperPreview") {
            java.srcDir("src/release/java")
        }
        getByName("candidate") {
            java.srcDir("src/debug/java")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.work.runtime)
    implementation(libs.datastore.preferences)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)

    implementation(libs.rssparser)
    implementation(libs.coil.compose)
    implementation(libs.jsoup)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
