# 设计系统

## 1. 设计原则

- **品牌驱动**：主色固定为 AIM 品牌蓝 `#027AFF`；启用 Material You 动态取色时仍强制保留品牌主色及对应容器色。
- **Material 3**：Compose Material 3 组件 + 自定义主题令牌（颜色/排版/间距/形状）。
- **清晰的能力边界**：所有 SDK 缺口用统一 `AimInfoBanner(WARNING)` 或提示文案明示，不隐藏、不伪造。
- **可访问**：主要按钮与图标带 `contentDescription`；正文对比度使用 Material 3 语义色。

## 2. 颜色（core:design/theme/AimColor.kt）

| 令牌 | 说明 |
|---|---|
| `AimColor.Brand` | `#027AFF` 品牌主色 |
| `AimColor.BrandSoft` | 品牌浅容器色 |
| `AimColor.LightScheme` | 浅色 Material 3 `lightColorScheme` |
| `AimColor.DarkScheme` | 深色 Material 3 `darkColorScheme` |

`AimTheme(darkTheme, dynamicColor=false)`：当 `dynamicColor=true` 且 Android 12+ 时使用系统 dynamic scheme，但显式覆盖 `primary/onPrimary/primaryContainer/onPrimaryContainer` 为品牌色系。

主题模式在 `SettingsStore.themeMode` 持久化：`system` / `light` / `dark`，由 `AppViewModel.themeMode` 驱动根主题。

## 3. 排版与间距

- `AimTypography.Default`：Material 3 `Typography` 定制（标题加粗、正文中文可读行高）。
- `AimSpacing`：`xs=4dp`、`sm=8dp`、`md=12dp`、`lg=16dp`、`xl=24dp`；`AimShapes` 提供 `sm/md/lg/xl` 圆角、气泡形状 `bubbleMine/bubbleOther` 与 `Material` Shapes 映射。

## 4. 通用组件（core:design/components/AIMComponents.kt）

| 组件 | 用途 |
|---|---|
| `AimAvatar` / `AimGroupAvatar` | 用户头像（首字母/远程图片 Coil），群组头像（多成员首字母聚合） |
| `AimPrimaryButton` / `AimSecondaryButton` | 主/次按钮，支持图标与禁用 |
| `AimTextField` / `AimSearchField` | 输入框（支持多行、标签、前置图标、辅助文字）与搜索框 |
| `AimTopBar` | 顶栏（标题、副标题、返回、actions 插槽） |
| `AimBadge` | 未读角标（99+ 截断） |
| `AimLoading` / `AimEmptyState` / `AimErrorState` | 加载、空态（图标/说明/可选动作）、错误重试 |
| `AimInfoBanner` | 信息条（INFO/SUCCESS/WARNING/ERROR），用于能力缺口与服务端提示 |
| `AimSectionCard` | 分组卡片容器 |
| `AimSettingsRow` | 设置/资料行（图标、标题、副标题、尾部插槽） |
| `AimMessageBubble` | 消息气泡（左右对齐、头像、已发送状态 footer） |
| `AimConfirmDialog` / `AimDivider` | 危险/普通二次确认对话框、分割线 |

## 5. 页面设计

- **登录页 `AuthScreen`**：品牌 Logo、Token 手动登录 / Token Broker 登录两个模式切换、注册入口、服务地址配置对话框、已保存账号快速切换；账号密码登录与 Token 刷新标注为 Server 缺口。
- **消息页 `ConversationsScreen`**：连接状态与未读总数、搜索框、会话列表（置顶/免打扰图标、未读徽标、草稿标记、时间、最新预览、发送失败标记）、长按 DropdownMenu（置顶/取消置顶、免打扰/取消、标记已读、清空历史、删除会话缺口提示）、FAB 发起新聊天。
- **聊天页 `ChatScreen`**：顶栏标题/副标题、语音/视频通话按钮、更多菜单（资料、输入状态缺口）；消息列表（时间分隔、未读分界线、消息气泡、多选模式顶栏）；底部输入栏（表情面板、附件菜单、草稿自动保存、发送按钮）；长按消息底部弹窗（复制文本、引用/转发缺口、多选、详情、Reaction/编辑缺口）；附件选择后上传 RustFS 并展示发送阻断说明。
- **通讯录 `ContactsScreen`**：四个 Tab（好友/群组/申请/黑名单）、搜索、添加好友/创建群聊入口；好友列表按备注优先 + 特别关注置顶 + 字母索引滚动。
- **联系人详情 `ContactDetailScreen`**：资料卡、消息/语音/视频快捷操作、好友个性化（备注、特别关注 Switch、分组与标签、黑名单、删除好友）；非好友可发送好友申请。
- **群资料 `GroupDetailScreen`**：群头像/名称/角色、成员数、群公告、群管理（仅管理员/群主可见编辑群资料、邀请成员、解散；群主可转让群主、设置/取消管理员、移出成员）、成员列表与角色标签、退群/解散二次确认；转让群主为完整交互（选择成员 → 二次确认 → 调用 `/group/transfer_group` → 刷新角色）。
- **通话**：`CallScreen` 深色全屏（状态/计时/业务与媒体状态、参与者网格、视频渲染受限说明、控制按钮：扬声器/麦克风/摄像头/切换镜头/邀请/挂断）；`CallHistoryScreen` 本地历史列表。
- **搜索 `SearchScreen`**：搜索好友/群组/会话（标题与预览），顶部固定展示消息全文搜索受限说明。
- **我的 `ProfileScreen`**：账号资料卡、编辑资料、更新 Token、外观主题选择、通知/免打扰开关、服务地址、多账号切换列表、关于（应用版本/SDK 版本/AAR 构建）、能力矩阵、退出登录。