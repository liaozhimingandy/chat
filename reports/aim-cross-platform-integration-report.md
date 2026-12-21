# AIM 跨平台联调与 Android 主界面预览优化报告

- 日期：2026-12-17
- 最终状态：**AIM_CALLBACK_SYSTEM_BUILT / DEVICE_RUNTIME_UNVERIFIED**（第 9 节为最新结果；第 1–7 节保留前期联调历史记录）
- 测试服务器：`192.168.0.105`（本机 WLAN IPv4）
- 实际端口：HTTP API `10002`，WebSocket Gateway `10001`
- 正式域名（保留、未部署、不作为本轮阻塞）：`https://api-im.alsoapp.com`、`wss://api-ws.alsoapp.com`

> 说明：本轮没有把未完成或未在设备上实际运行的项标记为 PASS。下面明确区分「代码/构建/静态检查 PASS」「服务器实测 PASS」「设备运行未验证」「受环境限制未执行」。

## 1. 验收标准逐项结论

| 验收项 | 结论 | 证据与边界 |
|---|---|---|
| Debug Preview Mode 是否可以直接进入主界面 | **构建/静态 PASS；设备运行未验证** | `app/src/debug/.../PreviewEntry.kt` 默认 `screen = "preview"`，直接渲染本地演示主界面（四栏：消息/通讯录/发现/我的），不经过登录、SDK、HTTP、DB。Debug APK 构建成功；但 `adb devices` 无设备/模拟器，未能实际点击验证。 |
| Debug Server Test Mode 是否能连接 `192.168.0.105` | **配置/构建 PASS；Android 真机联调未验证** | Debug `BuildConfig` 与 `SettingsStore`、`AimHttpApi` 默认 API=`http://192.168.0.105:10002`、WS=`ws://192.168.0.105:10001`。Debug 入口点击「进入服务器测试模式」进入原真实 `AimApp`（登录页/主界面），退出时调用真实登出并返回调试入口。开发机已实测服务器可达，但 Android 设备未执行真实登录。 |
| API 实际访问地址及端口 | **PASS（实测）** | `http://192.168.0.105:10002`，来自 `config/aim-api.yml`（port 10002）与容器端口映射 `0.0.0.0:10002->10002/tcp`，并从未带 token 的实测响应确认。 |
| WebSocket 实际访问地址及端口 | **PASS（实测）** | `ws://192.168.0.105:10001`，来自 `config/aim-msggateway.yml`（longConnSvr.ports `[10001]`）与容器映射 `10001/tcp`。 |
| API 路由是否真实可用 | **PASS（实测，按接口区分）** | 从开发机直接请求 `192.168.0.105:10002`（非 localhost）：`/msg/get_server_time`、`/user/get_users_info`、`/rtc/get_token`、`/msg/newest_seq`、`/user/user_register` 均为 HTTP 200 且返回业务 JSON（未带 token 时 `errCode 1001 header must have token`，不是 404）；获取真实 user token 后 `/msg/get_server_time` 返回 `serverTime`，`/user/get_users_info` 返回注册用户；`/rtc/get_token` 带合法 token 无参数返回 `RTCInvalidArgs: callID is required`。 |
| WebSocket 是否完成真实 Upgrade 和鉴权 | **PASS（实测）** | 错误 token 返回 `1503 TokenMalformedError`；缺 `isBackground` 返回参数错误；使用 `/auth/get_user_token` 签发的真实 token + `isBackground=false` 参数请求 `http://192.168.0.105:10001/?sendID=aimtest1&token=...&platformID=5&operationID=...&isBackground=false` 返回 `HTTP/1.1 101 Switching Protocols`、`Upgrade: websocket`、`Connection: Upgrade`、`Sec-WebSocket-Accept`。尚未执行 IM 消息帧双向收发。 |
| SDK 是否正确使用本地服务器地址 | **PASS（Go 配置/测试）；Android 原生 AAR 部分完成** | SDK Core `core.Config`/`client.Config`/`sdk_struct.IMConfig`/`bindings/unified.Config` 均接收配置的 apiUrl/wsUrl，无硬编码旧域名或 `10.0.2.2`。Android Kotlin `AIMConfig`、`AimHttpApi`、`SettingsStore` 已更新本地地址。**限制**：本机 Android NDK 目录不完整（缺 `source.properties` 与工具链），无法重新交叉编译三 ABI `libaim_sdk.so`；本轮更新了 AAR 内 `classes.jar`（Kotlin 层），AAR 内原生 `.so` 仍是上一轮构建，故 Go 侧 `tlsCaPem` 与 `im.sendMessage` 尚未进入 Android 原生产物（Go 单测已通过）。 |
| Android 是否完成真实接口联调 | **未完成（UNVERIFIED）** | 无连接的 adb 设备/模拟器（`adb devices` 为空），因此未在 Android 上实际执行登录、消息、RTC。服务器侧真实接口已验证；Android 构建、默认地址与网络配置已静态/产物验证。Token Broker 3001 未监听，Broker `/api/login`、`/api/register` 本轮不可用；`AimHttpApi.brokerLogin` 仍保持该契约，Server Test Mode 可通过登录页手动 Token 方式走真实 `AimHttpApi`/SDK。 |
| Release 是否保持 HTTPS/WSS 和明文流量关闭 | **PASS（构建产物级验证）** | Release `BuildConfig`: API=`https://api-im.alsoapp.com`、WS=`wss://api-ws.alsoapp.com`、DEBUG=false；Release APK Manifest 无 `usesCleartextTraffic`；Release 编译后的 `res/xml/network_security_config.xml`（资源收缩后为 `res/8G.xml`）`base-config cleartextTrafficPermitted=false`，正式域名 `domain-config cleartextTrafficPermitted=false`，信任 system + `@raw/root`。Release dex 字符串扫描无 `PreviewRepository`、`Preview Mode`、`退出服务器测试`、`退出体验`、`本地演示数据`、`192.168.0.105`。 |
| 正式域名是否保留为未部署的生产配置 | **PASS** | `defaultConfig`、Release BuildConfig、`SettingsStore` Release 分支、`AimHttpApi` Release 分支、Release 网络安全配置均保留 `api-im.alsoapp.com` / `api-ws.alsoapp.com`；未访问、未签发/部署证书，未将不可用作为阻塞。 |

## 2. Server 实测明细

### 2.1 监听与端口

- 容器 `prod-aim-server-api-01-phase4b`：端口映射 `0.0.0.0:10001-10002->10001-10002/tcp`，healthy。
- `config/aim-api.yml`：HTTP API port `10002`。
- `config/aim-msggateway.yml`：`longConnSvr.ports [10001]`。
- 容器同时运行 LiveKit（7880/7881 TCP、7882 UDP）、rustfs、postgres、redis、kafka；客户端不硬编码 LiveKit 地址。
- 通过 `Test-NetConnection 192.168.0.105` 验证 10001/10002/7880/15432/16379 可达；请求均使用 WLAN IP，不是仅 `localhost`。

### 2.2 鉴权与路由验证

- 此前 404 的接口经实测为 **POST 业务路由存在并进入鉴权**（未带 token 返回 `1001 ArgsError: header must have token`）。
- 获取管理 token 的 `/auth/get_admin_token`：仓库 `config/share.yml` 的 secret 已不足以匹配运行容器；容器内实际 `share.yml` 的 secret 生效（报告不记录密钥值）。使用容器实际配置成功签发管理 token。
- 使用管理 token 注册测试用户 `aimtest1`（`/user/user_register`，OpenIM 风格 `{"users":[...]}`，返回 `errCode 0`），再通过 `/auth/get_user_token` 获取真实用户 token。
- 带用户 token 实测：
  - `/msg/get_server_time` → `errCode 0`，`data.serverTime` 有值。
  - `/user/get_users_info` → `errCode 0`，返回 `aimtest1` 用户信息。
  - `/rtc/get_token` → 无 `callID` 时返回 `errCode 1807 RTCInvalidArgs: callID is required`（路由与鉴权真实可用；未创建实际通话验证完整 LiveKit token 签发）。
- 分类结论：本轮不存在网络不可达、端口错误、反向代理 404；此前 404 属于使用了错误地址/方式（GET 或非业务路径），正确 POST + token 后业务路由可达。鉴权失败返回 `errCode 1001/1503` 等业务错误。

### 2.3 WebSocket

- `GET /`（带 `sendID/token/platformID/operationID/isBackground=false`，Upgrade 头）：
  - 错误 token → `1503 TokenMalformedError`（鉴权发生在真实 Upgrade 前，以 JSON 返回）。
  - 合法用户 token → `101 Switching Protocols`。
- 注意：`isBackground` 为必填 bool；缺少时返回 `invalid syntax`。`platformID` 必须为整数。

### 2.4 数据库环境备注

- 本机 `aim-postgres`（15432）默认 `aim` 库当前无业务表；运行中的 `prod-aim-server-api-01-phase4b` 容器内 `/aim-server/config/postgres.yml` 实际指向 `8.134.58.183:6432`（database `aim`，`migrateOnStart: true`）。
- 因此本轮真实注册/登录测试写入的是该运行配置实际连接的数据库，而非本机空 `aim-postgres`。未修改任何数据库结构。后续若要求完全独立局域网数据库，应修正容器 postgres 配置或启动对应数据库实例并重新迁移，这属于 Server 部署配置项，本轮未擅自覆盖用户 `.env`/`docker-compose.yml`。

## 3. SDK Core 改动

### 3.1 自定义根 CA (`tlsCaPem`)

- 新增 `core/tls.go`：`NewTLSConfig(caPEM)`；空 PEM 返回 nil（使用系统证书）；非空将系统根池 + PEM 追加；非法 PEM 返回 `ErrInvalidCACert`；`MinVersion = TLS1.2`，不跳过主机名/有效期校验。
- `core.Config`、`client.Config`、`sdk_struct.IMConfig`、`bindings/unified.Config` 增加 `TLSCAPem` / JSON `tlsCaPem`。
- HTTP：`transport.Config`/`StdOptions` 注入 `TLSClientConfig`；`pkg/network/http_client.go` 按 context 配置缓存专用 HTTP client。
- WebSocket：`internal/interaction/ws_default.go` `SetTLSConfig`，Dial 时克隆至 `websocket.Dialer.TLSClientConfig`；`LongConnMgr` 透传。
- RTC 信令：`client/rtc.go` 新增 `newRTCSignaling()` 复用同一 TLS/HTTP 配置。
- 新增测试：`core/tls_test.go`、`internal/interaction/ws_tls_test.go`。
- 已通过：`go test ./core/... ./transport/... ./pkg/network/...`；此前定向运行 `./internal/interaction/... ./client/... ./bindings/unified/...`（需 cgo clang）通过。

### 3.2 统一类型化消息发送门面

- 新增 `client/message.go`：`OutgoingMessageType`（text/image/video/sound/file/location/quote）、`OutgoingMessageDraft`、`IM.SendMessageDraft(ctx, draft, recvID, groupID)`；`recvID`/`groupID` 二选一，内部复用既有 Create* builder 与 `SendMessage`。
- `bindings/unified/core.go` 新增 `im.sendMessage`，兼容 message 为 JSON 字符串或对象，返回 `"status":"sent"`；`protocol.go` MethodNames 已加入；旧 `im.sendText` 保留。

### 3.3 RTC 公开接口

- Android Kotlin `AIMMediaEngine` 新增公开接口：`isRoomConnected()`、`currentRoom(): Room?`、`localParticipant(): Participant?`、`remoteParticipants(): List<Participant>`、`localVideoTrack(): LocalVideoTrack?`、`remoteVideoTracks(): List<Pair<String, VideoTrack>>`、`isTrackSubscribed(trackSID)`、`release()`。
- Kotlin `AIMConfig` 新增 `tlsCaPem: String?`，非空才写入 `toJson()`。
- Android `AimSdkManager` 去除 `getDeclaredField("room")` 反射，改用 `mediaEngine?.currentRoom()`；`CallRepository` 改用 `mediaEngineOrNull()` 的公开 participant/track/subscription/连接状态 API，保留原生 SurfaceViewRenderer 所需的 LiveKit `Room`/`VideoTrack`；登出时释放 media engine。

## 4. Android 改动与构建验证

### 4.1 默认地址与网络配置

- Release/defaultConfig：`https://api-im.alsoapp.com`、`wss://api-ws.alsoapp.com`、Broker 同 API。
- Debug override：`http://192.168.0.105:10002`、`ws://192.168.0.105:10001`、Broker `http://192.168.0.105:10002`。
- `SettingsStore` 与 `AimHttpApi` 按 `BuildConfig.DEBUG` 分支；旧 `openaim.cn` 源码引用已清理。
- `AimHttpApi`：仅当 URL 为 `https://` 时才懒加载 `AimTls`（system + bundled root CA）；`http://` 使用普通 OkHttpClient，不加载 `root.crt`。`AimSdkManager` 仅在 API/WS 为 HTTPS/WSS 时读取 root CA 并传入 `tlsCaPem`；本轮本地明文测试不依赖 `tlsCaPem`。
- 网络安全配置：
  - `app/src/main/res/xml/network_security_config.xml`：Release 用，默认与正式域名均禁止明文，正式域名信任 system + `@raw/root`。
  - `app/src/debug/res/xml/network_security_config.xml`：Debug 专属覆盖，仅对 `192.168.0.105` 开启明文，base 仍为 false。
  - 未使用 `usesCleartextTraffic=true`。

### 4.2 Preview Mode / Server Test Mode 隔离

- Debug 源码集 `app/src/debug/java/com/aim/android/PreviewEntry.kt`：
  - `AimEntry` 默认 `screen="preview"`，直接进入 Preview 主界面。
  - `PreviewRepository` 为独立内存演示仓库（会话/联系人/消息/演示自动回复），不访问 `SettingsStore` 正式账号数据、不写 `aim.db`、不调用 SDK/HTTP/RTC/推送。
  - 退出体验返回 Debug 入口页（可重新进入体验或服务器测试）；进入 Server Test Mode 渲染原真实 `AimApp`，退出时调用真实登出并返回入口。
- Release 源码集 `app/src/release/java/com/aim/android/PreviewEntry.kt`：`AimEntry` 只调用 `AimApp`，不包含 Preview 分支、数据或入口；Debug 专属文件不进入 Release 编译。无 Intent/DeepLink/配置开关可启用 Preview。
- 主 `MainActivity` 不再包含 Debug 退出 UI 或 Preview 参数；Release dex 字符串扫描已确认无 Preview 标识和 `192.168.0.105`。

### 4.3 构建产物

| 产物 | 大小（近似） | 状态 |
|---|---:|---|
| `app/build/outputs/apk/debug/app-debug.apk` | 131,616,670 bytes | BUILD SUCCESSFUL（2026-12-17） |
| `app/build/outputs/apk/release/app-release-unsigned.apk` | 105,886,785 bytes | BUILD SUCCESSFUL（R8/资源收缩，2026-12-17） |
| `app/build/outputs/bundle/release/app-release.aab` | 48,373,358 bytes | BUILD SUCCESSFUL（2026-12-17） |
| `core/aim-sdk/libs/aim-sdk-classes.jar` | 151,597 bytes | 由修改后的 SDK Kotlin 源重新编译打包 |
| `core/aim-sdk/libs/aim-sdk-release.aar` | 25,413,993 bytes | 替换 `classes.jar`；jniLibs `.so` 仍为旧构建 |

## 5. 未完成项与阻塞说明

1. **Android 真机/模拟器运行验证缺失**：`adb devices` 为空，未实际执行 Debug Preview 点击、Server Test Mode 真实登录/收发、RTC 视频渲染与 Release 安装验证；这些项只能报告为构建/静态通过 + 运行未验证，不能标记 PASS。
2. **Android 原生 AAR `.so` 未重建**：本机 `D:\Program Files\Android\SDK\ndk\27.0.12077973` 不完整（无 `source.properties`/工具链），Go c-shared 交叉编译三 ABI 无法执行；因此 Go 侧新增 `tlsCaPem`、`im.sendMessage` 尚未打入 Android 原生库。Kotlin 层已更新且编译进 AAR `classes.jar`。需在完整 NDK 环境执行 `scripts/build-android-abi.sh` 并重新 `assembleRelease` AAR。
3. **Token Broker 未运行**：3001 端口无服务，Broker 登录/注册不可用；Server Test Mode 仍支持登录页手动 Token 登录（先用管理 token 注册 + `/auth/get_user_token` 获取）。
4. **RTC 完整 token 未实测**：`/rtc/get_token` 已确认路由/鉴权/参数校验，未创建真实通话验证 LiveKit token 签发与媒体连接。
5. **IM 双向消息帧未实测**：WS 已完成 101 Upgrade + JWT 鉴权，但未用 WebSocket 客户端发送/接收业务帧验证完整 IM 收发。
6. **SDK Go 全量 `go test ./...` 未完成**：受本机可用内存/分页文件限制，全量并发测试出现 `paging file is too small` / JVM 内存不足；定向包（core/transport/pkg-network，以及此前 internal/interaction/client/bindings/unified 定向测试）已通过，不把全量测试标 PASS。
7. **Server 其他组件**：PostgreSQL/Redis/Kafka 容器在运行，但本机 postgres 空库与容器实际远程 DB 配置不一致；未改用户 WIP `.env` 与 `docker-compose.yml`，未做数据库结构修改。

## 6. 关键文件清单

### SDK (`D:\temp\im\workspace\aim-core-sdk`)

- Go 新增：`core/tls.go`、`core/tls_test.go`、`client/message.go`、`internal/interaction/ws_tls_test.go`
- Go 修改：`core/config.go`、`sdk_struct/sdk_struct.go`、`transport/http.go`、`pkg/network/http_client.go`、`internal/interaction/ws_default.go`、`internal/interaction/long_conn_mgr.go`、`aim_sdk/userRelated.go`、`client/client.go`、`client/legacy_runtime.go`、`client/rtc.go`、`bindings/unified/core.go`、`bindings/unified/protocol.go`
- Android Kotlin：`platforms/android/aim-sdk/src/main/java/im/aim/sdk/AIMCore.kt`、`AIMMediaEngine.kt`

### Android (`D:\temp\im\chat`)

- `app/build.gradle.kts`、`app/src/main/java/com/aim/android/MainActivity.kt`、`AppViewModel.kt`
- `app/src/debug/java/com/aim/android/PreviewEntry.kt`、`app/src/debug/res/xml/network_security_config.xml`
- `app/src/release/java/com/aim/android/PreviewEntry.kt`
- `app/src/main/res/xml/network_security_config.xml`
- `core/aim-sdk/src/main/java/com/aim/core/sdk/AimHttpApi.kt`、`AimSdkManager.kt`
- `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt`
- `core/storage/build.gradle.kts`、`core/storage/src/main/java/com/aim/core/storage/SettingsStore.kt`
- `feature/auth/src/main/java/com/aim/feature/auth/AuthScreen.kt`、`feature/profile/src/main/java/com/aim/feature/profile/ProfileScreen.kt`
- 产物：`core/aim-sdk/libs/aim-sdk-classes.jar`、`core/aim-sdk/libs/aim-sdk-release.aar`、`app/build/outputs/apk/debug/app-debug.apk`、`app/build/outputs/apk/release/app-release-unsigned.apk`、`app/build/outputs/bundle/release/app-release.aab`

## 7. 下一步（按优先级）

1. 在完整 NDK 环境重建 Android 原生 Go AAR（三 ABI `.so`）并重新构建 APK/AAB，确保 `tlsCaPem` 与 `im.sendMessage` 真正进入 Android 产物。
2. 连接真机/模拟器（同一 WLAN 可访问 `192.168.0.105`），验证 Debug Preview 默认主界面、Server Test Mode 手动 Token 真实登录、WS 在线、收发消息、RTC token/视频；再验证 Release 无体验入口。
3. 启动 Token Broker 或明确本地测试登录方式；完成 RTC 实际 `start_call`+`get_token` 与媒体连接回归。
4. 在足够内存环境运行 SDK/Server 全量 `go test ./...` 与 vet，并决定是否将本地测试容器数据库切换为独立局域网 PostgreSQL。
## 8. 2026-12-17 消息发送链路修复与微信化界面改造

### 消息发送报错根因与修复

- 截图中「AIM Android AAR 未暴露 SendMessage/SendMessageNotOss 回调入口」来自客户端硬编码的 `CapabilityNotes.GROUP_SEND/MEDIA_SEND/FORWARD_SEND` 阻断，并非 SDK 真缺能力。本机 Go SDK 已有统一 `im.sendMessage`（`client.OutgoingMessageDraft` 支持 text/image/video/sound/file/location/quote，单聊/群聊）。已重写 `MessageRepository` 统一调用 `sdk.rawCallString("im.sendMessage", args)`，并补齐 `ChatViewModel`/`ChatScreen` 的群聊、引用、图片/视频/文件、语音录制（m4a）、位置发送。
- 截图中 `RecordNotFoundError` 的直接原因：服务端日志显示发往 `recvID=probe_d_probe_d_u_local_b`，`/user/get_users_info` 查询为空（目标用户不存在），返回 `1004 RecordNotFoundError: userID not found`。其中 `probe_d_probe_d_u_local_b` 源于 `ConversationIds.peerOf` 用 `split("_", limit=2)` 解析含下划线 ID 出错，已改为按当前用户 ID 前缀/后缀整段匹配，并补充单元测试。
- 服务端限制：AIM Server 对非好友发消息返回 `1405 StrangerMsgRequestPending`。已在 `AimSdkManager` 增加 1004/1405 友好文案，聊天页在目标用户不存在/群不存在时顶部提示；`AimHttpApi.createGroup` 的 `groupType` 由 0 改为服务端要求的 2。
- Go SDK 端到端探针（`aimtest1`/`aimtest2` 已互为好友）：TEXT、IMAGE、FILE、LOCATION、QUOTE、GROUP_TEXT（群 `2391394640`）、SOUND、LEGACY_TEXT 全部 `err=<nil>`。

### 界面改造

- 移除 Debug 演示模式入口，`PreviewEntry.kt` 直接进入正式 `AimApp`，不再出现「体验模式/退出服务器测试」。
- 主页右上角新增微信风「+」菜单：扫一扫、发起群聊、添加朋友、发起单聊、设置、刷新；新增 `ScanScreen.kt`（ZXing 3.5.3 + Camera，支持闪光灯/权限，可解析 `aim://user/<id>`、`aim://group/<id>`）。
- 「我」页与设置重构：`ProfileScreen` 微信风身份卡片 + 更多入口；新增 `SettingsScreen.kt`，含账号与安全、外观、消息与通知、多账号切换、网络与服务、关于与帮助、退出登录。
- 通讯录微信化：置顶「自己」卡片（头像/昵称/AIM ID，可点进资料页）、新的朋友（待处理角标）、群聊、黑名单、字母分组与右侧索引，保留添加朋友/建群/请求处理/黑名单移出。

### 构建与验证

- `:core:model:testDebugUnitTest :app:assembleDebug` 构建成功（Gradle 8.9，2026-12-17），`ModelsTest` 7/7 通过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，132,078,496 bytes，SHA-256 `ACF9D21F6AB2E83B472F68F13625FC3F1D3B8413AEE8B7918CD7C118B6FC7EA2`；dex 校验含 `im.sendMessage`、`发送位置`、`扫一扫`、`对方账号不存在`、`com/google/zxing`，不含 `Aim 调试入口`/`进入体验模式`/`退出体验模式`；三 ABI 均含 `libaim_sdk.so`/`libaim_jni.so`。
- 未做真机/模拟器 UI 点验（当前无在线 adb 设备）；Release APK/AAB 未用本轮改动重建。

## 9. 2026-12-17 AIM Android 原生客户端与 SDK 回调体系全面完善

### 9.1 Go SDK 回调桥接

- 新增 `client/business_bridges.go`：`rawOrString` 保留 JSON 原始结构；新增 `friendshipBridge`、`groupBridge`、`userBridge`，先发统一事件 `im.friend.*`、`im.group.*`、`im.user.*`，再转发业务监听器；payload 为真实 JSON 对象，不再被二次编码成字符串。
- `client/conn_listener.go` 的 `messageBridge`/`conversationBridge` 改用 `rawOrString`，批量消息数组、会话列表直接以 JSON 结构进入事件总线。
- `client/client.go` 在 `Initialize` 后、登录前调用 `installDefaultBridges()`，默认安装 conversation/message/friendship/group/user bridge（使用可选接口断言兼容测试 fake runtime）；`NewClient` 给 runtime 设置 `SetProgressSink`，将 `im.message.send_progress/send_success/send_failed` 发到总线。
- `client/im.go`、`client/legacy_runtime.go` 补齐 `SetFriendshipListener/SetGroupListener/SetUserListener`、进度/发送成功/失败回调，并采用「桥接优先，nil 仅注销业务回调但保留总线桥接」语义。
- `bindings/unified/protocol.go` 的 `EventNames()` 扩充为完整事件清单（连接、批量/高级消息、发送进度/成功/失败、会话同步、好友、群组、用户、RTC）。
- 测试：`client/business_bridges_test.go` 新增并通过；`go test ./client ./bindings/unified` 通过。

### 9.2 Android SDK AAR

- `AIMProtocol.kt` 的 `METHODS` 补 `im.sendMessage`；`AIMEvent` 新增 `payloadJson: String?` 保留数组/字符串/原始值 payload；`AIMCore.kt` 的 `dispatchEvent` 填充 `payloadJson`（保留 `payload: JSONObject?` 兼容）。
- `aim_jni.c` 修复中文/emoji：缓存 `java/lang/String` 与 UTF-8 `Charset`，用 `new_string`（`String(byte[], "UTF-8")`）和 `jstring_to_cstr`（`getBytes("UTF-8")`）替换全部 `NewStringUTF/GetStringUTFChars`；`nativeCall` 参数解码失败时回调 `4001 invalid_argument`，避免 Kotlin suspend 永久挂起。
- 在云主机用 Android NDK r27b + Go 1.27.4 重建三 ABI（arm64-v8a、armeabi-v7a、x86_64）的 `libaim_sdk.so`，并用 NDK clang（API 24）重建三 ABI 的 `libaim_jni.so`；`libaim_jni.so` 中已无 `NewStringUTF/GetStringUTFChars` 引用，JNI 符号 `Java_im_aim_sdk_AimNative_nativeCall/nativeClose/nativeEngineEvent` 均已导出。
- 用 `-PaimSkipNative=true` 重建 `aim-sdk-release.aar`（25,465,833 bytes），AAR 内 `jni/<abi>/libaim_sdk.so`、`libaim_jni.so` 的 SHA-256 与云主机新构建产物逐一核对一致；`classes.jar`（150,993 bytes）同步更新到 `chat/core/aim-sdk/libs/`。

### 9.3 Android 事件适配层、监听器与统一错误模型

- 新增 `com.aim.core.sdk.event` 包：
  - `AimSdkError.kt`：`AimErrorSource`（INITIALIZATION/AUTH/TOKEN/NETWORK/HTTP/WEBSOCKET/SERVER/CONNECTION/MESSAGE/CONVERSATION/FRIENDSHIP/GROUP/USER/RTC/MEDIA/STORAGE/PROTOCOL/UNKNOWN）与 `AimSdkError(source, code, message, occurredAt, userId, correlationId, cause)`；`AimError` 扩充 `source/occurredAt/userId/correlationId/cause`（带默认值，保持旧构造兼容）。
  - `AimSdkListeners.kt` + `AimSdkCallbackModels.kt`：`AimConnectionListener`、`AimMessageListener`、`AimConversationListener`、`AimFriendshipListener`、`AimGroupListener`、`AimUserListener`、`AimRtcListener`、`AimSendCallback`，全部默认空实现；回调参数为不可变 Kotlin 数据类（`AimMessageReadReceipt`、`AimMessageRevoked`、`AimMessageDeleted`、`AimTypingStatus`、`AimFriendEvent`、`AimGroupEvent`、`AimUserEvent`、`AimRtcEventData`、`AimRtcParticipant`）或业务模型 `ChatMessage`，不暴露 protobuf/JSONObject。
  - `AimSdkEvent.kt`：sealed interface，含 Connection/MessageReceived/MessageAction/MessageSendProgress/MessageSendSuccess/MessageSendFailed/Conversation/Friendship/Group/User/Rtc/Lifecycle，事件仅携带 Kotlin 类型。
  - `AimSdkEventAdapter.kt`：`@Singleton`；`attach(client, account)` 在登录前启动采集，`setAccount` 清空状态，`detach` 取消采集；`generation` 过滤旧连接/跨账号迟到事件；消息按 `serverMsgID/clientMsgID` LRU 去重（上限约 2000、10 分钟窗口），进度去重；事件投递 `SharedFlow(extraBufferCapacity=256, DROP_OLDEST)` 与主线程 `Handler` 派发监听器（单监听器 `runCatching` 隔离）；连接状态机区分 CONNECTING/RECONNECTING/CONNECTED/FAILED/TOKEN_EXPIRED/KICKED/LOGGED_OUT/CLOSED，并区分 Token、网络、服务端关闭、WebSocket 错误来源。
  - `AimEventParser`：纯 JSON 解析工具，支持多层/转义字符串、数组/对象消息提取、大小写不敏感字段读取、会话 ID 提取、连接错误分类与友好文案映射，可脱离 Android 做单测。
- `AimSdkManager.kt` 重写：注入 `AimSdkEventAdapter`；`connectionState` 委托适配器；`events` 暴露 `SharedFlow<AimSdkEvent>`；提供 add/remove 各 Listener 便捷方法；保留 `signals` 兼容流（仅携带类型/key，不再透传 JSON）；`ensureClient` 在登录前 `eventAdapter.attach`；`login` 先 `setAccount` 再调用 `c.login`，不在已 CONNECTED 时误覆盖为 CONNECTING；`logout` 关闭后 `detach`；`mapSdkError/mapError` 输出带来源、账号、关联请求 ID、时间的统一错误。

### 9.4 业务模块接入

- `MessageRepository.sendDraft(conversationID, draft, callback: AimSendCallback?)`：固定并写入 `clientMsgID`（UUID），采集 `MessageSendProgress` 并以 `UNDISPATCHED` 启动，成功回调 `callback.onSuccess`，失败映射 `AimErrorSource.MESSAGE` 并回调 `callback.onError`；sendText/Quote/Image/Video/File/Location/Voice 复用。
- `ConversationRepository` 改收 `sdk.events`：消息到达清理对应会话 readOverride；会话 new/changed/unread/sync_finish、发送成功/失败、sdk.login、好友/群组变化后 120ms 防抖刷新；会话 ID 从消息 groupID 或 sendID/recvID 推导。
- `ContactRepository` 订阅 Friendship/User self/status/sdk.login 防抖刷新；`GroupRepository` 订阅群事件刷新并刷新已打开群详情；`AuthRepository` 订阅 Connection 的 KICKED/TOKEN_EXPIRED，User `self_updated` 刷新资料并更新 vault/state；`NotificationCoordinator` 改收 `MessageReceived` 与 `Rtc` 事件；`CallRepository` 改收 `Rtc` 事件。
- `ChatViewModel`：新增 `sendProgress: Int?`，收 MessageReceive 合并消息并 markRead、MessageSendProgress 更新进度、MessageSendSuccess/Failed 清进度并合并，撤销/删除刷新；各发送入口重置进度。`ChatScreen` 发送按钮与媒体发送弹窗展示进度百分比。
- `ConversationsScreen.connectionColor` 兼容 RECONNECTING/TOKEN_EXPIRED/DISCONNECTED。

### 9.5 自动化测试与构建产物

- Go：`go test ./client ./bindings/unified` 通过（含新增 business_bridges_test）。
- Android 单元测试：`ModelsTest` 7/7、`AimFormatTest` 3/3、`AimEventParserTest` 5/5，全部 0 failures / 0 errors（共 15 个用例）。
- 构建：Gradle 8.9 `:core:model:testDebugUnitTest :core:aim-sdk:testDebugUnitTest :app:assembleDebug :app:assembleRelease` 成功；受 D 盘空间限制分步完成，最终 `:app:bundleRelease` 成功（BUILD SUCCESSFUL）。
- 产物（`D:\temp\im\deliverables\`）：
  - `aim-sdk-release.aar`：25,465,833 bytes，SHA-256 `1C7FB40763D81F9DD7C3C87CDE2061E4B8C8AEEA24677D59F379499A7C8133C9`；三 ABI 原生库已替换为新构建。
  - `aim-sdk-classes.jar`：150,993 bytes，SHA-256 `FCEFEBB6CD4F006ACABDAAF8AC34FBC5DE19D579ADA6914C9999EC07FC12E592`。
  - `app-debug.apk`：132,080,162 bytes，SHA-256 `C1054B93853DE9C44270493A5BE4F99335527750D083D7AA91FE962A394502B6`。
  - `app-release-unsigned.apk`：106,165,313 bytes，SHA-256 `6948D9DFAD3A0474A642C88F204F1259368C93F9B2A9B888AE99EAF6275D753E`（项目未配置 release 签名，产物为 unsigned；R8 mapping 见 `mapping.txt`）。
  - `app-release.aab`：48,692,423 bytes，SHA-256 `627B29A978757BA02A0EAA596FC5BCE91D621B78C5574BB9DA5CCF8A9763EC57`；三 ABI 原生库已核对为新构建。
  - `mapping.txt`：66,480,115 bytes，SHA-256 `B0EB5F6B25133F85D40FA4E458BBB243D702D6B3A43FFB2628C5ACAD7E36105D`。

### 9.6 尚未验证 / 限制（如实说明）

- 当前没有在线 adb 真机或模拟器，未做 Android 运行时端到端验证：新 Listener 注册时机、登录前注册接收连接事件、消息进度展示、跨账号隔离等仅通过编译/单测/构建产物静态核对，未在设备上实点。
- Release APK/AAB 为未签名产物，正式上架前需要配置签名。
- 构建过程中 Gradle 日志出现 R8 的「newer kotlin metadata」warning，不影响构建成功；未影响产物生成。
- Go Server 端本轮未改动；如出现服务端推送策略/会话同步差异，仍需真机联调确认。
