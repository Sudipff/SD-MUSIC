plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
}

val supabaseUrlProp: String = (project.findProperty("SD_MUSIC_SUPABASE_URL") as String?)
    ?: System.getenv("SD_MUSIC_SUPABASE_URL")
    ?: System.getenv("NEXT_PUBLIC_SUPABASE_URL")
    ?: "https://kyqgydjhjldutuvtdhyk.supabase.co"

val supabasePublishableKeyProp: String = (project.findProperty("SD_MUSIC_SUPABASE_PUBLISHABLE_KEY") as String?)
    ?: System.getenv("SD_MUSIC_SUPABASE_PUBLISHABLE_KEY")
    ?: System.getenv("NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY")
    ?: "sb_publishable_q_5yVd0yGNTIMdcrWfU1IA_ZHn8SqH1"

val googleOAuthClientIdProp: String = (project.findProperty("SD_MUSIC_GOOGLE_CLIENT_ID") as String?)
    ?: System.getenv("SD_MUSIC_GOOGLE_CLIENT_ID")
    ?: "649259065456-28dlmd7dsqj3nttf68kks46o69lr6p4u.apps.googleusercontent.com"

val musicApiBaseUrlProp: String = ((project.findProperty("SD_MUSIC_API_BASE_URL") as String?)
    ?: System.getenv("SD_MUSIC_API_BASE_URL")
    ?: "https://sd-music.sudipdebnathgff1.workers.dev").trimEnd('/')

val updateVersionUrlProp: String = ((project.findProperty("SD_MUSIC_UPDATE_VERSION_URL") as String?)
    ?: System.getenv("SD_MUSIC_UPDATE_VERSION_URL")
    ?: "$musicApiBaseUrlProp/version.json").trim()

val ciVersionCode: Int = ((project.findProperty("ANDROID_VERSION_CODE") as String?)
    ?: System.getenv("ANDROID_VERSION_CODE"))
    ?.toIntOrNull()
    ?: 1

val ciVersionName: String = ((project.findProperty("ANDROID_VERSION_NAME") as String?)
    ?: System.getenv("ANDROID_VERSION_NAME"))
    ?.takeIf { it.isNotBlank() }
    ?: "1.0.0"

val releaseKeystorePath: String? = (project.findProperty("ANDROID_KEYSTORE_PATH") as String?)
    ?: System.getenv("ANDROID_KEYSTORE_PATH")
val releaseKeystorePassword: String? = (project.findProperty("ANDROID_KEYSTORE_PASSWORD") as String?)
    ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = (project.findProperty("ANDROID_KEY_ALIAS") as String?)
    ?: System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword: String? = (project.findProperty("ANDROID_KEY_PASSWORD") as String?)
    ?: System.getenv("ANDROID_KEY_PASSWORD")

val hasReleaseSigning: Boolean = !releaseKeystorePath.isNullOrBlank() &&
    !releaseKeystorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseKeystorePath).exists()

android {
    namespace = "com.sdmusic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sdmusic.app"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = ciVersionName

        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrlProp\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKeyProp\"")
        buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", "\"$googleOAuthClientIdProp\"")
        buildConfigField("String", "MUSIC_API_BASE_URL", "\"$musicApiBaseUrlProp\"")
        buildConfigField("String", "UPDATE_VERSION_URL", "\"$updateVersionUrlProp\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.smoothstreaming)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.okhttp)

    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
