# AIM Android 移动端音视频、通知、二维码与通话体验整改报告

- 工程：`D:\temp\im\chat`（应用包名 `com.alsoapp.im`）
- 分支 / 基线提交：`main` / `a55d506`（工作区包含既有未提交修改，全程未回滚、未提交、未推送）
- 版本：`versionName = 26.12.1-beta`，`versionCode = 1`
- 日期：2026-12-17
- 最终状态：**AIM_ANDROID_CALL_UX_PARTIAL**
- 附加标记：**DEVICE_RUNTIME_UNVERIFIED**（构建期间 `adb devices` 无在线设备，未能执行本轮真机运行测试）

## 1. 总览与结论

| 范围 | 客户端实现 | 自动化验证 | 实际状态 |
| --- | --- | --- | --- |
| 通知架构、消息通知、来电/通话中通知、通知渠道 | 已完成 | 单元测试 + 编译/Lint；设备测试代码已编写 | 设备运行未验证 |
| `message.wav` / `live.wav` 与 AudioFocus/路由 | 已完成 | 资源打包校验 + 协议/状态单测 | 设备播放/焦点切换未验证 |
| 后台消息接收与 FCM | 仅进程存活时的本地通知；FCM 未接入 | 无 | **BLOCKED**（缺 Firebase/服务端推送） |
| 个人二维码 / 扫码添加好友 | 页面、协议校验、入口已完成；不生成伪二维码 | QrProtocol 单测 8 项通过 | **BLOCKED**（缺 SDK/Server 二维码签发与解析接口） |
| 群二维码 / 扫码入群 | 页面入口、协议校验已完成；入群接口未暴露 | QrProtocol 单测通过 | **BLOCKED**（缺 SDK/Server 接口与 `joinGroup`） |
| 通话状态机、断开同步、幂等清理、计时 | 已完成 | CallStateRules 单测 8 项通过 | 设备双端联调未验证 |
| 微信风格通话 UI、LiveKit 渲染 | 已完成 | 编译/Lint；Compose 测试代码已编写 | 设备渲染/摄像头未验证 |
| Debug / Release APK / AAB 构建 | 成功 | Release R8 + 资源压缩通过 | 构建产物见第 17 节 |

本次未修改 AIM Server、已发布 SDK AAR 与 `core/aim-sdk` 依赖，也未在 Android 端引入 SDK Go 源码、反射、Fake Repository 或 Mock 业务事件。对 SDK/Server 缺少的能力，客户端明确阻断并记录缺口，不伪造成功。

---

## 2. 当前通知架构

事件来源与处理链：

1. `AimSdkManager` 连接状态与事件（`MessageReceived`、`rtc.call.incoming`、`rtc.group.call.incoming`、`rtc.call.accepted` / `rejected` / `canceled` / `ended` / `timeout`、`rtc.call.left` 等）。
2. `NotificationCoordinator`（`core/notification`）统一消费真实 SDK 事件：
   - 通过 `AimAppState` 判断前后台及当前聊天会话；
   - 通过 `SettingsStore` 读取通知开关、免打扰、消息声音、通知预览、会话静音；
   - 调用 `NotificationHelper` 发通知，调用 `AimSoundPlayer` 播 App 内提示音/来电铃声。
3. `NotificationHelper`：
   - 建立 Android 8+ 通知渠道；
   - 按账号 tag 隔离通知（`aim:{accountID}`），按会话聚合 `InboxStyle`；
   - 点击通知通过 `PendingIntent` 打开 `MainActivity`，附带 `aim_account_id`、`conversationID` 或 `openCall`，由 `MainActivity` 等待会话恢复并校验账号后再导航；
   - 登出/连接关闭/KICKED/TOKEN_EXPIRED 时清理该账号全部通知（使用缓存的上一个已连接账号 ID，避免登出后 `currentUserID()` 已为空导致清理失败）。
4. `MainActivity` 路由：
   - 记录/清除 `AimAppState.currentConversationID`；
   - 聊天页面处于前台时清除该会话通知；
   - 解析通知启动载荷并做一次性导航，防止旧通知跳到错误账号/会话。
5. `AimCallForegroundService`：
   - 通话建立后启动前台服务，使用 ongoing 通知展示通话对象、状态和每秒更新的时长；
   - 提供返回通话页面和挂断操作。

消息通知规则：
- 只处理真实 `MessageReceived` 新消息事件，忽略自己发送的消息；
- 当前正在查看的会话不弹通知、不播提示音；
- 免打扰会话、关闭消息声音、会话静音时走静音渠道或静默处理；
- 后台由通知渠道播放 `message.wav`；前台由 `AimSoundPlayer` 播放，同时通知走静音渠道或抑制，避免声音叠加；
- 关闭“通知预览”时通知正文改为通用提示，不展示消息内容；
- 同一会话更新已有通知（InboxStyle 聚合），不再使用 `setOnlyAlertOnce(true)`，确保后台同会话后续新消息仍正常提醒。

来电与本机操作：
- 收到真实来电事件后启动 `live.wav` 循环铃声（按 `callID` 去重）并发布高优先级来电通知；
- 通知“接听”通过 `PendingIntent` 进入 `MainActivity`（`CallActionReceiver.ACTION_ACCEPT_CALL`），等待会话恢复并校验账号与当前真实来电后再执行 accept；
- 通知“拒绝”通过 `CallActionReceiver` 广播转 `CallRepository`，同时校验账号、当前真实来电；
- 接听、拒绝、主叫取消、超时、结束、登出均立即停止铃声并取消来电通知；
- 进程存活时由 SDK 真实事件触发本地通知；进程被系统杀死或 App 被强制停止后无法收到本地事件（见第 5 节 FCM 缺口）。

---

## 3. `message.wav` 与 `live.wav` 使用情况及 AudioFocus

### 3.1 资源

| 文件 | 路径 | 大小 | 格式 | 时长 | SHA-256 前缀 |
| --- | --- | --- | --- | --- | --- |
| `message.wav` | `app/src/main/res/raw/message.wav` | 80,044 bytes | PCM 16-bit / 22,050 Hz / 双声道 | 约 0.91 s | `99197D9D58F0928F` |
| `live.wav` | `app/src/main/res/raw/live.wav` | 190,044 bytes | PCM 16-bit / 11,025 Hz / 双声道 | 约 4.31 s | `063755488B1356BB` |

两文件来自用户附件 `C:\Users\liaoz\Downloads\message.wav` / `live.wav`，复制后文件名全小写，已确认打入 Debug APK（`res/raw/message.wav`、`res/raw/live.wav`）。

### 3.2 播放规则（`core/common/AimSoundPlayer.kt`）

- `message.wav`：
  - 仅在真实新消息事件触发，不在会话列表刷新时播放；
  - 短去重窗口防止事件突刺重复播放；
  - 当前前台会话、免打扰会话、用户关闭消息声音时不播放；
  - 播放器在 MainHandler 上执行，不在 SDK 回调线程直接操作；
  - 用户关闭消息声音后前台不播放，后台通知使用静音渠道。
- `live.wav`：
  - 仅作为语音/视频来电铃声，使用 `MediaPlayer.create()`（同步准备完成）后直接循环播放；
  - 按 `callID` 去重，同一 `call_id` 不会启动多个播放器，重复来电事件不会重启；
  - 接听、拒绝、取消、超时、结束、登出时立即停止并释放；
  - 不混入 LiveKit 音频轨道，不影响通话媒体声音；
  - 资源缺失时不创建静音文件冒充，直接跳过并记录异常。

### 3.3 音频焦点与路由（`core/common/CallAudioController.kt`）

- 来电铃声播放前请求 `AUDIOFOCUS_GAIN_TRANSIENT`（Android 8+ 带 AudioFocusRequest），结束/释放时归还；
- 接听后切换到 `MODE_IN_COMMUNICATION`；
- API 31+ 使用 `AudioManager.setCommunicationDevice()` 在扬声器 / 有线耳机 / 蓝牙耳机（SCO 优先） / 听筒之间选择路由；
- 结束通话后恢复 `MODE_NORMAL` 并释放通信设备选择与音频焦点；
- 避免重复请求/释放：播放器内维护 `focusHeld`，控制器内按状态切换；
- 与 SDK 内部已设置的 `MODE_IN_COMMUNICATION` / 旧版 AudioFocus 兼容，结束时做兜底恢复。

---

## 4. Android 通知渠道

| 渠道 ID | 名称 | Importance | 声音 | 用途 |
| --- | --- | --- | --- | --- |
| `aim_messages_sound` | 消息通知（含提示音） | HIGH | `res/raw/message.wav`（经 `android.resource://` URI） | 后台新消息提醒 |
| `aim_messages_silent` | 消息通知（静音） | HIGH | 无 | 前台已播放 App 内提示音 / 静音设置 / 免打扰 / 当前会话抑制 |
| `aim_calls` | 来电通知 | HIGH | 无（铃声由 `AimSoundPlayer` 播 `live.wav`，渠道保留振动） | 未接来电高优先级通知，带接听/拒绝 |
| `aim_active_call` | 通话中 | LOW | 无 | 通话前台服务 ongoing 通知 |

适配说明：
- Android 13+ 在运行期请求 `POST_NOTIFICATIONS`（已有流程）；
- Android 8+ 统一使用 `NotificationChannel`；如用户已在系统设置中修改渠道行为，系统设置优先；
- 未使用不合规的全屏通知绕过；后台来电展示高优先级 heads-up / 通知操作，不强弹全屏 Activity；
- 通知 PendingIntent 使用 requestCode 区分接听/拒绝/打开，并校验账号与 `callID`，过期/取消呼叫不可接听。

---

## 5. 后台消息接收机制与 FCM 配置缺口

| 场景 | 当前行为 | 限制/预期 |
| --- | --- | --- |
| App 前台 | SDK WebSocket 实时事件 → 前台提示音 + 静音通知/会话内刷新 | 已实现 |
| App 后台（进程存活） | SDK 事件仍到达 → 通知渠道 + `message.wav` / `live.wav` / 前台服务 | 受系统后台限制，MIUI 等厂商可能限制后台网络或杀进程 |
| 锁屏（进程存活） | 通知正常展示；隐私预览关闭时隐藏正文 | 已实现 |
| App 切后台 / 电话占用 | 依赖 SDK 连接与系统后台策略 | 未做无限后台 Service 伪装推送 |
| 进程被系统回收 | **无法接收本地 SDK 事件**，无通知 | **BLOCKED**：需 FCM/厂商推送 |
| App 被用户强制停止 | Android 禁止应用接收推送/后台服务，需用户手动重新打开 | 系统限制，无法绕过 |
| 网络断开后恢复 | SDK 重连后补发/新事件；通知链路继续工作 | 依赖 SDK 重连状态机 |

FCM 现状：工程中**没有** `google-services.json`、没有 Firebase Gradle 插件与 `firebase-messaging` 依赖、没有 `FirebaseMessagingService`、服务端也没有推送 token 注册与下行协议。因此本次**不声称**“后台消息通知已完整实现”，只完成客户端可独立完成的通知接收适配。

要达到可靠的进程被杀后台通知，需要补齐：
1. Firebase 项目与 `google-services.json` 放入 `app/`；Gradle 增加 Google Services 插件与 `com.google.firebase:firebase-messaging`。
2. 新增 `FirebaseMessagingService`：
   - `onMessageReceived` 将 FCM data 转换为本地通知（复用 `NotificationHelper` 渠道/账号隔离）；
   - `onNewToken` 上报 Server。
3. Server 侧：
   - 设备 token 绑定接口（账号、设备、平台）；
   - 新消息/来电时向离线或后台设备推送 data 消息（含 `type`、`accountID`、`conversationID`、`callID`、`senderName`、摘要、`video`/`groupCall` 等）；
   - 推送与本地 SDK 事件去重，避免前台重复通知。
4. Android 13+ 目标设备需开启通知权限；MIUI 等还需系统级自启动/后台运行策略允许。

---

## 6. 通话前台服务

`core/rtc/CallForegroundService.kt`：
- 通话进入有效状态（呼叫中/连接中/通话中/重连中）后启动前台服务；
- 通知渠道 `aim_active_call`（LOW、静音），展示对方/群名称、状态文案（正在呼叫 / 正在连接 / 通话中，接通后每秒更新 `MM:SS` / `HH:MM:SS`）；
- 内容点击返回通话页面（`openCall`）；提供挂断 action（`CallActionReceiver.ACTION_END_CALL`），由 `CallRepository` 校验后执行；
- 按已授予权限构建 foregroundServiceType（`microphone` / `camera`），Android 14+ 类型不匹配或启动失败时捕获异常并安全停止服务，避免崩溃；
- 通话页面退出（返回桌面/切页面）不会结束通话，前台服务通知保持；本地或远端结束通话后停止服务；
- 通话结束后释放播放器、LiveKit Room、摄像头/麦克风、监听器与通知。

---

## 7. 个人二维码协议与扫码添加好友

### 7.1 页面与入口

- 个人页/个人资料页新增“我的二维码”入口；
- 个人二维码页展示头像、昵称、AIM ID，居中大二维码区域及扫一扫入口；
- 由于缺少服务端二维码签发接口，**不生成伪二维码**，保存/分享功能禁用并明确提示“服务端二维码能力未配置”。

### 7.2 客户端协议校验（`core/common/QrProtocol.kt`）

支持的新协议 envelope：

```
aim-qr://v1/{user|group}?token=<不透明随机标识>&sig=<服务端签名>[&exp=<epoch-ms>]
```

校验规则：
- 必须为 `aim-qr://v1/user` 或 `aim-qr://v1/group`；
- 拒绝旧版 `aim://user/<id>` / `aim://group/<id>`（明文暴露内部 ID，无服务端签名）；
- 拒绝敏感字段（`userID`、`uid`、`phone`、`mobile`、`password`、`md5` 等）；
- `token` 长度至少 16 且不能为纯数字；
- 禁止 32 位十六进制 MD5 token；
- `sig` 至少 16 字符，缺少签名即拒绝；
- `exp` 为 epoch 毫秒，过期或非法值拒绝；
- 客户端不把解析结果当作身份证明，必须经服务端 resolve 验证。

### 7.3 扫码添加好友流程与阻断

已实现流程：
1. 扫一扫使用真实相机预览 + 权限申请 + 扫描框/手电筒（弱光提示）+ 重复结果防抖；
2. `QrProtocol.parse` 校验格式，旧版/无效二维码提示原因；
3. 识别为合法用户二维码后，因 SDK/Server 缺少 resolve 接口，阻断跳转并说明所需接口，不伪造成“扫码成功”。

需要的 Server/SDK 能力（当前缺失）：
- Server：
  - `POST /api/qr/user`（或等价）签发个人二维码（支持长期公开邀请标识与可撤销/刷新、临时邀请有效期）；
  - `POST /api/qr/resolve` 校验 `token+sig+exp` 并返回目标用户公开资料；
  - 好友申请接口复用现有真实好友申请链路（不能扫码直接加好友）。
- SDK Core：
  - `createUserQrCode()` / `resolveQrCode(payload)`（或等价公开 API）及对应模型与错误码。

后续扫码成功后交互（已预留页面/状态流）：展示对方资料 → 确认添加 → 调用真实好友申请接口 → 展示申请结果；扫描自己给出提示；已是好友展示好友关系与发消息入口；已申请展示申请状态。

---

## 8. 群聊二维码与扫码入群

- 群资料页新增“群二维码”入口（仅群成员可见入口），群二维码页展示群头像、群名称、二维码区域、状态说明、保存/分享（当前禁用）与扫一扫入口；
- 不直接使用群数据库 ID 作为加入凭证；
- `QrProtocol` 对群二维码使用同一 `aim-qr://v1/group?...` 安全 envelope 校验并拒绝旧版明文格式；
- 因缺少服务端群二维码签发与 join-by-QR 校验接口，客户端不伪造二维码/入群结果，页面明确提示能力未配置。

所需 Server/SDK 能力（当前缺失）：
- Server：
  - 群二维码签发/刷新/撤销接口（返回不透明邀请标识或签名数据与有效期）；
  - 扫码校验与入群接口：校验群存在、是否解散、邀请码有效/过期/撤销、是否允许扫码加入、群人数上限、是否已在群内、是否需要管理员审核、邀请权限限制；
  - `join_group` 结果需区分：直接加入成功 / 等待管理员审核 / 已是群成员 / 群不存在 / 邀请码过期 / 已撤销 / 群已满 / 无权限。
- SDK Core：
  - 群二维码创建/解析 API；
  - 公开 `joinGroup` / `joinGroupByQr` API（核查发现 `aim-server/internal/api/router.go` 存在 `POST /group/join_group`，但 Android SDK `ImApi` 未公开 `joinGroup`，仅有 `JoinByQRCode = 4` 常量，无法从 AAR 调用）。

扫码入群 UI 流程已预留：解析 → 服务端验证 → 展示群头像/名称/人数（真实数据存在时）/加入方式 → 用户确认 → 调用真实接口 → 按结果进入群聊或群资料页。当前只完成协议校验与阻断，**未伪造入群测试通过**。

---

## 9. 通话状态机、断开同步与幂等清理

### 9.1 状态机（`core/rtc/CallStateRules.kt`）

状态：`IDLE`、`OUTGOING`、`INCOMING`、`RINGING`、`CONNECTING`、`CONNECTED`、`RECONNECTING`、`ENDING`、`ENDED`、`FAILED`。

| 状态 | 进入条件 | 退出/转换 |
| --- | --- | --- |
| IDLE | 无活动通话 | 发起呼叫 → OUTGOING；收到来电 → INCOMING/RINGING |
| OUTGOING | 本地发起呼叫，等待服务端/对方 | 服务端 accepted → CONNECTING；拒绝/取消/超时/结束 → ENDING/ENDED/FAILED |
| INCOMING / RINGING | 收到真实来电 invite | accept → CONNECTING；reject/cancel/timeout/end → ENDING/ENDED/FAILED |
| CONNECTING | 服务端已 accepted，但媒体未满足连接条件 | LiveKit 房间已连接 + 远端参与者满足条件 → CONNECTED；失败 → ENDING/FAILED |
| CONNECTED | accepted + LiveKit `Room.State.CONNECTED` + 单人远端参与者存在（群通话为房间连接） | 短暂断网 → RECONNECTING；本地/远端结束 → ENDING；失败 → FAILED |
| RECONNECTING | 已连接后短暂断流/重连中 | 恢复 → CONNECTED；服务端明确结束或房间断开 → ENDING/ENDED/FAILED |
| ENDING | 任一可信结束触发，立即进入 | 异步完成服务端结束/清理后 → ENDED 或 FAILED |
| ENDED / FAILED | 最终态，每个 callID 只落一次 | 清理/延迟移除 → IDLE |

派生规则：`derivePhase` 要求服务端 accepted 且媒体满足条件才进入 CONNECTED，禁止从点击拨打/创建 call/响铃/点击接听直接进入计时；单人通话要求 LiveKit 房间连接且存在远端参与者，群通话要求房间连接。

### 9.2 断开来源与优化

覆盖来源：主叫主动挂断、被叫主动挂断、拒绝、取消、退出 LiveKit 房间、LiveKit 房间断开/连接失败、对方网络断开、本地网络断开、Token 失效、服务端结束、App 进程退出、超时、多端接听结束。

此前 A/B 断开延迟的代码层根因（基于代码审计）：
1. 之前主要依赖周期轮询/服务端状态，电话 UI 未即时消费 SDK 终态事件；
2. 仅监听 Server 或仅监听 LiveKit 的路径不完整，缺少业务终态与媒体断开的双路径幂等桥接；
3. 本地挂断等待服务端返回后才更新页面，且未立即断开 LiveKit/停采集/停铃声；
4. Repository 缓存旧通话状态、协程任务未及时取消，存在重复事件互相覆盖；
5. 通话结束后资源释放与通知/前台服务取消不同步。

本次优化：
- **本地断开立即响应**：点击挂断/取消/拒绝后 UI 立即进入 ENDING，禁止重复挂断；立即停止本地铃声、断开本地 LiveKit `Room.disconnect()`、恢复音频路由、停止前台服务；Server 结束请求异步执行且不阻塞 UI；约 120 ms 后进入 ENDED/FAILED 并记录历史，约 1.3 s 后清理。
- **远端断开尽快同步**：
  - 监听 SDK 真实终态事件（`rejected`/`canceled`/`ended`/`left` 等）立即驱动 ENDING/ENDED/FAILED；
  - 同时监听 LiveKit `RoomEvent.Disconnected`、`FailedToConnect`、`ParticipantDisconnected`（单人远端离开即结束）、`Reconnecting`/`Reconnected`、`ParticipantConnected`、Track 事件及本地 Participant 事件；
  - 350 ms 媒体快照刷新 + 1.2 s 服务端补偿轮询作为兜底，不作为主响应路径；
  - 两条路径统一幂等，重复事件不重复跳转/清理。
- **短暂网络波动**：LiveKit 短暂 `Reconnecting` 进入 RECONNECTING 不结束通话；收到服务端明确结束事件或房间真正断开/失败才结束。
- **幂等与资源清理**：`finalizedCallIDs` / `recordedCallIDs` 确保每个 `callID` 只执行一次最终结束和一次历史记录；终态后取消轮询与 Room 事件收集协程；释放播放器、Room、摄像头/麦克风、监听器、前台服务；退出通话页面不等于结束通话；多账号/多设备按当前登录账号校验隔离。

---

## 10. 通话计时规则

- 禁止从点击拨打、服务端创建 `call_id`、收到来电、响铃、点击接听但媒体未建立等时间点开始计时。
- 进入 CONNECTED 条件：服务端确认 accepted + LiveKit 房间连接 +（单人）远端参与者已连接；群通话以房间连接且 accepted 后首个有效连接作为开始。
- 计时锚点：优先使用服务端统一时间（当前为 `answeredTime`/`startedAt`），换算为本地单调时钟 `connectedMonoBase`，UI 用单调时钟差值计时，避免系统时间调整导致跳动；服务端未提供时间时从真实媒体连接完成时的单调时钟开始。
- 格式：不足 1 小时 `MM:SS`，超过 1 小时 `HH:MM:SS`；进入最终态停止计时，显示最终时长并清理计时任务；历史与通话消息使用服务端统一开始/结束时间。

**协议缺口**：核查 `aim-server/internal/rtc/service.go` 仅记录接听时间 `answered_time=time.Now()`，没有媒体连通后的 `connected_at` 字段与事件。当前只能以服务端 accepted 加本地真实 LiveKit 连接作为门控，双方开始计时可能存在秒级差异。需要 Server 增加：
- 通话记录/事件的 `connected_at`（双方媒体真正连接后由服务端统一确认并广播，如 `rtc.call.connected`）；
- SDK 公开事件/字段携带该时间，客户端按统一 `connected_at` 锚定双方计时；
- 多人通话以首个满足连接条件的成员确认时间作为群组 `connected_at`，后续加入/离开不重置。

---

## 11. 视频通话 UI 改造与 LiveKit 渲染

### 11.1 微信风格改造（`feature/calls/CallScreen.kt`）

- 一对一视频主界面：
  - 顶部仅保留对方昵称、通话状态/计时；隐藏 `call_id`、Room 名、Participant ID、Token、网络调试数据与无关标签；
  - 远端视频 `SurfaceViewRenderer` 使用 `SCALE_ASPECT_FILL` 占满主区域并正确裁剪不拉伸；无远端视频轨道或摄像头关闭时展示头像+昵称，不冒充视频画面；轨道恢复后自动重绑恢复画面；
  - 本地视频小窗支持拖动定位、点击翻转摄像头；本地摄像头关闭显示头像/简洁占位；
  - 底部仅保留核心控制：麦克风、摄像头、翻转、扬声器/听筒切换、群通话邀请（如适用）、挂断；挂断按钮高对比突出；控制不阻塞界面。
- 语音通话：仅头像、昵称、状态、计时、麦克风、扬声器/听筒、挂断，不显示视频布局。
- 来电界面：头像、昵称、语音/视频来电标识、接听/拒绝，去除技术状态。
- 异常状态仅显示必要文案：正在连接、网络重连中、对方已离开、通话已结束、连接失败；终态隐藏控制栏并在显示最终时长后自动返回。
- 群视频通话：2 列视频宫格，本地视频独立小窗，成员加入/退出平滑更新，控制栏保持简洁。
- 结束页面不会长期保留过期 CONNECTING 状态。

### 11.2 LiveKit 渲染专项检查

- 确认使用 LiveKit `io.livekit:livekit-android:2.4.0` 公开 API：`Room.state`、`Room.events.events`、`Room.localParticipant`、`Room.remoteParticipants`、`Room.disconnect()`、`Room.initVideoRenderer()`；
- `LiveKitVideoSurface` 显式初始化/释放 `SurfaceViewRenderer`，按 Compose 生命周期与 Track 订阅状态 add/remove 渲染器；
- 监听 `TrackPublished` / `TrackSubscribed` / `TrackUnpublished` / `TrackUnsubscribed` / `ParticipantConnected` / `ParticipantDisconnected` / `Reconnecting` / `Reconnected` / `Disconnected` / `FailedToConnect`；
- 确认此前 `AIMMediaEngine` 公开的 `currentRoom()`、`localParticipant()`、`remoteParticipants()`、`localVideoTrack()`、`remoteVideoTracks()` 等 API 已在当前 AAR 中使用；未通过反射访问 SDK 内部对象；
- 未发现并修复“只靠静态头像冒充视频成功”的实现：头像仅在无视频轨道/关闭摄像头时展示，轨道到达后绑定真实 `SurfaceViewRenderer`；
- 实际摄像头/远端画面在本轮因无在线设备未做真机视觉验证（见第 12 节）。

---

## 12. 通知与通话生命周期场景预期与验证状态

所有场景均受 **DEVICE_RUNTIME_UNVERIFIED** 限制：代码路径已实现并由编译/单测覆盖核心规则，但无在线设备，以下为预期行为与当前验证状态。

| 场景 | 预期结果 | 本轮验证 |
| --- | --- | --- |
| App 前台收到消息 | 当前会话内静默刷新；其他会话按设置前台提示音+静音通知，无叠加 | 代码审计 + 单测；真机未验证 |
| App 后台收到消息 | 通知渠道提醒并播放 `message.wav`；按会话聚合、可点击进入 | 代码审计；真机未验证 |
| App 锁屏收到消息 | 按通知预览设置显示/隐藏正文；声音遵循设置 | 代码审计；真机未验证 |
| App 后台收到语音/视频来电 | 高优先级通知 + `live.wav` 循环铃声，展示来电人/类型，接听/拒绝操作 | 代码审计；真机未验证 |
| 来电后切换其他 App | 铃声/通知保持直至接听/拒绝/取消/超时 | 代码审计；真机未验证 |
| 通话中按 Home | 通话保持，ongoing 通知与前台服务存活，页面可返回 | 代码审计；真机未验证 |
| 通话中锁屏 | 通话保持，通知/服务按系统策略运行 | 代码审计；真机未验证 |
| 通话中返回桌面 | 同按 Home，不结束通话 | 代码审计；真机未验证 |
| 通话中切换听筒/扬声器 | `CallAudioController` 切换通信设备路由 | 代码审计；真机未验证 |
| 通话中插入蓝牙耳机 | API 31+ 选择蓝牙通信设备，否则系统路由 | 代码审计；真机未验证 |
| 通话中网络断开 | 短暂断网进入 RECONNECTING，不立即结束；恢复后回 CONNECTED | 单测覆盖状态规则；真机未验证 |
| 通话中对方挂断 | 通过服务端终态事件和 LiveKit 断开事件尽快进入 ENDING/ENDED | 单测 + 代码审计；双端真机未验证 |
| 通话中本地挂断 | 立即 ENDING，断媒体/停铃声/停服务，异步通知 Server，最终 ENDED | 单测 + 代码审计；真机未验证 |
| 通话页面退出后重新进入 | 活动通话仍在，重新打开可恢复通话 UI 与计时 | 代码审计；真机未验证 |
| 进程被系统回收 | 无本地 SDK 事件，无法本地通知/保持通话；需 FCM 与系统策略 | **BLOCKED**（见第 5 节） |

---

## 13. 修改文件清单

新增：
- `core/common/src/main/java/com/aim/core/common/AimAppState.kt`
- `core/common/src/main/java/com/aim/core/common/AimSoundPlayer.kt`
- `core/common/src/main/java/com/aim/core/common/CallAudioController.kt`
- `core/common/src/main/java/com/aim/core/common/CallActionReceiver.kt`
- `core/common/src/main/java/com/aim/core/common/QrProtocol.kt`
- `core/common/src/test/java/com/aim/core/common/QrProtocolTest.kt`
- `core/rtc/src/main/java/com/aim/core/rtc/CallStateRules.kt`
- `core/rtc/src/test/java/com/aim/core/rtc/CallStateRulesTest.kt`
- `app/src/main/java/com/alsoapp/im/QrScreens.kt`
- `app/src/main/res/raw/message.wav`
- `app/src/main/res/raw/live.wav`
- `app/src/androidTest/java/com/alsoapp/im/AimNotificationResourcesTest.kt`
- `app/src/androidTest/java/com/alsoapp/im/IncomingCallUiTest.kt`
- `docs/reports/AIM_ANDROID_CALL_NOTIFICATION_QR_UX.md`

重写/修改：
- `core/notification/src/main/java/com/aim/core/notification/NotificationHelper.kt`
- `core/notification/src/main/java/com/aim/core/notification/NotificationCoordinator.kt`
- `core/notification/build.gradle.kts`
- `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt`
- `core/rtc/src/main/java/com/aim/core/rtc/CallForegroundService.kt`
- `core/rtc/build.gradle.kts`
- `core/storage/src/main/java/com/aim/core/storage/SettingsStore.kt`
- `core/model/src/main/java/com/aim/core/model/Models.kt`（新增二维码/通话 `connected_at` 能力缺口说明常量）
- `feature/calls/src/main/java/com/aim/feature/calls/CallScreen.kt`
- `feature/calls/src/main/java/com/aim/feature/calls/CallViewModel.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileViewModel.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileInfoScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/NotificationSettingsScreen.kt`
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailScreen.kt`
- `app/src/main/java/com/alsoapp/im/AimApplication.kt`
- `app/src/main/java/com/alsoapp/im/AppViewModel.kt`
- `app/src/main/java/com/alsoapp/im/MainActivity.kt`
- `app/src/main/java/com/alsoapp/im/ScanScreen.kt`
- `app/src/main/AndroidManifest.xml`

说明：工作区中还存在此前历史任务遗留的未提交修改与新增文件，未回滚、未覆盖；`core/aim-sdk/libs` AAR/jniLibs 与 Server 源码未由本次任务修改。

---

## 14. 自动化测试与构建结果

| 检查项 | 结果 | 证据/说明 |
| --- | --- | --- |
| `:core:common:testDebugUnitTest` | 通过 | `AimFormatTest` 3 + `QrProtocolTest` 8 = 11 tests，0 failures |
| `:core:rtc:testDebugUnitTest` | 通过 | `CallStateRulesTest` 8 tests，0 failures |
| `:app:compileDebugAndroidTestKotlin` | 通过 | 新测试类编译通过，含 Compose 来电 UI 与资源/渠道测试 |
| `:app:lintDebug` | 通过 | **0 errors, 3 warnings**（`OldTargetApi`；`live.wav`/`message.wav` 因通过 `getIdentifier`/资源名加载被静态检查标记 UnusedResources，非实际未使用） |
| 全工程 `testDebugUnitTest` | 通过 | 6 个测试套件共 **34 tests，0 failures / 0 errors**（aim-sdk 事件 8、common 11、model 7、rtc 8）；app 模块无本地单测源 |
| `:app:assembleDebug` | 成功 | `app-debug.apk` |
| `:app:assembleRelease` | 成功 | R8 + 资源压缩通过，产物为未签名 APK（工程未配置 release signingConfig） |
| `:app:bundleRelease` | 成功 | `app-release.aab` |
| 真机 instrumentation / Compose UI 运行 | 未执行 | `adb devices` 无在线设备，标记 **DEVICE_RUNTIME_UNVERIFIED** |

已编写但未在设备执行的测试：
- `MainFlowSmokeTest`、`UiComponentsTest`（既有 Compose UI 测试）；
- `IncomingCallUiTest`（来电覆盖层仅展示昵称/来电类型/接听/拒绝）；
- `AimNotificationResourcesTest`（`message.wav`/`live.wav` 存在且为合法 WAV/预期大小；通知渠道创建及来电渠道高优先级静音；旧版二维码协议拒绝）。
- 音频实际播放、AudioFocus 切换、通知栏展示、相机扫码、二维码保存/分享、LiveKit 视频画面、双机挂断延迟、后台/锁屏通话等场景因无设备未完成真机验证。

构建过程问题处理记录：
- 首次 `:app:hiltJavaCompileRelease` 失败：`app/build/generated/hilt/component_sources/release` 残留旧包名 `com.aim.android.AimApplication` 的生成文件。清理该旧构建产物目录后重新构建成功；未修改源码包名逻辑。

---

## 15. Server / SDK / Firebase 依赖缺口

| 缺口 | 影响 | 需要的后端/SDK 支持 |
| --- | --- | --- |
| 二维码签发/解析 API 缺失 | 无法生成真实可扫个人/群二维码，无法服务端验证扫码添加好友/入群 | Server 提供二维码签发、撤销/刷新、解析校验、扫码入群接口；SDK Core 公开对应 API 与错误码 |
| Android SDK 未公开 `joinGroup` | 即使客户端拿到群二维码也无法调用真实入群接口 | 在正式 AAR 中公开 `joinGroup` / `joinGroupByQr`；当前仅有 `JoinByQRCode = 4` 常量 |
| 通话 `connected_at` 缺失 | 无法保证双方计时完全一致，仅能用 accepted + 本地媒体连接门控 | Server RTC 记录并广播媒体连通后的 `connected_at` / `rtc.call.connected`；SDK 暴露该字段/事件 |
| FCM 未配置 | 进程被杀后收不到后台消息/来电推送，通知仅进程存活时可靠 | Firebase 项目、`google-services.json`、`firebase-messaging`、`FirebaseMessagingService`、设备 token 上报接口、Server 推送与去重 |
| 真机不在线 | 运行期行为未做本轮真机验证 | 连接 Android 设备后执行 instrumentation/Compose UI 测试与双机通话实测 |
| Release 签名未配置 | Release APK/AAB 未签名，仅用于构建验证 | 提供正式 keystore 与 signingConfig 后重新打包 |

---

## 16. 测试矩阵状态

| 类别 | 项 | 状态 |
| --- | --- | --- |
| 音频 | `message.wav` 资源存在、格式/大小、播放器初始化 | 单测/资源校验通过；真机播放未验证 |
| 音频 | `live.wav` 去重、接听/拒绝/取消/超时/结束停铃、释放 | 代码实现 + 资源校验；真机未验证 |
| 音频 | AudioFocus/路由（听筒/扬声器/蓝牙/有线/恢复） | 代码实现；真机未验证 |
| 通知 | 前台/后台/锁屏、点击跳转、聚合、免打扰、隐私预览、渠道 | 代码实现 + 渠道测试代码已编写；设备未执行 |
| 二维码 | 个人/群页面、协议 v1 校验、旧格式/敏感字段/MD5/过期拒绝 | 8 项单测通过 |
| 二维码 | 真实生成/保存/分享/扫码添加好友/扫码入群/过期/人数上限/无权限 | **BLOCKED**（缺 Server/SDK 接口，不伪造通过） |
| 通话 | 状态机/门控/RECONNECTING/计时格式/最终时长 | 8 项单测通过 |
| 通话 | 主叫/被叫/拒绝/取消/双方挂断/LiveKit 断开/网络抖动/Token 失效/多人 | 代码实现；双机真机未验证 |
| 视频 UI | 精简布局、本地小窗、控制区、语音/群聊布局 | Compose 测试代码已编写并编译；设备未执行 |
| 视频 UI | 远端/本地视频真实渲染、翻转摄像头、前后台恢复 | 代码实现 + LiveKit 公开 API 核查；真机未验证 |
| 构建 | Kotlin 编译、单测、AndroidTest 编译、Lint、Debug/Release APK、AAB | 通过（见第 14 节） |
| 真机 | 安装、运行、通知/铃声/通话/扫码/视频 | **DEVICE_RUNTIME_UNVERIFIED** |

---

## 17. 最终构建产物与版本

| 产物 | 大小 | SHA-256 | 备注 |
| --- | --- | --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | 153,852,528 bytes | `AED222F2AD2A5A6408E6891715DE13A079EAA247841859E0ABE30D444DB65904` | 已校验包含 `res/raw/message.wav`、`res/raw/live.wav` |
| `app/build/outputs/apk/release/app-release-unsigned.apk` | 106,779,853 bytes | `7953E80896128BD38A55A2B4AE28062E556F836E0A4BAA89F5208622FC794EBC` | 未签名（无 release signingConfig），R8 + shrinkResources 通过 |
| `app/build/outputs/bundle/release/app-release.aab` | 73,371,133 bytes | `F2C625F2DD3C9562860458C9F5E0DE49C03E92ED4C214D5BD7B3B6E2E6FECD02` | Release AAB |

版本信息：应用包名 `com.alsoapp.im`，`versionName = 26.12.1-beta`，`versionCode = 1`；Debug 默认 API `http://192.168.0.105:10002`、WS `ws://192.168.0.105:10001`。

---

## 18. 最终状态

**AIM_ANDROID_CALL_UX_PARTIAL**

**DEVICE_RUNTIME_UNVERIFIED**

已完成可在 Android 客户端独立完成的通知架构与渠道、`message.wav`/`live.wav` 接入、AudioFocus/音频路由、通话前台服务、安全二维码协议与扫码框架、通话状态机与断开同步优化、幂等清理、连接后计时、微信风格通话 UI 与 LiveKit 渲染链路改造，并通过单元测试、AndroidTest 编译、Lint、Debug/Release APK 与 AAB 构建。因缺少服务端/正式 SDK 的二维码签发解析与群入群接口、服务端媒体连通 `connected_at`、Firebase/FCM 配置，且本轮无在线真机，二维码真实业务、进程被杀后的后台推送、双方计时一致性和全部真机运行场景保持 BLOCKED / 未验证，未伪造测试通过。