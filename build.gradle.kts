import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.gradle.BasePlugin
import com.ncorti.ktfmt.gradle.tasks.KtfmtCheckTask
import com.ncorti.ktfmt.gradle.tasks.KtfmtFormatTask
import io.gitlab.arturbosch.detekt.Detekt
import io.gitlab.arturbosch.detekt.DetektCreateBaselineTask
import io.gitlab.arturbosch.detekt.DetektPlugin
import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import javax.inject.Inject
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.process.ExecOperations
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
  alias(libs.plugins.detekt) apply false
}

interface DetektExecService {
  @get:Inject val execOperations: ExecOperations

  fun runCli(detektClasspath: FileCollection, cliArgs: List<String>) {
    execOperations.javaexec {
      classpath = detektClasspath
      mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
      jvmArgs("-Djava.version=21")
      args = cliArgs
    }
  }
}

subprojects {
  configurations.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
  }
  tasks {
    withType<KotlinCompile>().configureEach {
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
    }

    withType<Test>().configureEach {
      useJUnitPlatform()
      testLogging { events(TestLogEvent.SKIPPED, TestLogEvent.FAILED) }
    }
  }

  plugins.withType<DetektPlugin> {
    val baselineName = project.path.removePrefix(":").replace(':', '-')
    val baselineFile =
        rootProject.layout.projectDirectory.file("config/detekt/baseline-$baselineName.xml").asFile
    val configFile = rootProject.layout.projectDirectory.file("config/detekt/detekt.yml").asFile
    val srcDir = project.layout.projectDirectory.dir("src").asFile
    extensions.configure<DetektExtension> {
      buildUponDefaultConfig = true
      config.setFrom(configFile)
      baseline = baselineFile
    }
    val isJdk25OrHigher = JavaVersion.current().majorVersion.toInt() >= 25
    val detektService = if (isJdk25OrHigher) objects.newInstance<DetektExecService>() else null
    tasks.withType<Detekt>().configureEach {
      jvmTarget = "17"
      reports {
        html.required.set(true)
        xml.required.set(true)
        txt.required.set(true)
        sarif.required.set(true)
      }
      if (detektService != null) {
        // Detekt 1.23.8 embeds Kotlin 2.0.x intellij-core whose JavaVersion.parse() rejects JDK
        // 25+.
        // Run detekt-cli in a forked child JVM so the Gradle daemon is never mutated.
        actions.clear()
        doLast(
            Action<Task> {
              val detektTask = this as Detekt
              if (!srcDir.exists()) return@Action
              val cliArgs = buildList {
                add("--config")
                add(configFile.absolutePath)
                if (baselineFile.exists()) {
                  add("--baseline")
                  add(baselineFile.absolutePath)
                }
                add("--build-upon-default-config")
                add("--jvm-target")
                add("17")
                add("--input")
                add(srcDir.absolutePath)
                detektTask.reports.html.outputLocation.orNull?.asFile?.let {
                  add("--report")
                  add("html:${it.absolutePath}")
                }
                detektTask.reports.xml.outputLocation.orNull?.asFile?.let {
                  add("--report")
                  add("xml:${it.absolutePath}")
                }
                detektTask.reports.txt.outputLocation.orNull?.asFile?.let {
                  add("--report")
                  add("txt:${it.absolutePath}")
                }
                detektTask.reports.sarif.outputLocation.orNull?.asFile?.let {
                  add("--report")
                  add("sarif:${it.absolutePath}")
                }
              }
              detektService.runCli(detektTask.detektClasspath, cliArgs)
            },
        )
      }
    }
    tasks.withType<DetektCreateBaselineTask>().configureEach {
      jvmTarget = "17"
      if (detektService != null) {
        actions.clear()
        doLast(
            Action<Task> {
              val baselineTask = this as DetektCreateBaselineTask
              if (!srcDir.exists()) return@Action
              val cliArgs = buildList {
                add("--create-baseline")
                add("--config")
                add(configFile.absolutePath)
                add("--baseline")
                add(baselineFile.absolutePath)
                add("--build-upon-default-config")
                add("--jvm-target")
                add("17")
                add("--input")
                add(srcDir.absolutePath)
              }
              detektService.runCli(baselineTask.detektClasspath, cliArgs)
            },
        )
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

val installGitHook =
    tasks.register<Copy>("installGitHook") {
      from("pre-commit")
      into(layout.projectDirectory.dir(".git/hooks"))
    }

tasks.register("clean", Delete::class) {
  delete(rootProject.layout.buildDirectory)
  dependsOn(installGitHook)
}

tasks.register<KtfmtFormatTask>("ktfmtPrecommit")

allprojects {
  tasks.withType<KtfmtFormatTask>().configureEach { exclude("**/build/**") }
  tasks.withType<KtfmtCheckTask>().configureEach { exclude("**/build/**") }
}
