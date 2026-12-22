# 8. APK 构建结果

## 8.1 构建命令

- `.\gradlew.bat :feature:qr:compileDebugKotlin` → `BUILD SUCCESSFUL`
- `.\gradlew.bat :feature:qr:testDebugUnitTest` → `BUILD SUCCESSFUL`（12/12）
- `.\gradlew.bat :app:compileDebugKotlin` → `BUILD SUCCESSFUL`
- `.\gradlew.bat :app:assembleDebug` → `BUILD SUCCESSFUL`
- `.\gradlew.bat :app:assembleRelease` → `BUILD SUCCESSFUL in 9m 25s`（716 tasks: 52 executed, 664 up-to-date）
- `.\gradlew.bat :app:testDebugUnitTest` → `BUILD SUCCESSFUL in 1m 2s`（329 tasks）

构建环境：`JAVA_HOME=D:\Program Files\Android\Android Studio\jbr`，Android SDK 36，AGP 8.7.3，Kotlin 2.2.10。

## 8.2 Debug APK

- 路径：`D:\temp\im\chat\app\build\outputs\apk\debug\app-debug.apk`
- 大小：181,817,352 bytes（约 173.4 MB）
- 生成时间：2026-12-22 19:15:33
- 版本：`26.12.1-beta` / versionCode `1`
- SHA-256：`6481944add677dba8b29e097365999bc162717cd8f325e8044ced4ce74ccaf2c`
- 签名证书：Android Debug（SHA-256 `9751754e0e32b4163dc4114fd78081d135ee8a1c22a8e97bcb064918d36440a6`）
- 安装：已安装到真机并启动成功，无崩溃

## 8.3 Release APK

- 路径：`D:\temp\im\chat\app\build\outputs\apk\release\app-release.apk`
- 大小：108,270,655 bytes（约 103.3 MB）
- 生成时间：2026-12-22 19:34:02
- 版本：`26.12.1-beta` / versionCode `1`
- SHA-256：`b307b667783d81c087c3ce9f081d7e01dd476d1ad0be1359eed3e1011503df62`
- 签名证书：Android Debug（当前仓库无 release keystore，按现有 Gradle signing 配置）
- 说明：Release 开启 R8/资源压缩，构建日志有若干 R8 Kotlin metadata 解析告警（Kotlin 版本新于 R8 已知版本），未导致构建失败；实际发布前建议升级 AGP/R8 或核对混淆后运行稳定性。

## 8.4 构建日志

- Release 日志：`D:\temp\im\chat\build_release_qr.log`
- App 单测日志：`D:\temp\im\chat\build_qr_app_test.log`

> 构建日志为临时验证产物，不纳入 Git 提交。

## 8.5 真机安装与验证

- 真机已通过 adb 安装 `app-debug.apk`，启动 `MainActivity` 正常，无 FATAL。
- `adb shell am start -W -a android.intent.action.VIEW -d "https://im.alsoapp.com/invite/<43位Token>/" com.alsoapp.im` 返回 `Status: ok`，系统日志显示 Intent 送达 `MainActivity`，无崩溃。
- 真机锁屏且生产 API 网关不可解析，未完成 UI 交互式 E2E；详见 `06_SCAN_FLOW_TEST_REPORT.md`、`09_UNFINISHED_ITEMS.md`。