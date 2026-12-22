plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// This library is also included as :controller in the integrated receiver build.
// Keep generated files separate from standalone :app checks (different project identity).
if (project.name == "controller") {
    layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("teslahub-controller"))
}

android {
    namespace = "com.teslahub.app"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    sourceSets {
        getByName("test").java.srcDir("src/sharedTest/java")
        getByName("androidTest").java.srcDir("src/sharedTest/java")
    }

    packaging.resources.merges += setOf("META-INF/LICENSE*", "META-INF/NOTICE*")
    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    // The ACME 2.x transport uses HttpsURLConnection, available on Android 9+.
    implementation("org.shredzone.acme4j:acme4j-client:2.16")
    implementation("org.bitbucket.b_c:jose4j:0.9.7")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("junit:junit:4.13.2")
}
