plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "io.github.marcdvci.dryrun"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.marcdvci.dryrun"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.0"
        ndk { abiFilters.add("arm64-v8a") }
        androidResources { noCompress += listOf("glb", "ktx", "bundle") }
        // Where "Describe a day" is sent. Without it, the card keeps the usual trips and says the planner is out of reach.
        buildConfigField("String", "PLANNER_URL", "\"" + (project.findProperty("plannerUrl") as String? ?: "") + "\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint { abortOnError = false }
}

dependencies {
    implementation(project(":core"))

    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.foundation)
    implementation(libs.spatial.tracking)
    implementation(libs.spatial.sense)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.design)

    implementation(libs.androidx.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)
}

// The SDK ships its own build of these Compose modules.
configurations.all {
    exclude("androidx.compose.ui", "ui")
    exclude("androidx.compose.ui", "ui-graphics")
    exclude("androidx.compose.ui", "ui-text")
    exclude("androidx.compose.foundation", "foundation")
}
