import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.aistudio.wifimanager.sentinel"
    minSdk = 24
    targetSdk = 34
    versionCode = 9
    versionName = "1.0.8"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    val debugKeystoreFile = file("${rootDir}/debug.keystore")
    if (debugKeystoreFile.exists()) {
      create("debugConfig") {
        storeFile = debugKeystoreFile
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isShrinkResources = true
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfigs.findByName("debugConfig")?.let {
        signingConfig = it
      }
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
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.systemProperty(
          "robolectric.dependency.repo.url",
          "https://maven-central.storage-download.googleapis.com/maven2/"
        )
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  // Jetpack Compose & Lifecycle
  implementation(platform("androidx.compose:compose-bom:2024.09.00"))
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")

  // Room Database
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  "kspDebug"(libs.androidx.room.compiler)
  "kspRelease"(libs.androidx.room.compiler)

  // Coroutines & Concurrency
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

  // Unit Testing
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

  // Ecosystem & Navigation Dependencies
  implementation(platform(libs.firebase.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  // implementation("com.google.firebase:firebase-appcheck-playintegrity")
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.retrofit)

  // Testing & Instrumentation
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "ksp"(libs.moshi.kotlin.codegen)
}

// Guard against KSP embedded IntelliJ CoreApplicationEnvironment asynchronous AWT-EventQueue-0
// callback (BinaryFileTypeDecompilers) firing after KSP disposes ApplicationManager.application.
tasks.matching { it.name.startsWith("ksp") }.configureEach {
  if (name.contains("Test", ignoreCase = true)) {
    enabled = false
  }
  doFirst {
    val kspAwtHandler = Thread.UncaughtExceptionHandler { thread, throwable ->
      val isKspAwtNpe = thread.name.startsWith("AWT-EventQueue") &&
        throwable is NullPointerException &&
        throwable.stackTrace.any { it.className.startsWith("ksp.com.intellij.") }
      if (!isKspAwtNpe) {
        System.err.print("Exception in thread \"${thread.name}\" ")
        throwable.printStackTrace(System.err)
      }
    }
    Thread.setDefaultUncaughtExceptionHandler(kspAwtHandler)
    try {
      val eqClass = Class.forName("java.awt.EventQueue")
      val isDispatch = eqClass.getMethod("isDispatchThread").invoke(null) as Boolean
      if (!isDispatch) {
        val invokeAndWait = eqClass.getMethod("invokeAndWait", Runnable::class.java)
        invokeAndWait.invoke(null, Runnable {
          Thread.currentThread().uncaughtExceptionHandler = kspAwtHandler
        })
      }
      Thread.getAllStackTraces().keys
        .filter { it.name.startsWith("AWT-EventQueue") }
        .forEach { it.uncaughtExceptionHandler = kspAwtHandler }
    } catch (_: Throwable) {
    }
  }
  doLast {
    try {
      val eqClass = Class.forName("java.awt.EventQueue")
      val isDispatch = eqClass.getMethod("isDispatchThread").invoke(null) as Boolean
      if (!isDispatch) {
        val invokeAndWait = eqClass.getMethod("invokeAndWait", Runnable::class.java)
        invokeAndWait.invoke(null, Runnable {})
      }
    } catch (_: Throwable) {
    }
  }
}
