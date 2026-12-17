import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
}

android {
  namespace = "be.morraye.swampface.relay"
  compileSdk = 35
  defaultConfig {
    applicationId = "be.morraye.swampface.relay"
    minSdk = 26
    targetSdk = 34
    versionCode = 1
    versionName = "0.1.0"
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  // F-Droid builds from source and rejects the encrypted dependency metadata blob.
  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

dependencies {
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
  implementation("androidx.work:work-runtime:2.12.0")
  testImplementation("junit:junit:4.13.2")
}
