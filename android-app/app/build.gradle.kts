import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

// Placeholder used when no real backend URL is provided (CI var ASTRA_BACKEND_URL).
val backendPlaceholder = "https://astra-backend-not-configured.invalid/"
val backendUrl: String = (System.getenv("ASTRA_BACKEND_URL") ?: "").trim().let { raw ->
    when {
        raw.isEmpty() -> backendPlaceholder
        raw.endsWith("/") -> raw
        else -> "$raw/"
    }
}

// google-services.json may be a CI placeholder (project_id "astra-placeholder").
val googleServicesFile = file("google-services.json")
val firebaseConfigured: Boolean = googleServicesFile.exists() && runCatching {
    @Suppress("UNCHECKED_CAST")
    val json = JsonSlurper().parse(googleServicesFile) as Map<String, Any?>
    val info = json["project_info"] as? Map<String, Any?>
    val pid = info?.get("project_id") as? String
    pid != null && !pid.startsWith("astra-placeholder")
}.getOrDefault(false)

android {
    namespace = "com.astra.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.astra.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "BACKEND_BASE_URL", "\"$backendUrl\"")
        buildConfigField("String", "BACKEND_PLACEHOLDER_URL", "\"$backendPlaceholder\"")
        buildConfigField("boolean", "FIREBASE_CONFIGURED", firebaseConfigured.toString())
        manifestPlaceholders["fcmAutoInit"] = firebaseConfigured.toString()
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth-ktx")
    implementation("com.google.firebase:firebase-messaging-ktx")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
