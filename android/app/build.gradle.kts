plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val revxGithubRepository = providers.gradleProperty("revxGithubRepository").orElse("").get()
    .trim().removePrefix("https://github.com/").trimEnd('/')
require(revxGithubRepository.isEmpty() ||
    (Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+").matches(revxGithubRepository) &&
        revxGithubRepository.substringAfter('/') !in setOf(".", ".."))
) {
    "revxGithubRepository must be empty, owner/repository, or https://github.com/owner/repository"
}

android {
    namespace = "com.example.carwithin"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.xmz28.carwithin.port"
        minSdk = 26
        targetSdk = 36
        versionCode = 10617
        versionName = "V0.1.3"
        buildConfigField("String", "REVX_GITHUB_REPOSITORY", "\"$revxGithubRepository\"")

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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
