# AIM Android 聊天与通话体验深度优化报告

- 状态：`AIM_ANDROID_CHAT_MEDIA_CALL_UX_PARTIAL`
- 日期：2026-12-18
- 工程：`D:\temp\im\chat`（包名 `com.alsoapp.im`，版本 `26.12.1-beta`）
- 说明：本轮完成了 Android 客户端侧可落地的图片/语音/通话/悬浮窗/聊天设置整改与构建验证；**群聊通话真实链路仍被 AIM Server 缺失 `/rtc/group/*` 路由阻断**。2026-12-18 已连接真机（`243c1fe6`，2312DRA50C / Android 16）完成图片链路、通话最小化悬浮窗及语音/视频通话挂断与残留通话清理复测，最新修复与真机证据见第 12 节；真实双端 LiveKit 画面/计时、完整 Compose UI 用例运行等仍未完成，整体标记为 `PARTIAL`，未回退/提交/推送任何既有工作区修改。

## 1. 原始问题清单与根因

### 1.1 图片只显示 `[图片]` / 预览与发送失败

| 原始问题 | 根因定位 | 本轮处理 |
|---|---|---|
| 聊天图片气泡长期显示 `[图片]` | `MessageContent.choose()` 过滤了所有以 `/` 开头的 URL，服务端返回的 `/object/...` 相对路径被丢弃为空字符串 | 去掉 `/` 过滤；新增 `MediaUrl.resolve()` 将相对路径拼到当前 API base，将 `127.0.0.1/localhost/0.0.0.0` 重写为 API base 主机，保留 `content://`/`file://` 与公网 URL |
| SDK 发送成功回调后图片仍无内容 | `sendMessage` 回调将 `content` 清空，只带 `pictureElem/soundElem/...`；旧 `decodeRawJson` 的 elem 兜底不完整，`fallbackElemContentFromMessage` 恒为空 | 强化 `decodeRawJson`/`contentFromElem`，并补模型单测覆盖“send 成功回调无 content 字段”“相对路径”“JSON 二次引号编码” |
| 图片缩略图异常 | 旧逻辑优先使用带 `?type=image&width=640&height=640` 查询的 `snapshotPicture` | 图片解码优先 `sourcePicture.url`，缩略图其次才回退 snapshot；容器按真实宽高比布局，`ContentScale.Fit` 不变形 |
| 发送时无本地预览、失败后图片丢失 | `buildOptimisticMessage` 图片内容只有 `fileName`；`replacePendingWithSent` 丢弃本地内容；`MessageRepository.sendImage` 的 `finally` 无论成功失败都删除缓存文件 | `MessageBody.Image` 增加 `localUri`；乐观消息写入 `localUri`；`mergeLocalMedia`/`mergeServerMessage` 合并本地预览与远端字段；上传成功且拿到真实 URL 才删除缓存，失败保留重试 |
| PNG/WebP/HEIC 被命名成 `.jpg` | `ChatScreen` 图片选择器硬编码 `图片_<ts>.jpg` | 根据 `ContentResolver.getType(uri)` 取 MIME 映射真实扩展名（jpg/png/webp/heic/gif、mp4/mov/webm） |
| 预览能力不足 | 旧预览只是 `AlertDialog + AsyncImage`，无缩放、拖动、查看原图、失败重试 | 新增全屏 `ImagePreviewDialog`：双指缩放（1–4x）、拖动、双击放大/复位、查看原图/预览切换、加载占位、失败重试、关闭入口；返回聊天页不重建列表状态 |
| 真机图片加载失败（LAN/明文/URL） | Debug `network_security_config` 仅放行 `192.168.0.105`；媒体 URL 未按当前 `SettingsStore` API base 规范化；宿主机可能返回 `http://127.0.0.1:10005/object/...` | Debug 配置放开任意调试明文（仅 `src/debug`），Release 保持禁止明文；所有图片/视频/语音/文件 URL 通过 `MediaUrl` 规范化 |

### 1.2 语音消息无法播放

| 原始问题 | 根因定位 | 本轮处理 |
|---|---|---|
| 点击语音气泡无反应 | 每个气泡各自 `MediaPlayer`，空 URL 时 `setDataSource` 异常被 `runCatching` 吞掉；无错误状态 | 新增全局单例 `AimVoicePlayer`（`core/common`），统一状态机 `preparing/playing/position/duration/error/playedIDs` |
| 未缓存/空地址/失败不可恢复 | 无下载缓存、无重试、无本地路径回退；`Voice` 无 `localPath` 字段 | `MessageBody.Voice` 增加 `localPath`；本地文件可用优先本地，否则解析 URL 下载到 `cacheDir/aim_voice_cache`（URL SHA-1 命名）再播放；空地址/下载失败/播放失败展示错误并可再次点击重试 |
| 多条语音同时播 | 无全局播放器管理 | 全局单播放器，播新消息自动停止上一条 |
| 播放生命周期/音频路由缺失 | 无 AudioFocus、无听筒/扬声器/耳机处理、页面退出不释放 | 实现 `AudioFocusTransient`、`USAGE_MEDIA/SPEECH`；无蓝牙/有线耳机时切 `MODE_IN_COMMUNICATION` 听筒并申请距离感应唤醒锁（`WAKE_LOCK` 已声明）；有耳机保持系统路由；暂停/切换/完成/失败/停止释放焦点与路由；`ChatScreen` 退出与 `ChatViewModel.onCleared` 停止播放 |
| 语音发送成功后被删、失败不可重试 | `ChatViewModel.launchSend` 成功后主动删除语音文件；录音存 `cacheDir` | 录音文件改存 `filesDir/aim_voice`（唯一文件名、启动时清理 7 天前文件）；发送成功不删除，失败由 pending payload 幂等重试；`MessageRepository.sendVoice` 校验文件并用 `MediaMetadataRetriever` 补真实时长 |
| 语音气泡缺少状态/动画/未读 | 旧气泡只显示时间进度 | 按方向/时长动态宽度（110–220dp）、播放态波纹动画、加载圈、暂停/播放图标、进度条、未播放红点（`playedIDs`）、失败提示；不展示资源 URL/ID |

### 1.3 群聊语音/视频通话入口无响应

| 原始问题 | 根因定位 | 本轮处理 |
|---|---|---|
| 点击群语音/视频无任何反馈 | `AppViewModel.startGroup` 忽略 `CallRepository.startGroup` 的 `Result` 失败；`startSingle` 同样无错误提示；`ChatScreen`/`GroupDetailScreen` 直接传 `emptyList()` 调 `startGroup`，没有成员选择页 | AppViewModel 捕获 `startSingle/startGroup` 失败写入 `calls.error`；`MainNavigation` 增加底部 `SnackbarHost` 展示真实原因（404 时给出“服务端未提供群通话接口（HTTP 404）”）；新增 `GroupCallPickerSheet` + `GroupCallPickerViewModel`：加载群资料与真实群成员，默认勾选除发起者外成员（上限 8 人），显示头像/昵称/发起者标识/多选/人数，确认后传真实 inviteUserIDs 调 SDK `group.start` |
| 群通话真实不可用 | AIM Server `internal/api/router.go` 仅注册单聊 `/rtc/*`，未注册 `/rtc/group/*`；审计阶段使用有效 token + operationID 实测 `POST http://127.0.0.1:10002/rtc/group/start_call` 返回 `404 page not found`（SDK AAR `GroupApi` 已有对应接口） | Android 侧已按 SDK 接口完成调用、参数、错误透出与 UI；**真实群通话链路 BLOCKED**，不伪造成功 |
| 参与者列表丢失昵称/头像 | `CallParticipantUi` 只有 `userID/deviceID/identity/stateName/isLocal`；`reconcileActive` 每 1.2s 仅拉 participants 并映射 userID | `CallParticipantUi` 增加 `nickname/faceURL/displayName`；`CallRepository.participantsFor` 缓存群成员资料（`im.groupMembers`，未知参与者才刷新），`toActiveGroup`/`reconcileActive` 统一走带资料的映射；UI 显示昵称/头像/状态（已邀请/已加入/已拒绝/已离开等映射），不再以 userID 作为主展示 |
| 群通话界面能力不足 | 群语音仅单头像+标题；群视频固定 2 列且显示 userID，无发言状态 | 新增 `GroupVoiceStage`（自适应网格、群名沿用顶栏、参与者头像昵称数量、发言高亮）；`GroupVideoStage` 自适应列数（≤1 1 列、≤4 2 列、>4 3 列）与按可用高度自适应卡片高度、关闭摄像头头像占位、发言克制提示；监听 `RoomEvent.ActiveSpeakersChanged` 更新 `ActiveCallUi.speakingIdentities` |

### 1.4 通话最小化与 App 内全局悬浮窗

- 现状：`CallScreen` 返回仅 `popBackStack`，通话继续，但离开 call 路由后 App 内无任何可见通话入口，只剩系统前台服务通知。
- 本轮实现：
  - 新增 `FloatingCallWindow`（`feature/calls/CallScreen.kt` 导出），在 `MainNavigation` 顶层 `Box` 渲染：条件为 `active != null && !active.phase.isTerminal && currentRoute != "call"`。
  - 视频通话显示远端视频缩略画面（无轨道显示头像）；语音/群语音显示头像/群名 + 计时/状态；带明确“恢复通话”图标与红色挂断按钮。
  - 可拖动（`detectDragGestures`），位置按屏幕尺寸约束并预留底部导航安全区（默认不遮挡底部导航）；状态由全局 `CallsState` 驱动，计时使用 `CallStateRules`。
  - 点击恢复：`navController.navigate("call") { launchSingleTop = true }`；挂断复用 `AppViewModel.hangupActive()`：单人未接通 `cancelSingle`、否则 `endSingle`；群 `OUTGOING` 用 `endGroup`、否则 `leaveGroup`，沿用现有幂等与媒体释放逻辑。
  - 通话生命周期完全在单例 `CallRepository`，不随页面销毁；切聊天/通讯录/发现/我的或旋转页面不会结束通话；悬浮窗不是系统悬浮窗，未申请 `SYSTEM_ALERT_WINDOW`。

### 1.5 会话静音/免打扰与聊天设置

- 会话列表：长按菜单已有标记已读/置顶/免打扰/清空/删除，保留；修正“清空聊天记录”确认文案为 **仅清空本机聊天记录，不删除服务端历史**；删除会话改为明确提示当前 SDK 无安全删除接口、不执行删除，避免误删云端或本地记录。
- 聊天页：`ChatViewModel` 注入 `SettingsStore`，`ChatUiState` 增加 `muted/isPinned/voiceInputMode/recordingWillCancel/mediaBaseUrl`；加载会话时读取会话状态；右上角菜单新增“开启/关闭消息免打扰”“置顶/取消置顶聊天”“清空聊天记录（确认弹窗说明仅本机）”“删除会话（说明能力不可用）”，保留“群资料/联系人资料”；标题栏副标题显示“已免打扰”；`toggleMuted/togglePinned` 调用 `ConversationRepository.setMuted/setPinned`（SDK `im.setConversation`），失败回滚并提示；`clearLocalHistory` 调用 SDK `im.clearConversation` 并清空本地列表。
- 群详情：`GroupDetailViewModel` 注入 `ConversationRepository`，派生 `muted` 并新增“聊天设置”卡片与“消息免打扰”开关，调用 `setMuted(ConversationIds.group(groupID), ...)`，成功/失败 banner 反馈；保留群公告、群成员管理、群资料编辑、群二维码等既有能力。群“保存通讯录”当前 SDK 未发现对应接口，未伪造。
- 通知行为：沿用 `NotificationCoordinator`：静音会话 `allowSound=false`（不播普通消息提示音、使用静音通知渠道），仍正常接收消息、更新未读与预览，不影响来电及必要通话提示；全局通知设置与系统通知权限仍独立；免打扰基于 SDK `setConversation` 真实接口，跨设备同步与否取决于 Server 端会话配置同步能力，未做额外伪造。

### 1.6 聊天页细节

- 滚动保持：`ChatScreen` 在触发 `loadMore()` 前记录首个可见 row key 与 offset；`loadingMore` 结束后按 key 重新定位，避免顶部加载历史消息跳屏。新消息仅在接近底部或自己发送时自动滚动到底。
- 头像点击：`AimMessageBubble` 新增可选 `onAvatarClick`；`ChatMessageRow` 传入；`ChatScreen` 对对方消息调用 `onOpenUser(sendID)` 跳转联系人资料页（`MainNavigation` 已接线 `contact/{userID}`），多选模式不触发。
- 输入区：新增语音/文字模式切换按钮；非语音输入态保留表情、多行输入（1–4 行）、附件、发送按钮；切换模式不清空草稿；语音模式下草稿为空显示“按住 说话”，草稿非空仍显示文本框防止丢失未发送文字；附件面板中的语音入口改为切换语音模式。
- 长按录音（微信式）：`ChatScreen` 使用 `pointerInput + awaitEachGesture` 实现长按进入录音、实时上滑超过约 70dp 进入取消态、松手发送/取消；未授权时触发系统录音权限请求并提示，不崩溃；录音浮层显示麦克风图标、`mm:ss`、松开发送/上滑取消/松开取消；`ChatViewModel` 录音状态机独立于全局：按住开始写唯一文件 `filesDir/aim_voice/voice_<ts>_<uuid>.m4a`，计时每 100ms 更新，60s 自动结束发送，<1000ms 提示“说话时间太短”不发送，异常停止并清理，离开页面/`onCleared` 安全取消；每条语音以独立 `local_` ClientMsgID 入队发送，不使用全局 `isSending` 锁，状态独立为 SENDING/SENT/FAILED 可重试。
- 消息能力缺口：`ImApi` 无撤回/转发 API，长按菜单保留复制/引用/多选/详情；未伪造撤回/转发。

## 2. 修改文件清单与内容

### 新增文件

| 文件 | 内容 |
|---|---|
| `core/common/src/main/java/com/aim/core/common/MediaUrl.kt` | 媒体 URL 规范化工具（相对路径拼 API base、loopback 主机重写、保留本地/内容 URI 与公网地址） |
| `core/common/src/main/java/com/aim/core/common/AimVoicePlayer.kt` | 全局单例语音播放器：懒下载缓存、播放/暂停/续播/完成/错误状态、AudioFocus、听筒/耳机路由、距离感应唤醒锁、资源释放 |
| `feature/chat/src/main/java/com/aim/feature/chat/ImagePreview.kt` | 全屏图片预览：双指缩放、拖动、双击复位/放大、原图/预览切换、加载与失败重试、关闭入口 |
| `feature/calls/src/main/java/com/aim/feature/calls/GroupCallPicker.kt` | 群成员选择底部弹窗 + Hilt ViewModel：真实群资料/成员加载、默认邀请、人数上限 8、错误重试、确认回调 |
| `core/common/src/test/java/com/aim/core/common/MediaUrlTest.kt` | 4 个 URL 规范化单元测试 |
| `core/model/src/test/java/com/aim/core/model/MessageContentMediaTest.kt` | 4 个图片/语音内容解码与 send 回调模型单元测试 |
| `core/rtc/src/test/java/com/aim/core/rtc/CallParticipantUiTest.kt` | 3 个参与者显示名/通话标题/发言状态单元测试 |
| `app/src/androidTest/java/com/alsoapp/im/ChatMediaCallUiTest.kt` | 3 个 Compose UI 测试（图片预览入口、语音气泡时长且不泄露 URL、悬浮窗恢复/挂断），已通过编译，未在真机/模拟器运行 |
| `docs/reports/AIM_ANDROID_CHAT_MEDIA_CALL_UX_OPTIMIZATION.md` | 本报告 |

### 修改文件

| 文件 | 修改内容 |
|---|---|
| `core/model/src/main/java/com/aim/core/model/MessageContent.kt` | `Image.localUri`、`Video.localUri`、`Voice.localPath`；`choose` 不再丢弃 `/`；`decodeUtf8` 解包外层 JSON 引号递归解码；图片优先源图 URL、优先可信缩略图；支持 send 回调 wrapper 与 elem 内容兜底 |
| `core/aim-sdk/src/main/java/com/aim/core/sdk/MessageRepository.kt` | `sendImage` 校验 25MB、成功拿到 URL 才删缓存、失败保留；`sendVoice` 校验文件并用 `MediaMetadataRetriever` 补真实时长 |
| `feature/chat/src/main/java/com/aim/feature/chat/ChatViewModel.kt` | 注入 `SettingsStore`；状态新增免打扰/置顶/语音模式/取消态/permissionRequest/mediaBaseUrl；乐观消息写入本地 URI/路径；发送成功保留本地媒体并合并；延迟 `refreshLatest` 补全服务端 URL；免打扰/置顶/清空本地记录；微信式录音状态机与 60s 上限、最短 1s、唯一文件、7 天清理；URL 下载规范化 |
| `feature/chat/src/main/java/com/aim/feature/chat/ChatScreen.kt` | 模式切换与长按说话手势、取消区、录音浮层、权限请求；图片/视频按 MIME 命名；聊天设置菜单与清空确认；loadMore 锚点恢复；图片预览/头像点击接线；移除旧“再次点击停止录音”横幅 |
| `feature/chat/src/main/java/com/aim/feature/chat/MessageRenderers.kt` | 图片本地预览回退、加载占位、失败重试、按比例容器、点击预览；语音接入 `AimVoicePlayer`、动态宽度、波纹/加载/进度/未读红点/错误重试、不展示 URL；视频表情 URL 规范化 |
| `core/design/src/main/java/com/aim/core/design/components/AIMComponents.kt` | `AimMessageBubble` 新增可选 `onAvatarClick` 并包裹头像点击层 |
| `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt` | `CallParticipantUi` 增加昵称/头像/`displayName`；`ActiveCallUi.speakingIdentities`；群成员资料缓存与参与者映射；`RoomEvent.ActiveSpeakersChanged` 更新发言者 |
| `feature/calls/src/main/java/com/aim/feature/calls/CallScreen.kt` | 群语音 `GroupVoiceStage`；群视频自适应列数/高度/头像占位/昵称/状态/发言提示；导出 `FloatingCallWindow` 悬浮通话窗（拖动、边界与底栏避让、恢复、挂断） |
| `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailViewModel.kt` | 注入 `ConversationRepository`，派生群免打扰状态，新增 `setMuted` |
| `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailScreen.kt` | 新增“聊天设置-消息免打扰”开关行及说明 |
| `feature/conversations/src/main/java/com/aim/feature/conversations/ConversationsScreen.kt` | 清空确认文案明确仅本机；删除会话改为说明能力不可用的确认弹窗，不再静默失败 |
| `app/src/main/java/com/alsoapp/im/AppViewModel.kt` | `startSingle/startGroup` 错误写入 `calls.error`（群 404 友好提示）；`hangupActive()` 统一挂断/离开；`clearCallError()` |
| `app/src/main/java/com/alsoapp/im/MainActivity.kt` | 顶层 `SnackbarHost` 展示并消费 `calls.error`；`groupCallPicker` 状态与 `GroupCallPickerSheet`；`ChatScreen` 群通话入口改开选择页并传入真实成员；接线 `onOpenUser`；顶层渲染 `FloatingCallWindow` |
| `app/src/main/java/com/alsoapp/im/AimApplication.kt` | 初始化 `AimVoicePlayer.init(this)` |
| `app/src/debug/res/xml/network_security_config.xml` | Debug 允许任意 LAN 调试明文，附带常见模拟器/回环主机白名单；`src/main` 生产配置未改动，仍禁止明文 |

未改动 `D:\temp\im\workspace\aim-server`、`D:\temp\im\workspace\aim-core-sdk`、AAR/jniLibs；未新增反射/Fake/Mock。

## 3. 图片链路验证说明

- 模型层单测覆盖：send 成功回调无 `content` 字段、`pictureElem` 解析源图/宽高；相对路径 `/object/...` 不再被丢弃；二次 JSON 字符串编码解包；voice `localPath/sourceUrl/duration` 解码。
- UI/链路：发送时乐观图片带 `localUri` 立即显示 Coil 本地图；失败保留缓存可重试；发送成功合并保留 `localUri`，并用服务端返回的源图 URL 作为远端候选；刷新历史时 `mergeServerMessage` 在远端有 URL 时保留本地预览字段。
- 调试网络：Debug 允许明文；Release 仍为 `base-config cleartextTrafficPermitted="false"` 且生产域名配置禁明文。
- **未验证**：真机实际从 LAN 服务端下载图片、不同 Android 版本 HEIC 解码与 Coil 缓存行为未在设备实测；服务端对象 URL 是否可被手机访问（`S3_PUBLIC_ENDPOINT=http://127.0.0.1:10005` 依赖 `MediaUrl` 重写主机）需真机联调确认。

## 4. 语音链路验证说明

- 播放：`AimVoicePlayer` 单例管理状态与被播放 ID；本地文件优先、无本地则缓存到 `cacheDir/aim_voice_cache/<sha1>.<ext>`；空白/下载/解码失败显示“点击重试”；AudioFocus 与路由在开始/恢复/停止/完成/失败处理。
- 录音：`ChatViewModel` 管理 `MediaRecorder` 与计时协程；长按手势在 `ChatScreen`；状态独立于消息队列；临时/永久文件处理区分取消与发送失败保留重试。
- 单元测试：`MediaUrlTest` 覆盖相对/回环/本地 URI；`MessageContentMediaTest` 覆盖语音 `localPath` 与 send 回调形状。
- **未验证**：录音真实麦克风采集、权限拒绝/再次授权、上滑取消阈值手感、听筒/扬声器/蓝牙/有线耳机/距离传感器行为、播放器异常恢复和并发语音只能通过真机/仪器测试确认，本轮无在线设备，未执行。

## 5. 群通话真实支持与阻塞

- SDK AAR `GroupApi` 已提供：`start/invite/accept/reject/join/leave/end/remove/state/participants/active/incoming/mediaState`。
- Android 目标接口调用：`client.group.start(groupID, inviteUserIDs.filter { ... }, callType)`；成员选择页通过 `client.im.groupsInfo` 与 `client.im.groupMembers(groupID, 0, 200, 0)` 获取真实群名/成员；邀请参数不再为空（默认勾选成员，上限 8）；失败原因进入全局 Snackbar。
- **AIM Server 缺口（实测）**：本地 API 路由只注册单人 `/rtc/start_call`、accept/reject/cancel/end/get_call_state/get_incoming_calls/get_token；未注册 `/rtc/group/*`。使用 `D:\temp\im\ui_test\token_fresh.txt`（probe_a）与 operationID 对 `POST http://127.0.0.1:10002/rtc/group/start_call` 实测（空 body 与带 `groupID/inviteUserIDs/callType` 两种）均返回 `404 page not found`。无 token 时全局中间件返回 200 + ArgsError 属假象，不能视为路由存在。
- 结论：群通话真实建立/接听/邀请/结束/重连全链路 **BLOCKED**，本轮不宣称群通话可用；修复需 AIM Server 在 `router.go` 注册并实现对应群通话 HTTP 路由与业务，客户端无需改接口调用结构即可随后联调。

## 6. 通话 UI / 最小化 / LiveKit

- 单人语音：仅头像、昵称、状态/计时、麦克风、扬声器/听筒、挂断；单人视频：远端主画面、本地可拖动小窗、未连接头像占位、摄像头关闭占位、翻转/摄像头/麦克风/扬声器/挂断。
- 群语音：新增群参与者网格（群名在顶栏显示，底部显示参与者数量/上限），每位显示头像、昵称、状态与克制发言提示；控制栏含麦克风、扬声器、邀请、离开/挂断（沿用既有邀请文本弹窗，受 Server 404 阻塞未验证）。
- 群视频：列数/卡片高度自适应，显示真实昵称头像；关闭摄像头显示头像；成员加入/离开由 `RoomEvent.ParticipantConnected/Disconnected` 触发重同步。
- LiveKit 渲染：`LiveKitVideoSurface` 在 renderer 创建后 `room.initVideoRenderer`，按 track 绑定/解绑并在 dispose 释放；悬浮窗仅在 call 路由不可见时渲染，避免与全屏同时渲染同一 track；`RoomEvent.ActiveSpeakersChanged` 已接入 `speakingIdentities`。
- **未验证**：LiveKit 多路视频旋转/重组是否泄漏 Renderer、群视频发言者事件频率与弱网重连、本地小窗拖动边界、悬浮窗在不同屏幕尺寸与系统栏下的表现均未真机运行；代码审查层面生命周期与释放逻辑已按既有模式保持。

## 7. 通话最小化验证说明

- 顶层条件：有活动通话、非终态、当前不在 `"call"` 路由时显示悬浮窗；通话结束（终态）自动隐藏并由 `CallRepository` 现有定时清理。
- 恢复：点击悬浮窗主体 `navigate("call") { launchSingleTop = true }`，原页面保留在返回栈；最小化 `onBack` 只是 `popBackStack` 不挂断。
- 挂断：悬浮窗红色挂断按钮调用统一 `AppViewModel.hangupActive()`，按单人/群及阶段选择 cancel/end/leave，沿用 `localHangup` 的媒体立即释放、LiveKit Room disconnect、前台服务停止与幂等保护。
- **未验证**：四类通话（单人/群、语音/视频）最小化到聊天/通讯录/发现/我的/旋转/页面重建/重连后恢复/挂断的真机操作未执行。

## 8. 静音 / 免打扰验证说明

- 单聊/群聊会话免打扰均通过 SDK `im.setConversation(conversationID, recvMsgOpt = 1/0)` 写入并 `refresh()`；`NotificationCoordinator` 读取 `ConversationRepository.state` 中 `muted` 决定是否允许普通提示音与声音通知渠道；静音不改变消息接收、未读数与预览；来电响铃走独立 `AimSoundPlayer`/通话通知逻辑，不受会话免打扰影响。
- 清空记录：确认文案与操作均明确为“本机聊天记录，不删除服务端历史”；调用 SDK `clearConversation`。
- 删除会话：SDK 无安全接口，UI 明确告知不可用，不执行任何删除。
- **未验证/缺口**：不同设备间免打扰状态是否同步取决于 Server 对 `setConversation` 的持久化与下发；本轮未伪造同步。单群静音后重登状态持久化的真机联调未执行。SDK 未提供聊天背景、消息 Reaction/编辑/撤回/转发、保存群通讯录到通讯录的直接接口，相关入口未伪造。

## 9. SDK AAR / Server / LiveKit 缺口汇总

### SDK AAR / 协议缺口

1. 无消息撤回、转发、Reaction、编辑 API（`ImApi` 无对应能力；长按菜单未提供伪造入口）。
2. 无安全删除会话 API（`deleteConversation` 抛 CAPABILITY；会话列表/聊天页已明确提示）。
3. 图片发送仅支持单图草稿，无多图消息协议，未伪造多图发送。
4. 无聊天背景接口/资源能力，未提供假入口。
5. 群资料中无“保存通讯录”专用接口，未实现。
6. 群通话 `GroupApi` 接口存在，但依赖 Server 路由，当前 Server 缺失导致不可用。
7. 静音跨设备同步依赖 Server 会话配置同步能力，SDK 仅保证本机 `setConversation` 调用成功。

### AIM Server 缺口

1. 缺少 `/rtc/group/start_call`、`invite`、`accept_call`、`reject_call`、`join_call`、`leave_call`、`end_call`、`remove_member`、`get_call_state`、`get_participants`、`get_incoming_calls`、`report_connection` 等群通话路由（实测 start_call 404）。
2. 本地对象存储公共地址可能返回 `http://127.0.0.1:10005/object/...` 或相对 `/object/...`；客户端已做主机/路径规范化，但生产环境仍应返回手机可达的公开 HTTPS URL。
3. 未发现服务端推送配置（上一轮已记录）；静音跨设备同步需 Server 侧确认会话配置同步实现。

### LiveKit 问题/限制

1. `SurfaceViewRenderer` 在 Compose 中通过 `AndroidView` + `DisposableEffect` 绑定，旋转/切换页面时依赖释放重建；未做真机压力验证，存在短时切换黑屏/重复绑定风险需真机确认。
2. 群通话 `ActiveSpeakersChanged` 发言者 identity 与业务 userID/deviceID 的匹配采用 `identity/users` 包含匹配；多设备同用户时高亮可能落到同一用户的所有卡片，需 Server 保证 identity 编码或在后续细化。
3. LiveKit 重连时 `Reconnecting/Reconnected/Disconnected` 已映射到 `CallRepository` 阶段，但群通话媒体重连与业务 `/rtc/group/*` 联动因 Server 404 无法实测。

## 10. 自动化测试与构建结果

| 项目 | 命令/范围 | 结果 |
|---|---|---|
| JVM 单元测试 | `testDebugUnitTest` 全工程 | **通过**：9 个测试套件，45 个测试，0 失败（`core:aim-sdk` 8、`core:common` 15、`core:model` 11、`core:rtc` 11） |
| 新增单元测试 | `MediaUrlTest` 4、`MessageContentMediaTest` 4、`CallParticipantUiTest` 3 | **通过** |
| AndroidTest 编译 | `:app:compileDebugAndroidTestKotlin` | **通过**（含新增 `ChatMediaCallUiTest` 3 个 Compose UI 用例） |
| AndroidTest / Compose UI 运行 | 真机/模拟器 | **未运行（未验证）**：`adb devices` 无在线设备 |
| Lint | `:app:lintDebug` | **通过**：0 errors，4 warnings（`OldTargetApi`；Debug 网络安全配置 `InsecureBaseConfiguration`，仅 debug；`live.wav`/`message.wav` 未使用资源，既有） |
| Debug 构建 | `:app:assembleDebug` | **成功** |
| Release 构建 | `:app:assembleRelease` / `:app:bundleRelease` | **成功**（Release 明文仍禁止；Map/资源压缩通过） |

### 构建产物

| 产物 | 大小（bytes） | SHA-256 |
|---|---|---|
| `app\build\outputs\apk\debug\app-debug.apk` | 153,852,528 | `7E1B098AA566650AAEB1E7A6F91F806BE96885683CFBE5495DCE1EBF0864958A` |
| `app\build\outputs\apk\release\app-release-unsigned.apk` | 106,832,077 | `6702E52884C9A9AB8F8F0FFD66F3A9C226BEB62714D923615803ADBA027F64F1` |
| `app\build\outputs\bundle\release\app-release.aab` | 73,555,708 | `25731647DBD7913516D14FB54DF3EDB149ECEE46953ECB82B6031836367FC330` |

### 真机/联调未验证清单

- 双账号图片发送→接收真实缩略图→失败重试→查看原图/缩放/返回滚动位置；
- 双账号语音发送→自动下载播放→暂停/继续/完成/失败重试→切条互斥；录音长按/上滑取消/权限拒绝/60s 自动结束/并发多条语音；
- 三账号群通话发起/邀请/接受/拒绝/离开/结束/重连（当前受 Server 404 阻塞）；
- 四类通话最小化到聊天/通讯录/发现/我的/旋转/页面重建后悬浮窗显示、恢复、重连、挂断；
- 单群静音/置顶/清空本机记录/重登状态，以及系统通知权限关闭/全局通知设置/静音会话同时存在时的通知行为。

## 11. 未完成项与阻塞

1. **群通话真实链路 BLOCKED**：AIM Server 缺 `/rtc/group/*` 路由（实测 404），无法完成真实群语音/视频通话联调；Android 选择页、真实成员参数、错误提示、参与者 UI 已就绪。
2. **无在线 Android 真机/模拟器**：真机功能联调与 Compose UI 测试未运行，所有运行时交互结果（图片解码/语音路由/录音手势/悬浮窗/重连）均标记未验证。
3. SDK 能力缺口未实现且未伪造：删除会话、消息撤回/转发/Reaction/编辑、聊天背景、多图发送、群保存通讯录；群“邀请成员加入通话”仍沿用既有用户 ID 文本弹窗，未改为成员选择器（且 Server 阻塞无法验证）。
4. 静音跨设备同步、对象存储 URL 可达性、LiveKit 多路渲染/重连稳定性需真机与 Server 侧继续验证。

## 12. 真机复测与通话挂断/视频通话修复（2026-12-18）

### 12.1 用户反馈与真机复现

用户反馈：**“语音通话主动挂断后报错，视频通话报错”**。真机（`243c1fe6`，2312DRA50C，Android 16，1220×2712）复测确认：

1. 发起语音通话后立即挂断，通话结束页弹出 Snackbar：`illegal call state transition: connecting -> cancelled`；服务端对应 `rtc_calls` 仍停留在 `state=2`，直到 45 秒 `timeout` 自动改为 `state=7`。
2. 服务端残留活跃通话（应用被杀/超时遗留，或上一通挂断未上报）后，再点击语音或视频通话会收到 RTC 业务错误 `1804`（`participant already has an active call`），即用户看到的“视频通话报错”；客户端未识别 1804 是“通话繁忙”，也没有清理残留通话，直接显示中文提示后阻塞。
3. 视频通话 UI 中本地预览小窗（100×150dp）原先压在右下挂断按钮上方，且结束态仍显示“连接中…”小窗；视频呼叫中顶栏显示“正在呼叫…”，屏幕中央却显示“正在连接…”，状态文案不一致。

### 12.2 根因与修复

| 问题 | 根因 | 修复 |
|---|---|---|
| 语音挂断报错 `illegal call state transition: connecting -> cancelled` | AIM SDK `StartCall` 会提前加入 LiveKit 房间，将本地 `Call.State` 推进到 `Connecting`；而 `CancelCall` 仅允许 `Initiating/Ringing -> Cancelled`，`Connecting -> Cancelled` 非法，失败发生在客户端状态机，服务端未收到取消/结束请求 | `CallRepository.cancelSingle` 统一改用 `rtc.endCall(callID)`（SDK `EndCall` 允许所有活跃状态进入 `Ended`，且服务端 `end_call` 接受所有活跃通话）；`finalizeRemoteTerminal` 的超时/媒体断开清理也统一使用 `endCall`，不再调用 `cancelCall` |
| RTC 繁忙错误未被识别与中文映射错误 | SDK RTC 错误码段为 **1801–1808**（1804=通话繁忙），此前误按网关 1601–1604 映射；`isBusyCallError` 也未包含 `1804` 与行内报错原文 `already in an active call` | `AimSdkManager.friendlyMessage` 改为映射 1801–1808（通话不存在/状态变化/无权/已有进行中通话/通话已结束/未开启/参数有误/设备未授权）；`CallRepository.isBusyCallError` 增加 `1804`、`already in an active call`、`already has an active call` 等识别；`isBenignTerminalFailure` 同步改用 1801/1802/1805 |
| 应用重启后遗留的活跃通话无法自动清理 | `rtc.activeCall()` 仅返回本进程 SDK 本地活跃视图；进程重启后本地为 null，`getState` 返回的原始 `ServerCall` 又缺少 `stateName/terminal` 字段 | 每用户记录最近单聊 `callID` 到 `SharedPreferences("aim_call_state")`；遇到 1804 时按顺序尝试：本地 `activeCall` → 持久化 `callID` 调 `getState` 后按数字状态 `1..3` 判定活跃并 `endCall`（SDK 本地无视图时会走 `EndCallRemote` 结束服务端通话）→ 待接听来电兜底；清理成功后自动重试发起一次 |
| 视频通话文案与布局瑕疵 | `VideoCallStage` 中央状态对 OUTGOING 落入默认 `else -> "正在连接…"`；本地预览固定 `padding(bottom=150.dp)` 的避让依赖未覆盖终态；结束态仍渲染预览小窗 | 中央状态按 `OUTGOING` 显示“正在呼叫…”，与顶栏一致；本地预览位于控制栏上方 150dp 并限制拖动边界；进入终态后隐藏本地预览小窗 |
| 发送失败原始英文长错误 | 图片上传失败时把 `Put "http://127.0.0.1:10005/..." ... dial tcp` 原文写入气泡 | 此前已增加 `friendlySendFailureMessage` 映射与发送失败文案 `widthIn(max=232.dp)` 约束（本轮真机安装包包含） |

### 12.3 真机验证结果

| 验证项 | 操作/测试通话 | 结果 |
|---|---|---|
| 语音通话主动挂断（呼叫中） | `35e48f436cc10d83`；聊天页点击语音通话→点击挂断 | **通过**：结束页显示“通话已结束 · 00:00”无 Snackbar；服务端 `state=4, end_reason=hangup`；截图 `fix2_hang_ending.png`、`fix2_hang_done.png` 返回聊天页 |
| 视频通话发起 | `d3ac9cb0f4cee6e6`；聊天页点击视频通话 | **通过**：创建 `call_type=2`，顶栏/中央均为“正在呼叫…”；本地预览位于控制栏上方无遮挡；截图 `v_call_18s.png` |
| 视频通话挂断（呼叫中） | `e40d8413ded65aa8`；点击右下挂断 | **通过**：无报错，服务端 `state=4, end_reason=hangup`；结束态隐藏本地预览，截图 `diag2_video_hang2.png` |
| 视频通话接听后挂断（API 模拟对端接听） | `1439da83e7feecde`；demo_probe_b `/rtc/accept_call` → 客户端“正在连接…”→点击挂断 | **通过**：服务端 `state=3`→`state=4, end_reason=hangup`，无报错；结束页无预览小窗（`final_video_acc_hang.png`）。说明：对端仅用 API 接听、未真实加入 LiveKit 房间，故远端画面与计时未进入 `CONNECTED`，需真实双端继续验证 |
| 进程重启后残留通话自动清理并重试 | 先创建语音 `2dd50dcf2d99f8c8`（`state=2`）→`am force-stop`→重启登录→点击视频通话 | **通过**：`CallCleanup` 日志显示本地 `activeCall=null`，`getState` 读回 `state=2`，`endCall` 返回 `ok=true`；旧通话变为 `state=4, end_reason=hangup`；成功新建视频 `e40d8413ded65aa8`（`call_type=2`），界面直接进入视频通话（`diag2_retry_video.png`），不再出现 1804 报错 |
| 最终安装包复测语音挂断 | `36c0e89d7abbad20`；点击语音通话→挂断 | **通过**：无报错，结束页正常，`state=4, end_reason=hangup`（`final_voice_hang.png`、`final_voice_after.png`） |
| 图片重发与全屏预览 | 探针A向 Demo Probe B 发图；先移除/恢复 `adb reverse tcp:10005` 验证失败→重发成功 | 已在前半轮真机验证：首发送失败保留本地预览，恢复端口转发后重发成功并显示图片气泡；全屏预览可打开；本轮安装包未重新回归 |

### 12.4 最终构建与产物

- 单元测试：`testDebugUnitTest :app:assembleDebug --console=plain --no-daemon` **BUILD SUCCESSFUL in 2m 45s**（日志 `build_final_rtc_fix.log`）。
- 最终 Debug APK：`app\build\outputs\apk\debug\app-debug.apk`，大小 `153,852,528` bytes，时间 `2026-12-18 08:07:00`，SHA-256：`60302EB97B1640D3B71925C0B281CC220C3F7BF160967634547D5D4F44FCC488`，已 `adb install -r` 安装到真机 `243c1fe6` 并通过上表复测。
- 本轮未重跑 `:app:lintDebug`、`:app:assembleRelease`、`:app:bundleRelease`；之前的 Release 产物未包含本轮通话修复。

### 12.5 新增未验证/后续项

1. 真实双端同时安装客户端并完成 LiveKit 入房后的视频画面、首帧、计时、弱网重连仍需两台真机联调；本轮对端仅通过服务端 API 接听。
2. 悬浮通话窗四类通话恢复/拖动/切页/旋转仍未全量回归；群通话真实链路仍受 Server `/rtc/group/*` 404 阻塞。
3. 图片发送失败友好文案与宽度约束虽已包含在最终 APK，但本轮未重新触发失败路径回归截图。

## 13. 消息撤回下沉 SDK Core 与启动自动登录（2026-12-18）

### 13.1 消息撤回封装到 aim-sdk-core

- Go SDK Core：
  - `internal/conversation_msg/revoke.go` 在 `revokeOneMessage` 内统一强制 2 分钟窗口（`messageRevokeWindowMs = 120000`），超时返回 `message revoke window exceeded: only messages sent within 2 minutes can be revoked`；
  - `client/im_social.go` 新增 `IM.RevokeMessage(ctx, conversationID, clientMsgID)`，复用既有 `Conversation.RevokeMessage`（服务端撤回、本地 DB 更新为 2101、会话 latest msg 更新、引用消息更新、`OnNewRecvMessageRevoked` 事件）；
  - `bindings/unified/core.go` 新增统一方法 `im.revokeMessage`（参数 `conversationID`、`clientMsgID`），并同步 `protocol.go`、`protocol_test.go`、`spec/aim-protocol.json` 及各平台协议清单（Android/iOS/Flutter/Web/React Native）；
  - `client/legacy_runtime.go` 修掉非 `CodeError` 被包装成 `error %T not implement CodeError` 的问题，保留真实错误文本。
- Android AAR：`ImApi` 新增 `revokeMessage(conversationID, clientMsgID)`；使用 Android NDK 27 重新交叉编译 `arm64-v8a / armeabi-v7a / x86_64` 的 `libaim_sdk.so`（包含 `im.revokeMessage` 与 2 分钟窗口校验），重建 `aim-sdk-release.aar`（24,430,888 bytes）与 `aim-sdk-classes.jar`（211,576 bytes），已同步至 chat 工程 `core/aim-sdk/libs` 与 `core/aim-sdk/src/main/jniLibs`。
- Android App：删除 `MessageRepository` 中直连 `/msg/revoke_msg` 的 OkHttp 实现与 `SettingsStore` 本地撤回 ID 持久化；`MessageRepository.revokeMessage` 改为调用 SDK Core `im.revokeMessage`。`ChatViewModel` 保留 `MessageRevokePolicy` 菜单显隐（2 分钟内本人 SENT 消息显示“撤回”）、可读撤回通知渲染与失败中文映射（超时、非本人、未发送成功、群管理员限制、消息未同步等）。

### 13.2 启动自动登录与多账号默认账号

- `SessionVault` 新增 `last_home_user` 持久化：`setLastHomeUser`、`lastHomeUserID`、`defaultSession()`（优先最后在主页运行的账号 → 最后 active 账号 → 最近保存会话）；删除账号时同步清理失效的 last_home。
- `AuthRepository.bootstrap()` 改为按上述默认顺序尝试自动登录；最后一个主页账号失效时移除并继续尝试其他已保存账号，网络等瞬时错误则保留会话并展示明确错误。
- `AuthRepository.completeLogin()` 在 `sdk.login` 成功后对冷启动 `usersInfo` 查询做 6 秒兜底：查询失败/为空时使用已保存的昵称头像直接进入主页，并异步 `refreshSelf()` 补齐资料，不再因资料接口瞬时不可用退回登录页。
- 进入主页面时 `MainNavigation` 调用 `AppViewModel.onHomeEntered` → `AuthRepository.onHomeEntered` → `SessionVault.setLastHomeUser`，确保切换账号后再次重启默认回到最后在主页运行的账号。
- `AuthScreen` 增加展示 `SessionState.SignedOut.error`，自动登录失败时用户可以看到原因。

### 13.3 构建与验证

- SDK Core 原生库交叉编译：arm64-v8a / armeabi-v7a / x86_64 全部 `exit=0`；新 AAR `ImApi.revokeMessage` 经 `javap` 确认，`.so` 中已确认包含 `im.revokeMessage` 与撤回窗口校验文本。
- App 构建与单测：`.\gradlew.bat testDebugUnitTest :app:assembleDebug --offline --console=plain --no-daemon` **BUILD SUCCESSFUL in 6m 41s**（日志 `build_revoke_sdk_login.log`）。
- 最终 Debug APK：`app\build\outputs\apk\debug\app-debug.apk`，大小 `175,362,480` bytes，时间 `2026-12-18 09:16:43`，SHA-256：`4D8D7A00B62210AAA66ED354322D19EE71008E09518B0B8623D1B06EADFD0A0F`；APK 内 `lib/arm64-v8a/libaim_sdk.so` 为新构建（22,672,824 bytes），`classes.jar` 来自新 AAR。
- **真机状态**：本轮构建时 `adb devices` 无设备连接（已尝试重启 adb server）；因此尚未安装到真机回归“2 分钟内菜单显示撤回/点击撤回成功/超时无撤回/重启直进主页/多账号默认最后主页账号”，待真机重新连接后安装 `app-debug.apk` 验证。