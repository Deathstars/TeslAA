// SPDX-License-Identifier: AGPL-3.0-or-later
// A single app containing the controller and a private, separate-process receiver.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val upstream = rootProject.file(".tooling/receiver-source/app/src")
val bridge = rootProject.file("third_party/open-headunit/headless")
android {
    namespace = "com.andrerinas.openheadunit"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.ramproject.autobridge"
        minSdk = 28
        targetSdk = 36
        versionCode = 20
        versionName = "0.1.19"
        buildConfigField("String", "AVAILABLE_LOCALES", "\"en\"")
        buildConfigField("String", "GIT_SHA", "\"4ee1d58f6cf7-ram1\"")
        buildConfigField("boolean", "TESLINK_HEADLESS", "true")
        buildConfigField("String", "FLAVOR", "\"github\"")
    }
    buildFeatures { buildConfig = true; aidl = true }
    sourceSets {
        getByName("main") {
            java.srcDirs(upstream.resolve("main/java"), upstream.resolve("github/java"), bridge.resolve("src"))
            aidl.srcDir(upstream.resolve("main/aidl"))
            res.srcDirs(upstream.resolve("main/res"),upstream.resolve("github/res"))
        }
        getByName("test").java.srcDir(bridge.resolve("test"))
    }
    packaging.resources.excludes += setOf("META-INF/DEPENDENCIES","META-INF/*.kotlin_module")
    packaging.resources.merges += setOf("META-INF/LICENSE*","META-INF/NOTICE*")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":app"))
    implementation(project(":contract"))
    implementation("org.conscrypt:conscrypt-android:2.6.1")
    implementation("com.google.protobuf:protobuf-java:3.25.5")
    implementation("androidx.activity:activity-ktx:1.8.2")
    implementation("androidx.fragment:fragment-ktx:1.6.2")
    implementation("androidx.media:media:1.6.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.10.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.startup:startup-runtime:1.1.1")
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    implementation("androidx.lifecycle:lifecycle-extensions:2.2.0")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.6.2")
    implementation("androidx.multidex:multidex:2.0.1")
    implementation("androidx.navigation:navigation-fragment-ktx:2.3.5")
    implementation("androidx.navigation:navigation-ui-ktx:2.3.5")
    implementation("com.linkedin.dexmaker:dexmaker:2.28.3")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("com.github.topjohnwu.libsu:core:6.0.0")
    testImplementation("junit:junit:4.13.2")
}


// Include only source, build scripts, licensing and the pinned dependency recipe.
val ramSources by tasks.registering(Zip::class) {
    archiveFileName.set("ram-source.zip")
    destinationDirectory.set(layout.buildDirectory.dir("ram-source"))
    isPreserveFileTimestamps = false
    includeEmptyDirs = false
    isReproducibleFileOrder = true
    from(rootProject.projectDir) {
        include("app/src/**", "mobile/src/**", "third_party/**", "gradle/wrapper/**")
        include("app/build.gradle.kts", "mobile/build.gradle.kts", "build.gradle.kts")
        include("settings.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat")
        include("LICENSE", "LICENSE_NOTICES.md", "tools/Prepare-Receiver.ps1", "docs/receiver-sources.md", "README.md", "docs/*.md")
        exclude("**/*.jks","**/*.keystore","**/*.key","**/*.p12","**/*.pfx","**/*.gcm","**/*.pem","**/*.log")
    }
}
android.sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("ram-source"))
tasks.configureEach {
    if (name.endsWith("Assets") || name.contains("lint", ignoreCase=true)) dependsOn(ramSources)
}
