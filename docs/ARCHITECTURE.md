# 架构设计

## 1. 目标与约束

- **原生实现**：Kotlin + Jetpack Compose + Material 3；无 WebView/H5/RN/Flutter。
- **SDK 真源**：IM/会话/历史/登录/RTC 信令与媒体控制均通过 AIM Android AAR 的 Kotlin 门面（`im.aim.sdk.AIMClient`）或 AIM Server HTTP API 完成。
- **不伪造能力**：AAR 未暴露的接口不编造结果，统一通过 `CapabilityNotes` 在界面与代码中如实提示；发送状态只展示 `发送中 / 服务端已接收 / 发送失败`，不伪造“已送达/已读”。
- **可控离线**：会话草稿、会话置顶/免打扰偏好、通话历史、账号会话保存本地。

## 2. 分层

```
app (Compose NavHost / MainActivity / Application / AppViewModel)
 ├── feature:*   UI + ViewModel（Compose + StateFlow，Hilt ViewModel）
 ├── core:design 设计系统与通用组件
 ├── core:notification 本地通知
 ├── core:rtc   通话状态机 + 前台服务
 ├── core:aim-sdk  SDK/HTTP/仓储（Auth/Conversation/Message/Contact/Group/Media）
 ├── core:storage SessionVault(EncryptedSharedPreferences) + SettingsStore(DataStore)
 ├── core:model  领域模型 + 消息内容解码 + CapabilityNotes
 └── core:common AimError + AimFormat
```

依赖方向单向向下：`app → feature:* → core:{aim-sdk,rtc,notification,design,storage,model,common}`；feature 之间不直接依赖，通过导航回调与 `core` 层共享仓库通信。

## 3. SDK 封装（core:aim-sdk）

- `AimSdkManager`（`@Singleton`）：
  - `Mutex` 保护单实例创建 `AIMClient.create(AIMConfig)`，注入 `dataDir=filesDir`、稳定 `deviceID`、日志级别与 `AIMMediaEngine`；
  - `login/logout/close`、连接状态 `StateFlow<SdkConnectionState>`、事件 `signals: SharedFlow<AimEvent>`；
  - `rawCallString/rawCallJson` 调用 Kotlin 门面；`invokeSyncString/invokeSyncJson` 走 `AimNative.nativeCall` 调用 `im.invoke` 同步方法（如 `GetSdkVersion`）；
  - `mapError` 将 `AIMException`/超时/IO/未知异常归一化为 `AimError`（`code/kind/retryable`）。
- `AimHttpApi`（OkHttp）：
  - 统一 header `token` + `operationID`；Broker `/api/login`、`/api/register`；
  - 用户 `/user/get_users_info`、`/user/update_user_info`；
  - 好友 `/friend/*`（列表、申请列表、添加、回应、更新备注/特别关注/ex、删除、黑名单）；
  - 群组 `/group/*`（加入列表、详情、成员列表、创建、邀请、踢出、退出、解散、资料修改、成员角色、**转让群主**）；
  - 会话 `/conversation/set_conversations`、消息 `/msg/mark_conversation_as_read`、`/msg/clear_conversation_msg`；
  - RustFS 上传：`/object/initiate_form_data` → multipart 直传 → `/object/complete_form_data`。
- 仓储：
  - `AuthRepository`：boot 恢复（Token 校验 + SDK login）、Broker 登录/注册、Token 登录、多账号切换、Token 更新校验、资料更新、kicked 处理；
  - `ConversationRepository`：SDK `im.conversations` + HTTP 用户/好友/群资料补全 + SDK 历史最新消息预览 + 本地草稿/偏好叠加；事件去抖刷新；已读/置顶/免打扰/草稿/清空历史；删除会话返回明确 CAPABILITY 缺口；
  - `MessageRepository`：`im.history` 历史（`MessageContent` 解码）、`im.sendText` 单聊文本发送；群聊/媒体/引用/转发/Reaction 等调用明确抛 `CapabilityNotes`；
  - `ContactRepository` / `GroupRepository` / `MediaRepository`：对应 HTTP 能力与系统下载/上传。

## 4. 通话（core:rtc）

- `CallRepository`（`@Singleton`）：
  - 监听连接状态与 `rtc.call.*`、`rtc.group.call.*`、`rtc.media.*` 事件，调用 AAR `rtc`/`group`/`media` 门面刷新活动通话、来电与参与者；
  - 单聊：`startSingle/acceptSingle/rejectSingle/cancelSingle/endSingle`；
  - 群通话：`startGroup/acceptGroup/rejectGroup/joinGroup/leaveGroup/endGroup/groupInvite/removeGroupParticipant`；
  - 媒体控制：`toggleMicrophone/toggleCamera/toggleSpeaker/switchCamera`；
  - 通话结束写本地 `CallHistoryEntry`（DataStore，按账号 hash key 隔离，保留最近 100 条）；
  - 活动通话期间启动 `AimCallForegroundService`（microphone|camera 前台服务）；无活动通话时停止。
- UI：`CallScreen` 全屏通话界面（状态/计时/参与者/媒体控制/邀请/移出/挂断），`IncomingCallOverlay` 在任意页面顶层展示来电并接听/拒绝，`CallHistoryScreen` 展示本地历史并支持单聊回拨。

## 5. 页面与导航

- 根 `AimApp`：监听 `SessionState`：`Loading` 显示恢复登录；`SignedOut` 显示 `AuthScreen`；`SignedIn` 显示 `MainNavigation`。
- 底部四个 Tab（`MainTabs`）：消息（`ConversationsScreen`，带未读角标）、通讯录（`ContactsScreen`）、通话（`CallHistoryScreen`）、我的（`ProfileScreen`）。
- `NavHost` 路由：
  - `main`
  - `chat/{conversationID}` → `ChatScreen`
  - `contact/{userID}` → `ContactDetailScreen`
  - `group/{groupID}` → `GroupDetailScreen`
  - `search` → `SearchScreen`
  - `call` → `CallScreen`
- 活动通话出现时根 `LaunchedEffect` 自动跳转 `call`；无活动通话且有来电时顶层显示 `IncomingCallOverlay`。

## 6. 事件与刷新策略

- AAR 的 `AIMEvent.payload` 仅 `optJSONObject`，数组型 `im.message.new/offline` payload 会丢失，因此客户端把 SDK 事件当作**刷新触发信号**，再通过 `im.conversations` / `im.history` 拉取最新数据（250ms 去抖）。
- 新消息到达且用户在聊天底部时自动滚动；距顶部 ≤2 项时触发 `loadMore` 历史分页。

## 7. 错误处理

- 所有仓库返回 `Result<T>` 或抛出 `AimError`；`AimError.kind` 区分 `error/network/timeout/capability` 等。
- 能力缺口错误（`kind=capability_unavailable`）在 UI 以警告 Banner / 提示条展示 `CapabilityNotes` 文案。

## 8. 已知架构限制（来自 AAR，非客户端实现缺陷）

详见 `docs/SDK_CAPABILITY_AUDIT.md`。核心限制：`im.sendText` 仅单聊且无 `groupID`；callback 式 legacy `SendMessage/SendMessageNotOss` 在 AAR 中不可用（返回 requires a callback），因此图片/视频/语音/文件/位置/引用/转发/合并转发发送、`ChangeInputStates`、`MarkConversationMessageAsRead`、`DeleteConversationAndDeleteAllMsg/HideConversation`、`SearchLocalMessages` 均被阻断；`AIMMediaEngine` 未公开 Room/Track/VideoRenderer，视频画面无法渲染；AAR 无 CacheManager/DownloadManager 公开 API；缺少 FCM 配置。