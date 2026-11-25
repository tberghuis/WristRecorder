plugins {
  alias(libs.plugins.android.application)
}

android {
  namespace = "dev.zraken.quicknotes.diagnostic"

  // AGP 9 built-in Kotlin: no org.jetbrains.kotlin.android plugin needed (same as :wear/:mobile).
  compileSdk = 37

  defaultConfig {
    applicationId = "dev.zraken.quicknotes.diagnostic"
    minSdk = 28
    targetSdk = 36
    versionCode = 1
    versionName = "1.0-diag"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

kotlin {
  jvmToolchain(17)
}

// Deliberately dependency-light: plain Views + AndroidX core only, so the diagnostic APK
// builds and runs even if the main app modules are mid-refactor.
dependencies {
  implementation(libs.androidx.core.ktx)
}
