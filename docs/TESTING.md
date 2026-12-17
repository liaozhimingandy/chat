# 测试与构建验证记录

验证时间：2026-12-17（Windows 11 / PowerShell 7.6.4）。
构建环境：`JAVA_HOME=D:\Program Files\Android\Android Studio\jbr`，Android SDK `D:\Program Files\Android\SDK`（platforms 28–34、36；build-tools 30.0.3/31.0.0/33.0.1/34.0.0/36.0.0），Gradle 8.9（项目已生成 wrapper）。

## 1. 构建矩阵

| 检查项 | 命令 | 结果 | 证据 |
|---|---|---|---|
| Debug APK | `.\gradlew.bat :app:assembleDebug` | **PASS** | `app\build\outputs\apk\debug\app-debug.apk`（133.82 MB，最终重建于 2026-12-17 09:39），日志 `D:\temp\im\build-debug-7.log` / `D:\temp\im\build-final.log` |
| Release APK（R8 + 资源压缩） | `.\gradlew.bat :app:assembleRelease` | **PASS**（未签名） | `app\build\outputs\apk\release\app-release-unsigned.apk`（112.26 MB），BUILD SUCCESSFUL in 3m 49s，566 tasks（8 executed），日志 `D:\temp\im\build-release-3.log`。R8 过程有若干 “error occurred when parsing kotlin metadata” 警告（R8 版本早于 Kotlin 2.2.10 元数据版本），不阻断构建；`app/proguard-rules.pro` 已保留 SDK JNI 回调类 |
| 单元测试 + androidTest 编译 | `.\gradlew.bat :core:common:testDebugUnitTest :core:model:testDebugUnitTest :app:compileDebugAndroidTestKotlin` | **PASS** | 日志 `D:\temp\im\build-tests-1.log` |
| 单元测试明细 | `core/common/build/test-results/testDebugUnitTest/TEST-com.aim.core.common.AimFormatTest.xml`、`core/model/build/test-results/testDebugUnitTest/TEST-com.aim.core.model.ModelsTest.xml` | **9 / 9 PASS** | `AimFormatTest`：3 tests, 0 failures, 0 errors；`ModelsTest`：6 tests, 0 failures, 0 errors |
| Android Lint（`lintDebug`） | `.\gradlew.bat :app:lintDebug` | **PASS**（0 errors, 1 warning） | 首轮发现 1 个 error（CAMERA 缺少 `uses-feature required="false"`）与 4 个 warning；修复 `AndroidManifest.xml` 后重跑通过，仅余 `OldTargetApi`（targetSdk 34）。日志 `D:\temp\im\build-lint-2.log`，报告 `app\build\reports\lint-results-debug.html` |
| Gradle Wrapper | `gradle wrapper --gradle-version 8.9 --distribution-type bin` | **PASS** | `gradlew`、`gradlew.bat`、`gradle/wrapper/gradle-wrapper.jar`、`gradle-wrapper.properties` |
| Compose UI 测试（`UiComponentsTest`） | `connectedDebugAndroidTest`（需模拟器/真机） | **NOT RUN** | 测试源码在 `app/src/androidTest/java/com/aim/android/UiComponentsTest.kt`，已通过 `compileDebugAndroidTestKotlin` 编译；未在设备上执行 |

## 2. 测试内容

### 2.1 JVM 单元测试（已执行）

- `core/common` — `AimFormatTest`（3 个）：消息时间格式化（今天/昨天/更早）、通话时长格式、字节大小格式。
- `core/model` — `ModelsTest`（6 个）：`ConversationIds`/单聊群聊 ID 解析、`MessageContent` 文本/图片/视频/语音/文件/位置/引用/合并/自定义/通话记录/通知等 JSON 解码、`CapabilityNotes` 常量存在性等。

说明：仓库未引入 MockK 依赖测试用例（当前测试仅覆盖纯 Kotlin 格式化与模型解码）；SDK Adapter 依赖真实 AAR 的 native 库（`libaim_jni.so`/`libaim_sdk.so`），在无 Android 运行时/无服务端的 JVM 单测中不可加载，故 SDK Adapter 的真实行为验证归入“真机/模拟器联调”，当前为 NOT RUN。

### 2.2 Compose UI 测试（已编译，未执行）

`app/src/androidTest/java/com/aim/android/UiComponentsTest.kt` 使用 `createComposeRule()` 覆盖 AIM Design System 基础组件（按钮、输入框、头像、Badge、空状态、错误状态、消息气泡等）的渲染与基本交互断言。已通过 `:app:compileDebugAndroidTestKotlin` 编译；因本机未启动模拟器（AVD `Pixel 6 API 29` 存在但未验证）且内存/磁盘紧张，未执行 `connectedDebugAndroidTest` → **NOT RUN**。

### 2.3 真机 / 模拟器联调（NOT RUN）

以下项目均未在真实设备、真实 AIM Server、真实 LiveKit 服务上执行，统一标记 **NOT RUN**（不得视为 PASS）：

- 登录 / 注册 / Token 校验 / 退出 / 多账号切换（Token Broker `3001` 当前未监听）。
- 单聊文本实时收发、历史分页、离线消息、断网重连、多设备同步。
- 会话列表同步、置顶/免打扰/草稿/已读/清空。
- 好友列表、申请、备注/分组/标签/特别关注、黑名单、删除好友。
- 群列表/详情/成员/创建/邀请/踢人/退群/解散/角色设置/**群主转让**（HTTP API 结构基于 Web Demo 与 protobuf 推断，未做 Android 真机请求验证）。
- 单聊与群通话信令、LiveKit 媒体连接、来电通知/前台服务、麦克风/摄像头/扬声器/蓝牙路由。
- 消息通知、来电通知、通知点击跳转、权限拒绝/重新授予、锁屏/后台/进程回收。
- 图片/视频/语音/文件/位置/引用/合并转发等类型的收发（发送端被 SDK 阻断，见 `SDK_CAPABILITY_AUDIT.md`；接收端渲染未用真实消息验证）。

## 3. 构建问题与处理记录

1. **AAR `minCompileSdk=36`**：初次构建报 AAR metadata 要求 compileSdk ≥ 36；通过 `sdkmanager` 安装 `platforms;android-36`、`build-tools;36.0.0`，15 个模块 `compileSdk` 统一改为 36，`gradle.properties` 增加 `android.suppressUnsupportedCompileSdk=36`。
2. **宿主机磁盘不足**（C 盘与 D 盘先后接近 0 GB）：清理 Gradle 临时目录/旧缓存、`D:\temp\im\.gocache-p7d`（Go 构建缓存，约 3.8 GB）、临时下载的 Gradle 发行包与审计解包目录（均为本次任务产生或缓存），D 盘恢复可用空间后继续构建。
3. **宿主机物理内存不足**：Gradle/Kotlin 守护进程在 R8 阶段 OOM（`hs_err` 报 Native malloc failed）。将 `gradle.properties` 调整为 `-Xmx2560m -XX:MaxMetaspaceSize=640m`、`org.gradle.parallel=false`、`org.gradle.workers.max=1`、`kotlin.daemon.jvmargs=-Xmx1024m`、关闭 build cache，并结束残留 Java 进程后，Debug 与 Release 构建均成功。
4. **Release 下 library 模块直接依赖本地 AAR 失败**（`bundleReleaseLocalLintAar`）: 将 AAR 原样解包为 `core/aim-sdk/libs/aim-sdk-classes.jar` 与 `core/aim-sdk/src/main/jniLibs/<abi>/*.so`，模块改为 `api(files("libs/aim-sdk-classes.jar"))`；原始 AAR 保留在 `core/aim-sdk/libs/aim-sdk-release.aar` 作为溯源。仓库根目录用户提供的 `aim-sdk-android-aar.zip` 未被修改或删除。
5. **Kotlin/Compose 编译错误**：依次修复组件参数、`opt-in`、`BadgedBox`/图标 import、ViewModel 类型推断、`suspend` 调用与可空类型等编译问题，最终 `compileDebugKotlin`/`compileReleaseKotlin` 均通过。

## 4. 未执行的测试项（汇总）

| 项目 | 状态 | 原因 |
|---|---|---|
| Android Lint | PASS | `:app:lintDebug` 最终 0 errors, 1 warning（OldTargetApi） |
| Compose UI 测试运行 | NOT RUN | 无运行中模拟器/真机，未执行 `connectedDebugAndroidTest` |
| IM 真实联调 | NOT RUN | 无真机/模拟器运行环境；Token Broker 未启动；未完成服务端端到端验证 |
| RTC 真实联调 | NOT RUN | 同上，且 AAR 未暴露视频渲染 API |
| 系统级测试（后台/锁屏/权限/重建/低内存/旋转） | NOT RUN | 无设备运行环境 |
| FCM 推送 | BLOCKED | 无 `google-services.json`、服务端未配置 FCM |
| 群聊/媒体/引用/转发发送、Reaction/编辑、输入状态、标记未读、单条已读回执、删除会话、全文搜索 | BLOCKED | AAR/Server 接口缺口，详见 `SDK_CAPABILITY_AUDIT.md` |