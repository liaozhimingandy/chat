# AIM Android SDK 依赖边界审计与整改报告

- 工程：`D:\temp\im\chat`
- SDK Core 仓库：`D:\temp\im\workspace\aim-core-sdk`（本次仅作为 `26.12.1-beta` 候选产物源码使用，未作为 Android 编译依赖引入）
- 目标版本：`26.12.1-beta`（旧版 `26.12.0-beta` 未修改）
- 审计日期：2026-12-17
- 最终边界结论：**`AIM_ANDROID_SDK_BOUNDARY_CLEAN`**
- 设备运行时验证状态：**`DEVICE_RUNTIME_UNVERIFIED`**（无在线 Android 设备，且 Debug 默认本地服务器 `192.168.0.105:10002` 当前不可达；详见“验证结果”）

> 说明：`AIM_ANDROID_SDK_BOUNDARY_CLEAN` 表示 Android 工程已不存在重复实现 SDK Core IM 业务逻辑、直接 HTTP/WS 绕过 SDK、反射访问 SDK 内部对象或 Fake/Mock SDK 能力。由于当前执行环境没有 Android 设备/模拟器且本地 AIM Server 不可达，真机初始化、真实登录、收发消息、事件监听、账号切换、登出重登等端到端运行时验证未执行，不能在本报告中记为通过。

---

## 1. 核心结论

1. 审计发现 Android 原 `core/aim-sdk/.../AimHttpApi.kt` 使用 OkHttp 直接调用 AIM Server 的 26 个 IM 业务端点（用户资料、好友、群组、会话操作、文件上传等），属于明确的 SDK Core 业务重复实现与绕过 SDK 行为。
2. 原 AAR `26.12.1-beta` 缺少上述业务对应的公开 typed API，是 Android 端绕过 SDK 的直接原因。
3. 本次在**已授权的 SDK Core `26.12.1-beta` 候选构建**中补齐了 25 个统一协议方法与对应 Android typed API/模型，并重构 Android 全部调用方只依赖 `AIMClient` 公开接口。
4. 已删除 `AimHttpApi.kt` 的全部 IM 业务 HTTP 端点、token 状态管理与上传实现；仅保留独立外部 Token Broker 客户端 `AimTokenBrokerApi.kt`（只负责 `/api/login`、`/api/register` 换取 AIM Token，不处理任何 IM 协议）。
5. 已移除 `AimSdkManager` 中直接调用 `AimNative.nativeCall` 的 `rawCallString/rawCallJson/invokeSync*` 入口；已移除消息客户端 UUID 生成、Android 端消息重复去重、本地草稿/置顶/免打扰/未读覆盖状态等重复逻辑。
6. 验证结果：Go 测试与构建通过；Android `core:aim-sdk` 单元测试 8/8 通过；Debug APK、Release APK、Release AAB 均构建成功；Debug/Release 重复类检查通过。真机端到端验证未执行。

---

## 2. `core/aim-sdk` 完整目录清单与职责归属

以下为 `D:\temp\im\chat\core\aim-sdk` 中全部非 `build/` 文件（截至本次整改完成后）：

| 文件 | 字节 | 职责 | 归属 | 处理结论 |
|---|---:|---|---|---|
| `build.gradle.kts` | 1566 | Android SDK 模块 Gradle 配置 | 平台构建 | 保留；依赖 `libs/aim-sdk-classes.jar`、LiveKit、OkHttp（仅外部 Broker）、AndroidX/Hilt/核心模块 |
| `libs/aim-sdk-release.aar` | 24331106→24427661 | SDK Core 官方 Android AAR 溯源文件（`26.12.1-beta` 重建） | SDK Core 构建产物 | 保留；作为 classes.jar/jniLibs 溯源 |
| `libs/aim-sdk-classes.jar` | 210889 | 从 AAR 提取的 `classes.jar`（Android 编译依赖） | SDK Core 构建产物 | 保留；仅通过公开类/API 使用 |
| `src/main/java/.../AimSdkManager.kt` | 15619 | Android SDK 唯一平台入口：`AIMClient.create/login/logout/setToken/events`、`AIMMediaEngine`、`AIMLifecycle`、生命周期/账号状态/错误映射 | 平台适配 | 保留；已删除 raw native 调用，不复制业务 |
| `src/main/java/.../AimTls.kt` | 2137 | Android HTTPS 证书信任配置（系统 CA + 内置 root CA） | 平台适配 | 保留 |
| `src/main/java/.../AimTokenBrokerApi.kt` | 4190 | 外部 Token Broker 客户端，仅 `/api/login`、`/api/register` | 平台外部认证接入 | 新增；替代原 `AimHttpApi.kt`；不调用 IM 业务端点 |
| `src/main/java/.../AuthRepository.kt` | 10687 | 登录态/账号列表/Token 更新/资料更新/登出；登录调用 `sdk.login`，资料经 SDK `user.usersInfo/updateSelfInfo` | 平台会话适配 + UI 状态 | 保留；删除 HTTP 校验/直调资料更新 |
| `src/main/java/.../ContactRepository.kt` | 5467 | 通讯录状态展示；好友/申请/黑名单全部经 AAR `ImApi` | 平台状态适配 | 保留；删除全部好友 HTTP 实现 |
| `src/main/java/.../ConversationRepository.kt` | 8156 | 会话列表展示状态；会话列表、草稿、置顶、免打扰、已读、清空均经 AAR `ImApi` | 平台状态适配 | 保留；删除 HTTP 会话操作和 `SettingsStore` 重复 IM 状态 |
| `src/main/java/.../GroupRepository.kt` | 6641 | 群列表/群详情/成员/群操作展示状态；全部经 AAR `ImApi` | 平台状态适配 | 保留；删除全部群业务 HTTP 实现 |
| `src/main/java/.../MediaRepository.kt` | 3627 | Android Uri/ContentResolver/缓存文件适配；上传调用 AAR `im.uploadFile`；接收文件用系统 `DownloadManager` | 平台系统能力 | 保留；删除本地上传 multipart/对象存储 HTTP |
| `src/main/java/.../MessageRepository.kt` | 12654 | 会话历史/发送草稿组装/发送状态展示；历史与发送经 AAR `ImApi.historyRaw/sendMessage`，版本取 `AIMProtocol.SDK_VERSION` | 平台适配 + UI 状态 | 保留；删除 raw native 调用、客户端 UUID 生成、强迫成功状态 |
| `src/main/java/.../event/AimSdkEvent.kt` | 4063 | Android 事件类型封装（类型映射/Flow 承载） | 平台事件适配 | 保留；不含业务事件生成 |
| `src/main/java/.../event/AimSdkListeners.kt` | 6117 | Android 监听器接口 | 平台事件适配 | 保留 |
| `src/main/java/.../event/AimSdkCallbackModels.kt` | 2761 | 回调/业务数据模型 | 平台类型转换 | 保留 |
| `src/main/java/.../event/AimSdkError.kt` | 1915 | SDK 错误到 Android 错误对象映射 | 平台错误适配 | 保留 |
| `src/main/java/.../event/AimSdkEventAdapter.kt` | 49470 | 唯一读取 `AIMClient.events()`，原始 `AIMEvent`→Kotlin 事件；主线程分发、Listener/Flow 注册、generation 账号隔离；内含 `AimEventParser`（解析/格式化） | 平台事件适配 | 保留；已移除 `seenMessages` 业务去重；保留进度同值合并与重连回调合并 |
| `src/test/.../AimEventParserTest.kt` | 3618 | 事件解析单元测试（5 用例） | 测试 | 保留 |
| `src/test/.../AimEventProtocolAuditTest.kt` | 2495 | 事件协议审计单元测试（3 用例） | 测试 | 保留 |
| `src/main/jniLibs/{arm64-v8a,armeabi-v7a,x86_64}/libaim_sdk.so` | 22670120 / 21967220 / 24130776 | SDK Core Go Native 库（`26.12.1-beta` 候选重新构建） | SDK Core 构建产物 | 替换为最新版 |
| `src/main/jniLibs/{abi}/libaim_jni.so` | 12928 / 10952 / 12072 | Unified Binding JNI 桥 | SDK Core 构建产物 | 保留 |
| `src/main/jniLibs/{abi}/libc++_shared.so` | 1292896 / 872872 / 1252080 | Android C++ 运行时 | 平台运行时 | 保留 |

### 重点类型归属说明

| 重点检查对象 | 存在位置 | 结论 |
|---|---|---|
| `AIMCore`、`AIMEvent`、`AIMProtocol`、`AimNative` | AAR `classes.jar`（`im.aim.sdk`） | 属于 SDK Core 构建产物公开类，Android 源码中不存在副本；Android 不再直接调用 `AimNative` |
| `AimSdkManager` | Android 源码 | 平台入口，保留 |
| `AimSdkEvent` / `AimSdkEventAdapter` / `AimSdkListeners` / `AimSdkCallbackModels` / `AimSdkError` | Android 源码 `event/` | 事件类型转换、Flow 与监听器适配，保留 |
| `AimEventParser` | `AimSdkEventAdapter.kt` 内 `object AimEventParser` | 仅解析 SDK Core 事件 JSON，保留 |
| 各类 Repository | Android 源码 | 只维护 UI/状态并从 AAR API 拉取数据，保留 |
| `AimHttpApi` | 已删除 | 原包含 IM 业务 HTTP 直调，全部移除 |
| Native/JNI 封装 | AAR `classes.jar` + `jniLibs` | 通过 `AIMClient` 公开 API 间接调用，无反射/直调内部结构 |

---

## 3. SDK Core 与 Android 职责边界

| 层级 | 职责 | 本次边界状态 |
|---|---|---|
| Go SDK Core | 登录鉴权、Token 校验、WebSocket 连接/重连、消息收发/去重/状态/序号、会话、好友、群组、黑名单、上传、RTC 信令、业务事件产生、多设备同步 | 唯一业务核心 |
| Unified Binding | 统一 JSON 协议方法（`bindings/unified`）与事件透传 | 本次新增 25 个 IM 业务方法 |
| JNI / Native | `libaim_sdk.so` + `libaim_jni.so` 承载 Native 与 Kotlin 传输 | Android 不直接访问内部结构 |
| Kotlin SDK AAR | `AIMClient` typed API、模型、事件流 | 公开 API 已补全本次所需能力 |
| Android `core:aim-sdk` | 生命周期、平台网络 TLS、Token Broker、类型/Flow 适配、错误映射、系统能力、展示状态 | 仅平台适配与 UI 状态 |
| Android 业务 UI | ViewModel/Compose 页面状态与交互 | 数据来自 SDK Core，不维护独立 IM 数据源 |

---

## 4. 原重复实现清单与整改

### 4.1 原 `AimHttpApi.kt` 违规端点（已全部删除）

原文件通过 OkHttp 直接调用 AIM Server：

- 用户：`/user/get_users_info`、`/user/update_user_info`
- 好友：`/friend/get_friend_list`、`/friend/get_friend_apply_list`、`/friend/add_friend`、`/friend/add_friend_response`、`/friend/delete_friend`、`/friend/update_friends`、`/friend/get_black_list`、`/friend/add_black`、`/friend/remove_black`
- 群组：`/group/get_joined_group_list`、`/group/get_groups_info`、`/group/create_group`、`/group/get_group_member_list`、`/group/invite_user_to_group`、`/group/kick_group`、`/group/quit_group`、`/group/dismiss_group`、`/group/set_group_info`、`/group/set_group_member_info`、`/group/transfer_group`
- 会话：`/msg/mark_conversation_as_read`、`/msg/clear_conversation_msg`、`/conversation/set_conversations`
- 上传：`/object/initiate_form_data`、`/object/complete_form_data` + 本地 multipart 上传
- 同时自行维护 Token、operationID、错误映射、文件 meta/上传流程

保留的外部认证端点：Token Broker `/api/login`、`/api/register`（独立服务，不是 AIM IM 协议；由 `AimTokenBrokerApi.kt` 单独承载，不保存 IM 业务状态）。

### 4.2 逐项业务重复排查表

| 能力 | Go SDK Core 已实现 | AAR 已公开（本次后） | Android 是否独立实现 | Android 实现必要性 | 冲突风险 | 处理 |
|---|---|---|---|---|---|---|
| 登录鉴权 | 是 | `AIMClient.login/logout` | 否（`AuthRepository` 调用 `sdk.login`） | 仅账号 UI/会话适配 | 无 | 保留适配；Token Broker 作为外部 Token 换取入口 |
| Token 管理与刷新 | 是（`setToken`；刷新依赖服务端无接口） | `AIMClient.setToken` | 否（仅保存 `AppSession` 供 UI 自动登录） | 登录态展示必要 | 低；无服务端刷新 API 时 fail-closed | 删除 HTTP 校验；`updateToken` 经 `setToken` 后由 SDK 查资料校验 |
| WebSocket 连接/自动重连 | 是 | `events`/连接事件 | 否 | 无 | 无 | 删除可能重复的连接逻辑（原代码无独立实现） |
| 消息发送/接收 | 是 | `ImApi.sendMessage/sendText` | 否（仅组装草稿 + UI 乐观展示） | 页面交互必要 | 原客户端 UUID 与 SDK 不一致 | 删除客户端 UUID；消息 ID/状态/去重由 SDK 产生 |
| 消息状态/序号/去重/撤回/删除 | 是 | 事件 + `ImApi` | 否；原 `AimSdkEventAdapter.seenMessages` 重复去重已删 | UI 合并显示仅按 ID 合并列表 | 已消除 | 删除 Android 端业务去重 |
| 离线消息同步 | 是 | 事件流 | 否（仅刷新展示） | 无 | 无 | 保留事件消费 |
| 会话创建/更新/未读数 | 是 | `ImApi.conversations/setConversation/setConversationDraft/markConversationRead/clearConversation` | 否（原 `SettingsStore` 草稿/置顶/免打扰/`readOverride` 已删） | 无 | 已消除本地状态覆盖 SDK 状态 | 全部改为 SDK 查询/变更 |
| 好友申请/关系/黑名单 | 是 | `ImApi.friends/friendApplications/addFriend/respondFriendApplication/deleteFriend/updateFriend/blacklist/addBlack/removeBlack` | 否 | 无 | 已消除 HTTP 直调 | 全部改为 AAR API |
| 群组/群成员管理 | 是 | `ImApi.groups/groupsInfo/groupMembers/createGroup/updateGroup/inviteGroupMembers/kickGroupMember/quitGroup/dismissGroup/setGroupMemberRole/transferGroupOwner` | 否 | 无 | 已消除 HTTP 直调 | 全部改为 AAR API |
| 用户资料查询/更新 | 是 | `UserApi.usersInfo/updateSelfInfo` | 否 | 无 | 已消除 HTTP 直调 | 全部改为 AAR API |
| 文件上传 | 是 | `ImApi.uploadFile` | 否（仅 Android Uri→缓存文件适配） | 文件选择/复制必要 | 已消除 RustFS HTTP 直调 | `MediaRepository` 调用 SDK 上传 |
| RTC 业务信令 | 是 | `RtcApi`/`GroupApi`/事件 | 否 | 无 | 无 | 保留 AAR 调用与 UI |
| LiveKit 媒体操作 | 不属 AIM Core | `AIMMediaEngine` + LiveKit Android SDK | Android 渲染/轨道适配 | 平台媒体必需 | 无 | 保留平台集成 |
| 事件监听与分发 | 是（事件产生） | `AIMClient.events()` / `AIMEvent` | Android 仅转换/Flow/Listener | 平台适配必需 | 原 `seenMessages` 重复去重 | 保留适配层，移除重复去重 |
| SDK 错误码/异常 | 是 | `AIMException` | Android 仅映射 UI 文案 | 展示必要 | 无 | 保留 `AimSdkError` 映射 |
| 本地持久化/同步 | 是 | SDK 内部 DB | 仅保留非 IM 的本地 UI 设置（卡片置顶、通话记录、主题、服务器配置） | UI 偏好必要 | 无 | IM 草稿/会话偏好已迁回 SDK |

### 4.3 事件监听体系专项审计（`AimSdkEventAdapter` 等）

- **唯一事件源**：`AimSdkEventAdapter.attach()` 是唯一订阅 `AIMClient.events()` 的位置；`AimSdkManager.signals` 只是把同一 `AimSdkEvent` 映射为兼容旧调用方的 `SdkSignal`，不产生第二套事件源。
- **业务事件生成**：Android 不重新判断/生成好友、群组、会话、消息业务事件；仅解析 SDK `AIMEvent` 并转发。
- **重复派发**：无 SDK 与 Repository 双重派发；Repository 只消费事件并刷新 SDK 状态。
- **重复去重**：已移除 `seenMessages`（`serverMsgID`/`clientMsgID` 二次去重）；消息业务去重交还 SDK Core；`lastProgress` 仅对相同上传进度值做 UI 回调合并；`reconnectAnnounced` 仅做 Listener 重连回调去抖（Flow 仍保留事件）。
- **账号切换与生命周期**：`attach/detach/setAccount` 通过 generation 丢弃旧客户端/旧账号迟到事件；登出重置连接状态并清空临时 UI 状态。
- **发送成功推断**：`MessageRepository` 不再强制 `status = SENT`；发送成功结果与 `im.message.send_success` 均来自 SDK；状态字符串 `"sent"/"failed"` 仅做类型转换。
- **账号/Token 状态**：Token 失效/被踢事件由 SDK 产生，Android 仅做本地登出与 UI 提示；不自行推断连接成功。
- **Repository 消费**：会话/联系人/群组仅刷新展示；UI 列表按 `clientMsgID/serverMsgID` 合并仅在页面展示层，不构成业务去重源。

---

## 5. Gradle 与项目依赖审计

### 5.1 审计结果

| 检查项 | 结果 | 证据/说明 |
|---|---|---|
| 使用正式构建 AAR | 通过 | `core/aim-sdk/libs/aim-sdk-release.aar` 为 `26.12.1-beta` 重建 AAR；`aim-sdk-classes.jar` 从该 AAR 的 `classes.jar` 提取 |
| 无 SDK Go 源码依赖/复制目录 | 通过 | `chat` 内除 `jniLibs` 的运行库/头文件外无 `.go`/`go.mod`；`settings.gradle.kts` 无 SDK Core 源码模块 |
| 无指向 SDK Core 的本地 Project dependency | 通过 | 仅 `:core:aim-sdk` 等 Android 模块；`core:aim-sdk` 用 `api(files("libs/aim-sdk-classes.jar"))` |
| 无重复/多版本 AAR 混用 | 通过 | 仅一份 `libs/aim-sdk-release.aar` 与提取 `classes.jar`；依赖树无旧版 `im.aim` 远程坐标 |
| 无源码与二进制混用冲突 | 通过 | 无 Android 复制的 SDK Core 公开类源码；`checkDebugDuplicateClasses`、`checkReleaseDuplicateClasses` 构建任务通过 |
| Debug/Release 使用同一 SDK | 通过 | 根 `build.gradle.kts` `aimVersionName = "26.12.1-beta"`，两 variant 共用 `core:aim-sdk` 模块与同一 classes.jar/jniLibs |
| SDK 版本统一管理 | 通过 | 根 `extra["aimVersionName"]` + `AIMProtocol.SDK_VERSION`；`gradle/libs.versions.toml` 当前工程不存在，依赖版本在根/Gradle 配置中显式声明 |
| 目标版本 AAR | 通过 | 已构建并使用 `26.12.1-beta` 候选 AAR；旧 `26.12.0-beta` 未改动 |
| AGP 限制说明 | 说明 | AGP 8 不允许 library 模块直接依赖本地 `.aar`，因此将 AAR 的 `classes.jar` 与 `jni` 原样解包到 `libs/`、`src/main/jniLibs/`；构建产物与 `libs/aim-sdk-release.aar` 保持同步 |

### 5.2 依赖树摘要

- `:core:aim-sdk:releaseRuntimeClasspath`：`io.livekit:livekit-android:2.4.0`、`com.squareup.okhttp3:okhttp:4.12.0`、`project :core:model`、`:core:storage`、`:core:common`，外加 `files(libs/aim-sdk-classes.jar)` 本地文件依赖。
- `:app:releaseRuntimeClasspath`：`project :core:aim-sdk` → `livekit-android:2.4.0`、`okhttp:4.12.0` 及 Android 核心模块；无其他 `aim-sdk`/`im.aim` 坐标版本。
- `okhttp` 用途已收敛为**外部 Token Broker 客户端**（`AimTokenBrokerApi`：仅 `/api/login`、`/api/register`），不用于 IM 业务端点；LiveKit 属于平台媒体 SDK。

### 5.3 Variant 配置

- Debug 默认：`AIM_DEFAULT_API=http://192.168.0.105:10002`、`AIM_DEFAULT_WS=ws://192.168.0.105:10001`、`AIM_DEFAULT_BROKER=http://192.168.0.105:10002`（真实本地服务器登录，无 Preview Mode/默认体验用户/免登录）。
- Release 默认：`https://api-im.alsoapp.com`、`wss://api-ws.alsoapp.com`；Release 复用同一 `core:aim-sdk` 与 `26.12.1-beta` 产物。
- 代码检索未发现 `Preview Mode`/`体验用户`/`免登录`/`FakeRepository`/`Mock` 活跃实现；`PreviewEntry.kt` 仅保留注释说明旧预览入口已移除。

---

## 6. AAR 接口覆盖与 `26.12.1-beta` 补齐情况

### 6.1 本次在 SDK Core `26.12.1-beta` 候选构建中新增的统一协议方法（25 个）

- `user.getUsersInfo`、`user.updateSelfInfo`
- `im.friendApplications`、`im.addFriend`、`im.respondFriendApplication`、`im.deleteFriend`、`im.updateFriend`
- `im.blacklist`、`im.addBlack`、`im.removeBlack`
- `im.groupsInfo`、`im.groupMembers`、`im.createGroup`、`im.updateGroup`、`im.inviteGroupMembers`、`im.kickGroupMember`、`im.quitGroup`、`im.dismissGroup`、`im.setGroupMemberRole`、`im.transferGroupOwner`
- `im.markConversationRead`、`im.setConversation`、`im.setConversationDraft`、`im.clearConversation`
- `im.uploadFile`

同时修正已有统一方法/AAR typed 映射：`im.friends` 返回 `AIMFriend` 列表、`im.groups` 返回 `AIMGroupInfo` 列表；`AIMConversation` 增加 `faceURL/userID/groupID/recvMsgOpt/isPinned/draftText/latestMsg/latestMsgSendTime`。

新增 AAR 公开模型：`AIMUserProfile`、`AIMFriend`、`AIMFriendRequest`、`AIMBlacklistEntry`、`AIMGroupInfo`、`AIMGroupMember`、`AIMUploadResult`。

### 6.2 Android Kotlin → AAR 接口对照

| Android 功能 | AAR 对应接口（`im.aim.sdk`） | 是否重复实现 | 处理结果 |
|---|---|---|---|
| SDK 初始化/生命周期 | `AIMClient.create`、`AIMLifecycle.install`、`AIMMediaEngine` | 否 | `AimSdkManager.ensureClient/login/logout` 保留平台封装 |
| 登录/登出/Token | `AIMClient.login/logout/setToken` | 否 | `AuthRepository` 调用 AAR；Broker 仅换 Token |
| 用户资料 | `UserApi.usersInfo/updateSelfInfo/self` | 否 | 全部调用 AAR |
| 消息收发/历史 | `ImApi.sendMessage/sendText/historyRaw/history` | 否 | `MessageRepository` 调用 AAR；不生成 UUID |
| 会话列表与操作 | `ImApi.conversations/setConversation/setConversationDraft/markConversationRead/clearConversation` | 否 | `ConversationRepository` 调用 AAR |
| 好友/申请/黑名单 | `ImApi.friends/friendApplications/addFriend/respondFriendApplication/deleteFriend/updateFriend/blacklist/addBlack/removeBlack` | 否 | `ContactRepository` 调用 AAR |
| 群组/成员 | `ImApi.groups/groupsInfo/groupMembers/createGroup/updateGroup/inviteGroupMembers/kickGroupMember/quitGroup/dismissGroup/setGroupMemberRole/transferGroupOwner` | 否 | `GroupRepository` 调用 AAR |
| 文件上传 | `ImApi.uploadFile` | 否 | `MediaRepository` 仅做 Uri→缓存文件与调用 AAR |
| 事件监听 | `AIMClient.events(): Flow<AIMEvent>` | 否 | `AimSdkEventAdapter` 仅转换与分发 |
| 错误处理 | `AIMException` | 否 | `AimSdkManager.mapError/mapSdkError` 映射 UI 文案 |
| RTC 信令/媒体 | `RtcApi`、`GroupApi`、`AIMClient.setMediaEngine` | 否（平台媒体集成） | 保留 AAR/LiveKit 平台适配 |

### 6.3 仍然缺失或不在 SDK Core 范围的 API

| 缺失/边界项 | 所属模块 | Android 当前处理 | 影响/建议 |
|---|---|---|---|
| 用户 Token 刷新端点 | AIM Server 无对应公开端点 | `onTokenExpired` fail-closed，要求重新登录 | 需服务端后续提供刷新 API；SDK Core 不伪造刷新 |
| 删除会话接口 | SDK Core/服务端未提供删除会话公开能力 | `ConversationRepository.deleteConversation` 抛 `CAPABILITY_UNAVAILABLE` | 不静默假实现；如产品需要需服务端+Core 新增 |
| 群申请处理/入群申请列表 | 当前 Android 无该 UI/原接口；Core 现有事件但未包装 typed API | 未实现，不伪造 | 若后续加入 UI，需在 Core 新增公开 API |
| Token Broker `/api/login`、`/api/register` | 外部认证服务（非 AIM IM 协议） | `AimTokenBrokerApi` OkHttp 调用 | 属独立认证接入；SDK Core 始终保持唯一 IM 登录鉴权 |
| 群成员全量分页参数上限 | 现有 API 默认一次 500 | `groupMembers` 支持 `filter/offset/count` | 大群可按需分页调用 |

---

## 7. 删除/重构与保留代码清单

### 7.1 删除或重构

| 文件 | 变更 |
|---|---|
| `core/aim-sdk/src/main/java/com/aim/core/sdk/AimHttpApi.kt` | **删除**：全部 IM HTTP 业务端点、Token 状态、RustFS 上传、业务响应解析 |
| `core/aim-sdk/src/main/java/com/aim/core/sdk/AimTokenBrokerApi.kt` | **新增**：仅外部 Token Broker 登录/注册 |
| `core/aim-sdk/.../AimSdkManager.kt` | 删除 `rawCallString/rawCallJson/invokeSyncJson/invokeSyncString` 及 `AimNative` 直调/反射风险入口 |
| `core/aim-sdk/.../AuthRepository.kt` | 删除 `api.getUsersInfo/updateProfile`、HTTP token 校验/配置；改为 `sdk.login` + AAR 用户资料 API |
| `core/aim-sdk/.../ContactRepository.kt` | 删除全部 `api.*` 好友/黑名单调用；改为 AAR `ImApi`；数据刷新不再静默吞错返回空列表 |
| `core/aim-sdk/.../ConversationRepository.kt` | 删除 `api.*` 会话/资料调用、`SettingsStore` 草稿/置顶/免打扰/`readOverride`；改为 AAR 会话字段与 API |
| `core/aim-sdk/.../GroupRepository.kt` | 删除全部 `api.*` 群组调用；改为 AAR `ImApi` |
| `core/aim-sdk/.../MediaRepository.kt` | 删除 OkHttp multipart/对象存储上传；改为 Uri 本地复制 + AAR `uploadFile` |
| `core/aim-sdk/.../MessageRepository.kt` | 删除 `rawCallJson/rawCallString/invokeSyncString`、客户端 UUID 生成、强迫成功状态；改为 AAR `historyRaw/sendMessage` 与 `AIMProtocol.SDK_VERSION` |
| `core/aim-sdk/.../event/AimSdkEventAdapter.kt` | 删除 `seenMessages` 重复去重；事件源保持唯一（`AIMClient.events()`） |
| `core/storage/.../SettingsStore.kt` | 删除 `ConversationPrefs`、草稿存储、会话偏好存储及解析工具 |
| `core/rtc/.../CallRepository.kt` | 昵称/群名查询改为 AAR `user.usersInfo`/`im.groupsInfo` |
| `feature/chat/.../ChatViewModel.kt` | 删除 `AimHttpApi`/`SettingsStore` 依赖；草稿从 SDK 会话读取，群名/昵称走 AAR |
| `feature/contacts/.../ContactDetailViewModel.kt` | 删除 `AimHttpApi`；用户资料走 AAR，缺失时明确报错而非伪造用户 |
| `core/aim-sdk/libs/*`、`src/main/jniLibs/*` | 替换为 `26.12.1-beta` 重建 AAR/classes.jar/三 ABI `libaim_sdk.so` |

### 7.2 保留的 Android 适配代码

- `AimSdkManager`：SDK 唯一入口、生命周期、媒体引擎、连接/账号状态与错误映射。
- `AimTls`：HTTPS 信任配置。
- `AimTokenBrokerApi`：外部 Token Broker 认证接入（非 IM 业务）。
- `AimSdkEventAdapter`、`AimSdkListeners`、`AimSdkEvent`、`AimSdkError`、`AimSdkCallbackModels`：事件类型转换、Flow、主线程监听器分发、错误适配。
- 各 Repository 中的 UI State/展示模型转换与事件消费逻辑。
- `MediaRepository` 的文件选择、Uri 读取、缓存临时文件、系统下载；`CallRepository` 的 LiveKit 平台媒体与通话 UI 状态。
- `SettingsStore` 的非 IM 本地 UI 偏好（主题、通知开关、DND、服务器地址、卡片置顶、通话记录）。
- `ViewModel`/Compose UI 状态与交互。
- `core:aim-sdk` 事件单元测试。

---

## 8. 修改文件清单

### Android 工程 `D:\temp\im\chat`

修改源码：
- `core/aim-sdk/src/main/java/com/aim/core/sdk/AimSdkManager.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/AuthRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/ContactRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/ConversationRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/GroupRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/MediaRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/MessageRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/event/AimSdkEventAdapter.kt`
- `core/storage/src/main/java/com/aim/core/storage/SettingsStore.kt`
- `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ChatViewModel.kt`
- `feature/contacts/src/main/java/com/aim/feature/contacts/ContactDetailViewModel.kt`

新增/删除源码：
- 删除 `core/aim-sdk/src/main/java/com/aim/core/sdk/AimHttpApi.kt`
- 新增 `core/aim-sdk/src/main/java/com/aim/core/sdk/AimTokenBrokerApi.kt`

二进制/依赖产物：
- `core/aim-sdk/libs/aim-sdk-release.aar`
- `core/aim-sdk/libs/aim-sdk-classes.jar`
- `core/aim-sdk/src/main/jniLibs/arm64-v8a/libaim_sdk.so`
- `core/aim-sdk/src/main/jniLibs/armeabi-v7a/libaim_sdk.so`
- `core/aim-sdk/src/main/jniLibs/x86_64/libaim_sdk.so`

本报告：
- `docs/reports/AIM_ANDROID_SDK_BOUNDARY_AUDIT.md`

### SDK Core 仓库 `D:\temp\im\workspace\aim-core-sdk`（仅 `26.12.1-beta` 候选，未修改旧版/未 Push）

- 新增 `client/im_social.go`：用户资料、好友、黑名单、群组、会话操作、上传的 Core 门面方法（全部调用内部 manager）。
- 修改 `bindings/unified/protocol.go`：注册 25 个新统一协议方法。
- 修改 `bindings/unified/core.go`：分发新方法并校验参数。
- 修改 `bindings/unified/protocol_test.go`：锁定新方法注册表。
- 修改 `platforms/android/aim-sdk/src/main/java/im/aim/sdk/AIMClient.kt`：扩展 `UserApi`/`ImApi` typed API。
- 修改 `platforms/android/aim-sdk/src/main/java/im/aim/sdk/AIMModels.kt`：扩展 `AIMConversation`，新增域模型。
- 重建三 ABI `platforms/android/aim-sdk/src/main/jniLibs/*/libaim_sdk.so` 与 AAR。

---

## 9. 验证结果

### 9.1 已执行并通过

| 验证项 | 结果 | 说明 |
|---|---|---|
| Go 单元测试 | 通过 | `go test ./bindings/unified ./client` 全部通过 |
| Go 全量编译 | 通过 | `go build ./...` 通过（云端 Go 1.27.4 + NDK r27b 环境） |
| Android SDK 编译 | 通过 | `:core:aim-sdk:compileDebugKotlin` 通过 |
| Android SDK 单元测试 | 通过 | `:core:aim-sdk:testDebugUnitTest`：`AimEventParserTest` 5/5、`AimEventProtocolAuditTest` 3/3，共 8/8 通过，0 失败/0 跳过 |
| Gradle 依赖树检查 | 通过 | `:core:aim-sdk:dependencies --configuration releaseRuntimeClasspath`、`:app:dependencies --configuration releaseRuntimeClasspath` 已执行，无旧版/重复 AIM SDK |
| AAR 依赖/重复类检查 | 通过 | Debug/Release 构建包含 `checkDebugDuplicateClasses`、`checkReleaseDuplicateClasses` 且通过 |
| Kotlin 编译 | 通过 | 全部模块 Debug/Release Kotlin 编译通过 |
| Debug 构建 | 通过 | `:app:assembleDebug` 成功（9m27s），产物 `app-debug.apk` 123.2 MB |
| Release 构建 | 通过 | `:app:assembleRelease` 成功（21m38s），产物 `app-release-unsigned.apk` 101.5 MB |
| AAB 构建 | 通过 | `:app:bundleRelease` 成功（11m58s），产物 `app-release.aab` 46.5 MB |
| AAR 公开接口复核 | 通过 | `javap` 确认 `AIMClient/UserApi/ImApi` 新方法及模型已编入 `classes.jar` |
| 代码静态边界检查 | 通过 | `chat` 源码无 `AimHttpApi`/`rawCall`/`invokeSync`/`AimNative`/`Retrofit`/`WebSocket`/`HttpURLConnection`/反射访问；仅外部 Broker 使用 OkHttp |

### 9.2 未执行的运行时验证（环境限制）

| 验证项 | 状态 | 原因 |
|---|---|---|
| SDK 初始化测试 | 未执行 | `adb devices` 无在线设备/模拟器 |
| 真实登录测试（Debug 本地服务器） | 未执行 | 无设备；且本地服务器 `192.168.0.105:10002` 连接探测超时/不可达 |
| 消息收发测试 | 未执行 | 无设备/服务器 |
| 事件监听测试（真机） | 未执行 | 无设备；单元测试仅覆盖事件解析/协议审计 |
| 账号切换测试 | 未执行 | 无设备/服务器 |
| 登出与重新登录测试 | 未执行 | 无设备/服务器 |

> 约束要求 Debug 使用真实本地服务器登录、不引入 Preview Mode/默认体验用户/免登录：代码配置已满足（Debug 指向 `192.168.0.105:10002`，无 Demo/Preview 入口），但**设备端真实验证尚未完成**；在发布前必须在有设备且本地服务器可达的环境补跑上述测试。

---

## 10. 构建产物与版本信息

### 10.1 版本

| 项 | 值 |
|---|---|
| AIM App / SDK 版本名 | `26.12.1-beta` |
| versionCode | `1` |
| AAR 包名 | `aim-sdk-release.aar` |
| JNI ABI | `arm64-v8a`、`armeabi-v7a`、`x86_64` |
| AGP / Kotlin / KSP / Hilt | `8.7.3` / `2.2.10` / `2.2.10-2.0.2` / `2.56.2` |
| LiveKit Android | `2.4.0` |
| compileSdk / minSdk | `36` / `24` |
| Java target | `17` |

### 10.2 产物与 SHA-256（更新至 `D:\temp\im\deliverables`）

| 产物 | 大小（字节） | SHA-256 |
|---|---:|---|
| `aim-sdk-release-26.12.1-beta.aar` | 24427661 | `4C612210B3AB9616D32E447A6C03E6E4A6C2FCFD3311133FAAE9ADC6AD408082` |
| `aim-sdk-classes-26.12.1-beta.jar` | 210889 | `2C2CE16F98A82CF95BD63425533FEB8937B7E66155F8181F23650855542130F2` |
| `aim-native-libs-26.12.1-beta.zip` | 24827945 | `44140C99DD82021DDE2D8CFE80AF08782483BAEF635B965AFCB4B741D4C99F86` |
| `app-debug-26.12.1-beta.apk` | 129225923 | `9F6F0962761EB1F70B8CD4F36E445F88380D0F0E1F53B5E295E78813D63F9571` |
| `app-release-unsigned-26.12.1-beta.apk` | 106378305 | `784DE2FE6BE077BF1B7A76B5739F31D8F7D4E3EBAA5E714CF9271363C73F723D` |
| `app-release-26.12.1-beta.aab` | 48779808 | `27B5087B2DA8ADD866627D7AF4CCCD198C056DB51E540B41E175598A32044D73` |
| `mapping-26.12.1-beta.txt` | 66568056 | `FBA40E8A8FDAD6877CDE97F557C5A1F15CD60B72D824DBFB4B6B2ACF71C7BD14` |

### 10.3 Native 库 SHA-256（`core/aim-sdk/src/main/jniLibs`）

| ABI | SHA-256 |
|---|---|
| `arm64-v8a/libaim_sdk.so` | `63549E5D6B060D571F987E9A608FF3BB531B5904BEAEC9BDC93D3F0C0AD7763E` |
| `armeabi-v7a/libaim_sdk.so` | `FD615720FDF561FB03CB5B63DF0690CA822A695C31AF0512E0CCADAF814191F0` |
| `x86_64/libaim_sdk.so` | `42B7BAD48DB9D5729DDFA71251F748E788DCD2B3ADC2F07FAAABF562B5221542` |

Release APK 为 unsigned 构建产物（未配置签名，未发布/未 Push）。

---

## 11. 尚未解决的问题与风险

1. **真机端到端验证未完成**：无在线 ADB 设备，本地服务器不可达；SDK 初始化、真实登录、消息收发、事件监听、账号切换、登出重登需在真机/模拟器 + 可用本地服务器环境补测后再签收发布。
2. **AAR 本地文件依赖同步风险**：因 AGP 8 不允许 library 直接依赖本地 `.aar`，采用从 `aim-sdk-release.aar` 提取 `classes.jar` 与 `jniLibs` 的标准做法；后续更新 AAR 必须同步替换两处产物（本报告已给出哈希）。
3. **外部 Token Broker**：`AimTokenBrokerApi` 仍使用 OkHttp 调用外部 `/api/login`、`/api/register`；这是独立认证服务接入，不是 IM 业务重复实现。若团队要求 SDK 模块完全不含 OkHttp，可后续将该客户端迁移到 `feature:auth` 的平台网络层。
4. **消息发送进度关联**：SDK Core 已取消客户端自生成 `clientMsgID`；Android 在单次发送进行中按进度事件更新 UI，若未来支持同一聊天页并发多路发送，建议在 SDK 事件中增加显式请求关联标识。
5. **SDK Core 遗留兼容入口**：AAR 保留了 `im.invoke` 旧注册表入口与 `AimNative/AimRuntime` 公开类；Android 本次已不再调用它们，后续可评估在下一个 SDK 版本中标记废弃/移除，以进一步收紧公开 API。
6. **未修改范围确认**：未修改 AIM Server、未修改 `26.12.0-beta` 旧版本、未 Push、未发布正式版本、未引入 SDK Core 源码到 Android 工程。

---

## 12. 最终结论

**`AIM_ANDROID_SDK_BOUNDARY_CLEAN`**

Android 工程已完成 SDK 依赖边界整改：`core/aim-sdk` 中不存在重复实现 SDK Core 的 IM 业务逻辑，不存在直连 AIM Server 的 OkHttp/Retrofit/WebSocket 业务调用，不存在反射/直接 Native 内部结构访问，也不存在 Fake/Mock 业务能力；全部 IM 能力通过 `26.12.1-beta` AAR 公开 API 与事件流提供。唯一未闭环项是受环境限制未执行的设备端运行时测试（`DEVICE_RUNTIME_UNVERIFIED`），需在可用设备与本地服务器环境中补验证。