plugins {
    id("com.android.application")
}

android {
    namespace = "cm.measurex"
    compileSdk = 36

    defaultConfig {
        applicationId = "cm.measurex"
        minSdk = 26
        // Volontairement 29 (Android 10, Galaxy S9+) : le comportement testé de la caméra et de
        // l'affichage change au-delà. À relever avant une publication sur le Play Store.
        targetSdk = 29
        versionCode = 6
        versionName = "0.9"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        disable += "ExpiredTargetSdkVersion"
    }
}

// Seule bibliothèque externe : ARCore (Google), pour la réalité augmentée. JUnit sert uniquement aux tests.
dependencies {
    implementation("com.google.ar:core:1.57.0")
    testImplementation("junit:junit:4.13.2")
}
