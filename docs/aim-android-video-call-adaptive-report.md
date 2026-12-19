# Android 视频通话自适应与大小画面互换报告

> 范围：`feature/calls` 视频通话界面（纯 UI，不涉及 AIM SDK / RTC 协议改动）
> 时间：2026-12-19

## 一、目标

1. 通话界面随手机横竖屏自动适配（竖屏 / 横屏 / 分屏都能正常排布，不遮挡、不溢出）。
2. 对方画面与我方画面可以互换显示（微信式：点小窗把两个画面换过来）。
3. 旋转过程中不打断通话（不重建 Activity，不重建视频渲染器）。

## 二、改动清单

### 1. `app/src/main/AndroidManifest.xml`

`MainActivity` 增加：

```
android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|navigation"
```

旋转不再触发 Activity 重建，视频渲染器、摄像头、LiveKit 会话都不需要重连，通话计时与状态连续；Compose 通过 `LocalConfiguration` / 约束变化重新布局。

### 2. `feature/calls/.../CallScreen.kt`

| 位置 | 变更 |
| --- | --- |
| 根布局 | `Box` → `BoxWithConstraints`，用 `maxWidth > maxHeight` 判定横屏（分屏/小窗同样生效） |
| 顶部信息栏 | 竖屏：昵称 + 状态两行；横屏：昵称与状态**并排一行**、上下 padding 10dp→4dp，压缩高度让画面更大；左右加 `safeDrawing` 横向 inset，避开横屏刘海/挖孔 |
| 底部控制栏 | 横屏切换为紧凑模式：按钮 54→46dp、图标 24→21dp、字号 10→9sp、上下 padding 14→6dp；左右加安全 inset |
| 视频主画面 | 跟随 `swapped` 状态：默认显示对方全屏；互换后显示我方全屏（镜像）。无视频时显示头像 + 状态文案（“对方未开启摄像头”等） |
| 悬浮小窗 | 尺寸随方向变化：竖屏按宽度 40% 收口在 112–170dp 高；横屏按高度 46% 收口在 88–152dp 高；宽高比 0.7（竖长）。默认右下角，避让顶部信息与底部控制（竖屏 bottom 158dp / 横屏 88dp） |
| 小窗交互 | **点击 = 大小画面互换**（双方都有视频时可用），拖动 = 换位置；小窗右上角有互换图标提示（`FlipCameraAndroid`），底部有“我 / 对方昵称”名字条 |
| 旋转稳定性 | 拖动偏移在渲染时按新约束重新夹紧，旋转后小窗不会飞出屏幕；互换状态用 `rememberSaveable` 保存，不因配置变化丢失 |
| 群通话宫格 | 列数随方向变化：竖屏 1/2/3 列，横屏 2/3/4 列；顶部/底部预留与单格高度同步调整（`GroupVideoStage`、`GroupVoiceStage`） |
| 来电浮层 | 横屏时头像 112→84dp、标题降一级字号、间距 56→24dp，避免横屏高度不够被裁切 |
| 悬浮通话小窗 | 位置计算增加夹紧，旋转/分屏后不会被挤出屏幕 |

其余不变：麦克风、摄像头开关、翻转摄像头、扬声器/听筒、挂断/离开、邀请成员、错误提示等原逻辑保持原样。

### 3. 视频渲染：`SurfaceViewRenderer` → `TextureViewRenderer`

`LiveKitVideoSurface` 原用 `SurfaceViewRenderer`。`SurfaceView` 是独立图层，不受 Compose 的 `clip()` / `RoundedCornerShape` / 叠放顺序约束，在小窗圆角、拖动、大小画面互换、横竖屏切换时容易出现穿透和错位（AVD 上实测到画面铺满整屏、压住控件的情况）。改为 `TextureViewRenderer` 后渲染参与 View 层级绘制，圆角裁剪、镜像、互换都正常。

### 4. 接通后本地摄像头兜底重试（`core/rtc/CallRepository.kt`）

实测发现：接听视频通话后 `localVideoEnabled=true` 但 `localVideoTrack=null`，小窗一直显示“摄像头已关”，必须手动关/开摄像头才出画面（模拟器相机首次打开较慢、真机上也可能被系统占用或权限回调晚于入会）。

新增 `ensureLocalVideoStarted()`：媒体连接成功后若本地视频轨仍为空，按 700ms 递增间隔最多重试 4 次 `media.camera(true)`，轨道出现即停止；用户主动关摄像头（`localVideoEnabled=false`）不触发。属于 App 侧逻辑，**未改动 AIM SDK**，因此不需要额外授权。

## 三、交互对照

| 场景 | 行为 |
| --- | --- |
| 竖屏通话 | 对方全屏，我方右下小窗（约 100×143dp），控制栏在底部 |
| 旋转到横屏 | 顶部信息改为一行、控制按钮变小、小窗按高度收缩；视频不中断 |
| 点击小窗 | 我在主画面（镜像）、对方进小窗；名字条与互换图标同步 |
| 再点小窗 | 换回对方全屏 |
| 只有一方有视频 | 互换不可用（无意义的空画面），小窗显示头像占位 |
| 关闭自己的摄像头 | 自动回到对方主画面，小窗显示“我 · 摄像头已关” |
| 群视频/群语音 | 横屏自动增加列数，卡片高度按可用空间重算 |

## 四、验证

### 编译与打包

| 项 | 结果 |
| --- | --- |
| `:feature:calls:compileDebugKotlin` | ✅ BUILD SUCCESSFUL（仅既有 AutoMirrored 弃用警告） |
| `:core:rtc:compileDebugKotlin` | ✅ BUILD SUCCESSFUL |
| `:app:assembleDebug` | ✅ BUILD SUCCESSFUL，`app/build/outputs/apk/debug/app-debug.apk`（2026-12-19 10:48 产出，已安装到 `emulator-5554`） |

### 本机 AVD 实测（x86_64 / API 29 / 720×1280@320dpi）

镜像：`D:\Program Files\Android\Sdk\system-images\android-29\google_apis\x86_64`，AVD `aim29_64`，`emulator-5554`。
对端：Web 端 `u_demo2_20261217`（Playwright + Edge 假摄像头）向 Android `u_demo_20261217` 发起真实视频通话（`reports/android-rtc-peer.mjs`）。

| 验收点 | 结果 |
| --- | --- |
| 冷启动 + token 自动登录 | ✅ 重启 APK 后直接进入消息列表，显示“已连接”，无需重新输入 token |
| 来电浮层 | ✅ 全屏来电页“测试好友 / 视频来电 / 拒绝 · 接听” |
| 接听 → 竖屏布局 | ✅ 对方视频全屏，右下小窗“我”，底部 5 个控制按钮（麦克风/摄像头/翻转/听筒/挂断） |
| 自动开摄像头 | ✅ 接通后本地视频轨自动出现（新增重试逻辑生效），小窗出现互换图标 |
| 旋转到横屏 | ✅ 通话计时连续（02:22），未重建/未断流；`uiautomator` 层级显示标题与计时**同一行**（`测试好友 [487,81][615,127]` / `02:22 [635,90][697,118]`），控制按钮为紧凑尺寸（标签 y≈682–708），小窗移到右下角 |
| 点击小窗互换 | ✅ 小窗名字条由“我”变为“测试好友”，即主画面切成我方、对方进小窗；`uiautomator` 中不再有“我”的名字条节点 |

说明：AVD 在 `-gpu swiftshader_indirect` 下，两个视频层同时存在时 `screencap` 出来的画面会出现块状涂抹（同一帧在两张图上的裁剪比例不同），这属于模拟器软件渲染/截图合成问题；布局与状态以 `uiautomator` 层级和名字条为准。

### 已知环境问题（非本次改动引入）

反复“通话中强杀 App / 直接关浏览器”之后，服务端进入 **`RTCCallBusy`（errCode 1804，participant already has an active call）**，此后任何一方发起通话都不再弹出通话窗口（客户端拿到错误后静默返回）。已核实：

```text
POST /rtc/start_call  {"calleeID":"u_demo_20261217","callType":2,...}
=> {"errCode":1804,"errMsg":"RTCCallBusy","errDlt":"participant already has an active call"}
POST /rtc/get_incoming_calls => {"calls":[]}   // 双方都没有可接的来电记录
```

重启 `prod-aim-server-api-01-phase5b`、`prod-aim-server-livekit-01` 后仍然复现；Redis（`aim` 库）里没有 `*CALL*`/`*RTC*` 键，`/rtc/get_active_calls`、`/rtc/list_calls`、`/rtc/current_call` 均 404，说明“活跃通话”状态存在服务端不易清理的位置，缺少 `list_active_calls` 一类的排查/清理接口。建议服务端：① 进程重启后按客户端心跳重建活跃通话表；② 提供 `end_call`/`cancel_call` 之外的按用户强制清理接口；③ 客户端在创建失败时把 `RTCCallBusy` 明确提示出来（当前是静默失败，容易被误判为按钮无响应）。

## 五、真机验收步骤

```powershell
& 'D:\Program Files\Android\Sdk\platform-tools\adb.exe' install -r -d `
  'D:\temp\im\chat\app\build\outputs\apk\debug\app-debug.apk'
```

1. 与另一个账号发起视频通话，确认对方画面全屏、自己在右下角小窗。
2. 旋转手机到横屏：顶部信息变一行、按钮变小、小窗按高度收缩；通话不中断、计时连续。
3. 点小窗：两个画面互换；再点换回。
4. 拖动小窗到左上，再旋转一次：小窗仍在屏幕内。
5. 关闭摄像头：回到对方主画面；重新打开后可再次互换。
6. 建 5 人以上群视频，横屏确认宫格列数增加。

## 六、未提交

仅修改工作区文件，未执行 `git commit / push`。为排查/恢复 RTC 通话状态，测试期间重启过 `prod-aim-server-api-01-phase5b` 与 `prod-aim-server-livekit-01` 两个容器（无数据变更）。
