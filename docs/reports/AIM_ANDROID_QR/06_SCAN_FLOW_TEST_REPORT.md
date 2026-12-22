# 6. 扫码完整流程测试报告

## 6.1 扫码入口与解析规则

- 入口：添加朋友页「扫一扫」→ `scan` 路由 → `ScanScreen`。
- 复用既有 Camera + ZXing 相机扫码与相册选图识别；未额外引入 CameraX/ML Kit。
- 解析顺序：
  1. 先尝试既有 `LoginTicket.parse`（Web 登录二维码），保持登录扫码原逻辑。
  2. 使用 `InviteQrParser.parse` 做严格邀请链接/Token 校验：
     - 仅接受 HTTPS
     - 仅接受官方域名白名单：`im.alsoapp.com`、`www.alsoapp.com`、`aim.alsoapp.com`、`alsoapp.com`
     - 路径必须为 `/invite/{token}`，允许一个可选尾斜杠、query 与 fragment（fragment 忽略）
     - Token 必须为 43 位 Base64URL `[A-Za-z0-9_-]{43}`
     - 拒绝旧 `aim-qr://`、`http://`、端口、userinfo、额外路径、非白名单域名
  3. 有效邀请：导航到统一预览页 `invite?url=<encoded canonical url>`。
  4. 非法二维码：弹出提示对话框，支持复制内容或继续扫描；不自动执行任何邀请业务。
- 相册选图识别与相机扫码共用同一结果回调与校验流程。

## 6.2 App Links

- `MainActivity` 的 `VIEW / BROWSABLE` intent-filter 支持 HTTPS 官方域名 + `pathPrefix="/invite/"` + `autoVerify="true"`。
- 冷启动/后台唤起：
  - 解析 Intent data 为合法邀请 URL 后写入 `NotificationLaunch.inviteUrl`
  - 已登录：`MainNavigation` 通过 `LaunchedEffect` 跳转 `invite?url=...`
  - 未登录：登录完成出现 `me` 后跳转预览页
- 由于统一走 `QRInvitePreviewScreen`，App Link 与扫码行为一致，不自动接受邀请。

## 6.3 邀请预览与确认流程

`QRInvitePreviewScreen` + `InvitePreviewViewModel`：

1. 调用 `im.resolveInvite(tokenOrUri)`，展示用户或群资料（头像、昵称/群名、群人数、简介等）。
2. 通过 SDK 查询关系：
   - 好友邀请：`im.friends()`、`im.friendApplications()` 判断 `SELF / FRIEND / PENDING / NONE`
   - 群邀请：`im.groups()` 判断 `MEMBER / NONE`
3. 按状态展示按钮与文案：
   - 自己 / 已是好友 / 已是群成员：禁用或显示提示
   - 已有待处理好友申请：提示等待处理
   - 可接受：用户点击「添加好友」/「加入群聊」后才发起写入
4. 好友确认后调用 `im.acceptFriendInvite(tokenOrUri, reqMsg)`：
   - 成功：展示「已发送好友申请」等结果
   - 1304 已是好友、1301 自己、1302 对方拒绝、1907 已有申请：展示对应错误/状态
5. 群确认后调用 `im.acceptGroupInvite(tokenOrUri, reqMsg)`：
   - 直接加入：成功提示并延时 300ms 跳转群聊 `chat/sg_<groupID>`，通过 `joinedNow` 防止返回后重复自动跳转
   - 需要审核：提示已提交申请，等待群主/管理员审核
   - 1908 已是成员：展示「进入群聊」
   - 1909 群满、1910 封禁、1902/1903/1904 失效：展示对应文案
6. 链接失效/解析失败：展示错误状态页与重新扫码/返回入口。

## 6.4 自动化测试结果

- `InviteQrParserTest`（7 项）：合法官方域名、多官方域名、尾斜杠/query/fragment、大写 Token 拒绝/接受边界、拒绝旧协议、非白名单域名、畸形链接。
- `QRCodeGeneratorTest`（5 项）：ZXing 回读二维码内容等于完整邀请 URL、留白/尺寸断言、群默认配置、邀请标签文案、错误码映射（1902/1903/1904/1905/1908/1907/1304）。
- 命令：`:feature:qr:testDebugUnitTest` → `BUILD SUCCESSFUL`，12/12 通过。

## 6.5 真机验证

- Debug APK 已安装到已连接 Android 真机并成功启动，无 FATAL。
- ADB 触发 `android.intent.action.VIEW` 打开 `https://im.alsoapp.com/invite/.../`：返回 `Status: ok`，系统日志显示 Intent 送达 `MainActivity`，无崩溃。
- 未完成部分：真机测试时设备处于锁屏/Doze，无法进行手指级 UI 交互；同时当前环境 `api-im.alsoapp.com` 无法解析 DNS、无可用测试账号/有效服务端邀请 Token，因此真实扫码 → ResolveInvite → 接受邀请 → 入群端到端未执行，需在服务可用且设备解锁后验收。