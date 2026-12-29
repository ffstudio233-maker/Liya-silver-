import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  // Keeps existing Java package name (com.ai.app.my) and R.* / custom view XML intact
  namespace = "com.ai.app.my"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    // Matches Firebase google-services.json & my_release_key.jks SHA-1 (61:ED:37:...)
    applicationId = "com.sayem.ai.my"
    minSdk = 24
    targetSdk = 37
    versionCode = 2
    versionName = "1.1"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  val ksPath = System.getenv("KEYSTORE_PATH") ?: ""
  val ksStorePass = System.getenv("STORE_PASSWORD") ?: ""
  val ksAlias = System.getenv("KEY_ALIAS") ?: ""
  val ksKeyPass = System.getenv("KEY_PASSWORD") ?: ""
  val hasReleaseKeystore = ksPath.isNotBlank() &&
      file(ksPath).exists() &&
      ksStorePass.isNotBlank() &&
      ksAlias.isNotBlank() &&
      ksKeyPass.isNotBlank()

  signingConfigs {
    create("release") {
      if (hasReleaseKeystore) {
        storeFile = file(ksPath)
        storePassword = ksStorePass
        keyAlias = ksAlias
        keyPassword = ksKeyPass
      } else {
        // Safe local/CI fallback when release secrets aren't provided yet
        storeFile = file("${rootDir}/debug.keystore")
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  buildFeatures {
    compose = true
    buildConfig = true
    viewBinding = true
  }

  testOptions { unitTests { isIncludeAndroidResources = true } }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.appcompat)
  implementation(libs.google.material)
  implementation(libs.androidx.recyclerview)
  implementation(libs.androidx.viewpager2)
  implementation(libs.androidx.drawerlayout)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.media)
  implementation(libs.firebase.auth)
  implementation(libs.firebase.database)
  // Required for native Google Sign-In in AuthActivity.java
  implementation("com.google.android.gms:play-services-auth:21.3.0")
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
