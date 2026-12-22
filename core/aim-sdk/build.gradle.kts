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
    // 具体 SDK Core classes.jar 依赖在下方 AAR 解包任务声明后追加。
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

/**
 * SDK Core 发布产物只需要替换 libs/aim-sdk-release.aar，构建时自动解包：
 * - classes.jar -> build/generated/aim-sdk-aar/classes.jar（参与编译）
 * - jni/<abi> 下的 .so -> build/generated/aim-sdk-aar/jni（参与打包）
 * 不再手工维护 libs/aim-sdk-classes.jar 与 src/main/jniLibs 下的 SDK .so。
 */
val aimSdkAarFile = layout.projectDirectory.file("libs/aim-sdk-release.aar")
val aimSdkAarExtractDir = layout.buildDirectory.dir("generated/aim-sdk-aar")
val extractAimSdkAar = tasks.register<Sync>("extractAimSdkAar") {
    description = "Extract classes.jar and jni libraries from libs/aim-sdk-release.aar"
    doFirst {
        require(aimSdkAarFile.asFile.isFile) {
            "缺少 SDK Core 产物：${aimSdkAarFile.asFile.absolutePath}，请放入 aim-sdk-release.aar"
        }
    }
    from(zipTree(aimSdkAarFile)) {
        include("classes.jar")
        include("jni/**")
    }
    into(aimSdkAarExtractDir)
    doLast {
        // 兼容上游 CI 产出的 libaim_jni.so：如果动态依赖被写成构建机绝对路径
        // （/home/runner/.../jniLibs/<abi>/libaim_sdk.so），Android 运行时无法找到，
        // 会在 System.loadLibrary 时抛出 UnsatisfiedLinkError。这里就地截短
        // DT_NEEDED 字符串为 libaim_sdk.so（剩余字节清零），无需额外工具。
        val jniDir = aimSdkAarExtractDir.get().dir("jni").asFile
        if (!jniDir.isDirectory) return@doLast
        val absSdkRegex = Regex("""(?:/[^\u0000]*?/|/)(libaim_sdk\.so)""")
        jniDir.walkTopDown()
            .filter { it.isFile && it.name == "libaim_jni.so" }
            .forEach { so ->
                val bytes = so.readBytes()
                val text = String(bytes, Charsets.ISO_8859_1)
                val matches = absSdkRegex.findAll(text)
                    .filter { it.value.contains('/') && it.value.length > "libaim_sdk.so".length }
                    .toList()
                if (matches.isEmpty()) return@forEach
                val short = "libaim_sdk.so".toByteArray(Charsets.US_ASCII)
                matches.forEach { m ->
                    for (i in m.range) bytes[i] = 0
                    short.forEachIndexed { idx, b -> bytes[m.range.first + idx] = b }
                }
                so.writeBytes(bytes)
                println("已修正 ${so.relativeTo(aimSdkAarExtractDir.get().asFile)} 的 libaim_sdk.so 依赖路径")
            }
    }
}

dependencies {
    // AGP 8 forbids a library module depending on a local .aar. 构建时由 extractAimSdkAar
    // 自动从 libs/aim-sdk-release.aar 解出 classes.jar 与 jni 库，无需手工提取。
    api(files(aimSdkAarExtractDir.map { it.file("classes.jar") }).builtBy(extractAimSdkAar))
}

android.sourceSets.getByName("main").jniLibs.srcDir(aimSdkAarExtractDir.map { it.dir("jni") })

// 保证 AAR 解包发生在编译和 JNI 合并之前。
tasks.matching {
    it.name == "preBuild" || (it.name.startsWith("merge") && it.name.endsWith("JniLibFolders"))
}.configureEach {
    dependsOn(extractAimSdkAar)
}


