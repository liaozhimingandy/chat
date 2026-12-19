# AIM Android 客户端全量产品体验审计与综合优化报告

- 审计日期：2026-12-18
- 审计对象：AIM Android 客户端（`D:\temp\im\chat`，包名 `com.alsoapp.im`）
- 审计范围：聊天基础链路、媒体、通话、通知、通讯录/群聊、个人资料与设置、多账号状态隔离、权限合规、异常兜底
- 约束执行：未修改 AIM Server；未修改已发布 SDK AAR/Core；未引入 Mock/Fake；未覆盖未提交改动；未 commit/push；一次性完成代码整改、自动化验证、报告与 APK 构建
- 最终状态：**AIM_ANDROID_FULL_PRODUCT_EXPERIENCE_AUDIT_PARTIAL**

> PARTIAL 原因：本轮代码整改、编译、全量单元测试、AndroidTest 编译与 Debug APK 打包均已完成，但当前本机无已连接真机/模拟器（`adb devices -l` 为空），本轮改动尚未完成真机端到端回归；此外离线推送、通话权威连接时间等服务端/第三方依赖仍存在外部缺口。因此不能标记为 COMPLETE。

---

## 一、结论摘要

本轮以“用户能否可靠地发出并看到消息、能否安全切换账号、是否只在需要时申请权限、通知/通话/头像等高频路径是否真实可用”为主线，对上一轮信息架构调整后的全量体验进行了代码级审计与整改。

- 客户端范围内未发现需要立即阻断发布的新增 P0 缺陷；发现并修复 **17 组 P1 体验/可靠性问题** 与 **7 组 P2 细节问题**。
- 发送可靠性从“页面内临时发送”升级为应用级持久化 Outbox；失败消息重启后可恢复并重试；并发发送按会话串行化并展示真实上传进度。
- 多账号切换、通知未读/来电通知、通话计时、权限申请时机、头像加载与上传、群聊邀请等高频问题均完成代码修复。
- 全量自动化验证通过：**12 个测试套件、56 个单元测试全部通过**；AndroidTest Kotlin 编译通过；Debug APK 重新打包成功。
- 未完成项集中在**真机端到端回归**以及**服务端/第三方能力缺口**（FCM 离线推送未配置、Server 无权威 `connected_at` 等），不影响本轮代码与 APK 交付的有效性，但影响上线判断。

### 三项评分

| 评分项 | 分数 | 说明 |
| --- | --- | --- |
| 当前评分（审计基线） | **63 / 100** | 本轮整改前的上一轮交付状态：主链路可演示，但存在发送丢失、账号串数据、通知回退、权限突兀等明显体验风险 |
| 审计后评分（代码 + 自动化验证） | **83 / 100** | 按 9 个体验维度加权计算，详见第十节；已计入静态审计与单元测试结果，不含未进行的真机验证加分 |
| 上线就绪度 | **72 / 100** | 独立发布门槛评分：构建与单测通过，但真机回归未完成、离线推送缺失、通话连接时间协议缺口仍影响上线 |

---

## 二、审计方法与证据来源

1. **代码级走查**：逐模块检查 `app`、`core/aim-sdk`、`feature/chat`、`feature/profile`、`feature/contacts`、`core/notification`、`core/rtc`、`core/model`、`core/storage`、`core/design`、`core/common` 的真实实现与调用链，不依赖 Mock/Fake 数据。
2. **构建验证**：执行全量单元测试、AndroidTest 编译与 Debug APK 打包，核对日志、测试报告与 APK 摘要。
3. **真机状态检查**：检查 ADB 设备列表与历史测试脚本/报告，确认本轮是否能进行真机回归。
4. **既有报告交叉核对**：参考 `docs/reports/AIM_ANDROID_INFORMATION_ARCHITECTURE.md`、`AIM_ANDROID_CHAT_MEDIA_CALL_UX_OPTIMIZATION.md`、`AIM_ANDROID_CALL_NOTIFICATION_QR_UX.md`、`AIM_ANDROID_SDK_BOUNDARY_AUDIT.md` 中已记录的能力与遗留缺口，避免重复改造或虚假宣称。
5. **SDK/Server 边界核对**：所有客户端能力均落在现有 `core/aim-sdk` AAR 与公开接口范围内；跨端协议缺口在本报告第六节单独列明。

---

## 三、问题清单与处理结果

### 3.1 P0（阻断级）

| 编号 | 问题 | 处理结果 |
| --- | --- | --- |
| — | 客户端可修复范围内未发现新增 P0 数据丢失/越权/崩溃问题 | 无待修项 |

### 3.2 P1（高优先级，影响核心信任与可用性）

| 编号 | 问题与用户影响 | 修复内容 | 状态 |
| --- | --- | --- | --- |
| P1-01 | 离开聊天页面会取消正在发送的消息，返回后消息消失或卡在发送中 | 新增应用级 `ChatOutboxDispatcher`；发送前把乐观消息与 payload 持久化到 `SettingsStore`；发送脱离页面生命周期运行 | 已修复 |
| P1-02 | 发送失败仅保存在内存，退出页面或进程被杀后无法恢复/重试；进程中断的 SENDING 会永远转圈 | 失败持久化 `FAILED` 与友好错误；重进会话恢复发送中/失败消息；复核后 SENDING 转 FAILED 且不自动重发；仅对仍有有效 payload 的消息展示重试按钮 | 已修复 |
| P1-03 | 同一会话连续发送时并发上传导致进度回调串消息、消息顺序错乱 | `MessageRepository.sendDraft` 按会话加 `Mutex` 串行发送；进度回调绑定到具体发送请求；`ChatUiState.sendProgress` 按本地消息 ID 展示 | 已修复 |
| P1-04 | 图片/视频/文件/语音上传临时缓存发送结束后未清理，长期占用存储 | 发送结束 `finally` 清理临时缓存；`AimApplication` 启动时后台清理进程被杀遗留的 `cacheDir/aim_outbox` 与 `cacheDir/aim_upload` | 已修复 |
| P1-05 | SDK 返回 `pictureElem`/`videoElem`/`soundElem`/`fileElem` 外层包装时客户端解析为空，媒体消息显示异常 | `MessageContent.decode` 增加媒体元素自动解包，并补充 `MessageContentElemTest` 覆盖 | 已修复 |
| P1-06 | 切换账号后旧账号请求晚到污染新账号列表；切换失败时出现“界面已登录但 SDK 实际已登出” | 连接状态 `CLOSED/LOGGED_OUT/KICKED/TOKEN_EXPIRED` 清空会话/联系人/群内存状态；异步返回校验 `currentUserID()`；切换先置 `Loading` 隐藏旧页面，失败时用原账号 token 通过 `completeLogin` 真正恢复，恢复失败回到 `SignedOut` 并提示 | 已修复 |
| P1-07 | 连续收到消息时本地未读回退显示旧数字 | 本地未读改为 `max(服务端 unreadCount, 本地单调增量)`；清除会话同时清本地计数与通知 | 已修复 |
| P1-08 | 群通话其他成员 `accepted`/`disconnected` 会误关本机仍在响的来电通知 | 仅 `rejected/cancel/cancelled/ended/failed/timeout` 取消来电通知 | 已修复 |
| P1-09 | 关闭消息预览后通知标题仍显示会话名/联系人，泄露隐私 | 预览关闭时标题统一为“AIM 新消息” | 已修复 |
| P1-10 | 通话计时使用 `answeredAt/startedAt` 伪造连接时间，网络未接通也计时 | 计时改为媒体真正连接成功时刻开始（`connectedMonoBase(..., 0L)`）；Server 缺权威 `connected_at` 作为协议缺口单独记录 | 客户端已修复，服务端缺口保留 |
| P1-11 | 登录后立刻自动申请通知/麦克风/相机权限，用户不知用途且拒绝对话框反复出现 | 移除登录后自动权限申请；通话相关权限改为点击语音/视频通话、回拨、接听来电或确认群叫时按操作申请；拒绝用 Snackbar 说明且不循环弹窗；通知设置页增加系统权限/总开关检查 Banner 与跳转 | 已修复 |
| P1-12 | 头像相对路径/loopback 地址无法加载；头像上传失败仍改资料；无法从相册选图 | `AimAvatar` 使用 `MediaUrl.resolve` 解析并保留首字母底图兜底；`AimRuntimeConfig.mediaBaseUrl` 随 serverConfig 更新；先上传成功再更新资料；`ProfileInfoScreen` 增加系统照片选择器并同步最新资料 | 已修复 |
| P1-13 | 群聊邀请需手输用户 ID 逗号串，易错且找不到好友 | `GroupDetailViewModel` 注入 `ContactRepository`；邀请改为搜索 + 真实好友多选（过滤已在群成员），保留邀请理由 | 已修复 |
| P1-14 | 离开聊天页语音消息被强制停止 | 移除 `ChatScreen` 退出时 `AimVoicePlayer.stop()`；语音跨页面继续播放；发起/接听通话与退出登录时停止并 `reset()` | 已修复 |
| P1-15 | 图片预览缩放时手势被反复重启；无法单击关闭 | `ImagePreview` 改为 `pointerInput(Unit)`；未放大时单击关闭 | 已修复 |
| P1-16 | 重启后恢复的 Outbox 条目若本地文件已失效，界面仍显示“重发”但点击无效 | 新增 `retryableIDs` 状态，仅存在有效 payload 的消息展示重试入口；失效条目明确提示重新发送 | 已修复（本轮补充） |
| P1-17 | 退出登录后本地未读、通知、铃声、语音播放未完整清理 | 登出流程清理本地未读、通知与铃声，并调用 `AimVoicePlayer.reset()` | 已修复 |

### 3.3 P2（中低优先级与体验细节）

| 编号 | 问题 | 处理结果 | 状态 |
| --- | --- | --- | --- |
| P2-01 | 视频消息只显示远端 URL，弱网下无法立即预览 | 视频气泡优先使用 `localUri` 本地预览 | 已修复 |
| P2-02 | 输入草稿仅定时保存，快速退出可能丢草稿 | 退出时兜底落盘；草稿按账号 + 会话隔离 | 已修复 |
| P2-03 | 清空本机聊天记录时在途发送未取消，outbox 残留 | 清除记录会取消在途发送并清空该会话 outbox | 已修复 |
| P2-04 | 群成员列表未过滤已在群好友，易重复邀请 | 好友选择列表过滤已在群成员 | 已修复 |
| P2-05 | 群聊邀请弹窗文案及成员操作缺少空状态提示 | 保留搜索与邀请理由，空结果提示并保持原有群资料文案兼容测试 | 已修复 |
| P2-06 | 中文联系人拼音首字母索引仍归入 `#`，仅拉丁字母正确分组 | 既有能力限制，未在本轮改动 | 未修复（遗留） |
| P2-07 | 扫一扫页面使用已弃用 Camera API，存在编译警告；资料页头像上传与保存共用 `busy`，上传时保存按钮同被禁用并显示“处理中…” | 不影响功能与构建，记录为后续体验优化项 | 未修复（遗留） |

### 3.4 发布阻断项（客户端外）

| 编号 | 阻断项 | 说明 | 责任方 |
| --- | --- | --- | --- |
| G-01 | 未配置 FCM 离线推送 | 应用被杀或深度后台时无法保证消息通知到达；客户端本地通知只能覆盖进程/长连接存活场景 | 服务端 + 推送服务配置 |
| G-02 | Server 无权威 `connected_at` | 客户端只能以媒体连接回调起算计时，跨端历史时长可能与服务端统计口径不完全一致 | AIM Server |
| G-03 | 本轮真机回归未执行 | 当前无设备连接；所有修复仅通过编译与单元测试验证 | 测试环境/测试人员 |

---

## 四、能力状态矩阵

| 体验域 | 审计前状态 | 本轮动作 | 审计后状态 | 仍存限制/待验证 |
| --- | --- | --- | --- | --- |
| 聊天基础链路 | 页面内发送，退出即取消；失败仅内存；并发进度串消息 | 持久化 Outbox、串行发送、恢复/重试、草稿兜底、清记录取消在途 | 代码与单测通过 | 需真机验证跨页面发送、杀进程恢复、弱网重试 |
| 媒体消息 | 媒体 elem 包装解析为空；上传无进度；视频无本地预览；临时文件残留 | 自动解包、上传百分比、图片遮罩/footer 进度、视频本地预览、缓存清理、预览手势修复 | 代码与单测通过 | 超大视频/文件上限策略未新增硬限制；需真机验证上传/预览/语音跨页 |
| 通话 | 计时从应答/开始时间伪造；发起通话前语音未停；权限入口分散 | 媒体连接成功起计时；通话前停语音；权限按通话操作申请 | 功能已实现，协议受限 | 需真机验证呼叫/接听/拒绝/群叫/计时；`connected_at` 服务端缺口 |
| 通知 | 未读回退；群通话误关来电通知；关闭预览仍露标题；无系统权限引导 | 未读单调、清除同步、来电取消条件收紧、隐私标题、权限 Banner、登出清理 | 代码与单测通过 | FCM 离线推送未配置；需真机验证锁屏/横幅/权限拒绝 |
| 通讯录/群聊 | 群邀请手输 ID；已在群好友未过滤 | 好友搜索多选、过滤已在群成员；保留群资料能力 | 代码与测试编译通过 | 中文拼音索引仍归 `#`；需真机验证大列表搜索与邀请 |
| 个人资料与设置 | 头像相对地址失败、上传失败仍改资料、无相册入口 | 相对 URL 解析 + 首字母兜底、上传成功后再更新、系统照片选择器、资料同步 | 代码与测试编译通过 | 头像上传与保存共用 `busy` 的细节体验待优化；需真机验证媒体权限与头像显示 |
| 多账号状态隔离 | 旧账号响应可污染新账号；切换失败状态不一致 | 登出清内存、请求返回校验 uid、切换 Loading/失败真实恢复 | 代码与单测通过 | 需真机双账号切换、断网切换失败、被踢/过期场景验证 |
| 权限合规 | 登录后集中弹通知/麦克风/相机 | 按操作申请，拒绝说明不循环；通知设置检查系统开关 | 代码与单测通过 | 需真机验证首次拒绝、永久拒绝后设置跳转、录音/相机授权 |
| 异常兜底 | 进程中断 SENDING 永转圈；失效 outbox 可重试无效；临时缓存遗留 | 重启转 FAILED 不自动重发、retryableIDs 控制入口、启动清缓存、错误文案友好化 | 代码与单测通过 | 需真机验证杀进程、存储不足、断网、服务器错误码映射 |

---

## 五、修复清单（按模块）

### 5.1 消息可靠性、Outbox 与发送链路

- 新增 `core/model/src/main/java/com/aim/core/model/Outbox.kt`：`OutboxEntry` 与 `OutboxCodec`，用于持久化乐观消息与待发送 payload。
- 新增 `feature/chat/src/main/java/com/aim/feature/chat/ChatOutbox.kt`：应用级 `ChatOutboxDispatcher`，负责异步入队、进度/结果广播、取消与清理。
- `core/storage/src/main/java/com/aim/core/storage/SettingsStore.kt`：新增按账号 + 会话哈希隔离的 outbox Flow/once/upsert/remove/clear 接口。
- `core/aim-sdk/src/main/java/com/aim/core/sdk/MessageRepository.kt`：按会话发送 `Mutex`；发送支持 `onProgress`；临时缓存 `finally` 清理；保留 `cleanupStaleTemporaryFiles()`。
- `feature/chat/src/main/java/com/aim/feature/chat/ChatViewModel.kt`：注入 dispatcher；维护 `sendProgress` 与 `retryableIDs`；恢复 outbox；处理结果与进度；重试；清历史清 outbox；退出草稿兜底。
- `feature/chat/src/main/java/com/aim/feature/chat/ChatScreen.kt`：传递发送进度与可重试状态；退出页面不再停止语音播放。
- `feature/chat/src/main/java/com/aim/feature/chat/MessageRenderers.kt`：图片上传遮罩与百分比、气泡 footer 发送进度、视频优先本地上传 URI 预览。

### 5.2 媒体解析与图片预览

- `core/model/src/main/java/com/aim/core/model/MessageContent.kt`：媒体外层 elem 自动解包。
- `feature/chat/src/main/java/com/aim/feature/chat/ImagePreview.kt`：修复缩放期间手势重启，未放大单击关闭。

### 5.3 多账号隔离与切换安全

- `core/aim-sdk/src/main/java/com/aim/core/sdk/ConversationRepository.kt`、`ContactRepository.kt`、`GroupRepository.kt`：连接状态结束清空内存；异步返回校验当前用户 ID。
- `core/aim-sdk/src/main/java/com/aim/core/sdk/AuthRepository.kt`：切换账号 Loading 遮罩；失败时用原账号 token 真正恢复登录；登出时重置语音播放器。

### 5.4 通知与通话

- `core/notification/src/main/java/com/aim/core/notification/NotificationCoordinator.kt`：未读单调、清除会话同步、来电通知取消条件、登出清理。
- `core/notification/src/main/java/com/aim/core/notification/NotificationHelper.kt`：关闭预览时标题隐藏。
- `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt`：通话计时从媒体连接开始；通话前停止语音消息。
- `core/common/src/main/java/com/aim/core/common/AimVoicePlayer.kt`：增加 `reset()`。

### 5.5 权限合规与设置

- `app/src/main/java/com/alsoapp/im/MainActivity.kt`：移除登录后自动权限请求；新增 `runWithCallPermissions(video, action)` 包裹所有通话/回拨/接听/群叫入口，按操作申请麦克风/摄像头，拒绝用 Snackbar 说明。
- `feature/profile/src/main/java/com/aim/feature/profile/NotificationSettingsScreen.kt`：系统通知权限与总开关检查 Banner、开启权限/跳转系统设置、`ON_RESUME` 刷新真实状态。

### 5.6 头像、资料与群聊邀请

- `core/common/src/main/java/com/aim/core/common/MediaUrl.kt`、`AppViewModel.kt`：`AimRuntimeConfig.mediaBaseUrl` 随服务端配置更新。
- `core/design/build.gradle.kts`、`core/design/src/main/java/com/aim/core/design/components/AIMComponents.kt`：`AimAvatar` 解析相对 URL，首字母底图置于图片下层兜底。
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileViewModel.kt`、`ProfileInfoScreen.kt`：先上传头像成功再更新资料；系统照片选择器；资料最新值同步。
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailViewModel.kt`、`GroupDetailScreen.kt`：注入联系人仓库，真实好友搜索多选邀请并过滤已在群成员。

### 5.7 启动与缓存清理

- `app/src/main/java/com/alsoapp/im/AimApplication.kt`：启动时后台清理进程被杀遗留的 `cacheDir/aim_outbox` 与 `cacheDir/aim_upload`。

### 5.8 新增测试

- `core/model/src/test/java/com/aim/core/model/OutboxCodecTest.kt`：Outbox 编解码往返与异常输入兜底。
- `core/model/src/test/java/com/aim/core/model/MessageContentElemTest.kt`：媒体外层 elem 解包。

---

## 六、SDK / Server 能力缺口

| 缺口 | 当前客户端处理 | 影响 | 建议归属 |
| --- | --- | --- | --- |
| FCM 未配置离线推送 | 依赖进程存活时长连接 + 本地通知；来电由 RTC 事件驱动 | 应用被杀/深度后台时消息通知不可达，无法满足生产级离线到达要求 | Server / 推送平台配置，不在客户端可闭合范围 |
| 通话无权威 `connected_at` | 客户端按媒体连接成功回调起算计时 | 多端/服务端话单时长可能有秒级口径差异 | AIM Server 增加权威连接时间字段后客户端切换 |
| 已发布 SDK AAR/Core 边界 | 本轮未改动 AAR；仅通过 `core/aim-sdk` Repository 与应用层修复 | 2 分钟撤回等能力持续由既有 SDK Core 提供 | 保持现状，后续 SDK 版本统一升级 |
| 历史遗留产品缺口 | 删除会话、二维码/扫一扫、收藏、文件媒体索引等沿用既有报告记录 | 不阻塞聊天/通话/通知主链路，但影响完整产品能力覆盖 | 后续专项排期 |
| 中文拼音首字母索引 | 仍按拉丁字母分组，中文归 `#` | 通讯录中文首字母快速定位体验弱于主流 IM | 客户端后续引入拼音转换库/索引表 |

---

## 七、修改文件清单

### 新增

- `core/model/src/main/java/com/aim/core/model/Outbox.kt`
- `core/model/src/test/java/com/aim/core/model/OutboxCodecTest.kt`
- `core/model/src/test/java/com/aim/core/model/MessageContentElemTest.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ChatOutbox.kt`

### 修改

- `app/src/main/java/com/alsoapp/im/AimApplication.kt`
- `app/src/main/java/com/alsoapp/im/AppViewModel.kt`
- `app/src/main/java/com/alsoapp/im/MainActivity.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/AuthRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/ContactRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/ConversationRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/GroupRepository.kt`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/MessageRepository.kt`
- `core/common/src/main/java/com/aim/core/common/AimVoicePlayer.kt`
- `core/common/src/main/java/com/aim/core/common/MediaUrl.kt`
- `core/design/build.gradle.kts`
- `core/design/src/main/java/com/aim/core/design/components/AIMComponents.kt`
- `core/model/src/main/java/com/aim/core/model/MessageContent.kt`
- `core/notification/src/main/java/com/aim/core/notification/NotificationCoordinator.kt`
- `core/notification/src/main/java/com/aim/core/notification/NotificationHelper.kt`
- `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt`
- `core/storage/src/main/java/com/aim/core/storage/SettingsStore.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ChatScreen.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ChatViewModel.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/ImagePreview.kt`
- `feature/chat/src/main/java/com/aim/feature/chat/MessageRenderers.kt`
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailScreen.kt`
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailViewModel.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/NotificationSettingsScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileInfoScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileViewModel.kt`

> 以上文件保持未提交状态，未执行 commit/push；未覆盖既有未提交改动。

---

## 八、自动化验证结果

### 8.1 构建与测试命令

```powershell
$env:JAVA_HOME='D:\Program Files\Android\Android Studio\jbr'
$env:GRADLE_USER_HOME='D:\temp\im\gradle-home'
$env:GRADLE_RO_DEP_CACHE='C:\Users\liaoz\.gradle\caches'
$env:TEMP='D:\temp\tmp'; $env:TMP='D:\temp\tmp'
Set-Location 'D:\temp\im\chat'
.\gradlew.bat testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:assembleDebug --offline --console=plain --no-daemon
```

结果：**BUILD SUCCESSFUL in 3m 7s**（448 actionable tasks: 57 executed, 391 up-to-date）；完整日志见 `build_audit_full.log`。

### 8.2 单元测试明细

| 测试套件 | 用例数 | 失败 | 错误 | 跳过 |
| --- | ---: | ---: | ---: | ---: |
| com.aim.core.common.AimFormatTest | 3 | 0 | 0 | 0 |
| com.aim.core.common.MediaUrlTest | 4 | 0 | 0 | 0 |
| com.aim.core.common.QrProtocolTest | 8 | 0 | 0 | 0 |
| com.aim.core.model.MessageContentElemTest | 2 | 0 | 0 | 0 |
| com.aim.core.model.MessageContentMediaTest | 4 | 0 | 0 | 0 |
| com.aim.core.model.MessageRevokePolicyTest | 7 | 0 | 0 | 0 |
| com.aim.core.model.ModelsTest | 7 | 0 | 0 | 0 |
| com.aim.core.model.OutboxCodecTest | 2 | 0 | 0 | 0 |
| com.aim.core.rtc.CallParticipantUiTest | 3 | 0 | 0 | 0 |
| com.aim.core.rtc.CallStateRulesTest | 8 | 0 | 0 | 0 |
| com.aim.core.sdk.event.AimEventParserTest | 5 | 0 | 0 | 0 |
| com.aim.core.sdk.event.AimEventProtocolAuditTest | 3 | 0 | 0 | 0 |
| **合计（12 个套件）** | **56** | **0** | **0** | **0** |

### 8.3 构建产物

| 项 | 值 |
| --- | --- |
| APK 路径 | `D:\temp\im\chat\app\build\outputs\apk\debug\app-debug.apk` |
| 大小 | 175,362,480 bytes |
| 构建时间 | 2026-12-18 10:50:00 |
| SHA-256 | `58CD2B71C5B211791191D4852F005A9F80879B14E66128FC18EE67EEB5668271` |
| AndroidTest 编译 | `:app:compileDebugAndroidTestKotlin` 通过 |

> 上一轮旧 APK（SHA-256 `9BE2EF973BD46B27B0605D8C5BBCD0593F195E0F23F1AB69B2E6353A4DD4689C`）已不是本轮产物，不得混用。

---

## 九、真机验证情况与待测清单

### 9.1 本轮执行情况

- 执行 `adb devices -l`：输出为空，无已连接真机或模拟器。
- 因此本轮**未进行**真机安装、交互、弱网、杀进程与通知/通话端到端验证。
- 历史真机测试环境与账号资料保留，可用于后续复测：`probe_a` / `demo_probe_b`、测试 Server `http://192.168.0.105:10002`、WS `ws://192.168.0.105:10001`、对象存储 `10005`（需 `adb reverse tcp:10005 tcp:10005`）。

### 9.2 待真机/模拟器回归清单

1. 聊天中发送文本/图片/视频/文件/位置/语音后立即退出页面，确认后台继续发送且会话列表/消息状态正确。
2. 飞行模式或服务端不可达发送失败，退出重进、杀进程重开，确认失败消息恢复、错误文案明确、重试成功且无重复消息。
3. 同一会话连续快速发送多条图片/视频，确认进度只显示在对应消息、顺序与服务端一致、发送结束后缓存目录清空。
4. 冷启动后确认 `cacheDir/aim_outbox` 与 `cacheDir/aim_upload` 遗留文件被清理，历史 outbox 正常恢复或转失败。
5. 退出聊天页后语音消息继续播放；进入通话/接听/退出登录后语音停止并重置。
6. 图片预览双指缩放连续流畅、未放大单击关闭；视频气泡使用本地 URI 预览；SDK 包装媒体消息正确显示。
7. 通知：连续消息未读不回退；清除会话清未读与通知；群通话其他成员状态不误关本机来电通知；关闭消息预览时标题不暴露联系人。
8. 通话计时从媒体真正连接开始；呼叫/接听/拒绝/回拨/群叫均按操作触发麦克风或相机权限；拒绝后仅提示不重复弹窗。
9. 首页登录后不再自动弹权限；通知设置页在授权/关闭系统开关/返回页面后 Banner 状态实时正确；可跳转系统设置。
10. 双账号切换：切换中隐藏旧账号页面；断网导致切换失败可恢复原账号登录；旧账号请求晚到不污染新账号；被踢/Token 过期后内存列表清空。
11. 退出登录后通知、未读、铃声、语音全部清理。
12. 群聊邀请可按好友搜索、多选、过滤已在群成员并保留邀请理由；空结果提示正常。
13. 头像相对路径与 loopback 地址正常显示，加载失败显示首字母；相册选头像上传失败不改资料，成功后各页同步；昵称保存与头像上传互不干扰。
14. 通讯录中文首字母索引、扫一扫相机页与资料页上传/保存 busy 状态作为低优先级体验项复测。

---

## 十、评分明细

### 10.1 九维体验评分（当前基线 vs 审计后）

| 体验维度 | 权重 | 当前评分（基线） | 审计后评分 | 主要依据 |
| --- | ---: | ---: | ---: | --- |
| 聊天基础链路 | 20% | 65 | 86 | Outbox 持久化、串行发送、失败恢复/重试、草稿兜底、清记录取消在途；待真机验证 |
| 媒体 | 15% | 62 | 82 | 媒体 elem 解包、上传进度、视频本地预览、缓存清理、预览手势；待真机验证上传与播放 |
| 通话 | 15% | 65 | 78 | 媒体连接计时、通话前停语音、按操作权限；受 Server `connected_at` 缺口与真机未测影响 |
| 通知 | 10% | 60 | 82 | 未读单调、清除同步、来电通知条件、隐私标题、权限 Banner；FCM 离线推送缺失 |
| 通讯录/群聊 | 10% | 68 | 84 | 好友搜索多选邀请、过滤已在群成员；中文拼音索引仍归 `#` |
| 个人资料与设置 | 8% | 68 | 85 | 头像 URL 解析与兜底、上传成功再更新、相册入口、资料同步；busy 共用细节待优化 |
| 多账号状态隔离 | 10% | 55 | 85 | 登出清状态、请求 uid 校验、切换 Loading/失败恢复；待双账号真机验证 |
| 权限合规 | 7% | 55 | 88 | 移除登录自动申请、按通话操作申请、拒绝说明不循环、通知权限检查 |
| 异常兜底 | 5% | 60 | 82 | 中断 SENDING 转 FAILED、失效 outbox 禁重试、启动清缓存、统一友好错误 |
| **加权合计** | **100%** | **62.6 → 63** | **83.4 → 83** | 审计后评分不含未完成的真机验证加分 |

### 10.2 上线就绪度评分

| 发布门槛 | 满分 | 得分 | 说明 |
| --- | ---: | ---: | --- |
| 功能完整度 | 25 | 22 | 9 个体验域核心路径已覆盖；历史专项缺口（删除会话、二维码、收藏、文件索引）不阻断主链路 |
| 质量与可靠性（代码 + 自动化） | 20 | 18 | 编译通过、56/56 单元测试通过、AndroidTest 编译通过；仍缺集成测试覆盖 |
| 真机端到端回归 | 20 | 4 | 本轮无设备连接，仅沿用历史验证结果，不能确认本轮改动在真机闭环 |
| 服务端/第三方依赖 | 15 | 9 | FCM 离线推送未配置、通话无权威 `connected_at` |
| 合规与隐私 | 15 | 14 | 按操作权限、通知预览隐藏、账号隔离；仍需真机确认系统权限拒绝/永久拒绝流程 |
| 运维与可观测 | 5 | 5 | 构建日志、测试报告、报告落盘完整，错误提示可定位 |
| **合计** | **100** | **72** | **未达到可上线门槛；完成真机回归与 G-01/G-02 后可重新评估** |

---

## 十一、遗留项与后续建议

1. **优先完成真机回归**：按第九节清单在新一轮 Debug APK 上执行，重点验证 Outbox 跨页面/杀进程恢复、媒体上传进度、双账号切换失败恢复、通知与通话权限流程。完成后可将状态升级评估。
2. **推动服务端补齐离线推送与 `connected_at`**：客户端已做最大程度兜底，但无法替代 FCM 离线到达与权威话单时间。
3. **补齐客户端中低优先级体验**：中文拼音首字母索引、扫一扫 CameraX 迁移、资料页头像上传/保存 busy 分离、超大文件/视频发送前上限提示。
4. **增加 Repository/ViewModel 级集成测试**：本轮新增测试集中在模型层编码与解包；后续可对 Outbox 状态机、通知未读单调逻辑、账号切换恢复增加单元/仪器测试。
5. **保持 SDK 边界**：2 分钟撤回等由既有 SDK Core 提供；后续如需统一升级 AAR，应单独排期回归，避免与体验修复混在未验证包中。

---

**最终状态：AIM_ANDROID_FULL_PRODUCT_EXPERIENCE_AUDIT_PARTIAL**