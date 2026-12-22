# 7. 权限与安全报告

## 7.1 权限清单

- 既有权限：相机 `CAMERA`、网络、通知、媒体相关权限等保持不变；扫码复用既有相机授权流程。
- 新增/声明：`WRITE_EXTERNAL_STORAGE` 且 `android:maxSdkVersion="28"`，仅用于 Android 9 及以下保存二维码到相册；Android 10+ 使用 MediaStore 分区存储，无需该权限。
- FileProvider：`res/xml/file_paths.xml` 新增 `cache-path name="qr" path="qr/"`，仅暴露应用私有缓存目录下的二维码 PNG，不对沙盒其他目录开放。
- 未新增后台定位、通讯录读取、短信、悬浮窗等敏感权限。

## 7.2 安全边界

- 邀请业务全部走 AIM SDK Core `ImApi`；Android 无 Server `/qr/*` HTTP 直连，无自建 Token 签发/校验逻辑。
- Token 解析严格：HTTPS + 官方域名白名单 + 固定路径 + 43 位 Base64URL Token；拒绝旧 `aim-qr://`、HTTP、端口、userinfo、额外路径与未知域名。
- 扫码只做本地格式校验，是否有效/过期/撤销/超次/封禁由 SDK Core + Server 校验。
- 接受好友邀请/入群必须用户点击确认；扫码、App Link、相册识别都不会自动添加好友或入群。
- 二维码内容为完整邀请 URL，不包含用户 ID、手机号等额外敏感信息；二维码中心不放 Logo，降低被覆盖/钓鱼风险。
- 分享图片仅通过 FileProvider 临时授权 URI；分享链接使用系统 Sharesheet `text/plain`。
- 日志：QR 模块未打印邀请明文 Token；错误提示使用用户可理解文案。
- 缓存：`QRInviteCache` 位于应用私有 `SharedPreferences`，Key 按当前用户隔离；其他应用无法读取。Token 明文仅用于本机二维码展示恢复。
- 生产传输：邀请接口由 SDK Core 走既有 HTTPS/网关链路，客户端未关闭 TLS 校验。

## 7.3 已知安全注意点与建议

1. 本地缓存为普通私有 `SharedPreferences`，root 设备或备份场景可被提取；后续可迁移到 Android Keystore/EncryptedSharedPreferences（当前无额外依赖，先保证功能可用）。
2. `assetlinks.json` 必须在 `https://im.alsoapp.com/.well-known/assetlinks.json` 部署，内容包含 `com.alsoapp.im` 及对应发布签名 SHA-256；仓库目前没有正式 release keystore，本地 Release 若走 debug 签名，只能用于测试，不能作为商店发布包。
3. 应确认生产环境 App Links 域名与邀请链接域名一致；若 SDK/Server 邀请链接域名变更，需要同步白名单与 assetlinks。
4. 群邀请撤销/重新生成前有二次确认，降低误操作导致旧二维码失效的风险。

## 7.4 发布前检查清单

- [ ] 注入正式 release keystore（不要提交 keystore 到仓库）
- [ ] 用正式签名证书 SHA-256 生成并部署 `assetlinks.json`
- [ ] 确认 `https://im.alsoapp.com/invite/{token}/` 在生产环境可达
- [ ] 验证 `adb shell pm get-app-links com.alsoapp.im` 返回 verified
- [ ] 在真机上用真实账号完成好友/群二维码端到端验收