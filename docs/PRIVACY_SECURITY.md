# 隐私与安全说明

## 1. 本地存储

| 数据 | 存储方式 | 说明 |
|---|---|---|
| 账号 Token / 会话列表 / active_user | `EncryptedSharedPreferences`（AndroidX Security Crypto 1.1.0-alpha06，MasterKey AES-256-GCM） | `SessionVault`；退出登录会移除当前账号 Token；切换账号校验目标 Token 后才设为 active |
| 服务地址（API/WS/Broker） | DataStore Preferences（`aim_settings`） | 默认模拟器宿主地址 `10.0.2.2` |
| 主题模式 / 通知开关 / 免打扰 | DataStore Preferences | 明文偏好 |
| 会话草稿 / 会话偏好 / 名片偏好 / 通话历史 | DataStore Preferences | 按账号 `SHA-256(userID)` 截断 16 位作为 key 后缀隔离；通话历史最多保留 100 条 |
| SDK 本地数据库/文件 | AAR 内部 `dataDir = filesDir.absolutePath` | 由 SDK 管理，应用不直接访问其内部表结构 |

- `android:allowBackup="false"`：禁止系统备份导出加密凭据与本地数据。
- 未接入任何第三方分析/广告 SDK。
- 网络请求：`usesCleartextTraffic="true"` 仅为本地开发/内网调试服务端（HTTP/WS）需要；生产部署应切换 HTTPS/WSS 并关闭明文流量。

## 2. 权限

| 权限 | 用途 | 申请时机 |
|---|---|---|
| INTERNET / ACCESS_NETWORK_STATE | SDK 连接、HTTP API、WS、媒体传输 | 安装时授予 |
| RECORD_AUDIO | 语音/视频通话与语音消息 | 登录后运行时申请 |
| CAMERA | 视频通话 / 拍摄 | 登录后运行时申请 |
| MODIFY_AUDIO_SETTINGS / VIBRATE / WAKE_LOCK | 通话音量路由、通知震动、通话唤醒 | 安装时 |
| FOREGROUND_SERVICE + MICROPHONE/CAMERA | 通话期间前台服务保活 | 通话时由 `AimCallForegroundService` 声明 |
| POST_NOTIFICATIONS | Android 13+ 本地消息/来电通知 | 登录后运行时申请 |
| BLUETOOTH_CONNECT | 蓝牙音频路由（maxSdkVersion 34） | 系统/运行时 |

## 3. 凭据与日志

- Token 仅保存在加密 Prefs；不写入日志与普通 SharedPreferences。
- 用户错误消息经 `AimSdkManager.mapError` 归一化，避免直接暴露底层堆栈。
- Token 更新会先调用 `/user/get_users_info` 校验 Token 与当前用户匹配后才调用 `sdk.setToken` 并写回 Vault。
- 管理员 Token（`platformId == 10`）在手动 Token 登录入口被拒绝，仅允许普通用户 Token。

## 4. 未完成项

- 未实现应用级锁屏（PIN/生物识别）与消息本地端到端加密（依赖 SDK/协议）。
- 未提供证书固定（Certificate Pinning）与生产 HTTPS 配置。
- Release APK 当前使用默认未签名输出，正式分发需配置签名 keystore。