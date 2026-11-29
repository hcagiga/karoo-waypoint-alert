plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.2.10"
}
android {
    namespace = "com.medepic.waypointalert"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.medepic.waypointalert.v2"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "0.1.3"
    }
    signingConfigs {
        create("release") {
            val path = System.getenv("WAYPOINT_KEYSTORE")
            if (!path.isNullOrBlank()) {
                storeFile = file(path)
                storePassword = System.getenv("WAYPOINT_STORE_PASSWORD")
                keyAlias = System.getenv("WAYPOINT_KEY_ALIAS")
                keyPassword = System.getenv("WAYPOINT_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("io.hammerhead:karoo-ext:1.1.9")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
