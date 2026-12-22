# AIM Android 原生客户端

基于 AIM Android AAR 与 AIM Server 构建的**原生 Android IM 客户端**：Kotlin + Jetpack Compose + Material 3 + Hilt 多模块工程，不使用 WebView / H5 / React Native / Flutter 套壳。

- 包名：`com.alsoapp.aim`
- 版本：`27.0.0-beta (versionCode 1)`
- 构建：Gradle 8.9 + AGP 8.7.3 + Kotlin 2.2.10 + KSP 2.2.10-2.0.2 + Hilt 2.56.2
- SDK：`core/aim-sdk` 集成 SDK Core 发布的 `aim-sdk-release.aar`（内置 LiveKit Android 2.4.0），升级时只需替换该文件，构建时自动解包

> 当前交付状态：**`AIM_ANDROID_NATIVE_CLIENT_PARTIAL_WAITING_FOR_ACCEPTANCE`**。  
> 原因是 AIM Android AAR 本身存在若干接口缺口（群聊发送、媒体/引用/转发发送、Reaction/编辑、输入状态、标记未读、单条已读回执、删除会话、视频画面渲染、FCM 等）。客户端对这些能力**不伪造、不用 Mock 冒充**，界面明确展示阻断原因；其余 SDK 已真实提供的能力已全部完成原生实现。详细 PASS / BLOCKED / NOT RUN 清单见 [`docs/ACCEPTANCE_REPORT.md`](docs/ACCEPTANCE_REPORT.md)。

## 模块结构

| 模块 | 职责 |
|---|---|
| `app` | `AimApplication`(@HiltAndroidApp)、`MainActivity`、`AppViewModel`、NavHost、底部导航、来电覆盖层、通知/相机/麦克风权限请求 |
| `core:common` | `AimError` 错误类型、`AimFormat` 时间/时长/大小格式化 |
| `core:model` | 领域模型、`ConversationIds`、`MessageContent` 多类型消息解码（文本/图片/视频/语音/文件/位置/引用/合并/名片/自定义/通话记录/通知）、`CapabilityNotes` |
| `core:design` | Material 3 主题（品牌色 `#027AFF`、浅/深色方案、可选 dynamic color 保留品牌主色）、排版、间距、圆角与通用组件 |
| `core:storage` | `SessionVault`（EncryptedSharedPreferences + AES-256-GCM MasterKey 多账号保存）、`SettingsStore`（DataStore：服务地址/主题/通知/免打扰/草稿/会话偏好/通话历史） |
| `core:aim-sdk` | `AimSdkManager`（AIMClient + AIMMediaEngine 生命周期/事件流/连接状态/同步 invoke）、`AimHttpApi`（OkHttp：Broker/用户/好友/群组/会话/RustFS 上传）、`AuthRepository`、`ConversationRepository`、`MessageRepository`、`ContactRepository`、`GroupRepository`、`MediaRepository` |
| `core:rtc` | `CallRepository`（单聊与群通话状态机、来电、成员、媒体控制、历史落盘）、`CallForegroundService` |
| `core:notification` | `NotificationHelper`（消息/来电通知渠道）、`NotificationCoordinator`（前台 SDK 事件触发的本地通知；非 FCM） |
| `feature:auth` | Token 手动登录 / Token Broker(userID+nickname) 登录与注册、服务地址配置、已保存账号切换、认证缺口提示 |
| `feature:conversations` | 会话列表、未读/置顶/免打扰、搜索、长按菜单（置顶/免打扰/标记已读/清空历史/删除缺口）、新聊天 |
| `feature:chat` | 消息列表、未读分界、加载更早、时间分隔、多类型消息渲染、图片全屏预览、视频播放（Media3）、语音播放进度、文件下载、位置 Intent、长按复制/多选/详情/转发/引用/Reaction 缺口提示、草稿、附件选择与 RustFS 真实上传（发送受阻提示） |
| `feature:contacts` | 通讯录（好友/群组/好友申请/黑名单）、好友搜索与字母索引、添加好友、处理申请、创建群聊、联系人详情（备注/特别关注/分组标签/黑名单/删除好友/消息/语音/视频）、群资料页（编辑群资料、邀请、成员角色、踢人、退群、解散、**群主转让完整界面与二次确认**） |
| `feature:calls` | 通话历史、通话中界面（单聊/群通话、计时、参与者网格、静音/扬声器/摄像头/切换镜头/邀请/移出/挂断）、全屏来电覆盖层 |
| `feature:search` | 搜索好友/群组/会话标题与最新预览（消息全文搜索因 SDK 回调缺口被阻断并如实展示） |
| `feature:profile` | 个人资料编辑、主题、通知/免打扰、服务地址、多账号切换、Token 更新、退出登录、应用与 SDK 版本、能力矩阵 |

## 快速开始

```powershell
# Android Studio 自带 JBR 作为 JAVA_HOME
$env:JAVA_HOME='D:\Program Files\Android\Android Studio\jbr'
Set-Location D:\temp\im\chat

# Debug APK
.\gradlew.bat :app:assembleDebug
# 输出: app\build\outputs\apk\debug\app-debug.apk

# Release APK（当前无签名配置，输出 app-release-unsigned.apk；R8 混淆压缩开启）
.\gradlew.bat :app:assembleRelease

# 单元测试
.\gradlew.bat :core:common:testDebugUnitTest :core:model:testDebugUnitTest
```

- 默认服务地址（模拟器访问宿主机）：API `http://10.0.2.2:10002`，WebSocket Gateway `ws://10.0.2.2:10001`，Token Broker `http://10.0.2.2:3001`。可在登录页/「我的 → 服务地址」修改；真机请改为电脑局域网 IP。
- 需安装 Android SDK Platform 36（`platforms;android-36`）。AAR 的 `aar-metadata.properties` 声明 `minCompileSdk=36`，工程 `compileSdk=36`、`targetSdk=34`、`minSdk=24`。AGP 8.7.3 对 compileSdk 36 仅作警告，已在 `gradle.properties` 设置 `android.suppressUnsupportedCompileSdk=36`。

## AAR 集成说明

AGP 8 禁止 library 模块直接依赖本地 `.aar`（会导致 `bundleReleaseLocalLintAar` 失败）。因此模块在 Gradle 构建时自动解包，**后续升级只需替换一个文件**：

1. 只需将 SDK Core 构建产物放到 `core/aim-sdk/libs/aim-sdk-release.aar`；
2. Gradle 任务 `extractAimSdkAar` 会在编译和 JNI 合并前自动把 AAR 解包到 `core/aim-sdk/build/generated/aim-sdk-aar/`（`classes.jar` 参与编译，`jni/<abi>/*.so` 参与打包，含 AAR 自带的 `libc++_shared.so`）；
3. 不再手工维护 `core/aim-sdk/libs/aim-sdk-classes.jar`，也不再在 `core/aim-sdk/src/main/jniLibs/` 下保存 SDK 的 `.so` 文件；`src/main/jniLibs` 仅在 AAR 缺库时作为兜底来源；
4. 替换 AAR 后直接执行 `.\gradlew.bat :app:assembleDebug` 或 `:app:assembleRelease` 即可，Gradle 会检测到输入 AAR 变化并重新解包；
5. AAR 的 consumer Proguard 规则已写入 `app/proguard-rules.pro`（保留 `AimNative` / `AimResultCallback` / `AimEventCallback` / `AimEngineCallback`）；
6. LiveKit 依赖 `io.livekit:livekit-android:2.4.0` 在 `core/aim-sdk` 中显式声明并 `api` 透传。

## 文档

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — 分层架构、数据流、模块依赖、状态管理
- [`docs/DESIGN_SYSTEM.md`](docs/DESIGN_SYSTEM.md) — 设计系统、配色、排版、组件清单与页面说明
- [`docs/SDK_CAPABILITY_AUDIT.md`](docs/SDK_CAPABILITY_AUDIT.md) — AAR/Server/Web 审计结论与需求能力逐项映射
- [`docs/TESTING.md`](docs/TESTING.md) — 测试与构建验证记录
- [`docs/ACCEPTANCE_REPORT.md`](docs/ACCEPTANCE_REPORT.md) — 最终验收报告（PASS / FAIL / BLOCKED / NOT RUN）
- [`docs/PRIVACY_SECURITY.md`](docs/PRIVACY_SECURITY.md) — 存储与权限说明