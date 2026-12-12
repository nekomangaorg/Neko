import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.gradle.BasePlugin
import com.ncorti.ktfmt.gradle.tasks.KtfmtCheckTask
import com.ncorti.ktfmt.gradle.tasks.KtfmtFormatTask
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
  id(androidx.plugins.application.get().pluginId) apply false
  id(androidx.plugins.library.get().pluginId) apply false
  id(androidx.plugins.baselineprofile.get().pluginId) apply false
  alias(libs.plugins.google.services) apply false
  alias(kotlinx.plugins.compose.compiler) apply false
  id(kotlinx.plugins.jvm.get().pluginId) apply false
  id(kotlinx.plugins.parcelize.get().pluginId) apply false
  alias(libs.plugins.about.libraries) apply false
  alias(kotlinx.plugins.serialization) apply false
  alias(libs.plugins.firebase) apply false
  alias(libs.plugins.ktfmt)
  alias(libs.plugins.detekt)
}

subprojects {
  configurations.all {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
  }
  tasks {
    withType<KotlinCompile> {
      compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            listOf(
                "-opt-in=kotlin.RequiresOptIn",
                "-opt-in=kotlin.time.ExperimentalTime",
                "-opt-in=kotlinx.coroutines.DelicateCoroutinesApi",
                "-opt-in=kotlin.ExperimentalStdlibApi",
                "-opt-in=kotlinx.coroutines.FlowPreview",
                "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
                "-opt-in=kotlinx.coroutines.InternalCoroutinesApi",
            ),
        )
      }

      this.dependsOn("ktfmtFormat")
    }

    withType<Test> {
      useJUnitPlatform()
      testLogging { events(TestLogEvent.PASSED, TestLogEvent.SKIPPED, TestLogEvent.FAILED) }
    }
  }

  plugins.withType<io.gitlab.arturbosch.detekt.DetektPlugin> {
    tasks.withType<io.gitlab.arturbosch.detekt.Detekt> {
      reports {
        html.required.set(true)
        xml.required.set(true)
        txt.required.set(true)
        sarif.required.set(true)
      }
    }
  }

  plugins.withType<BasePlugin> {
    plugins.apply(libs.plugins.ktfmt.get().pluginId)
    ktfmt {
      kotlinLangStyle()
      removeUnusedImports = true
    }
    plugins.apply(libs.plugins.detekt.get().pluginId)

    extensions.findByType<ApplicationExtension>()?.apply {
      compileSdk {
        version =
            release(AndroidConfig.compileSdkVersion) {
              minorApiLevel = AndroidConfig.compileSdkMinorVersion
            }
      }
      defaultConfig {
        minSdk = AndroidConfig.minSdkVersion
        targetSdk = AndroidConfig.targetSdkVersion
      }

      compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
      }

      packaging {
        resources.excludes.add("META-INF/LICENSE-LGPL-2.1.txt")
        resources.excludes.add("META-INF/LICENSE-LGPL-3.txt")
        resources.excludes.add("META-INF/LICENSE-W3C-TEST")
        resources.excludes.add("META-INF/DEPENDENCIES")
      }
    }

    extensions.findByType<LibraryExtension>()?.apply {
      compileSdk {
        version =
            release(AndroidConfig.compileSdkVersion) {
              minorApiLevel = AndroidConfig.compileSdkMinorVersion
            }
      }
      defaultConfig { minSdk = AndroidConfig.minSdkVersion }

      compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
      }

      packaging {
        resources.excludes.add("META-INF/LICENSE-LGPL-2.1.txt")
        resources.excludes.add("META-INF/LICENSE-LGPL-3.txt")
        resources.excludes.add("META-INF/LICENSE-W3C-TEST")
        resources.excludes.add("META-INF/DEPENDENCIES")
      }
    }

    dependencies { add("coreLibraryDesugaring", libs.desugaring) }
  }
}

tasks.register("clean", Delete::class) { delete(rootProject.layout.buildDirectory) }

tasks.register<Copy>("installGitHook") {
  from("pre-commit")
  into(layout.projectDirectory.dir(".git/hooks"))
}

afterEvaluate {
  // We install the hook at the first occasion
  tasks["clean"].dependsOn(tasks.getByName("installGitHook"))
}

tasks.register<KtfmtFormatTask>("ktfmtPrecommit")

allprojects {
  tasks.withType<KtfmtFormatTask>().configureEach { exclude("**/build/**") }
  tasks.withType<KtfmtCheckTask>().configureEach { exclude("**/build/**") }
}
