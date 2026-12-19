# Android 聊天输入框微信化改造报告

> 范围：`feature/chat` 聊天页输入栏与底部面板（纯 UI，不涉及 AIM SDK 改动）
> 时间：2026-12-18

## 一、目标

把 Android 聊天页输入区改成微信布局：

- 输入框最左侧：语音输入切换按钮（点击后输入框变为「按住说话」）
- 输入框右侧：表情按钮、加号按钮
- 点表情：在输入栏**下方**展开表情面板
- 点加号：在输入栏**下方**展开功能面板（图片 / 视频 / 文件 / 位置）

改造前的问题：表情面板渲染在输入栏**上方**；附件入口是 `ModalBottomSheet` 弹出层（含图片/视频/文件/语音消息/位置五行），与微信的「下方面板四宫格」不一致，且面板与键盘无互斥逻辑。

## 二、改动清单

### 1. `feature/chat/.../ChatViewModel.kt`

| 变更 | 说明 |
| --- | --- |
| `toggleEmoji()` | 打开/关闭表情面板，同时强制 `attachmentMenuOpen = false`（两面版互斥） |
| `toggleAttachmentMenu()` | 打开/关闭功能面板，同时强制 `showEmoji = false` |
| `closeInputPanels()`（新增） | 关闭全部底部面板，供「输入框获焦」「点击消息列表」时调用 |
| `toggleVoiceInputMode()` | 切换语音模式时一并关闭两个面板 |
| `send()` | 发送后关闭功能面板 |

### 2. `feature/chat/.../ChatScreen.kt`

输入栏结构改为：

```
Surface(tonalElevation = 2dp)
└─ Column(navigationBarsPadding, imePadding)
   ├─ Row  ← 输入栏
   │  ├─ IconButton  语音/键盘切换（Mic / Keyboard）
   │  ├─ ChatInputField（或语音模式下的「按住说话」条）
   │  ├─ IconButton  表情（EmojiEmotions / 面板打开时变 Keyboard）
   │  └─ 圆形发送按钮（有草稿）或 IconButton 加号（Add，常显）
   └─ when {
        showEmoji         -> EmojiPanel()        // 表情面板
        attachmentMenuOpen -> AttachmentPanel()  // 功能面板
      }
```

- **新增 `ChatInputField`**：`BasicTextField` 自绘胶囊输入框（`RoundedCornerShape(10.dp)`、`surfaceVariant` 底色、无描边、最小高 42dp / 最大 110dp、最多 4 行、主题色光标、空值显示「消息…」）。未复用 `core:design` 的 `AimTextField`，因为它是固定中号圆角 + OutlinedTextField 描边，与微信胶囊样式不符。
- **新增 `EmojiPanel`**：8 列 `LazyVerticalGrid`、48 个常用 emoji、面板高 248dp、底部左侧「表情」标签 + 右侧「发送」按钮（`enabled = canSend`）。
- **新增 `AttachmentPanel` + `RowScope.AttachmentGridItem`**：四宫格「图片 / 视频 / 文件 / 位置」，56dp 圆角方块 + 图标 + 文案，底部小圆点分页指示（为后续扩展第二页留位）。
- **删除**：旧的表情面板（位于输入栏上方）、`AttachmentOption` 列表项、整个附件 `ModalBottomSheet` 块（`ModalBottomSheet` import 因 `MessageActionSheet` 仍在用而保留）。
- **键盘与面板互斥**：点表情/加号前调用 `focusManager.clearFocus()` 收起键盘；输入框获焦时调用 `closeInputPanels()`。
- **点击消息列表空白处**：`detectTapGestures` → 收起键盘 + 关闭面板（微信行为）。
- 保留原有全部能力：按住说话（长按录音、上滑 70dp 取消）、录音浮层、位置选择器、媒体选择器、图片视频预览发送链路。

## 三、交互对照（微信 vs 现在）

| 场景 | 微信 | 现在 |
| --- | --- | --- |
| 左侧语音按钮 | 点后输入框变「按住说话」，按钮变键盘图标 | 一致 |
| 右侧两个按钮 | 表情 + 加号 | 一致 |
| 点表情 | 输入栏下方展开表情面板，图标变键盘 | 一致（再点收起） |
| 点加号 | 输入栏下方展开四宫格功能面板 | 一致（再点收起） |
| 有草稿时 | 加号变为「发送」 | 一致（圆形发送按钮） |
| 点击聊天区 | 收起键盘/面板 | 一致 |
| 语音模式下的右侧按钮 | 表情 + 加号保留 | 一致 |

## 四、验证

| 项 | 结果 |
| --- | --- |
| `:feature:chat:compileDebugKotlin` | ✅ BUILD SUCCESSFUL（仅一条既有 `Icons.Rounded.Undo` 弃用警告） |
| `:app:assembleDebug` | ✅ BUILD SUCCESSFUL，APK `app/build/outputs/apk/debug/app-debug.apk`（175,362,480 B，2026-12-18 20:32） |
| `:feature:chat:testDebugUnitTest` | NO-SOURCE（该模块无 JVM 单测） |
| 设备运行期验证 | ⚠️ 未完成，原因见下 |

### 运行期验证受阻说明

- 本机 AVD `aim29` 是 **x86（32 位）** 镜像（`ro.product.cpu.abi=x86`）；APK 原生库来自 `core/aim-sdk/src/main/jniLibs`，只含 `arm64-v8a / armeabi-v7a / x86_64`，因此 `adb install` 报 `INSTALL_FAILED_NO_MATCHING_ABIS (res=-113)`。
- 通过 `sdkmanager` 安装 `system-images;android-29;google_apis;x86_64` 的操作已发起，但**用户拒绝执行**，故未下载、未安装。
- 未做任何 Mock/降级构建来伪造运行效果。

### 在你自己的设备上验证（1 分钟内）

```powershell
# 手机开启 USB 调试后
& 'D:\Program Files\Android\Sdk\platform-tools\adb.exe' install -r -d `
  'D:\temp\im\chat\app\build\outputs\apk\debug\app-debug.apk'
```

进入任一会话，逐个验证：

1. 点最左麦克风 → 输入框变「按住说话」；长按说话、上滑取消；再点键盘图标恢复输入。
2. 点表情 → 面板在输入栏下方展开，图标变键盘；选 emoji 追加到草稿；有草稿时底部「发送」可点。
3. 点加号 → 下方出现图片/视频/文件/位置四宫格；点「图片」直接拉起相册，面板自动收起。
4. 点输入框 → 面板收起、键盘弹出；点聊天区空白 → 键盘与面板一起收起。
5. 输入文字 → 加号位置变为圆形发送；发送后面板全部关闭。

若你希望我跑通模拟器截图，有两个可选方式：连一台 arm64 真机（`adb devices` 能看到即可），或允许安装 `system-images;android-29;google_apis;x86_64` 镜像后我用 `aim29` 重建 x86_64 AVD 截图。

## 五、未提交

改动仅在工作区，未执行任何 `git commit / push`。
