# 1. 架构报告

## 1.1 分层

新增 `:feature:qr` 模块，与 `feature:contacts`、`feature:profile` 等并列，不新增底部 Tab：

```
feature/qr
├── data
│   ├── QRModels.kt          # 展示模型、邀请类型/状态、有效期/次数选项、错误模型
│   ├── QRRepository.kt      # 唯一业务入口：只调用 AIM SDK Core
│   └── QRInviteCache.kt     # 按当前用户隔离的邀请明文 Token 本地展示缓存
├── domain
│   └── QRUseCase.kt         # ViewModel 与 Repository 之间的用例层
├── util
│   ├── InviteQrParser.kt    # 与 SDK Core 对齐的严格邀请链接/Token 校验
│   ├── QRCodeGenerator.kt   # ZXing 本地二维码生成（H 级容错、白底黑码、4 模块留白）
│   └── QRShareUtils.kt      # MediaStore 保存、FileProvider 分享、链接分享
└── ui
    ├── QRViewModel.kt       # MyQRCodeViewModel / GroupQRCodeViewModel / InvitePreviewViewModel
    ├── QRComponents.kt      # 二维码卡片、保存/分享底部菜单、消息条
    ├── MyQRCodeScreen.kt    # 我的二维码
    ├── GroupQRCodeScreen.kt # 群二维码与配置/确认 BottomSheet/Dialog
    └── QRInvitePreviewScreen.kt # 好友/群邀请资料预览与确认接受
```

调用链：

```
Compose Screen
  -> Hilt ViewModel
    -> QRUseCase
      -> QRRepository
        -> AimSdkManager.ensureClient().im.*
          -> AIM SDK Core (native / Server API Gateway)
```

UI 不直接访问网络；ViewModel 不直接访问 `ImApi`；Repository 不包含邀请规则判断，只做 SDK 调用、错误码翻译与展示缓存。

## 1.2 SDK Core 接入

- 用 2026-12-22 最新的 `aim-sdk-release.aar` 替换 `core/aim-sdk/libs/` 中的旧包，并同步：
  - `core/aim-sdk/libs/aim-sdk-classes.jar`
  - `core/aim-sdk/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}/libaim_sdk.so`
  - `core/aim-sdk/src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}/libaim_jni.so`
- 最新 AAR 包含 `ImApi` 的 8 个邀请接口与 `AIMInvite*` 模型，满足“SDK Core 为唯一业务入口”的前提。
- 不修改 `core/aim-sdk/src/main/java/com/aim/core/sdk/**` 的 SDK 管理逻辑（由既有 `AimSdkManager` 统一管理登录态与错误映射）。

## 1.3 导航与入口

- 我的页面：
  - 主「我的」页个人资料卡内新增「我的二维码」入口。
  - 个人资料页补充「我的二维码」按钮（复用已有 `onOpenMyQr` 参数）。
- 群资料页：「群聊资料」卡片顶部新增「群二维码」入口（复用已有 `onOpenGroupQr` 参数）。
- 添加朋友页：新增「扫一扫」卡片入口。
- 扫码页：复用项目已有的 Camera + ZXing 扫码组件（未重复引入相机框架），保留从本地图库选图识别能力；新增邀请链接分流，不再把邀请码当旧 `aim-qr://` 协议拒绝。
- App Links：`MainActivity` 处理 `https://im.alsoapp.com/invite/{token}/`（兼容 SDK 白名单官方域名），登录后自动跳转统一邀请预览页。

## 1.4 数据流

- 个人二维码：进入页面读取本地缓存并展示 → 调用 `CreateFriendInvite`（服务端复用现有有效邀请）→ 刷新缓存；刷新需二次确认后调用 `RefreshFriendInvite`，失败保留旧码。
- 群二维码：进入页面读取本用户对该群的缓存并展示 → 调 `GetInviteList` 同步服务端状态/次数；无缓存时按默认配置（7 天 / 100 次 / 不审核）调用 `CreateGroupInvite` 并清理旧有效邀请；重新生成或撤销前二次确认，成功后旧码立即失效。
- 扫码/App Link：本地严格解析 → SDK `ResolveInvite` → 通过 SDK 查询当前关系（好友列表/好友申请/群列表）→ 展示预览 → 用户点击确认 → 调用 `AcceptFriendInvite` / `AcceptGroupInvite` → 直接入群后跳转群聊。