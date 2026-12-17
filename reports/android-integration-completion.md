# AIM Android 原生客户端完善、真实联调与验收报告

**最终状态：`AIM_ANDROID_NATIVE_CLIENT_PARTIAL_WAITING_FOR_ACCEPTANCE`**

结论摘要：
- 本轮已完成正式域名/TLS 基础设施接入、AIM 根 CA 打包与 Network Security Config、OkHttp 统一 CA 信任、四栏导航（消息/通讯录/发现/我的）与发现 Feature、LiveKit 官方 `SurfaceViewRenderer` 原生视频渲染接入（复用 AAR `AIMMediaEngine` 同一 Room）、Token 失效闭环、发现入口配置、未使用 x86 ABI 剔除等代码修改。
- **Debug APK、Release APK（R8）、AAB、JVM 单元测试、Android Lint 全部构建/检查通过**。
- 但**真实联调被外部条件阻断**：
  1. 正式域名 `api.im.openaim.cn` / `ws.im.openaim.cn` 服务端证书 SAN 只有 `*.openaim.cn`（通配符仅匹配一级子域），**不匹配两级子域 `api.im.openaim.cn` / `ws.im.openaim.cn`**，标准 TLS 校验返回 `hostname mismatch (error 62)`。
  2. 正式域名上所有已知 AIM Server 路由（含 `/user/get_users_info`、`/msg/get_server_time`、`/rtc/get_token`、`/api/login` 等）均返回 `HTTP 404`；WSS Upgrade 也返回 `HTTP 404`。正式域名当前无法确认已部署 AIM Server API/WS 路由。
  3. AIM Android AAR 的 Go Core（HTTP/WS）使用 Go 内置系统根证书池，**不读取 Android Network Security Config，AIMConfig 也无自定义 CA 字段**；AAR 为预编译产物，本轮无法只改 Android 端让 Go Core 信任项目自签名根 CA。这是 SDK 侧缺口（已有最小修改方案，见第 15 节）。
  4. 当前机器无真机连接（`adb devices` 为空），唯一 AVD `Pixel_6_API_29` 目录缺少 `config.ini` 无法启动；已尝试启动模拟器，报 `Not enough disk space to run AVD`（剩余 C 1.65GB / D 1.88GB），且已安装系统镜像仅有 x86（32 位），与 APK 支持 ABI（arm64-v8a/armeabi-v7a/x86_64）不匹配。因此 APK 安装、模拟器/真机 UI、IM/RTC 端到端测试为 **BLOCKED / NOT RUN**。
- 遵循“不能把编译通过写成运行通过 / 不能把信令通过写成媒体通过 / 不能把 Room Connected 写成视频渲染成功”，本报告严格区分编译通过、协议验证与真机运行结果。

---

## 1. Git 与工程状态

- 仓库：`D:\temp\im\chat`，分支 `main`。
- 本轮基线 HEAD：`ff590b8 feat(android): AIM native Android client (Kotlin + Compose + Material 3)`。
- 保护原则执行：未执行 `git reset --hard` / `git clean` / 强制覆盖远程 / `git push`；未删除用户原有 `aim-sdk-android-aar.zip`；未改写历史。
- 本轮新增本地提交：见本报告最后提交记录（不 push）。

## 2. 本轮代码修改摘要

| 文件/模块 | 修改 |
|---|---|
| `app/src/main/res/raw/root.crt` | 新增：打包项目根 CA（与 `ca/root.crt` 完全一致） |
| `app/src/main/res/xml/network_security_config.xml` | 新增：默认禁止明文；`api.im.openaim.cn` 与 `ws.im.openaim.cn` 的 domain-config 信任 system + `@raw/root`，保留域名/有效期/链校验，不忽略 TLS 错误 |
| `app/src/main/AndroidManifest.xml` | 添加 `android:networkSecurityConfig="@xml/network_security_config"`，移除 `android:usesCleartextTraffic="true"` |
| `core/aim-sdk/.../AimTls.kt` | 新增统一 TLS 组件：从 `res/raw/root.crt` 构建 KeyStore / TrustManagerFactory / SSLContext，仅信任 AIM 根 CA，不回退信任所有证书 |
| `core/aim-sdk/.../AimHttpApi.kt` | OkHttpClient 使用 `AimTls` 的 `SSLSocketFactory` 与 `X509TrustManager`（保留 OkHttp 默认域名验证）；默认 `baseUrl` 改为 `https://api.im.openaim.cn` |
| `core/storage/.../SettingsStore.kt` | 默认 API/WS/Broker 改为 `https://api.im.openaim.cn`、`wss://ws.im.openaim.cn`、`https://api.im.openaim.cn`；新增发现页入口顺序/隐藏配置持久化 |
| `core/aim-sdk/.../AimSdkManager.kt` | 新增 `liveKitRoomOrNull()`：通过反射读取 AAR `AIMMediaEngine` 私有 `room`（同一 LiveKit Room 实例，避免重复连接/重复身份） |
| `core/aim-sdk/.../AuthRepository.kt` | 监听 `OnUserTokenExpired`/`OnUserTokenInvalid` 等事件，Token 失效时清理本地会话并回到登录页（Server 无刷新接口，不伪造刷新） |
| `core/rtc/.../CallRepository.kt` | 新增 `LiveVideoTrack`、`ActiveCallUi.mediaRoom/localVideoTrack/remoteVideoTracks`；每 500ms 从 AAR LiveKit Room 同步本地/远端 Camera 视频 Track 与 Room 状态 |
| `feature/calls/.../CallScreen.kt` | 移除“视频渲染受限”占位；实现 `LiveKitVideoSurface`（`io.livekit.android.renderer.SurfaceViewRenderer` + `Room.initVideoRenderer` + `VideoTrack.addRenderer/removeRenderer`），单聊主画面 + 本地镜像小窗，群通话九宫格逐参与者视频/占位；离开时释放 renderer |
| `feature/calls/.../CallHistoryScreen.kt` | 支持二级页面返回按钮 |
| `feature/discovery/*`（新增模块） | 新增 Discovery Feature：入口模型（通话记录可用；小程序/动态/圈子/服务/探索标注“开发中”且不可点），支持入口显示/隐藏与上下排序配置；不放假数据 |
| `feature/auth/.../AuthScreen.kt`、`feature/profile/.../ProfileScreen.kt` | 文案/占位改为正式 HTTPS/WSS 域名；能力矩阵更新 LiveKit 视频渲染状态；移除 10.0.2.2 提示 |
| `app/.../MainActivity.kt` | 一级底部导航固定四栏：**消息｜通讯录｜发现｜我的**（移除“通话”一级 tab，通话入口在聊天/联系人/群资料/发现→通话记录）；新增 `calls` 二级路由 |
| `app/build.gradle.kts`、`settings.gradle.kts` | 注册 `:feature:discovery`；BuildConfig 默认域名改为正式 HTTPS/WSS；新增 `ndk.abiFilters = arm64-v8a, armeabi-v7a, x86_64` 剔除无用 x86 WebRTC 库 |

## 3. 实际使用的域名配置

| 配置 | 值 |
|---|---|
| 正式 HTTP API Base URL | `https://api.im.openaim.cn`（`SettingsStore.DEFAULT_API`、`AIM_API_BASE`、`AIM_DEFAULT_API`） |
| 正式 WebSocket | `wss://ws.im.openaim.cn`（`SettingsStore.DEFAULT_WS`、`AIM_DEFAULT_WS`） |
| Token Broker 默认 | `https://api.im.openaim.cn`（沿用 Broker `/api/login`、`/api/register` 路径；正式域名实测 404，见下节） |
| 代码内旧测试地址 | 已清除所有 `10.0.2.2` / `http://` / `ws://` 运行时默认与 UI 占位；仅文档/历史日志可能保留 |

## 4. 根 CA 证书解析结果

文件：`D:\temp\im\chat\ca\root.crt`（968 字节，PEM，X.509 可解析；已复制到 `app/src/main/res/raw/root.crt`）。

| 字段 | 值 |
|---|---|
| Subject | `CN=AlsoApp DigiCert Root CA, OU=PKI, O=AlsoApp, L=Shenzhen, ST=Guangdong, C=CN` |
| Issuer | 同 Subject（自签名根 CA） |
| Serial Number | `19D192D0DBB11B82E224112026F89E6620E1C9D5` |
| Not Before | `Oct 19 13:09:06 2026 GMT` |
| Not After | `Feb 19 13:09:06 3026 GMT` |
| Public Key Algorithm | `id-ecPublicKey`（EC） |
| Signature Algorithm | `ecdsa-with-SHA256` |
| Basic Constraints | critical, `CA:TRUE, pathlen:1` |
| Key Usage | critical, `Certificate Sign, CRL Sign` |
| Subject Key Identifier | `DE:7E:47:05:14:82:D0:BE:BC:FA:6F:5D:48:39:8E:7A:AC:9F:B1:D0` |
| Authority Key Identifier | `DE:7E:47:05:14:82:D0:BE:BC:FA:6F:5D:48:39:8E:7A:AC:9F:B1:D0`（自签，与 SKI 一致） |

结论：`ca/root.crt` 是合法的自签名根 CA（CA:TRUE、keyCertSign、自签 AKI=SKI），**不是叶子证书**。

## 5. 服务端证书链与 TLS 验证结果

`api.im.openaim.cn:443` 与 `ws.im.openaim.cn:443` 均返回同一套 2 证书链：

- 叶子：`CN=Rhapsody Engine DigiCert, OU=Rhapsody Engine Service, O=AlsoApp, C=CN`
  - Serial `1002`，有效期 `Oct 19 14:11:44 2026 GMT` ～ `Oct 16 14:11:44 2036 GMT`
  - SAN：`DNS:api.alsoapp.com, DNS:*.esb.alsoapp.com, DNS:*.alsoapp.com, DNS:*.openaim.cn, DNS:*.chataim.cn`
  - Basic Constraints：`CA:FALSE`
- 中间 CA：`CN=AlsoApp Development Dept CA 2026, OU=Development Dept, O=AlsoApp, L=Shenzhen, ST=Guangdong, C=CN`
  - Serial `1000`，有效期 `Oct 19 13:09:26 2026 GMT` ～ `Oct 14 13:09:26 2046 GMT`，`CA:TRUE, pathlen:0`
  - Issuer：`CN=AlsoApp DigiCert Root CA`（与项目 `root.crt` 匹配）
- 服务端已发送完整链（叶子 + 中间 CA，共 2 张），根 CA 由客户端信任。

| 验收项 | 结果 | 证据 |
|---|---|---|
| 解析 root.crt | **PASS** | 第 4 节 openssl/keytool 输出 |
| 使用正确 CA 验证 API 服务端证书链 | **PASS（仅链条）** | `openssl verify -CAfile ca/root.crt -untrusted api_chain_1.pem api_chain_0.pem` → `api_chain_0.pem: OK` |
| 使用正确 CA 验证 WS 证书链 | **PASS（仅链条，与 API 同证书）** | ws 握手返回 2 证书链，同一叶子指纹 `EE75D21D821951150368DE351B2DE5F1965B67FB58029BA83DD322EE3FF4EBBE` |
| 验证 API 域名 SAN | **FAIL（服务端证书问题）** | `openssl verify -verify_hostname api.im.openaim.cn` → `error 62 hostname mismatch`；SAN 只有 `*.openaim.cn`，通配符只能匹配 `xx.openaim.cn`，不能匹配 `api.im.openaim.cn` 两级子域 |
| 验证 WS 域名 SAN | **FAIL（服务端证书问题）** | `openssl verify -verify_hostname ws.im.openaim.cn` → `error 62 hostname mismatch` |
| 使用错误 CA 拒绝连接 | **PASS（拒绝）** | 用临时自签 Wrong CA 验证服务端链 → `error 20 unable to get local issuer certificate` |
| 域名不匹配时拒绝连接 | **PASS（按预期拒绝）** | 上述 error 62；Android 端 AimTls 使用 OkHttp 默认 HostnameVerifier，不会跳过校验 |
| 过期证书拒绝连接 | **静态启用，未用真实过期服务器证书验证（NOT RUN）** | 自定义 TrustManager 为平台 `X509TrustManager`，未覆写 `checkValidity`；未降低有效期检查 |
| 使用正确 CA 成功连接 API | **BLOCKED** | 域名不匹配 + 正式域名所有 AIM 路由返回 404（见第 6 节） |
| 使用正确 CA 成功建立 WSS | **BLOCKED** | 域名不匹配 + WSS Upgrade 返回 HTTP 404 |
| Release APK 正确加载 CA | **PASS（打包验证）/ 运行 NOT RUN** | `aapt2 dump resources app-debug.apk` 可见 `raw/root` → `res/raw/root.crt` 与 `xml/network_security_config`；Manifest 绑定 `networkSecurityConfig`，无 `usesCleartextTraffic=true`；Release 使用同一资源（构建通过） |

**服务端需修复**：为 `api.im.openaim.cn` / `ws.im.openaim.cn` 重新签发包含这两个 SAN（或 `*.im.openaim.cn`）的证书，并由现有中间 CA 签发或更新完整链。

## 6. 正式 HTTP / WSS 服务探测结果

在正式域名上（临时忽略本机主机名校验仅用于探测服务响应，不代表客户端放行）发送 AIM Server 源码中的真实路由：

| 请求 | 结果 |
|---|---|
| `POST https://api.im.openaim.cn/user/get_users_info` | `404 404 page not found` |
| `POST https://api.im.openaim.cn/msg/get_server_time` | `404 404 page not found` |
| `POST https://api.im.openaim.cn/rtc/get_token` | `404 404 page not found` |
| `POST https://api.im.openaim.cn/auth/get_user_token` | `404 404 page not found` |
| `POST https://api.im.openaim.cn/friend/get_friend_list` | `404 404 page not found` |
| `POST https://api.im.openaim.cn/group/get_joined_group_list` | `404 404 page not found` |
| `POST https://api.im.openaim.cn/api/login` | `404 404 page not found` |
| `WSS wss://ws.im.openaim.cn/` Upgrade | `HTTP/1.1 404 Not Found`（Go `404 page not found`） |

结论：正式域名当前没有按 AIM Server 源码路由暴露 API/WS（或需要未提供的路径前缀/网关路由）；按任务要求“不允许根据域名猜测接口路径”，本轮未编造路径。Android 端路由仍严格使用 `D:\temp\im\workspace\aim-server\internal\api\router.go` 定义的真实路径（`/user/*`、`/friend/*`、`/group/*`、`/msg/*`、`/conversation/*`、`/rtc/*`、`/object/*`）。**正式服务端部署/路由为 BLOCKED。**

## 7. SDK、Server、Web Demo 协议审计结论

- AAR 门面：`AIMClient.create(AIMConfig)`；`im.sendText(recvID,text)` 仅单聊；`im.history`、`im.conversations`、`im.friends`、`im.groups`、`im.invoke`（无 callback）、`rtc.*`、`rtc.group.*`、`rtc.media.*`、`user.self`。
- `im.invoke` 走 `IM.InvokeWith(method,args)`，callback 为 nil；legacy `SendMessage/SendMessageNotOss/SetConversation/ChangeInputStates/SearchLocalMessages/MarkConversationMessageAsRead/DeleteConversationAndDeleteAllMsg/HideConversation` 等需要 callback，经 AAR 调用返回 `requires a callback` / `requires a message callback`，无法通过现有 `im.invoke` 完成。
- AAR `AIMEvent.payload` 仅 `optJSONObject`，数组事件只触发刷新信号；本轮未改变此机制。
- Server HTTP `/msg/send_msg` 明确校验 `IsAppManagerUid`（仅管理员 Token 可发），不能作为普通用户客户端发送群聊/媒体的替代接口，未绕过。
- Server 提供 `/rtc/get_token`、`/rtc/accept_call` 返回 LiveKit 连接信息；AAR 内部 `AIMMediaEngine` 已使用 LiveKit 2.4.0 连接 Room。为避免同一身份重复连接，本轮通过反射复用同一 `Room` 进行视频渲染，而不是再开第二个 Room。
- **AAR Go Core TLS 缺口（实测源码确认）**：`client/client.go` / `bindings/unified/core.go` 将 `apiUrl/wsUrl` 传入 Go 客户端；`internal/interaction/ws_default.go` 使用 `websocket.DefaultDialer`，HTTP/WS 均走 Go `crypto/x509` 系统根池；`AIMConfig` 无 CA 配置字段。Android Network Security Config 与 OkHttp SSLContext 不会影响 Go Core。因此即使服务端证书 SAN 修复，**预编译 AAR 的 Go Core 仍无法信任 `ca/root.crt` 签发链** → 必须改 SDK 增加自定义根 CA 支持并重出 AAR。

### 本轮实际使用/保留的 SDK 接口清单
`AIMClient.create`、`setMediaEngine`、`login`、`logout`、`close`、`setToken`、`core.handle` + `AimNative.nativeCall`（封装统一 dispatch）；`im.sendText`、`im.history`、`im.conversations`、`im.friends`、`im.groups`、`im.invoke`；`rtc.startCall/acceptCall/rejectCall/cancelCall/endCall/activeCall/participants/incomingCalls`；`rtc.group.start/accept/reject/join/leave/end/invite/remove/active/participants/incoming`；`rtc.media.state/microphone/camera/speaker/switchCamera`；`user.self`；反射读取 `AIMMediaEngine.room`（`io.livekit.android.room.Room`）并使用官方 LiveKit API：`Room.initVideoRenderer`、`LocalParticipant.getTrackPublication`、`RemoteParticipant.getTrackPublication`、`VideoTrack.addRenderer/removeRenderer`、`SurfaceViewRenderer`。

### SDK / Server 缺失能力
1. **SDK**：`AIMConfig` 无自定义根 CA / TLS 配置；Go Core HTTP/WS 不信任项目根 CA（本轮核心阻断）。
2. **SDK**：`im.sendText` 无 groupID；`SendMessage/SendMessageNotOss` 等回调式 API 未通过 AAR 透传 → 群聊/图片/视频/语音/文件/位置/引用/转发/合并转发发送均 BLOCKED。
3. **SDK**：`SetConversation`、`ChangeInputStates`、`MarkConversationMessageAsRead`、`DeleteConversationAndDeleteAllMsg`、`HideConversation`、`SearchLocalMessages` 回调未透传 → 输入状态、标记未读、删除会话、本地全文搜索 BLOCKED。
4. **SDK/Server**：无 Reaction/消息编辑协议；无单条已读回执事件。
5. **SDK**：`AIMMediaEngine` 未公开 Room/Track/VideoRenderer 官方 API（本轮通过反射复用 Room，建议官方暴露）。
6. **Server**：正式域名无 AIM 路由响应（404）；证书 SAN 不匹配；Token Broker 在正式域名 `/api/login` 404；无用户 Token 刷新接口、无账号密码登录接口；无设备管理 API；无 FCM 推送配置（无 `google-services.json`）。
7. **SDK/Server**：无公开 CacheManager/DownloadManager/Storage Path Provider 类 API。

## 8. 已完成的功能（编译/静态验证 PASS）

- 正式域名统一配置（API HTTPS、WS WSS、Release 默认正式域名；移除 10.0.2.2 默认与明文流量）。
- 根 CA 打包、Network Security Config、OkHttp 统一 TLS 信任（域名/证书链/有效期校验全部保留，无 Trust-all、无空 TrustManager、无 HostnameVerifier 恒真）。
- 四栏一级底部导航：消息｜通讯录｜发现｜我的；通话移出一级导航；发现模块与发现→通话记录二级页面。
- AIM 简约 Design System 延续（品牌色 `#027AFF`、Material 3、Light/Dark、统一组件；发现页无过度装饰、无假数据）。
- Token 失效事件闭环（清理本地会话并提示重新登录；不伪造刷新）。
- 发现页入口配置（显示/隐藏/排序，本地 DataStore 持久化，未实现入口标“开发中”且不可点击）。
- LiveKit 原生视频渲染代码闭环（代码级）：复用 AAR `AIMMediaEngine` 同一 Room，官方 `SurfaceViewRenderer` 渲染本地预览（镜像）与远端视频，群通话按参与者匹配 Track，通话结束/页面销毁时 `removeRenderer`/`release`；不重复连接 Room、不重复注册回调；不使用 `AIMMediaEngine` 私有密钥，不在客户端保存 LiveKit API Key/Secret，不硬编码节点地址。
- 原有 IM/联系人/群组/会话/个人资料/本地通知/通话信令/前台服务功能保留并编译通过。

## 9. IM 真实联调结果

**NOT RUN / BLOCKED**。原因：正式 API/WS 域名路由 404 + 证书 SAN 不匹配 + AAR Go Core 不信任自签 CA + 无可用真机/兼容模拟器 + 无真实测试账号 Token。未执行任何 Mock 冒充联调。

| 项目 | 状态 |
|---|---|
| 登录、Token 校验、退出、多账号切换、登录状态恢复 | 代码保留，真实联调 NOT RUN（正式 Broker `/api/login` 实测 404） |
| Token 自动刷新 | BLOCKED（Server 无刷新接口；客户端按失效事件退出） |
| 单聊/群聊文本、历史分页、离线消息、去重、未读数 | 群聊发送 BLOCKED（SDK）；其余 NOT RUN |
| 图片/视频/语音/文件上传下载 | 上传 RustFS 代码保留，发送 BLOCKED（SDK），真实上传 NOT RUN |
| 引用/转发/合并转发/Reaction/编辑/输入状态/标记未读/单条已读/删除会话/全文搜索 | BLOCKED（SDK/协议缺口） |
| 断网重连、多设备同步 | NOT RUN（AAR/服务端协议无法实测） |

## 10. 媒体上传下载结果

**NOT RUN**：RustFS 对象上传代码沿用上一轮实现（initiate/complete form data + 直传），但本轮未在真机/正式服务验证；正式 API 路由 404 且无账号。未开放公共桶，未修改 RustFS 访问策略，未增加普通媒体 AES。CacheManager/DownloadManager/Storage Path Provider 仍为 SDK 缺口。

## 11. LiveKit RTC 真实测试结果与视频渲染

- **RTC 真实测试：NOT RUN**。没有可用设备与可登录账号，且正式 API `/rtc/get_token` 404、证书不可用；未执行 Room 连接、Track 发布/订阅、音视频通话、通话记录落库验证。未把信令完成写成媒体完成，未声称 Room Connected。
- **视频渲染实现：PASS（编译）**。`CallScreen` 已接入官方 `io.livekit.android.renderer.SurfaceViewRenderer`；`CallRepository` 每 500ms 从 AAR 同一 LiveKit Room 读取 `localParticipant/remoteParticipants` 的 Camera `VideoTrack`；布局支持单聊主画面 + 本地小窗、群通话网格逐成员画面。**真实视频帧渲染验证：NOT RUN**（依赖上述设备/服务条件）。
- 人数限制：Server 负责 9 人上限校验，代码保留参与者 `x/9` 显示；真实并发/上限测试 **NOT RUN**。
- 通话记录：客户端 `CallHistoryEntry` 为本地记录展示，正式 IM 通话记录消息由 Server 权威生成（客户端不伪造）；真实落库验证 NOT RUN。

## 12. FCM 与后台测试结果

| 项目 | 状态 | 说明 |
|---|---|---|
| 本地消息通知 / 来电通知 / 通知渠道 | 代码保留，真机 NOT RUN | WebSocket/本地事件通知 |
| 前台通话服务（microphone/camera 类型） | 代码保留，真机 NOT RUN | Android 14 前台服务类型与权限已在 Manifest 声明 |
| Android 13+ 通知权限运行时申请 | 代码保留，真机 NOT RUN | 登录后请求 POST_NOTIFICATIONS |
| FCM Token 注册/更新、离线推送 | **BLOCKED** | 仓库无 `google-services.json`，未集成 Firebase Messaging，Server 未配置 FCM；未伪造推送成功 |
| 锁屏接听/挂断、后台来电、进程回收、重启恢复、网络切换 | NOT RUN | 无设备/账号环境 |

## 13. 本地存储与多账号隔离结果

- 延续既有实现：`SessionVault` 使用 `EncryptedSharedPreferences` 保存 Token/会话；`SettingsStore` DataStore 按 `SHA-256(userID)` 哈希隔离草稿/会话偏好/名片偏好/通话历史；SDK `dataDir = filesDir`，由 AAR 内部按 `aim/accounts/<LocalAccountID>` 管理（无公开 Storage Path Provider）。
- 本轮新增发现页配置存储于全局 DataStore（非账号敏感数据）。
- 未引入 SQLCipher，未接入历史 AES 媒体容器，未改普通媒体流程。
- 真实多账号切换/隔离运行验证 **NOT RUN**（无设备/账号）；静态与既有单元测试保留。

## 14. UI 设计和四栏导航验收结果

| 项目 | 结果 |
|---|---|
| 底部一级导航固定四栏 消息/通讯录/发现/我的 | **PASS（代码/编译）**：`MainActivity.kt` `MainTab` 仅四项，无“通话”一级 tab |
| 通话入口位于聊天/联系人/群资料/发现→通话记录 | **PASS（代码/编译）**：`DiscoveryScreen` → `calls` 二级路由 → `CallHistoryScreen`；聊天与资料页原有入口保留 |
| 发现页模块化入口、显示/隐藏/排序、未实现标“开发中”或隐藏 | **PASS（代码/编译）**：入口模型 + SettingsStore 持久化配置弹窗，无假数据 |
| AIM 简约视觉、品牌色、Material 3、暗色模式 | **PASS（代码/编译）**：沿用 AimTheme/组件，无新增渐变/重阴影 |
| 真实 UI 交互/滚动/键盘/横竖屏/字体缩放/深色/多尺寸 | **NOT RUN**（无设备/模拟器） |

## 15. 尚需 AIM SDK 或 Server 配合的最小必要接口清单

1. **Server（阻塞当前联调）**：为 `api.im.openaim.cn`、`ws.im.openaim.cn` 重签包含对应 SAN 的证书；确认 API/WS 在正式域名正确路由（当前全部 404）；明确 Token Broker 正式 HTTPS 地址/协议与用户登录方式；明确是否提供 Token 刷新接口。
2. **AIM Android SDK / Go Core（阻塞 TLS 自签名 CA）**：在 `AIMConfig` 与 Go `client.Config` 增加 `tlsCaFile`/`tlsCaPem`（或 `RootCAs *x509.CertPool`），并在 HTTP API 客户端、`internal/interaction/ws_default.go` 的 `websocket.DefaultDialer.TLSClientConfig`、RTC HTTP 客户端统一注入 `RootCAs`；保留 `ServerName`/有效期/主机名校验，禁止 `InsecureSkipVerify=true`。需重出 AAR 并在 Android 解包更新。
3. **SDK 消息门面**：新增窄接口 `im.sendMessage(messageJSON, recvID, groupID)`（支持群聊与文本/图片/视频/语音/文件/位置/引用/转发/合并转发内容，沿用本地已上传的 URL 走 NotOss 路径），替代未透传的 callback `SendMessage/SendMessageNotOss`；同步评估 `im.setConversation/markRead/deleteConversation/inputStates/searchLocalMessages` 窄接口与 callback 透传；Reaction/消息编辑需 Server+Kotlin 协议共同补齐。
4. **SDK RTC**：公开 Room/Track/VideoRenderer 或受控 VideoSink 绑定 API，替代本轮反射复用私有 `room`；暴露媒体连接状态事件（reconnecting/reconnected/failed）。
5. **SDK Storage**：公开 CacheManager/DownloadManager/Storage Path Provider 或文档化 `aim.db` 与 LocalAccountID 规则。
6. **Server 推送**：提供 FCM 配置与 `google-services.json`，并明确新消息/来电推送字段。
7. **测试环境**：提供真实测试账号（用户 Token）与可运行设备/模拟器环境。

## 16. APK 体积分析与优化结果

优化前（本轮中间构建，含未使用 x86）：Debug 135.26MB，Release 112.28MB。
经检查：AAR 仅提供 arm64-v8a/armeabi-v7a/x86_64 的 `libaim_sdk.so` 等；`lib/x86` 下仅有 LiveKit 传递的 `liblkjingle_peerconnection_so.so`（11.27MB）+ 0.01MB 辅助库，无对应 `libaim_sdk.so`，在 x86 上不可运行。已在 `app/build.gradle.kts` 设置 `abiFilters = arm64-v8a, armeabi-v7a, x86_64`，未删除任何 AAR 或 LiveKit 必要能力。

优化后：

| 产物 | 大小 | 说明 |
|---|---|---|
| Debug APK | **122.44 MB** | Debug 未混淆，dex 74.28MB |
| Release APK（未签名，R8 + shrinkResources） | **100.98 MB** | dex 7.12MB，native libs arm64 32.13 + armeabi-v7a 27.83 + x86_64 36.12 MB，res/arsc ~1.6MB |
| Release AAB | **46.13 MB** | 按 ABI 拆分交付，体积显著小于通用 APK |
| 依赖组成 | — | AIM AAR（arm64 `libaim_sdk.so` 21.50MB + 对应 ABI）、LiveKit/WebRTC（arm64 `liblkjingle_peerconnection_so.so` 9.38MB）、`libc++_shared.so` 1.23MB、Jetpack Compose/Material/Hilt/OkHttp/Media3/Coil 等 dex |
| R8 / 资源压缩 | 已生效 | `isMinifyEnabled=true`、`isShrinkResources=true`；dex 从 Debug 74.28MB 降至 7.12MB |
| 重复 Native 库检查 | 未见同 ABI 重复 `libaim_sdk`/WebRTC 条目 | 各 ABI 内 SDK 库单一；x86 已剔除 |
| 进一步优化建议 | — | 可按 ABI 输出 APK split 或仅发布 AAB；Debug 可排除未用 ABI；保留当前全部必要 AAR/LiveKit 能力 |

## 17. 构建与测试结果

| 项目 | 状态 | 证据 |
|---|---|---|
| Debug 构建 `:app:assembleDebug` | **PASS** | `app-debug.apk` 122.44 MB（2026-12-17 10:52） |
| Release 构建 `:app:assembleRelease` | **PASS** | `app-release-unsigned.apk` 100.98 MB（2026-12-17 10:53），R8 + 资源压缩 |
| AAB `:app:bundleRelease` | **PASS** | `app-release.aab` 46.13 MB（2026-12-17 10:53） |
| Android Lint `:app:lintDebug` | **PASS** | 0 errors, 1 warning（`OldTargetApi` targetSdk 34 兼容性保留）；报告 `app/build/reports/lint-results-debug.html` |
| JVM 单元测试 | **PASS 9/9** | `AimFormatTest` 3/3、`ModelsTest` 6/6，0 failures/0 errors |
| Compose UI 测试 | 源码编译 PASS（上一轮 `compileDebugAndroidTestKotlin`），运行 **NOT RUN** | 无设备/模拟器；本轮未改 UI 测试源码 |
| APK 安装 / 运行 | **BLOCKED / NOT RUN** | 无真机；AVD 缺 config.ini + 启动报磁盘不足；系统镜像仅 x86 与 APK ABI 不匹配 |
| 构建环境 | 通过 | compileSdk/targetSdk 36/34，minSdk 24，Gradle 8.9，Java 17，AGP 8.7.3，Kotlin 2.2.10；低内存配置沿用 `-Xmx2560m`/单 worker |

## 18. BLOCKED 项

1. 正式 API HTTPS 真实连接：服务器证书 SAN 不匹配（api.im.openaim.cn 不在 SAN）且已知路由全部 404。
2. 正式 WSS 真实连接：证书不匹配 + Upgrade 404 + AAR Go Core 不信任自签 CA。
3. AAR Go Core 自定义 CA 支持：SDK 未暴露 CA 配置，需改 SDK 并重出 AAR。
4. Android 真机/模拟器安装与运行：无设备，AVD 不可用/磁盘不足/系统镜像 ABI 不匹配。
5. 群聊发送、图片/视频/语音/文件/位置/引用/转发/合并转发发送：AAR 回调式 SendMessage 未透传。
6. Reaction、消息编辑、输入状态、标记未读、单条已读回执、删除会话、本地消息全文搜索：SDK/协议缺口。
7. Token 自动刷新、账号密码登录、设备管理：Server 无对应接口；正式 Broker `/api/login` 404。
8. FCM 推送：无 `google-services.json` 与服务端配置。
9. 正式环境账号/Token 缺失，无法完成双账号 IM/RTC 真实测试。
10. AIM SDK CacheManager / DownloadManager / Storage Path Provider 未公开。

## 19. NOT RUN 项（未执行或无法验证）

- 模拟器/真机首次启动、真实登录/注册/Token 校验/退出/多账号切换/登录恢复。
- IM 单聊/群聊/历史/离线/多设备/未读数/消息状态；图片/视频/语音/文件/位置收发。
- 断线重连、网络切换恢复、去重、消息补拉。
- LiveKit 单聊/群聊语音视频、本地/远端画面、麦克风/摄像头/切换镜头/扬声器/蓝牙、Room 重连/释放、9 人上限、Server 通话记录消息落库。
- 通知、来电通知、锁屏接听/挂断、前台服务、权限拒绝/重授、进程回收、应用重启。
- Compose UI 测试设备运行、横竖屏、深色模式、字体缩放、多尺寸、空/错状态。
- 过期证书拒绝连接的独立真实服务器测试（仅确认未绕过默认有效期校验）。
- 媒体真实上传下载、RustFS 私有访问授权链路。
- 多账号真实数据隔离运行验证。

## 20. 本地 Git 提交记录与 APK 产物

- 基线：`ff590b8 feat(android): AIM native Android client (Kotlin + Compose + Material 3)`
- 本轮提交：`git log` 最新一条（见 `git log --oneline -2`；本地提交，**未 push 远程**）。
- APK 产物：
  - Debug：`D:\temp\im\chat\app\build\outputs\apk\debug\app-debug.apk`（122.44 MB）
  - Release：`D:\temp\im\chat\app\build\outputs\apk\release\app-release-unsigned.apk`（100.98 MB，未签名）
  - AAB：`D:\temp\im\chat\app\build\outputs\bundle\release\app-release.aab`（46.13 MB）

## 21. 已知风险与后续建议

1. **首要**：先修复正式域名证书 SAN 与 API/WS 路由部署，确认 `/rtc/get_token`、`/user/get_users_info` 等在 `https://api.im.openaim.cn` 可达。
2. **其次**：SDK 增加自定义 CA 支持并重出 AAR；在此之前 Android 客户端即使 OkHttp/LiveKit 信任根 CA，SDK Go Core 仍无法完成 HTTPS/WSS 登录连接。
3. LiveKit Room 视频渲染当前通过反射访问私有 `room` 字段，存在 AAR 升级字段改名风险；应推动 SDK 官方公开 Room/Track/Renderer 或视频 Sink API。
4. Release APK 未签名，正式分发需配置 keystore；建议使用 AAB，按 ABI 分发。
5. 反射/反射 Track 观察与 500ms 轮询为低风险实现但未经真机验证；真机需验证视频渲染首帧、前后台切换、权限拒绝与断开释放。
6. `AimTls` 仅信任 AIM 根 CA；如未来 RustFS/Token Broker/LiveKit 使用其他公共 CA 域名，需根据 SCC 配置扩展信任域（保持域名与有效期校验，不放宽全局）。
7. 正式环境上线前需补齐 FCM 配置、Token 刷新协议、账号登录协议与回调式 SDK 窄接口。