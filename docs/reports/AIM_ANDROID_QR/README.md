# AIM Android QR / Invite 集成报告索引

- 状态：`AIM_ANDROID_QR_INTEGRATION_PARTIAL_WAITING_FOR_ACCEPTANCE`
- 仓库：`D:\temp\im\chat`
- SDK Core：已接入 2026-12-22 最新邀请能力 AAR（8 个邀请接口、9 个模型、10 个错误码）
- 代码实现：完成
- Debug / Release 构建：见 `08_APK_BUILD_REPORT.md`
- 单元测试：QR 模块 12/12 通过；`:app:testDebugUnitTest` 通过
- 真机验证：已安装 Debug APK 并成功接收 App Link；真机锁屏且生产 API 网关不可解析，真实邀请联调待验收

## 报告列表

1. [架构报告](01_ARCHITECTURE.md)
2. [修改文件清单](02_MODIFIED_FILES.md)
3. [SDK 接口映射](03_SDK_API_MAPPING.md)
4. [个人二维码实现报告](04_PERSONAL_QR_REPORT.md)
5. [群二维码实现报告](05_GROUP_QR_REPORT.md)
6. [扫码完整流程测试报告](06_SCAN_FLOW_TEST_REPORT.md)
7. [权限与安全报告](07_PERMISSION_SECURITY_REPORT.md)
8. [APK 构建结果](08_APK_BUILD_REPORT.md)
9. [未完成事项](09_UNFINISHED_ITEMS.md)
10. App Links 模板：`assetlinks.json.template`（正式签名）；本地调试模板：`assetlinks.debug.json`（Debug 证书 SHA-256 `9751754e0e32b4163dc4114fd78081d135ee8a1c22a8e97bcb064918d36440a6`）

> 部署路径：`https://im.alsoapp.com/.well-known/assetlinks.json`。正式发布前必须用正式 Release 签名证书 SHA-256 替换模板占位符；`assetlinks.debug.json` 仅用于本地 Debug 包测试 App Links。

## 约束遵守说明

- 仅修改 Android 客户端范围内与 QR / Invite 有关的模块与工程配置；未修改 SDK Core 与 Server。
- 所有邀请创建、刷新、解析、接受、撤销、列表查询都通过 AIM SDK Core 的 `ImApi` 调用，没有直接访问 Server HTTP API，也没有在 Android 内复制邀请业务逻辑。
- 二维码生成、扫码、保存与分享属于 Android 平台能力；邀请规则、Token 校验、有效期/次数/审核状态由 SDK Core + Server 维护。
- 仓库中原有的 `feature/chat` 未提交改动（拍照/聊天相关）保持原样，未回滚、未覆盖。