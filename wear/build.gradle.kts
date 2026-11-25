plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "dev.tberghuis.voicememos"
  compileSdk = 37

  defaultConfig {
    // Quick Notes fork: new applicationId so this coexists with the original
    // WristRecorder (dev.tberghuis.wristrecorder) on the same watch.
    applicationId = "dev.zraken.quicknotes"
    minSdk = 28
    targetSdk = 36
    versionCode = 20001
    versionName = "2.0.0-quicknotes-wear"

    manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"

  }

  buildTypes {


    debug {
      applicationIdSuffix = ".debug"
      manifestPlaceholders["appIcon"] = "@mipmap/debug_ic_launcher"
    }



    release {
      isMinifyEnabled = true
      // if isShrinkResources = true, 
      // capabilityClient.getCapability("wear", CapabilityClient.FILTER_REACHABLE).await().nodes
      // is empty when invoked on mobile
      // some sort of bug but isShrinkResources = false makes things work
      isShrinkResources = false
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
      )
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  implementation(project(":common"))
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.compose.material3)


  androidTestImplementation(platform(libs.androidx.compose.bom))

  // Quick Notes trim: audio playback (media3), ongoing activity, horologist, navigation,
  // accompanist and wear-input are no longer used now that the watch only transcribes text.
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.ui)
  implementation(libs.androidx.ui.tooling.preview)
  implementation(libs.compose.foundation)
  implementation(libs.androidx.compose.material.iconsExtended)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.compose.material)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.play.services.wearable)
  implementation(libs.kotlinx.coroutines.play.services)
  implementation(libs.androidx.work.ktx)
  implementation(libs.androidx.core.splashscreen)

  implementation(libs.androidx.dataStore.preferences)
  implementation(libs.androidx.datastore.preferences.core)
}