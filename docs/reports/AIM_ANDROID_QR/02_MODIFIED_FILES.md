# 2. 修改文件清单

## 2.1 新增模块与文件

### 构建配置
- `feature/qr/build.gradle.kts`

### data
- `feature/qr/src/main/java/com/aim/feature/qr/data/QRModels.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/data/QRRepository.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/data/QRInviteCache.kt`

### domain
- `feature/qr/src/main/java/com/aim/feature/qr/domain/QRUseCase.kt`

### util
- `feature/qr/src/main/java/com/aim/feature/qr/util/InviteQrParser.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/util/QRCodeGenerator.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/util/QRShareUtils.kt`

### ui
- `feature/qr/src/main/java/com/aim/feature/qr/ui/QRViewModel.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/ui/QRComponents.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/ui/MyQRCodeScreen.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/ui/GroupQRCodeScreen.kt`
- `feature/qr/src/main/java/com/aim/feature/qr/ui/QRInvitePreviewScreen.kt`

### 单元测试
- `feature/qr/src/test/java/com/aim/feature/qr/util/InviteQrParserTest.kt`
- `feature/qr/src/test/java/com/aim/feature/qr/util/QRCodeGeneratorTest.kt`

### 报告
- `docs/reports/AIM_ANDROID_QR/*.md`（9 份报告 + 索引 + assetlinks 模板）

## 2.2 修改的既有文件

### 工程与 App 配置
- `settings.gradle.kts`：新增 `include(":feature:qr")`
- `app/build.gradle.kts`：新增 `implementation(project(":feature:qr"))`
- `app/src/main/AndroidManifest.xml`：
  - 新增 Android 9 及以下保存二维码用的 `WRITE_EXTERNAL_STORAGE`（`maxSdkVersion="28"`）
  - 新增 HTTPS App Links `intent-filter`（`autoVerify=true`，`pathPrefix="/invite/"`，官方域名白名单）
- `app/src/main/res/xml/file_paths.xml`：新增 `cache-path name="qr" path="qr/"`

### App 集成
- `app/src/main/java/com/alsoapp/im/MainActivity.kt`
  - `NotificationLaunch` 增加 `inviteUrl`
  - 解析外链 Intent 并跳转 `invite?url=...`
  - 扫码页传入 `onOpenInvite`
  - `profile/qr`、`group/{groupID}/qr` 切换为新 QR 页面
  - 新增 `invite?url={url}` 路由，直接入群后跳转群聊 `chat/sg_<groupID>`
- `app/src/main/java/com/alsoapp/im/ScanScreen.kt`
  - 移除旧 `QrProtocol` 分流；保留登录二维码识别
  - 新增 `InviteQrParser` 严格校验与 `onOpenInvite` 跳转
  - 无法识别的二维码继续展示提示对话框，不自动执行任何业务
- `app/src/main/java/com/alsoapp/im/QrScreens.kt`：删除旧占位页面（已由 `feature:qr` 实现替代）

### SDK Core 产物接入
- `core/aim-sdk/libs/aim-sdk-release.aar`（替换为最新含 QR 能力 AAR）
- `core/aim-sdk/libs/aim-sdk-classes.jar`（同步最新 classes）
- `core/aim-sdk/src/main/jniLibs/arm64-v8a/libaim_sdk.so`、`libaim_jni.so`
- `core/aim-sdk/src/main/jniLibs/armeabi-v7a/libaim_sdk.so`、`libaim_jni.so`
- `core/aim-sdk/src/main/jniLibs/x86_64/libaim_sdk.so`、`libaim_jni.so`

### 入口页面
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileScreen.kt`：个人资料卡内新增「我的二维码」入口
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileInfoScreen.kt`：补充「我的二维码」按钮
- `feature/contacts/src/main/java/com/aim/feature/contacts/AddFriendScreen.kt`：新增「扫一扫」入口
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailScreen.kt`：「群聊资料」中新增「群二维码」入口

## 2.3 保持不变的既有改动

仓库开始时已有以下未提交改动，本任务未回滚或覆盖：
- `feature/chat/src/main/java/com/aim/feature/chat/CaptureScreen.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ChatScreen.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ChatViewModel.kt`

## 2.4 明确未修改范围

- 未修改 `D:\temp\im\workspace\aim-core-sdk/**` 源码
- 未修改 `D:\temp\im\workspace\aim-server/**` 业务代码
- 未新增底部 Tab
- 未修改 Android/iOS QR UI 之外的无关联业务模块
- 未改为直接调用 Server `/qr/*` HTTP API