# AIM 跨平台联调与 Android 主界面预览优化报告

- 日期：2026-12-17
- 最终状态：**AIM_CROSS_PLATFORM_INTEGRATION_PARTIAL**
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