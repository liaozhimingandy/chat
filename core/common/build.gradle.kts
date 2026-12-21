plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.aim.core.common"
    compileSdk = 36
    defaultConfig {
        minSdk = 24
        // 单条文本消息上限，编译期可配置：gradle.properties 的 aimMaxMessageChars 或 -PaimMaxMessageChars=xxx
        val maxChars = (findProperty("aimMaxMessageChars") as String?)?.toIntOrNull()?.coerceIn(32, 20_000) ?: 512
        buildConfigField("int", "MAX_MESSAGE_CHARS", maxChars.toString())
        // 轻提示自动消失时间，编译期可配置：gradle.properties 的 aimHintDurationMs 或 -PaimHintDurationMs=2000
        val hintMs = (findProperty("aimHintDurationMs") as String?)?.toIntOrNull()?.coerceIn(500, 10_000) ?: 2000
        buildConfigField("int", "HINT_DURATION_MS", hintMs.toString())
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
}
