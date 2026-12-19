plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.alsoapp.im"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.alsoapp.im"
        minSdk = 24
        targetSdk = 34
        versionCode = (rootProject.extra["aimVersionCode"] as Int)
        versionName = rootProject.extra["aimVersionName"] as String
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "AIM_APP_VERSION", "\"${rootProject.extra["aimVersionName"]}\"")
        buildConfigField("String", "AIM_DEFAULT_API", "\"https://api-im.alsoapp.com\"")
        buildConfigField("String", "AIM_DEFAULT_WS", "\"wss://api-ws.alsoapp.com\"")
        buildConfigField("String", "AIM_DEFAULT_BROKER", "\"https://api-im.alsoapp.com\"")
        // 生产包默认禁止用户在端内修改服务地址；仅调试（测试）包放开。
        buildConfigField("boolean", "AIM_ALLOW_ENDPOINT_EDIT", "false")
        buildConfigField("String", "AIM_ENV_LABEL", "\"正式环境\"")
        ndk {
            // AIM AAR ships arm64-v8a / armeabi-v7a / x86_64 only; x86 WebRTC lib from LiveKit is unused.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }
    buildTypes {
        debug {
            isMinifyEnabled = false
            // Local LAN test server only (WLAN 192.168.0.105). Formal domains stay in defaultConfig/release.
            buildConfigField("String", "AIM_DEFAULT_API", "\"http://192.168.0.105:10002\"")
            buildConfigField("String", "AIM_DEFAULT_WS", "\"ws://192.168.0.105:10001\"")
            buildConfigField("String", "AIM_DEFAULT_BROKER", "\"http://192.168.0.105:10002\"")
            // 测试包允许在端内切换服务地址，便于联调。
            buildConfigField("boolean", "AIM_ALLOW_ENDPOINT_EDIT", "true")
            buildConfigField("String", "AIM_ENV_LABEL", "\"测试环境\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
        jniLibs { useLegacyPackaging = false }
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:model"))
    implementation(project(":core:design"))
    implementation(project(":core:storage"))
    implementation(project(":core:aim-sdk"))
    implementation(project(":core:rtc"))
    implementation(project(":core:notification"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:conversations"))
    implementation(project(":feature:chat"))
    implementation(project(":feature:contacts"))
    implementation(project(":feature:calls"))
    implementation(project(":feature:search"))
    implementation(project(":feature:profile"))
    implementation(project(":feature:discovery"))

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.google.dagger:hilt-android:2.56.2")
    ksp("com.google.dagger:hilt-compiler:2.56.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("io.mockk:mockk:1.13.12")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

