# 9. 未完成事项与限制

## 9.1 已完成但未做真机交互验收的部分

- 真机安装与启动、App Link `VIEW` Intent 已送达 `MainActivity` 且无崩溃。
- 由于测试时真机处于锁屏/Doze 状态，以下手指级交互尚未在真机完成：
  - 「我的」→ 我的二维码 → 保存/分享/刷新
  - 群资料 → 群二维码 → 选择有效期/次数/审核 → 重新生成/撤销/同步
  - 添加朋友 → 扫一扫（相机与相册）→ 邀请预览 → 添加好友/入群 → 跳转群聊
- 另外当前环境 `api-im.alsoapp.com` 无 DNS 解析记录，无法连接生产 API 网关；需在服务可达、已登录真实测试账号、设备解锁后完成完整 E2E。

## 9.2 发布部署前置项（非代码缺陷）

1. 正式 release keystore 未注入：仓库没有 `keystore.properties`，Release 若沿用 debug signing config 只能测试；发布前需配置正式签名。
2. `assetlinks.json` 未部署到 `https://im.alsoapp.com/.well-known/assetlinks.json`；模板见本目录 `assetlinks.json.template`，需替换为正式 Release 证书 SHA-256；本地调试可使用 `assetlinks.debug.json`（Debug SHA-256 `9751754e0e32b4163dc4114fd78081d135ee8a1c22a8e97bcb064918d36440a6`）。
3. 未执行 `adb shell pm get-app-links com.alsoapp.im` 的 verified 验收，需在 assetlinks 部署后验证。
4. 需确认生产邀请链接域名与 App Links 白名单/assetlinks 域名一致。

## 9.3 已知实现边界

- `QRInviteCache` 是应用私有普通 `SharedPreferences`，按用户隔离但非加密存储；后续可迁移 Keystore/EncryptedSharedPreferences。
- 群邀请「单有效」流程通过 `getInviteList` 第一页（pageSize=100）撤销该群旧邀请；极端情况下同一群有效邀请超过 100 条时，后续分页凭证不会被本机自动撤销（正常客户端流程始终只保留 1 个有效群邀请）。
- 旧 `core/common/QrProtocol.kt` 仍保留以兼容既有单元测试；新扫码运行时链路不再调用旧协议。
- 客户端关系状态查询（是否已是好友/待处理申请/已是群成员）仅用于 UI 提示；最终结果以 `AcceptFriendInvite` / `AcceptGroupInvite` 的 Server 响应及错误码为准。

## 9.4 最终状态

`AIM_ANDROID_QR_INTEGRATION_PARTIAL_WAITING_FOR_ACCEPTANCE`

- 代码实现、SDK 接入、Debug/Release 构建、单元测试、Git 提交完成。
- 待完成：真实生产 API 账号联调、真机手指级验收、正式签名与 `assetlinks.json` 部署。