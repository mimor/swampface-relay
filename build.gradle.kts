plugins {
  id("com.android.application") version "9.5.3" apply false
  // Not applied: AGP 9 compiles Kotlin itself, but uses the Kotlin Gradle plugin
  // on the classpath, so this pins the Kotlin version (and gives Dependabot a
  // line to bump). kotlinx-serialization 1.13 needs Kotlin 2.4 or later.
  id("org.jetbrains.kotlin.android") version "2.5.0" apply false
}
