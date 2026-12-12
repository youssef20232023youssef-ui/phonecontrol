import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val appVersionName = (System.getenv("APP_VERSION") ?: "1.0.0")
val appVersionCode = (System.getenv("APP_VERSION_CODE") ?: "1").toInt()

android {
    namespace = "com.phonecontrol"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.phonecontrol"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    val ksFile = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (ksFile != null && file(ksFile).exists()) {
            create("release") {
                storeFile = file(ksFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Falls back to the debug key when no release keystore secrets are provided (documented in README).
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; aidl = true; buildConfig = true }

    packaging {
        jniLibs { useLegacyPackaging = true }   // libcloudflared.so must be extracted to nativeLibraryDir to be executable
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/INDEX.LIST",
            "META-INF/io.netty.versions.properties",
            "META-INF/DEPENDENCIES",
            // BouncyCastle jars (bcprov/bcpkix/bcutil) all ship these, which collide in mergeReleaseJavaResource.
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            "META-INF/versions/**/OSGI-INF/**",
            "META-INF/versions/**/module-info.class",
            "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA",
        )
    }
    androidResources { noCompress += listOf("webm", "mp4") }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }
    lint { abortOnError = false }
}

// libadb-android pulls org.bouncycastle:bcprov-jdk15to18, whose classes collide with the
// bcprov-jdk18on we ship (duplicate class error in checkReleaseDuplicateClasses).
configurations.all {
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.vm)
    implementation(libs.androidx.lifecycle.rt)
    implementation(libs.androidx.nav)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.webkit)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.kotlinx.coroutines)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.libadb)
    implementation(libs.conscrypt)
    implementation(libs.bcprov)
    implementation(libs.bcpkix)
    implementation(libs.hiddenapi)
    implementation(libs.zxing)
    testImplementation("junit:junit:4.13.2")
}
