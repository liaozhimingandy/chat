plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.aim.core.sdk"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = false } }
    buildFeatures { buildConfig = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    // AGP 8 forbids a library module depending on a local .aar. The original AAR is kept at
    // libs/aim-sdk-release.aar for provenance; its classes.jar and jni/<abi> payload are extracted
    // verbatim into libs/aim-sdk-classes.jar and src/main/jniLibs so app + release builds work.
    api(files("libs/aim-sdk-classes.jar"))
    api("io.livekit:livekit-android:2.4.0")
    // Logto 官方 Android SDK：只有移动端用它做 OIDC + PKCE 登录，登录结果立即换成 AIM Token。
    api("io.logto.sdk:android:2.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.lifecycle:lifecycle-process:2.8.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation(project(":core:model"))
    implementation(project(":core:storage"))
    implementation(project(":core:common"))
    implementation("com.google.dagger:hilt-android:2.56.2")
    ksp("com.google.dagger:hilt-compiler:2.56.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("io.mockk:mockk:1.13.12")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
