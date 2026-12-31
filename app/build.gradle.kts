import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.radarway.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.radarway.app"
        minSdk = 23
        targetSdk = 36
        versionCode = 53
        versionName = "0.26-hotfix-10"
        // Read-only token baked into the APK so every user's update check can read the private
        // release repository (fine-grained PAT, Contents: read-only on that repo). Supplied from
        // the environment at build time — never committed; empty = anonymous check only.
        val updateToken = System.getenv("RADARWAY_UPDATE_TOKEN")?.trim().orEmpty()
        buildConfigField("String", "UPDATE_TOKEN", "\"$updateToken\"")
    }

    // Two editions of the same code base:
    //  - full  : the default RadarWay build (point radars with their kind, step by step).
    //  - legal : the France-legal edition ("RadarWay Legal"): its own application id and app
    //            name; cameras become generic "Zone de contrôle" areas, no camera kind, no
    //            MOBILE_CAMERA reports (BuildConfig.LEGAL_ZONES = true).
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            buildConfigField("boolean", "LEGAL_ZONES", "false")
        }
        create("legal") {
            dimension = "edition"
            applicationIdSuffix = ".legal"
            buildConfigField("boolean", "LEGAL_ZONES", "true")
            resValue("string", "app_name", "Serein")
        }
    }

    // Release key material comes from the environment, never from the repo:
    //   RADARWAY_KEYSTORE_FILE, RADARWAY_KEYSTORE_PASSWORD, RADARWAY_KEY_ALIAS, RADARWAY_KEY_PASSWORD
    // Without a keystore the release build is simply left unsigned.
    signingConfigs {
        create("release") {
            val storePath = System.getenv("RADARWAY_KEYSTORE_FILE")
            if (!storePath.isNullOrBlank() && file(storePath).exists()) {
                storeFile = file(storePath)
                storePassword = System.getenv("RADARWAY_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RADARWAY_KEY_ALIAS")
                keyPassword = System.getenv("RADARWAY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {            // Release engineering: R8 code shrinking + resource shrinking + per-ABI splits
            // (a universal release APK is still produced for convenience).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { cfg ->
                if (cfg.storeFile != null && cfg.storeFile!!.exists()) signingConfig = cfg
            }
        }
    }

    // One APK per ABI (+ a universal one): the debug universal APK stays the dev artifact, the
    // release APKs are the small per-ABI downloads published on the GitHub release.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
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

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.maplibre.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.location)
    implementation(libs.androidx.car.app)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

/** Picks the universal debug APK (ABI splits are on) or the plain app-debug.apk. */
private fun pickDebugApk(dir: File): File? =
    dir.listFiles { f -> f.extension == "apk" }?.firstOrNull { it.name.contains("universal") }
        ?: dir.listFiles { f -> f.extension == "apk" }?.firstOrNull { it.name == "app-debug.apk" }
        ?: dir.listFiles { f -> f.extension == "apk" }?.firstOrNull()

/** ABI label of a split release APK file name. */
private fun abiOf(apk: File): String {
    val name = apk.name
    return listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        .firstOrNull { name.contains("-$it-") }
        ?: if (name.contains("universal")) "universal" else "app"
}

// Copies each edition's debug APK to dist/: RadarWay-dev-<versionName>.apk (full) and
// RadarWay-legal-dev-<versionName>.apk (France-legal edition).
tasks.register("packageDevApk") {
    dependsOn("assembleDebug")
    val versionName = android.defaultConfig.versionName ?: "0.0"
    val dirs = listOf("full", "legal").associateWith { layout.buildDirectory.dir("outputs/apk/$it/debug") }
    val outDir = rootProject.layout.projectDirectory.dir("dist")
    doLast {
        for ((flavour, dirProvider) in dirs) {
            val dir = dirProvider.get().asFile
            val apk = pickDebugApk(dir) ?: throw GradleException("No debug APK found in $dir")
            val outName = if (flavour == "legal") {
                "RadarWay-legal-dev-$versionName.apk"
            } else {
                "RadarWay-dev-$versionName.apk"
            }
            copy {
                from(apk)
                into(outDir)
                rename { outName }
            }
            logger.lifecycle("packageDevApk: ${apk.name} -> dist/$outName")
        }
    }
}

// Copies every release APK (per-ABI splits + universal) of BOTH editions to dist/:
//   full  -> RadarWay-<versionName>-<abi>.apk
//   legal -> RadarWay-<versionName>-legal-<abi>.apk
tasks.register("packageReleaseApk") {
    dependsOn("assembleRelease")
    val versionName = android.defaultConfig.versionName ?: "0.0"
    val dirs = listOf("full", "legal").associateWith { layout.buildDirectory.dir("outputs/apk/$it/release") }
    val outDir = rootProject.layout.projectDirectory.dir("dist")
    doLast {
        var copied = 0
        for ((flavour, dirProvider) in dirs) {
            val dir = dirProvider.get().asFile
            val apks = dir.listFiles { f -> f.extension == "apk" }?.toList().orEmpty()
            if (apks.isEmpty()) throw GradleException("No release APK found in $dir")
            for (apk in apks) {
                val abi = abiOf(apk)
                val unsigned = apk.name.contains("unsigned")
                val base = if (flavour == "legal") {
                    "RadarWay-$versionName-legal"
                } else {
                    "RadarWay-$versionName"
                }
                val outName = "$base-$abi${if (unsigned) "-unsigned" else ""}.apk"
                copy {
                    from(apk)
                    into(outDir)
                    rename { outName }
                }
                logger.lifecycle("packageReleaseApk: ${apk.name} -> dist/$outName")
                copied++
            }
        }
        if (copied == 0) throw GradleException("No release APK copied")
    }
}
