# 4. 个人二维码实现报告

## 4.1 入口

- 「我的」主页 → 个人资料卡片 → 「我的二维码」（`ProfileScreen`）。
- 个人资料页 → 「我的二维码」（`ProfileInfoScreen`）。
- 两个入口均跳转 `profile/qr`，页面为 `MyQRCodeScreen`。

## 4.2 页面行为

1. 进入页面立即读取 `QRInviteCache` 中当前登录用户的好友邀请缓存并展示，避免白屏。
2. 同时调用 `im.createFriendInvite()`（SDK Core）创建或复用服务端已有有效好友邀请；成功则更新二维码与缓存并刷新有效期/次数/状态展示。
3. 页面展示：
   - 当前用户头像、昵称（由既有用户态/缓存提供）
   - 二维码卡片（ZXing 本地生成完整邀请 URL，白底黑码、H 级纠错、4 模块留白、720px）
   - 有效期文案、使用次数
   - 状态（有效/已过期/已撤销/已用完）
4. 操作：
   - 「保存到相册」：Android 10+ 使用 MediaStore `Pictures/AIM`，Android 9 及以下按需申请 `WRITE_EXTERNAL_STORAGE` 后写入并通知图库；文件名 `aim_friend_qr.png`
   - 「分享二维码」：FileProvider 输出 PNG 到 `cache/qr/` 后调起系统 Sharesheet
   - 「分享链接」：分享完整 HTTPS 邀请链接文本
   - 「刷新二维码」：二次确认后调用 `im.refreshFriendInvite()`；成功后旧码失效并展示新码；失败保留旧二维码并显示错误消息条
5. 页面销毁或重新进入时由 ViewModel 状态驱动，不额外缓存图片到公共目录；无网络时若已有缓存仍可展示缓存二维码。

## 4.3 缓存策略

- `QRInviteCache` 使用 `SharedPreferences("aim_qr_invite_cache")`，Key 包含当前用户 ID，避免多账号串用。
- 缓存字段与 `QrInvite` 对齐：Token、邀请 URL、邀请 ID、类型、目标 ID、过期时间、次数上限、已用次数、是否审核、状态、创建/更新时间等。
- Server 只在创建时返回一次明文 Token，因此本地缓存仅用于本机展示与恢复；有效期、次数、状态以 SDK Core/Server 返回为准。

## 4.4 错误处理

- 网络错误：若存在缓存，保留缓存并显示「当前网络不可用，请检查网络后重试」类提示；无缓存时展示失败原因与重试按钮。
- SDK 错误码统一由 `QRRepository.describeError` 翻译：1901/1902/1903/1904/1906/4001/4003/1101/1301/1302/1304 等。
- 刷新失败不清空旧二维码，避免用户丢失当前可用凭证。

## 4.5 验证状态

- 编译与单元测试：`InviteQrParserTest`、`QRCodeGeneratorTest` 通过。
- 真实 Server 创建/刷新好友邀请：因当前环境 `api-im.alsoapp.com` 网关域名无法解析且真机锁屏，未完成真实账号联调，待验收。