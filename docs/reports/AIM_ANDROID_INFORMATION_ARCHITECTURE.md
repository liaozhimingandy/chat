# AIM Android 全局信息架构与功能菜单体系报告

- 工程：`D:\temp\im\chat`
- 包名：`com.alsoapp.im`
- 版本：`26.12.1-beta`（Debug 构建号由 Gradle `VERSION_CODE` 注入）
- 报告生成时间：2026-12-18
- 约束遵守：仅修改 Android 应用层与 Kotlin Repository/界面；未修改 AIM Server、未修改已发布 `aim-sdk-release.aar` 与 SDK Core 源码；Android 继续通过 `core/aim-sdk` AAR 构建产物使用 SDK 能力；未新增 Mock/Fake 数据。

## 1. 当前工程页面结构（整改前）

整改前采用 Compose Navigation 单 Activity + 四个底部一级 Tab，首页路由为 `main`，内部通过 `when (tab)` 切换：

| 层级 | 整改前页面 | 路由/实现 |
|---|---|---|
| L0 | 底部导航：消息 / 通讯录 / 发现 / 我的 | `MainTabs` |
| L1 | 消息（会话列表、顶部搜索开关、`+` 菜单） | `ConversationsScreen` |
| L1 | 通讯录（新的朋友、群聊、好友列表、字母索引、好友申请） | `ContactsScreen` |
| L1 | 发现（仅有“通话记录”卡片） | `DiscoveryScreen` |
| L1 | 我的（个人卡片 + 我的二维码 + 设置 + 服务地址） | `ProfileScreen` |
| L2/L3 | 聊天、联系人资料、群资料、群二维码、搜索、通话、设置、账号与安全、通用、通知、隐私、服务地址、关于、个人资料、个人二维码 | `MainActivity` 各 `composable` |

## 2. 原有菜单问题

1. **发现页归属错误**：发现页只放了“通话记录”，且是唯一内容；通话记录属于个人历史，不应占用发现一级页面。
2. **消息页菜单越界**：`+` 菜单同时包含扫一扫、发起群聊、添加朋友、发起单聊、设置、刷新；其中“设置”“添加朋友”不属于消息页职责；“发起单聊/发起群聊”要求手工输入 AIM ID，群成员输入逗号分隔 ID，不符合真实好友选择原则。
3. **我的页职责混杂**：一级页面直接暴露“服务地址”（开发调试配置），缺少个人功能分区，二维码虽不可用仍作为可用入口展示。
4. **设置页层级不足**：仅分“账号/偏好/服务与信息”三组，缺少聊天、存储空间、帮助与反馈分类；退出登录放在设置首页底部而不是账号与安全管理中。
5. **隐私层级扁平**：隐私页直接铺开黑名单列表与“添加黑名单”，L3 的“通讯录黑名单”没有独立层级；缺少系统权限入口。
6. **删除会话为阻塞能力的伪入口**：会话长按菜单和聊天更多菜单均展示“删除会话”，点击后实际调用 `ConversationRepository.deleteConversation()` 抛出 `CAPABILITY` 错误或弹出“暂不支持”提示。
7. **通知设置缺少声音说明分类**：开关已真实持久化，但缺少 `message.wav` / `live.wav` 的声音来源说明。
8. **二维码入口与能力不一致**：个人二维码、群二维码、扫一扫入口可见，但 SDK/Server 未提供签发/解析接口，页面只能提示阻塞。
9. **Tab 切换状态可能丢失**：`when(tab)` 直接切换 Composable，未显式用 `SaveableStateHolder` 保留各一级页面 `rememberSaveable` 状态与滚动位置。
10. **好友申请/加好友仅支持手输 AIM ID**：真实接口可用，但扫一扫解析不可用，页面未做入口收敛。

## 3. 最终四栏导航结构

固定保持四个一级入口，不增加第五栏，不把通话单列为一级入口：

| 顺序 | 一级入口 | 路由 | 定位 | 改动 |
|---|---|---|---|---|
| 1 | 消息 | `main` → `MainTab.CHATS` | 会话列表、消息搜索、真实好友发起单聊/建群、会话操作 | 移除设置、添加朋友、扫一扫与手输 AIM ID；顶部搜索进入全局搜索页 |
| 2 | 通讯录 | `main` → `MainTab.CONTACTS` | 新的朋友、群聊、好友列表（含自己统一排序）、字母索引 | 新建群聊改为真实好友多选；移除扫一扫入口 |
| 3 | 发现 | `main` → `MainTab.DISCOVERY` | 社交扩展与内容入口的预留位 | 移除通话记录，仅显示真实空状态，不显示开发中/占位入口 |
| 4 | 我的 | `main` → `MainTab.PROFILE` | 个人资料、个人功能、系统设置 | 仅保留真实可用的通话记录与设置；移除服务地址、二维码/扫一扫阻塞入口 |

- 未读角标仅出现在“消息”Tab，且只在 `unreadCount > 0` 时显示。
- `MainTabs` 使用 `rememberSaveableStateHolder()` + `SaveableStateProvider(tab.name)`，切换 Tab 时保留各一级页面 `rememberSaveable` 状态与滚动位置；`selectedTab` 使用 `rememberSaveable`。
- 通话仍从聊天顶部、联系人资料、群资料、通话记录等合理入口进入。

## 4. 消息页面层级（L0–L3）

- L0：底部导航 → 消息
- L1：`ConversationsScreen`
  - 顶部：标题“消息”、连接状态/未读数、搜索入口、`+` 菜单
  - `+` 菜单：发起群聊、发起单聊、刷新会话
  - 搜索入口：进入 L1 搜索页 `search`（搜索好友、群聊、已加载会话）
  - 会话列表：单聊、群聊、置顶、静音、草稿、发送失败、未读角标；普通会话显示摘要与时间
  - 长按会话菜单：置顶/取消置顶、开启/关闭免打扰、标记已读（仅未读数 > 0 时显示）、清空本机聊天记录
- L2：`ChatScreen`（聊天详情）
  - 顶部：返回、名称、群成员数/免打扰状态、语音/视频（或群语音/群视频）、更多菜单、清空状态条
  - 更多菜单：消息免打扰、置顶聊天、清空本机聊天记录、联系人资料/群资料与成员
  - 长按消息：复制、撤回（仅自己 2 分钟内）、其他既有真实操作；无未实现菜单
- L3：`ContactDetailScreen` / `GroupDetailScreen`（从聊天更多菜单或顶部进入）
  - 单聊联系人资料：消息、语音、视频、聊天设置（免打扰/置顶/清空本机记录）、好友设置（备注、特别关注、分组标签、黑名单、删除好友）
  - 群资料：发消息、语音、视频、聊天设置（免打扰/置顶/清空本机记录）、群公告、群管理（编辑资料/邀请成员/解散群/退出群，按角色动态显示）、群成员列表与角色管理
- 会话创建：
  - 发起单聊：仅从真实好友列表选择好友，不再手输 AIM ID。
  - 发起群聊：输入群名称 + 从真实好友列表多选成员（至少 1 人），调用 `GroupRepository.createGroup`。
- 删除会话：SDK AAR 未透传安全删除会话回调，页面菜单已隐藏该入口，不在 UI 中制造“可删除”的假象；清空本机记录保留并明确说明不删除服务端历史。

## 5. 通讯录页面层级（L0–L3）

- L0：底部导航 → 通讯录
- L1：`ContactsScreen`
  - 顶部：标题“通讯录”、好友数/群聊数、`+` 菜单（添加朋友、发起群聊）、刷新
  - 搜索：好友、群聊、好友申请
  - 固定入口：新的朋友（显示待处理角标）、群聊
  - 好友列表：按首字母分组、右侧字母索引、空状态；本人账号加入统一排序，不固定置顶；本人点击进入自聊会话（基于既有直接会话创建能力，保留）
  - 一级页不放置黑名单入口
- L2：通讯录内子页面
  - 新的朋友：好友申请列表、同意/拒绝、处理结果
  - 群聊：我加入的群聊、成员数、创建群聊空状态入口
- L2：添加朋友
  - 输入对方 AIM ID + 验证消息，调用真实 `addFriend` 接口；扫一扫因服务端解析接口缺失已隐藏
- L2/L3：好友资料 `ContactDetailScreen`
  - 头像、昵称、AIM ID、好友标签/分组；免打扰/置顶/清空本机记录；好友备注、特别关注、分组标签、黑名单、删除好友
- L2/L3：群资料 `GroupDetailScreen`
  - 群头像、群名称、简介、成员数；发消息/语音/视频；聊天设置；群公告；群管理（角色动态）；群成员列表与成员操作
  - 群二维码入口因服务端未提供签发/校验接口已隐藏
- 黑名单：唯一主入口调整为 `我的 → 设置 → 隐私 → 通讯录黑名单`（L3）

## 6. 发现页面规划

当前版本没有已验证可用的社交内容、小程序、圈子、话题等模块，因此发现页只保留真实空状态：

- 一级页面显示标题“发现”与 `AimEmptyState`：“暂无新内容 / 当前版本暂未提供可用的社交扩展与服务入口”。
- 不显示“开发中”“敬请期待”等文案；不显示点击无反应的卡片；不展示未来规划入口。
- 后续新增社交/服务/探索/工具能力时，按“社交、服务、探索、工具”分类扩展，当前不占用菜单名额。

## 7. 我的页面完整层级

| 层级 | 页面/入口 | 内容 | 状态 |
|---|---|---|---|
| L0 | 我的 | 底部 Tab | IMPLEMENTED_VERIFIED |
| L1 | 我的顶部个人信息卡片 | 头像、昵称、AIM ID、进入个人资料箭头 | IMPLEMENTED_UNVERIFIED（需真机确认视觉与点击） |
| L1 | 个人功能 → 通话记录 | 进入 `CallHistoryScreen` | IMPLEMENTED_UNVERIFIED |
| L1 | 系统 → 设置 | 进入 `SettingsScreen` | IMPLEMENTED_VERIFIED |
| L2 | 个人资料 `profile/info` | 头像、昵称、AIM ID 复制、昵称/头像地址编辑保存 | IMPLEMENTED_UNVERIFIED |
| L2 | 通话记录 `calls` | 本机真实通话历史、按时间展示、通话状态/时长/类型、点击进联系人/群资料、语音/视频回拨、删除单条、清空全部 | IMPLEMENTED_UNVERIFIED |
| L3 | 删除通话记录确认弹窗 | 仅删除本机该条记录，二次确认 | IMPLEMENTED_UNVERIFIED |
| L3 | 清空通话记录确认弹窗 | 仅清空本机当前账号记录，二次确认 | IMPLEMENTED_UNVERIFIED |

隐藏的“我的”入口：收藏、文件与媒体、我的二维码、扫一扫、邀请好友、个人状态；原因见第 10/11 节。版本信息放在 `我的 → 设置 → 关于 AIM`，不在一级页突出显示；服务地址仅在 Debug 构建的设置页“开发测试”分组显示。

## 8. 设置页面全部分类和配置项

路径：`我的 → 设置`。一级分类固定八类：

| # | 设置分类 | 路由 | 二级配置项（当前真实展示） | 状态/说明 |
|---|---|---|---|---|
| 1 | 账号与安全 | `settings/account` | 当前账号卡片；账号信息 → 个人资料；多账号切换；登录与认证 → 更新访问令牌；账号管理 → 退出登录（二次确认） | 真实使用 AuthRepository / SessionVault；缺陷项隐藏 |
| 2 | 通知 | `settings/notifications` | 消息提醒：新消息通知、免打扰、消息提示音、显示消息预览；声音设置说明：`message.wav`、`live.wav`；离线推送说明 | 开关绑定 SettingsStore，通知协调器真实读取；来电独立开关未实现故不提供 |
| 3 | 聊天 | `settings/chat` | 聊天记录说明；清空所有本机聊天记录（二次确认） | 通过 ConversationRepository 真实清理本机会话记录；不影响服务端 |
| 4 | 隐私 | `settings/privacy` | 通讯录黑名单（→ L3）、权限管理（→ L3）；服务端策略类隐私项说明 | 黑名单真实使用 ContactRepository；权限状态读取 Android 系统 |
| 5 | 通用 | `settings/general` | 外观 → 主题模式：跟随系统 / 浅色 / 深色 | 绑定 SettingsStore 并作用于 AimTheme |
| 6 | 存储空间 | `settings/storage` | 本机可清理缓存总量、语音播放缓存、其他临时缓存；清理缓存（二次确认） | 真实统计 `cacheDir` 并跳过 `aim_outbox` / `aim_upload` |
| 7 | 帮助与反馈 | `settings/help` | 内置常见问题（添加好友、撤回规则、音视频通话、通知排查、缓存与聊天记录区别） | 本地真实内容；在线反馈/客服未接入不显示 |
| 8 | 关于 AIM | `settings/about` | AIM 标识、应用版本（BuildConfig.AIM_APP_VERSION）、Build 版本（BuildConfig.VERSION_CODE）、核心组件版本（真实 SDK 查询/刷新）、版权信息 | 版本号来自构建配置，不写死 |

Debug 构建额外在设置页底部显示“开发测试 → 服务地址”（`settings/server`），方便调试；Release 构建通过 `showServerConfig = BuildConfig.DEBUG` 隐藏。

## 9. 每个菜单的真实功能状态

| 菜单/能力 | 状态 | 说明/验证方式 |
|---|---|---|
| 底部四栏：消息/通讯录/发现/我的 | IMPLEMENTED_VERIFIED | 编译通过，MainTabs 四栏固定 |
| Tab 切换状态保持 | IMPLEMENTED_UNVERIFIED | 已接入 SaveableStateHolder，待真机/UI 验证 |
| 消息：会话列表、搜索入口、刷新 | IMPLEMENTED_VERIFIED | 编译通过，沿用真实 ConversationRepository |
| 消息：发起单聊（真实好友选择） | IMPLEMENTED_UNVERIFIED | 改为联系人 Repo 好友列表选择，待真机操作 |
| 消息：发起群聊（真实好友多选） | IMPLEMENTED_UNVERIFIED | 改为好友多选 + 群名，待真机创建群验证 |
| 消息：长按置顶/免打扰/标记已读/清空本机记录 | IMPLEMENTED_UNVERIFIED | 沿用真实 SDK 接口；删除会话入口已移除 |
| 会话删除 | SDK_BLOCKED | `deleteConversation` 抛能力不可用，避免误导已从菜单隐藏 |
| 聊天：语音/视频、群语音/群视频 | IMPLEMENTED_UNVERIFIED | 既有通话能力保留，本轮未改 |
| 聊天：消息免打扰、置顶、清空本机记录 | IMPLEMENTED_UNVERIFIED | 既有真实实现；清空文案明确仅本机 |
| 聊天：联系人/群资料入口 | IMPLEMENTED_UNVERIFIED | 既有路由，群/单聊详情菜单已补齐会话设置项 |
| 单聊资料：免打扰/置顶/清空本机记录 | IMPLEMENTED_UNVERIFIED | 新增基于 ConversationRepository 的真实调用 |
| 群资料：角色动态群管理、成员列表、公告、退出/解散 | IMPLEMENTED_UNVERIFIED | 既有真实接口；群二维码已隐藏 |
| 通讯录：自己参与排序、好友拼音分组/索引 | IMPLEMENTED_UNVERIFIED | 自己不再固定置顶；非拉丁名称目前归入“#”，真实拼音首字母索引未实现 |
| 通讯录：新的朋友、同意/拒绝、群聊列表 | IMPLEMENTED_VERIFIED | 既有真实接口，沿用 |
| 通讯录：添加朋友（AIM ID + 验证消息） | IMPLEMENTED_VERIFIED | 真实 `addFriend` 接口；扫一扫隐藏 |
| 通讯录：发起群聊（真实好友选择） | IMPLEMENTED_UNVERIFIED | 本轮由手输 CSV 改为真实好友多选 |
| 发现：真实空状态 | IMPLEMENTED_VERIFIED | 无占位/假入口 |
| 我的：个人资料卡片、复制 AIM ID、编辑昵称/头像地址 | IMPLEMENTED_UNVERIFIED | 真实 ProfileViewModel/AuthRepository，复制反馈已加 |
| 我的：通话记录（点击进资料、回拨、删除单条/全部） | IMPLEMENTED_UNVERIFIED | 新增本机持久化删除/清空 API；待真机验证 |
| 设置：账号与安全 / 多账号 / 更新令牌 / 退出登录确认 | IMPLEMENTED_UNVERIFIED | 沿用真实 Auth/SessionVault；退出登录加二次确认 |
| 设置：通知四个开关与声音说明 | IMPLEMENTED_VERIFIED | 绑定既有 SettingsStore + NotificationCoordinator |
| 设置：聊天 → 清空所有本机聊天记录 | IMPLEMENTED_UNVERIFIED | 新增 ChatSettingsViewModel，真实遍历会话调用 SDK 清空；待真机验证 |
| 设置：隐私 → 通讯录黑名单 | IMPLEMENTED_VERIFIED | 真实 ContactRepository 接口，移至独立 L3 |
| 设置：隐私 → 权限管理 | IMPLEMENTED_UNVERIFIED | 读取 Android 权限真实状态、申请权限、打开系统设置 |
| 设置：通用 → 主题模式 | IMPLEMENTED_VERIFIED | 既有 SettingsStore/AimTheme |
| 设置：存储空间统计与清理 | IMPLEMENTED_UNVERIFIED | 新增本地缓存统计/清理，保护发送/重试目录；待真机确认目录内容 |
| 设置：帮助与反馈（内置 FAQ） | IMPLEMENTED_VERIFIED | 本地静态真实内容 |
| 设置：关于 AIM（应用版本/Build/核心组件版本） | IMPLEMENTED_VERIFIED | 版本来自 BuildConfig，核心版本来自真实 SDK 查询 |
| 聊天撤回（2 分钟内） | IMPLEMENTED_VERIFIED（上一轮构建，真机待复测） | 沿用既有 SDK Core 撤回与 UI 显隐；本轮未回退 |
| 自动登录/多账号最后主页账号 | IMPLEMENTED_VERIFIED（上一轮构建，真机待复测） | 沿用上一轮 Auth/SessionVault 修复；本轮未回退 |

## 10. 被隐藏的未实现入口

| 入口/规划 | 隐藏原因 | 状态 |
|---|---|---|
| 我的二维码 / 个人二维码入口 / 个人资料二维码按钮 | SDK/Server 缺二维码签发、解析、撤销接口；生成真实安全二维码不可用 | SERVER_BLOCKED |
| 扫一扫（消息 `+`、通讯录 `+`、我的） | 扫码相机与协议校验存在，但服务端缺 resolve 接口，无法真实添加好友/入群 | SERVER_BLOCKED |
| 群二维码入口 | 服务端缺群邀请令牌签发/校验/扫码入群接口，SDK 未公开 `joinGroup` | SERVER_BLOCKED |
| 收藏页面/消息长按收藏 | SDK 未提供收藏接口，不能做纯 UI 假实现 | SDK_BLOCKED |
| 文件与媒体页面 | SDK 未提供全局资源索引/下载任务管理接口，不能伪造全局文件列表 | SDK_BLOCKED |
| 邀请好友 | 无邀请链接/邀请码/分享业务接口 | NOT_IMPLEMENTED |
| 个人状态 | 无对应 SDK/Server 能力 | NOT_IMPLEMENTED |
| 删除会话（会话列表长按、聊天更多菜单） | SDK AAR 未透传安全删除会话回调，现有方法抛出能力不可用 | SDK_BLOCKED |
| 账号：绑定手机号/邮箱 | 服务端未提供绑定管理接口 | SERVER_BLOCKED |
| 账号：修改密码/登录验证/找回密码/账号保护 | 当前认证模型未提供相应接口 | SDK_BLOCKED / SERVER_BLOCKED |
| 账号：设备管理/踢出其他设备 | 无设备列表与踢出接口，不能展示本机静态数据冒充 | SERVER_BLOCKED |
| 账号：注销账号 | 无服务端注销接口，避免不可逆误操作假入口 | SERVER_BLOCKED |
| 通知：语音/视频来电独立通知开关、来电振动开关 | 现有来电通知使用固定 `live.wav`；无独立持久化控制项 | NOT_IMPLEMENTED |
| 通知：免打扰时间段、允许来电例外规则 | 无时间段规则存储与生效逻辑 | NOT_IMPLEMENTED |
| 聊天：媒体自动下载、移动/Wi-Fi 下载策略、原图偏好 | 无对应下载策略实现 | NOT_IMPLEMENTED |
| 聊天：默认聊天背景、字体大小、气泡主题 | 无对应偏好与主题实现 | NOT_IMPLEMENTED |
| 聊天：聊天记录导出 | 无导出实现 | NOT_IMPLEMENTED |
| 聊天：查找聊天记录（会话内） | 当前仅搜索好友/群聊/已加载会话摘要，未实现消息全文搜索 | NOT_IMPLEMENTED |
| 隐私：好友验证/好友申请方式/允许 AIM ID 或二维码搜索 | 服务端策略无配置接口 | SERVER_BLOCKED |
| 隐私：资料可见范围、已读回执、在线状态可见性 | 无对应协议/SDK 接口 | SERVER_BLOCKED |
| 通用：语言切换、字体大小、辅助功能/减少动画 | 工程无对应多语言与偏好实现 | NOT_IMPLEMENTED |
| 帮助：在线反馈/联系支持/隐私政策/用户协议 | 无在线帮助中心或正式文档服务 | SERVER_BLOCKED / NOT_IMPLEMENTED |
| 关于：检查更新/官方网站/隐私政策/用户协议/开源许可页 | 无更新服务、正式地址与许可页面实现 | NOT_IMPLEMENTED |
| 群资料：保存到通讯录、群二维码 | 无对应 SDK 接口；二维码服务端能力缺失 | SDK_BLOCKED / SERVER_BLOCKED |
| 群成员邀请 | 现有为输入用户 ID 调用真实 `inviteGroupMembers`，未改为好友选择器 | 保留真实实现，后续可优化 |
| 好友拼音首字母索引 | 无拼音库；中文好友归入 `#` 分组并按字符排序 | NOT_IMPLEMENTED |

## 11. SDK/Server 接口缺口

| 缺口 | 影响 | 建议提供方 |
|---|---|---|
| 删除会话安全接口（`DeleteConversationAndDeleteAllMsg` / `HideConversation` callback） | 会话列表与聊天页无法安全删除会话，已隐藏入口 | aim-sdk-core AAR 透传安全删除/隐藏会话 API；明确本地或服务端语义 |
| 二维码签发/解析/撤销/扫码入群接口 | 个人二维码、群二维码、扫一扫无法完成真实业务 | Server 提供 `POST /user/qrcode`、`POST /group/{id}/qrcode`、`POST /qr/resolve`、`POST /qr/group/join` 等；SDK 暴露对应能力与 `joinGroup` |
| 收藏接口 | 无法实现收藏页/消息收藏，已隐藏 | SDK/Server 提供收藏增删查与资源引用模型 |
| 全局文件与媒体索引接口 | 无法实现文件与媒体/下载管理，已隐藏 | SDK 提供按类型/时间分页拉取本地/云端资源索引、下载任务管理 |
| 通知/来电独立偏好与服务端推送 | 无法提供来电通知独立开关和离线推送；当前仅进程存活本地通知 | 客户端可后续加本地偏好；离线推送需 FCM 配置与服务端推送 |
| 隐私策略配置接口 | 好友验证、资料可见范围、在线状态、已读回执等无法配置 | Server/SDK 提供隐私设置读写接口 |
| 账号安全接口 | 密码、登录验证、设备管理、注销均缺失 | Server/SDK 提供对应认证与设备管理接口 |
| 聊天偏好与下载策略 | 自动下载、背景、字体、导出等没有协议或本地实现 | 产品确认后客户端实现本地偏好；涉及同步的由 SDK/Server 支持 |
| 消息全文搜索 | 当前搜索仅覆盖好友/群聊/已加载会话摘要 | SDK 提供消息全文搜索接口或本地索引能力 |
| 群保存到通讯录 | 无对应接口 | SDK/Server 明确群收藏/保存接口 |

## 12. 修改文件清单

本轮 IA 整改涉及文件：

**新增**
- `feature/profile/src/main/java/com/aim/feature/profile/BlacklistScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ChatSettingsScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/ChatSettingsViewModel.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/HelpSettingsScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/PermissionSettingsScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/PrivacySupport.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/StorageSettingsScreen.kt`
- `feature/profile/src/main/java/com/aim/feature/profile/StorageSettingsViewModel.kt`
- `docs/reports/AIM_ANDROID_INFORMATION_ARCHITECTURE.md`

**修改**
- `app/src/main/java/com/alsoapp/im/MainActivity.kt`：新路由、四栏回调收敛、SaveableStateHolder、Calls/About/Privacy 参数
- `app/src/androidTest/java/com/alsoapp/im/MainFlowSmokeTest.kt`：按新 IA 更新 UI 冒烟断言
- `core/storage/src/main/java/com/aim/core/storage/SettingsStore.kt`：新增本机通话记录删除/清空持久化方法
- `core/rtc/src/main/java/com/aim/core/rtc/CallRepository.kt`：新增通话记录删除/清空状态操作
- `feature/calls/src/main/java/com/aim/feature/calls/CallHistoryScreen.kt`：点击进资料、回拨按钮、删除单条/清空全部、标题/空状态
- `feature/calls/src/main/java/com/aim/feature/calls/CallViewModel.kt`：新增 `deleteHistory` / `clearHistory`
- `feature/conversations/src/main/java/com/aim/feature/conversations/ConversationsScreen.kt`：顶部搜索走全局搜索、`+` 菜单收敛、真实好友选择单聊/建群、移除删除会话、清空文案明确
- `feature/conversations/src/main/java/com/aim/feature/conversations/ConversationsViewModel.kt`：注入 ContactRepository、好友列表状态、群创建参数改为好友 ID 列表
- `feature/contacts/src/main/java/com/aim/feature/contacts/ContactsScreen.kt`：群聊创建好友多选、移除扫一扫菜单、添加朋友标签改为 AIM ID
- `feature/contacts/src/main/java/com/aim/feature/contacts/ContactsViewModel.kt`：`createGroup` 接收好友 ID 列表
- `feature/contacts/src/main/java/com/aim/feature/contacts/ContactDetailScreen.kt`：新增聊天设置（免打扰/置顶/清空本机记录）
- `feature/contacts/src/main/java/com/aim/feature/contacts/ContactDetailViewModel.kt`：注入 ConversationRepository、会话偏好与清空操作
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailScreen.kt`：聊天设置新增置顶/清空、移除群二维码阻塞入口
- `feature/contacts/src/main/java/com/aim/feature/contacts/GroupDetailViewModel.kt`：新增 pinned 派生与置顶/清空操作
- `feature/chat/src/main/java/com/aim/feature/chat/ChatScreen.kt`：移除删除会话伪入口、清空文案改为本机记录
- `feature/discovery/src/main/java/com/aim/feature/discovery/DiscoveryScreen.kt`：移除通话记录，保留真实空状态
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileScreen.kt`：一级页重构为个人资料卡片 + 个人功能（通话记录）+ 系统（设置）
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileViewModel.kt`：新增 `showNotice` 供 AIM ID 复制反馈
- `feature/profile/src/main/java/com/aim/feature/profile/ProfileInfoScreen.kt`：复制 AIM ID、移除二维码阻塞按钮
- `feature/profile/src/main/java/com/aim/feature/profile/SettingsScreen.kt`：八类设置重构、移除退出登录、Debug 服务地址分区
- `feature/profile/src/main/java/com/aim/feature/profile/AccountSecurityScreen.kt`：账号与安全分组、退出登录确认弹窗
- `feature/profile/src/main/java/com/aim/feature/profile/NotificationSettingsScreen.kt`：增加声音设置说明（message.wav / live.wav）
- `feature/profile/src/main/java/com/aim/feature/profile/PrivacySettingsScreen.kt`：改为隐私 L2 菜单（黑名单/权限管理）
- `feature/profile/src/main/java/com/aim/feature/profile/AboutScreen.kt`：关于 AIM、Build 版本、版权信息、SDK 组件版本刷新

说明：工作区存在上一轮未提交改动（聊天媒体、通话、撤回、自动登录、SDK AAR 等），本轮未回退、未提交、未推送；未修改 SDK Core Go 源码、已发布 AAR 或 Server。

## 13. 页面跳转关系

```
main (MainTabs L0)
├─ 消息 → search (SearchScreen) / chat/{conversationID}
│    └─ chat → contact/{userID} / group/{groupID} / profile/info (本人)
│         └─ contact / group → chat 或 voice/video 通话
├─ 通讯录 → contact/{userID} / group/{groupID}；页内子页：新的朋友 / 群聊
│    └─ group → group/{groupID}/qr（路由保留但入口隐藏）
├─ 发现（空状态，无二级入口）
└─ 我的 → profile/info / calls / settings
     ├─ calls → contact/{userID} / group/{groupID}；语音/视频回拨
     ├─ profile/info（返回我的）
     └─ settings
          ├─ settings/account → profile/info；退出登录确认
          ├─ settings/notifications
          ├─ settings/chat
          ├─ settings/privacy → settings/privacy/blacklist
          │                    └─ settings/privacy/permissions
          ├─ settings/general
          ├─ settings/storage
          ├─ settings/help
          ├─ settings/about
          └─ [Debug] settings/server
```

- 所有二级/三级页面均提供顶部返回按钮。
- 通知点击聊天沿用既有 `MainActivity` 通知路由，账号隔离并消费一次 Intent。
- 活动通话继续通过全局 `call` 路由与悬浮窗展示，可在四个一级页面之间保持悬浮并恢复。
- 退出登录沿用 `AuthRepository.logout()` 清理会话，由 `AimApp` 自动回到登录页；切换账户通过 `SessionVault`/`AuthRepository` 隔离当前账号数据。

## 14. 自动化测试与构建结果

执行命令：

```powershell
$env:JAVA_HOME='D:\Program Files\Android\Android Studio\jbr'
$env:GRADLE_USER_HOME='D:\temp\im\gradle-home'
$env:GRADLE_RO_DEP_CACHE='C:\Users\liaoz\.gradle\caches'
$env:TEMP='D:\temp\tmp'; $env:TMP='D:\temp\tmp'
Set-Location 'D:\temp\im\chat'
& .\gradlew.bat testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:assembleDebug --offline --console=plain --no-daemon
```

结果：
- `BUILD SUCCESSFUL in 3m 1s`，日志：`D:\temp\im\chat\build_ia.log`
- 单元测试：**52 项测试，0 失败，0 错误，0 跳过**（覆盖既有事件解析/事件协议/格式/媒体 URL/二维码协议/消息内容/撤回策略/数据模型/通话状态机与参与者 UI 等）
- `:app:compileDebugAndroidTestKotlin` 通过，`MainFlowSmokeTest` 已按新 IA 更新（发现空状态、我的通话记录、设置八类入口、账号退出登录、隐私黑名单层级、关于 Build 版本），但未在设备上运行
- Debug APK：`D:\temp\im\chat\app\build\outputs\apk\debug\app-debug.apk`
  - 大小：175,362,480 bytes
  - SHA256：`9BE2EF973BD46B27B0605D8C5BBCD0593F195E0F23F1AB69B2E6353A4DD4689C`
- 编译通过；无新增 Kotlin 编译错误（仅既有 icon deprecation / annotation target 警告）

其他静态核对：
- 全工程搜索“开发中”无应用 UI 文案命中（仅测试断言和文档/旧报告）。
- 全工程菜单中不再出现 “删除会话” clickable 假入口；“暂不支持”仅在消息撤回错误说明等业务文案中出现。
- 四个底部一级入口保持固定；未读角标仅挂在 CHATS。
- 未引入新 Gradle 依赖；未改动 `core/aim-sdk` AAR/classes/jniLibs 与 Go SDK。

## 15. 真机或模拟器验证结果

- `adb devices -l` 检查结果：**无在线设备**（列表为空），因此本轮未安装 APK，未执行真机或模拟器 UI 验证。
- 已完成的验证范围：Kotlin 编译、AndroidTest 编译、JVM 单元测试、Debug APK 打包。
- 未完成真机验证的建议清单：
  1. 四栏切换及返回后滚动位置/子页面状态保持（通讯录新朋友/群聊页、我的/设置返回）。
  2. 消息页真实好友选择发起单聊、多选好友建群（至少 1 人），群聊出现在会话列表与通讯录→群聊。
  3. 单聊/群聊顶部资料菜单、联系人/群资料中的免打扰/置顶/清空本机记录状态同步。
  4. 我的→通话记录：本地真实记录展示、点击进入联系人/群资料、语音/视频回拨、删除单条/清空全部二次确认与重启持久化。
  5. 设置八类逐项进入；隐私→通讯录黑名单 L3 添加/移出；权限管理显示系统权限真实状态并可申请/跳转系统设置。
  6. 聊天→清空所有本机聊天记录；存储空间统计与清理（确认 `aim_outbox`/`aim_upload` 保留）。
  7. 退出登录确认、账号切换后不串用会话数据。
  8. 上一轮遗留：撤回 2 分钟窗口、自动登录进入主页、多账号默认最后主页账号。
  9. UI 自动化运行：`connectedDebugAndroidTest` 需连接设备后执行 `-e token <token>`。

## 16. 尚未完成事项

1. **真机/模拟器实机验收未执行**：ADB 无设备，所有新增交互停留在编译与单测验证阶段。
2. **SDK/Server 能力缺口导致的功能未实现**（已隐藏入口）：删除会话、二维码/扫一扫、收藏、文件与媒体索引、设备管理、注销、隐私策略配置、账号密码安全等，详见第 10、11 节。
3. **通知与聊天偏好的细项未实现**：来电独立通知/振动开关、免打扰时间段、媒体自动下载策略、默认聊天背景、字体大小、语言、辅助功能、聊天记录导出和会话内消息搜索。
4. **通讯录拼音首字母索引**：当前仅拉丁字母按首字母分组，中文归入 `#`；未引入拼音库。
5. **群成员邀请**仍沿用输入用户 ID 调用真实 `inviteGroupMembers`，未改为好友选择器。
6. **“我的”一级页面个人服务/收藏/文件与媒体**因无真实能力暂未展示，待 SDK/Server 补齐后按现有分类扩展。
7. 未提交 Git、未 Push、未修改 Server、未改动已发布 SDK AAR。

## 17. 最终状态

AIM_ANDROID_INFORMATION_ARCHITECTURE_PARTIAL

原因：已完成四栏导航、消息/通讯录/发现/我的菜单重构、设置八分类落地、隐私层级拆分、通话记录迁移与本地记录操作、存储空间与真实好友选择、构建与 52 项单元测试通过；但真机/模拟器验收尚未执行，且删除会话、二维码、收藏、媒体索引等需求受 SDK/Server 接口缺口阻塞并按能力驱动原则隐藏，未伪造实现，故按规范标记为 PARTIAL。