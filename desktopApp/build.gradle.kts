import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.testing.Test

plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.jetbrains.compose)
}

kotlin {
  jvmToolchain(21)
}

dependencies {
  implementation(project(":shared-core"))
  implementation(compose.desktop.currentOs)
  implementation(compose.material3)
  implementation(compose.materialIconsExtended)
  implementation(libs.org.json)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.jna)
  implementation(libs.jna.platform)
  implementation(libs.graalvm.polyglot)
  implementation(libs.graalvm.js)

  testImplementation(libs.junit)
  testImplementation(compose.desktop.uiTestJUnit4)
  testImplementation(libs.okhttp.mockwebserver)
}

tasks.withType<Test>().configureEach {
  jvmArgs("--add-opens=java.desktop/java.awt=ALL-UNNAMED", "--add-opens=java.desktop/sun.awt.windows=ALL-UNNAMED")
  providers.gradleProperty("mpv.library.path").orNull?.let { systemProperty("mpv.library.path", it) }
}

// Keep the production desktop entry point and the native playback harness independently runnable.
tasks.register<JavaExec>("runPlayerTest") {
  group = "application"
  description = "Runs the persistent local libmpv embedding test harness."
  classpath = sourceSets.main.get().runtimeClasspath
  mainClass.set("com.shintopc.cinova.desktop.player.PlayerTestMainKt")
  systemProperty("compose.application.configure.swing.globals", "true")
  jvmArgs("--add-opens=java.desktop/java.awt=ALL-UNNAMED", "--add-opens=java.desktop/sun.awt.windows=ALL-UNNAMED")
  providers.gradleProperty("mpv.library.path").orNull?.let { systemProperty("mpv.library.path", it) }
  providers.gradleProperty("player.test.file").orNull?.let { systemProperty("player.test.file", it) }
  providers.gradleProperty("player.test.autostart").orNull?.let { systemProperty("player.test.autostart", it) }
}

compose.desktop {
  application {
    mainClass = "com.shintopc.cinova.desktop.MainKt"
    jvmArgs(
      "--add-opens=java.desktop/java.awt=ALL-UNNAMED",
      "--add-opens=java.desktop/sun.awt.windows=ALL-UNNAMED",
    )
    nativeDistributions {
      targetFormats(TargetFormat.Msi, TargetFormat.Exe)
      packageName = "CINOVA"
      packageVersion = "1.0.0"
      modules(
        "java.base",
        "java.datatransfer",
        "java.xml",
        "java.prefs",
        "java.desktop",
        "java.logging",
        "jdk.crypto.ec",
        "jdk.unsupported",
        "java.management",
        "java.naming",
      )
      windows {
        perUserInstall = true
        menuGroup = "CINOVA"
        shortcut = true
        dirChooser = true
      }
    }
  }
}
