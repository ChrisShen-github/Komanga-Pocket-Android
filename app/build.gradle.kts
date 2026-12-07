plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.chrisshen.komangapocket.android"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.chrisshen.komangapocket.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "0.1.10-preview"
    }

    buildFeatures {
        compose = true
    }

    buildTypes {
        debug {
            // Exercise destructive test cases on the same device in a separate app sandbox.
            if (providers.gradleProperty("pocketQa").isPresent) applicationIdSuffix = ".qa"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
