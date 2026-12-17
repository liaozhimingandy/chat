# SDK 能力审计与需求映射

审计对象：用户提供的 AIM Android AAR（`aim-sdk-release.aar`，25,410,163 字节，构建 `b9d55e5`，Kotlin metadata `mv=[2,2,0]`，三套 ABI：arm64-v8a / armeabi-v7a / x86_64，内置 LiveKit Android 2.4.0）及 AIM Server。源码依据：`ain-core-sdk` Android 门面、`bindings/unified/core.go`、`internal/api/router.go` 等。

## 1. AAR 门面事实

- 入口：`AIMClient.create(AIMConfig)`；`AIMConfig` 字段含 `apiUrl/wsUrl/platformID/systemType/deviceID/dataDir/logLevel/logToStdout/engine`，可注入 `AIMMediaEngine`。
- `AIMProtocol` 仅暴露窄方法集：`im.sendText(recvID, text)`（**仅单聊，无 groupID**）、`im.history`、`im.conversations`、`im.friends`、`im.groups`、`im.invoke`、`rtc.*`、`rtc.group.*`、`rtc.media.*`、`user.self`。
- `im.invoke` 走 `IM.InvokeWith(...)`，**无 callback 参数**。
- callback 式 legacy 方法（`SendMessage`、`SendMessageNotOss`、`GetAllConversationList`、`SetConversation`、`ChangeInputStates`、`SearchLocalMessages`、`MarkConversationMessageAsRead`、`DeleteConversationAndDeleteAllMsg`、`HideConversation` 等）调用返回 `requires a callback` / `message callback`，AAR 未透传回调；仅同步方法（`Create*`、`GetSdkVersion` 等）可调用。
- `AIMEvent.payload` 仅按 `optJSONObject` 解析；数组型 `im.message.new` / `im.message.offline` payload 会丢失 → 客户端只能将事件作为“刷新触发”，再查询 SDK 本地/服务端数据。
- `AIMMediaEngine` 使用 LiveKit，但**未公开 Room / Track / VideoRenderer** 类型给宿主，无法添加本地/远端视频渲染视图。
- AAR 无 `CacheManager` / `DownloadManager` / SDK Storage Path Provider 公开 API。

## 2. 需求逐项映射

状态说明：**PASS** = 客户端已真实调用 SDK/Server 并通过编译构建；**BLOCKED** = SDK/Server/配置缺口导致无法实现；**NOT RUN** = 已实现但未在模拟器/真机联调验证。

| 需求 | 状态 | 实现 / 缺口说明 |
|---|---|---|
| Token / Token Broker 登录、登出、多账号保存 | PASS（UI 已编译） / 联调 NOT RUN | `AuthRepository`：Broker `/api/login`、`/api/register`；手动 Token 校验 `JwtUtils` 与 `/user/get_users_info`；`SessionVault` AES-256-GCM 加密保存；无账号密码登录接口 → `CapabilityNotes.PASSWORD_AUTH` |
| 会话列表、未读数、最新预览、置顶、免打扰、已读、草稿、清空 | PASS（编译） / 联调 NOT RUN | `im.conversations` + HTTP 资料补全 + `im.history` 最新一条 + `SettingsStore` 叠加；`/msg/mark_conversation_as_read`、`/msg/clear_conversation_msg`、`/conversation/set_conversations`；`SetConversation` callback 式 API 不可用（偏好改走 HTTP/本地） |
| 单聊文本消息发送 | PASS（编译） / 联调 NOT RUN | `im.sendText(recvID, text)` |
| 历史消息加载（分页） | PASS（编译） / 联调 NOT RUN | `im.history`（`startClientMsgID` + `count`），`isEnd` 判定 |
| 消息类型渲染（文本/图片/视频/语音/文件/位置/引用/合并/名片/自定义/通话记录/通知） | PASS（编译） / 联调 NOT RUN | `MessageContent.decode` 全部类型解码 + `MessageRenderers` Compose 渲染；视频 Media3、语音 MediaPlayer 进度、图片全屏预览（Coil）、文件系统下载、位置 geo Intent |
| **群聊消息发送** | **BLOCKED** | `im.sendText` 无 `groupID`；`SendMessage` 回调不可用。界面明确提示，输入区禁用群聊发送 |
| **图片/视频/语音/文件/位置发送** | **BLOCKED**（上传可用） | `SendMessage/SendMessageNotOss` 回调不可用；附件选择与 RustFS 上传（`/object/initiate_form_data` → 直传 → `/object/complete_form_data`）真实实现，发送被阻断并提示 |
| **引用/转发/合并转发** | **BLOCKED** | 需发送新消息，依赖带回调 `SendMessage`；历史收到的引用/合并消息可正常渲染 |
| **Reaction / 消息编辑** | **BLOCKED** | SDK/Server 协议无对应 API（`CapabilityNotes.REACTION_EDIT`） |
| **输入状态** | **BLOCKED** | `ChangeInputStates/GetInputStates` callback 式 API 未透传 |
| **标记未读** | **BLOCKED** | `MarkConversationMessageAsRead/SetConversation` callback 式未透传；未读分界仅在本地展示 |
| **单条已读回执** | **BLOCKED** | 协议无单条已读事件；footer 只显示 `发送中 / 服务端已接收 / 发送失败` |
| **删除会话** | **BLOCKED** | `DeleteConversationAndDeleteAllMsg/HideConversation` 回调式未透传；菜单显示缺口提示 |
| 好友列表 / 搜索 / 字母索引 | PASS（编译） / 联调 NOT RUN | `/friend/get_friend_list` |
| 好友申请 / 同意 / 拒绝 | PASS（编译） / 联调 NOT RUN | `/friend/get_friend_apply_list`、`/friend/add_friend`、`/friend/add_friend_response` |
| 服务端好友个性化（备注、特别关注、分组、标签） | PASS（编译） / 联调 NOT RUN | `/friend/update_friends`（remark / isPinned / ex{tags,groupName}） |
| 黑名单 | PASS（编译） / 联调 NOT RUN | `/friend/add_blacklist`、`/friend/remove_blacklist`、`/friend/get_black_list`（HTTP API 封装） |
| 群列表 / 群详情 / 成员列表 | PASS（编译） / 联调 NOT RUN | `/group/get_joined_group_list`、`/group/get_groups_info`、`/group/get_group_member_list` |
| 创建群 / 邀请 / 踢人 / 退群 / 解散 / 编辑群资料 | PASS（编译） / 联调 NOT RUN | 对应 `/group/*` HTTP API |
| 成员角色（管理员/取消管理员） | PASS（编译） / 联调 NOT RUN | `/group/set_group_member_info`（roleLevel 60/20） |
| **群主转让完整界面** | PASS（编译） / 联调 NOT RUN | `GroupDetailScreen`：群主点击成员 → “转让群主给该成员” → `AimConfirmDialog` 二次确认 → `/group/transfer_group {groupID, oldOwnerUserID, newOwnerUserID}` → 刷新群详情/成员角色；转让后本地角色与可管理操作同步更新 |
| 单聊语音/视频通话信令与媒体控制 | PASS（编译） / 联调 NOT RUN | AAR `rtc.startCall/acceptCall/rejectCall/cancelCall/endCall` + `media.microphone/camera/speaker/switchCamera/state` |
| 群通话（发起/邀请/接受/拒绝/加入/离开/结束/移出/参与者/上限 9） | PASS（编译） / 联调 NOT RUN | AAR `group.*`；参与者展示、邀请与移出 UI、服务端权限校验 |
| **LiveKit 视频画面渲染** | **BLOCKED** | `AIMMediaEngine` 未暴露 Room/Track/VideoRenderer；通话页显示限制说明，媒体开关与业务/媒体状态可用 |
| 本地消息通知 / 来电通知 | PASS（编译） / 联调 NOT RUN | `NotificationHelper` 渠道 `aim_messages`、`aim_incoming_calls`；`NotificationCoordinator` 监听 SDK 事件；Android 13 POST_NOTIFICATIONS 运行时请求 |
| **FCM 推送** | **BLOCKED** | 仓库无 `google-services.json` 且服务端未配置 FCM；本地通知不等于 FCM（`CapabilityNotes.FCM`） |
| 本地消息全文搜索 | **BLOCKED** | `SearchLocalMessages` callback 式未透传；`SearchScreen` 只搜索好友/群组/会话标题与最新预览并明示限制 |
| 主题（浅/深/跟随系统） | PASS（编译） / 联调 NOT RUN | `SettingsStore.themeMode` + `AimTheme` |
| 多账号切换 | PASS（编译） / 联调 NOT RUN | `AuthRepository.switchAccount` + `ProfileViewModel` 账号列表 |
| Token 刷新 | **BLOCKED** | Server 无用户 Token 刷新接口；支持手动“更新 Token”并经 `/user/get_users_info` 校验、`sdk.setToken` 生效 |
| 账户资料编辑 | PASS（编译） / 联调 NOT RUN | `/user/update_user_info` + 本地会话资料更新 |
| 缓存/下载管理（SDK CacheManager/DownloadManager） | **BLOCKED** | AAR 无公开 API；资源加载用 Coil/Media3/系统 DownloadManager，应用内存储受 dataDir 管理 |
| 单元测试 / Compose UI 测试文件 | PASS（构建/单测执行） | 见 `docs/TESTING.md`；Compose UI 测试已编译但未在模拟器执行（NOT RUN） |

## 3. 说明

- 表中“PASS（编译）/ 联调 NOT RUN”表示代码真实调用了对应 SDK/HTTP API，工程已成功编译并产出 APK，但受本机环境/时间/服务状态限制未完成模拟器或真机端到端联调；验收时不应将其等同于已验证通过。
- 所有 **BLOCKED** 项均为 AAR 或 Server 的真实接口缺口，客户端仅在 UI 中友好提示，不提供假数据/假成功。