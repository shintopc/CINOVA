plugins {
  alias(libs.plugins.kotlin.jvm)
}

kotlin {
  jvmToolchain(21)
}

dependencies {
  compileOnly(libs.org.json)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  implementation(libs.smbj)
  implementation(libs.nanohttpd)
  compileOnly(libs.graalvm.polyglot)
  compileOnly(libs.graalvm.js)
  implementation(libs.jsoup)

  testImplementation(libs.junit)
  testImplementation(libs.org.json)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.graalvm.polyglot)
  testImplementation(libs.graalvm.js)
}
