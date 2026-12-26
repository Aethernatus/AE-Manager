import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.io.FileInputStream
import java.util.Properties

val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
  if (versionPropsFile.exists()) {
    FileInputStream(versionPropsFile).use { load(it) }
  } else {
    setProperty("versionCode", "1")
    setProperty("versionMajor", "1")
    setProperty("versionMinor", "0")
    setProperty("versionPatch", "0")
  }
}

val overrideVersionCode = providers.gradleProperty("overrideVersionCode").orNull?.toIntOrNull()
val overrideVersionPatch = providers.gradleProperty("overrideVersionPatch").orNull?.toIntOrNull()
val shouldWriteVersionProps = providers.gradleProperty("writeVersionProps").orNull?.toBooleanStrictOrNull() == true

val requestedTasks = gradle.startParameter.taskNames
val isBuildTask = requestedTasks.any { task ->
  val lower = task.lowercase()
  (lower.contains("assemble") || lower.contains("bundle")) && !lower.contains("unittest") && !lower.contains("androidtest")
}

val currentVersionCode = versionProps.getProperty("versionCode", "1").toIntOrNull() ?: 1
val versionMajor = versionProps.getProperty("versionMajor", "1").toIntOrNull() ?: 1
val versionMinor = versionProps.getProperty("versionMinor", "0").toIntOrNull() ?: 0
val currentVersionPatch = versionProps.getProperty("versionPatch", "0").toIntOrNull() ?: 0

val shouldBumpFile = shouldWriteVersionProps && isBuildTask && overrideVersionCode == null
val effectiveVersionCode = overrideVersionCode ?: if (shouldBumpFile) currentVersionCode + 1 else currentVersionCode
val effectiveVersionPatch = overrideVersionPatch ?: if (shouldBumpFile) currentVersionPatch + 1 else currentVersionPatch
val effectiveVersionName = "$versionMajor.$versionMinor.$effectiveVersionPatch"

if (shouldBumpFile && versionPropsFile.parentFile?.exists() == true) {
  versionPropsFile.writeText(
    """
    #Base build versioning for AE Manager
    versionCode=$effectiveVersionCode
    versionMajor=$versionMajor
    versionMinor=$versionMinor
    versionPatch=$effectiveVersionPatch
    """.trimIndent() + "\n"
  )
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.aistudio.keyforgestudio.kfwxzq"
    minSdk = 24
    targetSdk = 37
    versionCode = effectiveVersionCode
    versionName = effectiveVersionName
    multiDexEnabled = true

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
      isCrunchPngs = false
      isMinifyEnabled = false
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
    aidl = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  packaging {
    resources {
      excludes += setOf(
        "META-INF/BCKEY.DSA",
        "META-INF/BCKEY.SF",
        "META-INF/BC1024KE.DSA",
        "META-INF/BC1024KE.SF",
        "META-INF/BC2048KE.DSA",
        "META-INF/BC2048KE.SF",
        "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
        "META-INF/INDEX.LIST",
        "META-INF/DEPENDENCIES",
        "META-INF/LICENSE.md",
        "META-INF/NOTICE.md",
        "META-INF/LICENSE.txt",
        "META-INF/NOTICE.txt",
        "META-INF/ASL2.0",
        "META-INF/versions/9/module-info.class",
        "META-INF/proguard/**"
      )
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
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)

  // AE Manager signing, keystore, resource & bytecode engines
  implementation(libs.android.apksig)
  implementation(libs.bouncycastle.bcprov)
  implementation(libs.bouncycastle.bcpkix)
  implementation(libs.reandroid.arsclib)
  implementation(libs.smali.dexlib2)
  implementation(libs.smali.baksmali)
  implementation(libs.smali.assembler)
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)
  implementation(libs.zip4j)
  implementation(libs.commons.compress)
  implementation(libs.tukaani.xz)
  implementation(libs.commons.net)
  implementation(libs.jsch)
  implementation(libs.smbj)
  implementation(libs.slf4j.nop)
  implementation(libs.junrar)
  implementation(libs.androidx.exifinterface)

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
