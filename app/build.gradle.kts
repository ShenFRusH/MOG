
plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.aistudio.ironvow.krmxqv"
    minSdk = 24
    targetSdk = 37
    val appVersionMajor = providers.gradleProperty("app.versionMajor").orNull?.toIntOrNull() ?: 1
    val appVersionMinor = providers.gradleProperty("app.versionMinor").orNull?.toIntOrNull() ?: 2
    val appVersionPatch = providers.gradleProperty("app.versionPatch").orNull?.toIntOrNull() ?: 1
    val ciBuildNumber = providers.gradleProperty("ciBuildNumber").orNull?.toIntOrNull()?.takeIf { it > 0 }
      ?: providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull()?.takeIf { it > 0 }
    val ciVersionPatch = providers.gradleProperty("ciVersionPatch").orNull?.toIntOrNull()?.takeIf { it >= 0 }
    val versionCodeOverride = providers.gradleProperty("versionCodeOverride").orNull?.toIntOrNull()?.takeIf { it > 0 }
    val versionNameOverride = providers.gradleProperty("versionNameOverride").orNull?.toString()?.takeIf { it.isNotBlank() }

    val buildSeq = (ciBuildNumber ?: appVersionPatch).coerceAtMost(9_999)
    versionCode = versionCodeOverride ?: (appVersionMajor * 1_000_000 + appVersionMinor * 10_000 + buildSeq)
    versionName = versionNameOverride ?: when {
      ciVersionPatch != null -> "$appVersionMajor.$appVersionMinor.$ciVersionPatch"
      ciBuildNumber != null -> "$appVersionMajor.$appVersionMinor.$ciBuildNumber"
      else -> "$appVersionMajor.$appVersionMinor.$appVersionPatch"
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    val pinnedCert = providers.gradleProperty("update.pinnedCertSha256").orNull.orEmpty()
    buildConfigField("String", "PINNED_UPDATE_CERT_SHA256", "\"$pinnedCert\"")
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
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
      isCrunchPngs = true
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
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
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  lint {
    textReport = true
    textOutput = file("build/reports/lint-results-debug.txt")
    abortOnError = false
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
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
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.moshi.kotlin)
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
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
  arg("room.incremental", "true")
}
