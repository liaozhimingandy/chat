# AIM Android 客户端第三轮修复报告

日期：2026-12-19　范围：`D:\temp\im\chat`（未改动 AIM SDK / 服务端代码）

本轮处理三件事：①彻底排查并修复"当前已有进行中的通话"；②聊天图片四周蓝色空隙；③生产包隐藏服务地址配置、精简"关于我们"。

---

## 一、通话 Busy（"当前已有进行中的通话"）彻底排查

### 1.1 现象与链路

发起语音/视频通话时，客户端直接提示"当前已有进行中的通话"，或服务端返回 `1804 RTCCallBusy`（`participant already has an active call`）。

排查路径与结论：

| 检查点 | 结果 |
| --- | --- |
| 客户端本地 `_state.active` 残留 | 是原因之一（进程被强杀后本地状态由 SharedPreferences 恢复） |
| Redis（`aim` 库）通话键 | 不存在 `*CALL*` / `*RTC*` 键，不是缓存导致 |
| 服务端内存/回收任务 | `reconcile.enabled=true`、`intervalSeconds=15`，但**未能回收 connected 状态** |
| 数据库 `rtc_calls` | 找到卡死记录：`state=3`（connected）、`end_time=0`、无 `end_reason` |

根因（两层）：

1. **服务端缺陷**：参与者已连接（state=3）但房间已消失时，服务端没有兜底回收；`callTimeoutSeconds: 45` 只作用于振铃阶段。只要出现一次异常断连（进程被杀、模拟器崩溃、断电、网络硬断），这行记录就会永久停留在 state=3，双方之后发起任何单聊通话都会被判 `RTCCallBusy`。
2. **客户端缺口**：被叫 `acceptSingle` 只更新 UI，**没有记住 callID**；一旦接听后进程被杀，重启后本地既没有 active 状态、也没有 callID，`cleanupStaleSingleCall()` 的三种来源全部落空，无法向服务端 EndCall。

### 1.2 本轮复现（真实环境，非构造）

- 通过 Web 端（`u_demo2_20261217`）发起视频通话 → Android 接听成功（界面计时 00:04，Web 侧日志 `call connected on web side`）。
- 通话中模拟器崩溃退出（`qemu-system-x86_64` 进程消失，adb 断连），**未经任何正常挂断**。
- 之后查库得到新的卡死行：`call_id=6927eb0726a806e2`，`state=3`，`end_reason` 为空——与线上用户遇到的现象完全一致，说明该缺陷稳定可复现。

### 1.3 客户端加固（已落地，`core/rtc/CallRepository.kt`）

1. **接听即记忆**：`acceptSingle()` 成功后调用 `rememberSingleCall(callID)`；振铃阶段 `onSingleIncomingEvent()` 也记忆 callID，保证"接听后被杀"和"响铃时被杀"两种场景都能在下次启动时找到这通电话。
2. **启动/重连自动回收**：新增 `recoverStaleCallOnConnect()`，在 SDK `CONNECTED` 时执行——若本机没有任何通话界面，但上次记住的 callID 在服务端仍是 1/2/3（活跃），就主动 EndCall，成功后清除记忆。这样即使服务端没有兜底，客户端自己也能把窗口期内的残留通话收掉。
3. **本地守卫改为先复核再拦截**：`startSingle()` 不再一看到本地 `active` 就抛"当前已有进行中的通话"；先 `reconcileActive()` 对齐服务端，若仍活跃且"从未连接、无媒体、已超过 20 秒"（`LOCAL_STALE_CALL_MS`），判定为残留并 EndCall 后继续发起；`startedAt` 未知（=0）时不判定为残留，避免误杀正常通话。
4. **1804 兜底增强**：`cleanupStaleSingleCall()` 在 `getState` 查询失败时也会尝试一次 EndCall；本地/远端终态清理（`localHangup` 成功、`finalizeRemoteTerminal`、`scheduleClear`）都会 `forgetSingleCall(callID)`，避免记忆过期的 callID。

### 1.4 数据恢复

本轮两行卡死记录均已手工恢复为终态，验证通话能力恢复正常：

```
8cde4d9ce39ce3f9 → state=4 (stale_cleanup)          # 上一轮
6927eb0726a806e2 → state=4 (stale_cleanup_manual)   # 本轮复现产生
```

恢复后用 Web 端发起视频通话：`callWindow=1`，页面无任何"进行中 / 繁忙"报错（`reports/call-attempt2.mjs`）。

### 1.5 仍建议服务端补一层兜底（需你授权后我再改）

`rtc_calls` 中 `state in (1,2,3)` 且 `end_time=0`、`update_time` 超过 N 分钟（建议 ≥ 60s 且房间已不存在）的行，在 reconcile 任务里统一置 `state=4 / end_reason=stale`。客户端修复只能覆盖"同一账号再次启动 App"的情况；两方长期不打开 App 时仍要靠服务端回收。

---

## 二、聊天图片四周蓝色空隙

### 2.1 原因

`ImageMessage` 把图片塞进固定尺寸盒子（横图 220dp 宽、竖图 220dp 高），内部用 `ContentScale.Fit`；图片比例与盒子比例不一致时必然留边，露出的是**我方气泡底色（主题蓝）**，再叠加气泡内 `padding(12dp/9dp)`，视觉上就是"图片四周一圈蓝框"。

### 2.2 修复

1. `ImageMessage` 改为按 `width/height` 计算**与图片同比例**的盒子（`imageDisplaySize()`：最长边 220dp、最短边 ≥76dp、超长图总高 ≤300dp），`AsyncImage` 改为 `fillMaxSize()`；盒子与图片同比后 Fit 不再留边。
2. 原始宽高缺失时（部分 Web 端上传/历史消息）用 `ContentScale.Crop` 填满，同样不出现空隙。
3. `AimMessageBubble` 新增 `bareContent` 参数：图片走"裸内容"模式——无气泡底色、无描边、内边距为 0，圆角 10dp 由图片自身承担（微信同款观感）。文字、语音、文件等消息保持原气泡样式不变。

### 2.3 实测（AVD `emulator-5554`，720×1280 / 320dpi）

| 场景 | 结果 |
| --- | --- |
| 本人发送图片（横图 hero.png） | 图片铺满圆角区域，**无蓝色边框/空隙**（`reports/shots/r12-image-full.png`） |
| 对方（Web）发来竖图 720×1280 | 显示约 247×440 px，严格保持 0.5625 比例，无白边（`reports/shots/r14-incoming-full.png`） |

---

## 三、生产环境隐藏服务地址配置 + 精简"关于我们"

### 3.1 构建开关

`app/build.gradle.kts` 新增两个 BuildConfig 字段，debug 与 release 分别取值：

| 字段 | debug（测试包） | release（生产包） |
| --- | --- | --- |
| `AIM_ALLOW_ENDPOINT_EDIT` | `true` | `false` |
| `AIM_ENV_LABEL` | `测试环境` | `正式环境` |

release 生成的 `BuildConfig.java` 已核对：`AIM_ALLOW_ENDPOINT_EDIT = false`、`AIM_ENV_LABEL = "正式环境"`、API/WS/Broker 均为正式域名。

### 3.2 三处入口全部受控

1. **登录页**：右上角"服务地址设置"图标与地址面板仅在 `allowEndpointEdit=true` 时渲染。
2. **设置页**：`showServerConfig` 由 `BuildConfig.DEBUG` 改为 `BuildConfig.AIM_ALLOW_ENDPOINT_EDIT`，"开发测试 → 服务地址"整块卡片在生产包不出现。
3. **路由兜底**：`settings/server` 路由在生产包不渲染配置页，被打开时立即回退，杜绝被外部跳转绕过。

### 3.3 关于页精简

只保留两块信息：

- 软件版本：`26.12.1-beta (1)`（版本名 + 版本号）
- 运行环境：`测试环境` / `正式环境`

移除了核心组件版本、SDK 版本刷新等内部信息；设置页入口副标题同步改为"版本与环境信息"。

---

## 四、验证矩阵

| 验证项 | 方式 | 结果 |
| --- | --- | --- |
| debug 编译 | `:app:assembleDebug` | 通过 |
| release 编译（R8 + 资源压缩） | `:app:assembleRelease` | 通过（产物 `app-release-unsigned.apk` 101.9MB） |
| release BuildConfig 取值 | 读 `generated/.../release/BuildConfig.java` | `AIM_ALLOW_ENDPOINT_EDIT=false`、环境=正式环境 |
| 自动登录 | 强杀进程后重启 App | 直接进入会话列表，未要求重新登录 |
| 图片气泡（本人/对方） | AVD 实拍 + Web 端发图 | 均无蓝色/白色空隙，比例正确 |
| 关于页 / 设置页 | AVD 实拍 | 版本+环境两行，无内部信息 |
| 来电与接听 | Web 端真实呼叫 → Android 接听 | 来电全屏界面 → 接通计时 00:04 |
| 异常断连产生卡死通话 | 通话中模拟器崩溃 | 复现 `state=3` 卡死行 |
| 卡死记录清理后通话能力 | 数据恢复 + Web 再发起 | 通话窗口正常打开，无 busy 报错 |
| 客户端自动回收（需真机/模拟器复跑） | 需在设备上启动 App 触发 `recoverStaleCallOnConnect` | **本轮未能执行**（见下） |

### 未能完成的验证：客户端自动回收

执行过程中模拟器在通话中异常退出，随后无法再启动：

```
ERROR | Not enough disk space to run AVD 'aim29_64'. Exiting...
```

两个系统盘同时告急：C 盘剩余 0.30GB、D 盘剩余 0.47GB（清理 build 产物与 Docker 悬空镜像后仍不足，AVD 自身镜像 7.4GB 且 D 盘被用户数据占满）。因此"强杀 → 重启 App → 自动回收残留通话"这条链路只有代码与编译验证，**缺少设备实测**。建议腾出 ≥5GB 空间后我立即补跑该用例（脚本已就绪，只需 `adb shell am force-stop com.alsoapp.im` → 重启 → 查 `rtc_calls` 是否自动变 state=4）。

---

## 五、改动清单

| 文件 | 改动 |
| --- | --- |
| `core/rtc/.../CallRepository.kt` | 接听/振铃记忆 callID；新增 `recoverStaleCallOnConnect()`；`startSingle` 先 reconcile 再判定并回收残留；`cleanupStaleSingleCall` 查询失败兜底 EndCall；终态清理记忆；新增 `LOCAL_STALE_CALL_MS` |
| `core/design/.../AIMComponents.kt` | `AimMessageBubble` 新增 `bareContent`（无底色/无内边距/10dp 圆角） |
| `feature/chat/.../MessageRenderers.kt` | 图片按真实比例计算尺寸、`fillMaxSize`、未知宽高用 Crop、图片消息走裸内容模式 |
| `app/build.gradle.kts` | 新增 `AIM_ALLOW_ENDPOINT_EDIT` / `AIM_ENV_LABEL`（debug=true/测试环境，release=false/正式环境） |
| `feature/auth/.../AuthScreen.kt` | 新增 `allowEndpointEdit`，网关图标与地址面板受控 |
| `app/.../MainActivity.kt` | 登录页传入开关；设置页 `showServerConfig` 改用新开关；`settings/server` 路由兜底；关于页传 `envLabel` |
| `feature/profile/.../AboutScreen.kt` | 重写为"软件版本 + 运行环境 + 版权"，移除组件版本 |
| `feature/profile/.../SettingsScreen.kt` | "关于 AIM"副标题改为"版本与环境信息" |

未改动 AIM SDK（AAR）与服务端代码；服务端兜底补丁需另行授权后实施。

---

## 六、产物

- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`（123.9MB，2026-12-19 14:06）
- Release APK（未签名）：`app/build/outputs/apk/release/app-release-unsigned.apk`（101.9MB）
- 实测截图：`reports/shots/r11-image-sent.png`、`r12-image-full.png`、`r14-incoming-full.png`、`r17-about.png`、`c2-incoming.png`、`c3b.png`

## 七、遗留

1. 磁盘空间：C 0.30GB / D 0.47GB，模拟器无法启动，需清理后再补跑"自动回收"实测。
2. 服务端 `rtc_calls` 兜底回收未实现（客户端已尽量自愈）。
3. 图片消息采用无气泡裸图样式（微信同款），若希望保留浅灰描边可再调。
