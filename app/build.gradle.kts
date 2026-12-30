import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.BuildConfigField
import com.android.build.api.variant.VariantOutputConfiguration.OutputType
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

class RoomSchemaArgProvider(
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) val schemaDir: File,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf("room.schemaLocation=${schemaDir.path}")
}

class RobolectricOfflineArgsProvider(
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val sdkDir: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf(
            "-Drobolectric.offline=true",
            "-Drobolectric.dependency.dir=${sdkDir.get().asFile.absolutePath}",
        )
}

class PreviewCaptureArgsProvider(
    @get:Input val filter: Provider<String>,
    @get:Input val phase: Provider<String>,
    @get:Input val outDir: Provider<String>,
    @get:Input val maxParams: Provider<String>,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf(
            "-Dneko.preview.capture=true",
            "-Dneko.preview.filter=${filter.get()}",
            "-Dneko.preview.phase=${phase.get()}",
            "-Dneko.preview.outDir=${outDir.get()}",
            "-Dneko.preview.maxParams=${maxParams.get()}",
        )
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
        versionCode = 3901
        versionName = "3.9.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("Boolean", "INCLUDE_UPDATER", "false")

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
            buildConfigField("String", "COMMIT_COUNT", "\"0\"")
            buildConfigField("String", "COMMIT_SHA", "\"debug\"")
            buildConfigField("String", "BUILD_TIME", "\"1970-01-01T00:00:00.000\"")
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

    testOptions { unitTests.isIncludeAndroidResources = true }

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

ksp {
    val schemaDir = File(projectDir, "schemas")
    // KSP rejects a provider argument whose value has whitespace
    // (https://github.com/google/ksp/issues/2076). For a checkout path with a space, give the
    // schema location as a plain argument. The build cache then cannot reuse this output from
    // another path.
    if (schemaDir.path.any(Char::isWhitespace)) {
        arg("room.schemaLocation", schemaDir.path)
    } else {
        arg(RoomSchemaArgProvider(schemaDir))
    }
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.outputs
            .filter { it.outputType == OutputType.ONE_OF_MANY }
            .forEach { it.enabled.set(false) }
    }
    onVariants(selector().withBuildType("release")) { variant ->
        val commitCountProvider = providers.of(GitCommitCount::class) {}
        val gitShaProvider = providers.of(GitSha::class) {}
        val buildTimeProvider = providers.provider { getBuildTime() }

        variant.buildConfigFields?.put(
            "COMMIT_COUNT",
            commitCountProvider.map { count -> BuildConfigField("String", "\"$count\"", null) },
        )
        variant.buildConfigFields?.put(
            "COMMIT_SHA",
            gitShaProvider.map { sha -> BuildConfigField("String", "\"$sha\"", null) },
        )
        variant.buildConfigFields?.put(
            "BUILD_TIME",
            buildTimeProvider.map { time -> BuildConfigField("String", "\"$time\"", null) },
        )
    }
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

val robolectricSdk =
    configurations.create("robolectricSdk") {
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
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
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter.api)
    testImplementation(libs.junit5.jupiter.params)
    testRuntimeOnly(libs.junit5.jupiter.engine)
    testRuntimeOnly(libs.junit5.vintage.engine)
    testRuntimeOnly(libs.junit5.platform.launcher)
    testImplementation(libs.kotest.assertions)
    testImplementation(libs.mockk) { exclude(group = "junit", module = "junit") }
    testImplementation(kotlinx.coroutines.test)
    testImplementation(androidx.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.bundles.asm)
    testImplementation(androidx.test.core)
    robolectricSdk(libs.robolectric.android.all)
}

configurations
    .matching { it.name.contains("UnitTest", ignoreCase = true) }
    .configureEach {
        exclude(group = "org.conscrypt", module = "conscrypt-android")
    }

val robolectricSdkDir = layout.buildDirectory.dir("robolectric-sdks")

val syncRobolectricSdks =
    tasks.register<Sync>("syncRobolectricSdks") {
        from(robolectricSdk)
        into(robolectricSdkDir)
    }

val isCi = providers.environmentVariable("CI").orNull == "true"

tasks.withType<Test>().configureEach {
    dependsOn(syncRobolectricSdks)
    jvmArgumentProviders.add(RobolectricOfflineArgsProvider(robolectricSdkDir))
    maxParallelForks =
        if (isCi) 2 else (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    maxHeapSize = "1024m"
    jvmArgs("-XX:+UseParallelGC", "-Drobolectric.sqliteMode=NATIVE")
}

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

val isPreviewCaptureRequested =
    gradle.startParameter.taskNames.any { it.endsWith("capturePreviewScreenshots") } ||
        providers.gradleProperty("previewCapture").orNull.toBoolean()

if (isPreviewCaptureRequested) {
    val previewFilter = providers.gradleProperty("previewFilter").orElse("")
    val previewPhase = providers.gradleProperty("previewPhase").orElse("after")
    val previewMaxParams = providers.gradleProperty("previewMaxParams").orElse("2")
    val previewOutDir =
        providers
            .gradleProperty("previewOutDir")
            .orElse(
                previewPhase.flatMap { phase ->
                    layout.buildDirectory.dir("preview-screenshots/$phase").map {
                        it.asFile.absolutePath
                    }
                },
            )

    tasks
        .matching { it.name == "testStandardDebugUnitTest" }
        .configureEach {
            if (this is Test) {
                filter.includeTestsMatching(
                    "org.nekomanga.presentation.preview.PreviewScreenshotRunnerTest",
                )
                outputs.upToDateWhen { false }
                jvmArgumentProviders.add(
                    PreviewCaptureArgsProvider(
                        filter = previewFilter,
                        phase = previewPhase,
                        outDir = previewOutDir,
                        maxParams = previewMaxParams,
                    ),
                )
                testLogging { showStandardStreams = true }
            }
        }
}

tasks.register("capturePreviewScreenshots") {
    description =
        "Capture PNG screenshots of @Preview composables via Robolectric " +
            "(-PpreviewFilter=<name> -PpreviewPhase=<before|after>)."
    group = "verification"
    dependsOn("testStandardDebugUnitTest")
}

tasks.register("lintDebug") {
    description = "Run Android lint for the standardDebug build."
    group = "verification"
    dependsOn("lintStandardDebug")
}

tasks.register("kspDebugKotlin") {
    description = "Run KSP Kotlin compilation for the standardDebug build."
    group = "build"
    dependsOn("kspStandardDebugKotlin")
}

tasks.withType<KotlinCompile>().configureEach {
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
