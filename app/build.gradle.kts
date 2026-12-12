import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.junit5)
    alias(libs.plugins.detekt)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.roborazzi)
}

// The website and the desktop client are the single source of the bundled
// strings, palettes, fandom catalogue, fonts, stickers and posters. In the
// monorepo they are read from desktop/ and web/; the standalone repository
// carries an exported copy in shared-resources/. Nothing is retyped by hand.
val repoRoot: File = rootProject.projectDir.parentFile
val monorepo = repoRoot.resolve("desktop/resources/generated").isDirectory
val sharedResourceDir: File =
    if (monorepo) repoRoot.resolve("desktop/resources") else rootProject.file("shared-resources")
val posterDirectory: File =
    if (monorepo) repoRoot.resolve("web/public/images/fandoms") else sharedResourceDir.resolve("fandoms")
val generatedResources = sharedResourceDir.resolve("generated")
// Apple emoji images (web/scripts/prepare-apple-emoji.mjs), drawn in chat and the language menu.
val emojiDirectory: File =
    if (monorepo) repoRoot.resolve("web/public/emoji/apple") else sharedResourceDir.resolve("emoji")
val bundledAssets = layout.buildDirectory.dir("generated/katsodiAssets")

/** The poster files the fandom catalogue references (others are not bundled). */
fun fandomPosterFiles(): List<String> {
    @Suppress("UNCHECKED_CAST")
    val fandoms = JsonSlurper().parse(generatedResources.resolve("fandoms.json")) as List<Map<String, Any?>>
    return fandoms.mapNotNull { (it["art"] as? Map<*, *>)?.get("file") as? String }
}

val copyBundledAssets by tasks.registering(Sync::class) {
    description = "Copies the website's exported resources into the APK assets."
    into(bundledAssets)
    from(generatedResources) {
        include("strings.json", "palettes.json", "fandoms.json")
        into("generated")
    }
    from(sharedResourceDir.resolve("fonts")) {
        include("*.ttf", "*.txt")
        into("fonts")
    }
    from(sharedResourceDir.resolve("stickers")) {
        include("*.png")
        into("stickers")
    }
    from(posterDirectory) {
        include(fandomPosterFiles())
        into("fandoms")
    }
    from(emojiDirectory) {
        include("*.webp", "NOTICE.txt")
        into("emoji")
    }
}

/**
 * Release signing (spec §14, milestone 6): the upload key is never in the
 * repository. It comes from `android/keystore.properties` (gitignored:
 * storeFile, storePassword, keyAlias, keyPassword) or from the environment
 * (KATSODI_KEYSTORE, KATSODI_KEYSTORE_PASSWORD, KATSODI_KEY_ALIAS,
 * KATSODI_KEY_PASSWORD) in CI. Without either, release builds are unsigned.
 */
val signingValues: Map<String, String>? = run {
    val file = rootProject.file("keystore.properties")
    val props = Properties()
    if (file.isFile) file.inputStream().use(props::load)
    fun value(prop: String, env: String): String? =
        props.getProperty(prop)?.takeIf { it.isNotBlank() } ?: System.getenv(env)?.takeIf { it.isNotBlank() }
    val store = value("storeFile", "KATSODI_KEYSTORE")
    val storePassword = value("storePassword", "KATSODI_KEYSTORE_PASSWORD")
    val alias = value("keyAlias", "KATSODI_KEY_ALIAS")
    val keyPassword = value("keyPassword", "KATSODI_KEY_PASSWORD")
    if (store != null && storePassword != null && alias != null && keyPassword != null) {
        mapOf("store" to store, "storePassword" to storePassword, "alias" to alias, "keyPassword" to keyPassword)
    } else {
        null
    }
}

/** A development origin from -Pkatsodi.apiOrigin; the emulator's host loopback by default. */
val developmentOrigin: String =
    (findProperty("katsodi.apiOrigin") as String?) ?: "http://10.0.2.2:8787"

android {
    namespace = "watch.katsodi.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "watch.katsodi.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.2.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "KATSODI_API_ORIGIN", "\"https://katsodi.watch\"")
        buildConfigField("boolean", "DEVELOPMENT_ORIGIN", "false")
    }

    signingConfigs {
        signingValues?.let { v ->
            create("upload") {
                storeFile = rootProject.file(v.getValue("store"))
                storePassword = v.getValue("storePassword")
                keyAlias = v.getValue("alias")
                keyPassword = v.getValue("keyPassword")
            }
        }
    }

    // Direct-download APKs per ABI plus one universal APK (GitHub Releases);
    // Google Play gets the App Bundle and splits by itself. 32-bit x86 is
    // left out (emulators and ChromeOS run x86_64).
    splits {
        abi {
            // Only for assembleRelease: debug and the benchmark builds keep one APK.
            isEnable = gradle.startParameter.taskNames.any { it.endsWith("assembleRelease", ignoreCase = true) }
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "KATSODI_API_ORIGIN", "\"$developmentOrigin\"")
            buildConfigField("boolean", "DEVELOPMENT_ORIGIN", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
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
    // No 32-bit x86 libraries anywhere (also not in the universal APK): about 12 MB less.
    packaging {
        jniLibs {
            excludes += "lib/x86/**"
        }
    }
    sourceSets["main"].assets.srcDir(bundledAssets)
    lint {
        warningsAsErrors = false
        abortOnError = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Screenshot tests (Robolectric) render with the app's resources and bundled assets.
        unitTests.isIncludeAndroidResources = true
    }
}

// Static analysis with detekt's default rules; findings that existed when it was added are in the baseline.
detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt.yml"))
    baseline = file("detekt-baseline.xml")
    source.setFrom("src/main/java", "src/test/java")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.named("preBuild") { dependsOn(copyBundledAssets) }

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Tests read the exported resources straight from the repository.
    systemProperty("katsodi.generated", generatedResources.absolutePath)
    systemProperty("katsodi.posters", posterDirectory.absolutePath)
    systemProperty("katsodi.sources", file("src/main/java").absolutePath)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.window)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.media3.session)
    implementation(libs.media3.common)
    implementation(libs.livekit.android)
    // Installs the Baseline Profile (src/release/generated/baselineProfiles) on devices without Play.
    implementation(libs.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.okhttp.mockwebserver)
    // Screenshot tests: Roborazzi on Robolectric (JUnit 4, run through the vintage engine).
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
