import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val routeService = providers.gradleProperty("routeServiceUrl").orElse("").get().trimEnd('/')
require(routeService.isEmpty() || Regex("https://[A-Za-z0-9.-]+(:[0-9]+)?").matches(routeService))

val cloudCheckInUrl = providers.gradleProperty("cloudCheckInUrl").orElse("").get()
if (cloudCheckInUrl.isNotEmpty()) {
    val uri = URI(cloudCheckInUrl)
    require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
        uri.query == null && uri.fragment == null && uri.path == "/v1/gps-check-ins") {
        "cloudCheckInUrl must be an HTTPS URL ending in /v1/gps-check-ins"
    }
}

android {
    namespace = "com.example.temupikmin"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.temupikmin"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "ROUTE_SERVICE", "\"$routeService\"")
        buildConfigField("String", "CLOUD_CHECK_IN_URL", "\"$cloudCheckInUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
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
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime.ktx)
    implementation(libs.play.services.location)
    implementation(libs.osmdroid)
}
