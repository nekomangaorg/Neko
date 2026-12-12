import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id(androidx.plugins.application.get().pluginId)
    id(androidx.plugins.baselineprofile.get().pluginId)
    id(kotlinx.plugins.parcelize.get().pluginId)
    alias(libs.plugins.about.libraries)
    alias(kotlinx.plugins.serialization)
    alias(kotlinx.plugins.compose.compiler)
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase) apply false
    alias(libs.plugins.ksp)
}

if (gradle.startParameter.taskRequests.toString().contains("Standard")) {
    apply(mapOf("plugin" to "com.google.gms.google-services"))
    apply(mapOf("plugin" to "com.google.firebase.crashlytics"))
}

val supportedAbis = setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

android {
    compileSdk {
        version =
            release(AndroidConfig.compileSdkVersion) {
                minorApiLevel = AndroidConfig.compileSdkMinorVersion
            }
    }
    namespace = "org.nekomanga"

    defaultConfig {
        minSdk = AndroidConfig.minSdkVersion
        targetSdk = AndroidConfig.targetSdkVersion
        applicationId = "org.nekomanga.neko"
        versionCode = 3808
        versionName = "3.8.8"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        multiDexEnabled = true
        buildConfigField("String", "COMMIT_COUNT", "\"${getCommitCount()}\"")
        buildConfigField("String", "COMMIT_SHA", "\"${getGitSha()}\"")
        buildConfigField(
            "String",
            "BUILD_TIME",
            if (providers.environmentVariable("CI").orNull == "true") "\"${getBuildTime()}\""
            else "\"1970-01-01T00:00:00\"",
        )
        buildConfigField("Boolean", "INCLUDE_UPDATER", "false")

        ksp { arg("room.schemaLocation", "$projectDir/schemas") }

        ndk { abiFilters += supportedAbis }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*supportedAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            buildConfigField("Boolean", "INCLUDE_UPDATER", "false")
            manifestPlaceholders["mangadexAuthRedirectUri"] = "mangadex-auth-debug"
            proguardFiles("proguard-android-optimize.txt", "proguard-rules.pro")
        }
        getByName("release") {
            isShrinkResources = true
            isMinifyEnabled = true
            manifestPlaceholders["mangadexAuthRedirectUri"] = "mangadex-auth"
            proguardFiles("proguard-android-optimize.txt", "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        // Disable some unused things
        aidl = false
        renderScript = false
        shaders = false
        buildConfig = true
    }

    flavorDimensions.add("default")

    productFlavors { create("standard") { buildConfigField("Boolean", "INCLUDE_UPDATER", "true") } }
}

base { archivesName.set("Neko") }

composeCompiler {
    val enableMetrics =
        project.providers.gradleProperty("enableComposeCompilerMetrics").orNull.toBoolean()
    val enableReports =
        project.providers.gradleProperty("enableComposeCompilerReports").orNull.toBoolean()

    val rootProjectDir = rootProject.layout.buildDirectory.asFile.get()
    val relativePath = projectDir.relativeTo(rootDir)
    if (enableMetrics) {
        val buildDirPath = rootProjectDir.resolve("compose-metrics").resolve(relativePath)
        metricsDestination.set(buildDirPath)
    }
    if (enableReports) {
        val buildDirPath = rootProjectDir.resolve("compose-reports").resolve(relativePath)
        reportsDestination.set(buildDirPath)
    }
}

dependencies {
    baselineProfile(projects.baselineprofile)

    implementation(projects.constants)
    implementation(projects.core)

    implementation(kotlinx.bundles.kotlin)

    coreLibraryDesugaring(libs.desugaring)

    implementation(kotlinx.coroutines.core)
    implementation(kotlinx.serialization.json)
    implementation(kotlinx.serialization.okio)
    implementation(libs.bundles.ok)
    implementation(libs.tachi.unifile)

    implementation(libs.bundles.tachiyomi)
    implementation(androidx.bundles.androidx)
    implementation(androidx.profileinstaller)
    implementation(libs.bundles.google)
    implementation(platform(libs.firebase.bom))
    implementation(libs.bundles.firebase)

    // TLS 1.3 support for Android < 10
    implementation(libs.conscrypt)

    implementation(libs.bundles.retrofit)

    // Disk
    implementation(libs.disklrue)

    // HTML parser
    implementation(libs.jsoup)

    // Database
    implementation(libs.sqlite)

    // Room
    implementation(androidx.bundles.room)
    ksp(androidx.room.compiler)

    // Dependency injection
    implementation(libs.injekt.core)

    // Image library
    implementation(libs.bundles.coil)
    implementation(libs.telephoto.zoomable.image.coil)

    // Logging
    implementation(libs.timber)

    // UI
    implementation(libs.bundles.fastadapter)

    implementation(libs.cascade)
    implementation(libs.cascade.compose)

    // Compose
    implementation(compose.bundles.compose)
    implementation(compose.gap)
    implementation(compose.bundles.accompanist)
    implementation(compose.number.picker)

    implementation(compose.bundles.charting)

    implementation(compose.swipe)

    implementation(libs.pastelplaceholders)
    implementation(libs.versioncompare)
    implementation(libs.tokenbucket)
    implementation(libs.bundles.sandwich)
    implementation(libs.aboutLibraries.compose)
    debugImplementation(libs.leakcanary)

    implementation(libs.bundles.results)

    testImplementation(libs.junit)
    testImplementation(libs.kotest.assertions)
    testImplementation(libs.mockk) { exclude(group = "junit", module = "junit") }
    testImplementation(kotlinx.coroutines.test)
    testImplementation(androidx.room.testing)
}

tasks.withType<Test> { useJUnit() }

open class UnitTestForwarderTask : DefaultTask() {
    @set:Option(
        option = "tests",
        description = "Sets test class or method name to be included in the test run.",
    )
    @get:Internal
    var testFilters: List<String> = emptyList()
        set(value) {
            field = value
            project.tasks.named<Test>("testStandardDebugUnitTest").configure {
                value.forEach { filter.includeTestsMatching(it) }
            }
        }

    init {
        dependsOn("testStandardDebugUnitTest")
    }
}

tasks.register<UnitTestForwarderTask>("testDebugUnitTest") {
    description = "Run unit tests for the standardDebug build."
    group = "verification"
}

tasks.withType<KotlinCompile> {
    compilerOptions {
        freeCompilerArgs.addAll(
            listOf(
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
                "-opt-in=androidx.compose.material.ExperimentalMaterialApi",
                "-opt-in=androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi",
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
                "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
                "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
                "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
                "-opt-in=coil3.annotation.ExperimentalCoilApi",
                "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
            ),
        )
    }
}
