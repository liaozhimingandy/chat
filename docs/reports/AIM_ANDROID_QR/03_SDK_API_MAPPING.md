# 3. SDK 接口映射

## 3.1 邀请能力映射

| SDK Core `ImApi` 方法 | 参数 | Android 调用位置 | 使用场景 |
|---|---|---|---|
| `createFriendInvite()` | 无 | `QRRepository.createFriendInvite` ← `MyQRCodeViewModel.load` | 进入「我的二维码」创建/复用个人好友邀请 |
| `refreshFriendInvite()` | 无 | `QRRepository.refreshFriendInvite` ← `MyQRCodeViewModel.refreshInvite` | 二次确认后刷新个人二维码，旧码失效 |
| `createGroupInvite(groupID, expireSeconds, usageLimit, approvalRequired)` | 群 ID、有效期秒数、次数上限（0 不限）、是否审核 | `QRRepository.createGroupInvite` ← `GroupQRCodeViewModel.generate` / `regenerate` | 首次生成/重新生成群二维码 |
| `resolveInvite(tokenOrUri)` | 统一邀请链接或 Token | `QRRepository.resolveInvite` ← `InvitePreviewViewModel.resolve` | 扫码/App Link 后解析真实用户或群资料 |
| `acceptFriendInvite(tokenOrUri, reqMsg)` | 邀请链接、申请语 | `QRRepository.acceptFriendInvite` ← `InvitePreviewViewModel.acceptFriend` | 用户在预览页确认后发起好友申请 |
| `acceptGroupInvite(tokenOrUri, reqMsg)` | 邀请链接、申请语 | `QRRepository.acceptGroupInvite` ← `InvitePreviewViewModel.acceptGroup` | 用户在预览页确认后入群/提交审核 |
| `revokeInvite(inviteId)` | 邀请 ID | `QRRepository.revokeGroupInvite` / `createGroupInvite` 清理旧邀请 | 撤销当前群邀请 / 重新生成前撤销旧邀请 |
| `getInviteList(page, pageSize, inviteType, status)` | 分页、类型、状态 | `QRRepository.syncGroupInvite` / `createGroupInvite` | 同步群邀请次数/状态；查找并撤销该群旧有效邀请 |

## 3.2 关系查询（仅用于预览态判断，不替代服务端校验）

| SDK Core `ImApi` 方法 | 调用位置 | 用途 |
|---|---|---|
| `friends()` | `QRRepository.friendRelation` | 判断预览用户是否已是好友 |
| `friendApplications()` | `QRRepository.friendRelation` | 判断是否存在待处理好友申请 |
| `groups()` | `QRRepository.groupRelation` | 判断预览群是否已是当前用户所在群 |

> 真正的好友申请/入群合法性、封禁、群满、邀请有效期与次数核验仍由 `AcceptFriendInvite` / `AcceptGroupInvite` 在 SDK Core + Server 侧完成，客户端关系查询失败时默认按 `NONE` 展示并交由服务端兜底。

## 3.3 模型映射

| SDK Core 模型 | Android 展示模型 |
|---|---|
| `AIMInviteCreateResult` | `QrInvite(token, inviteUrl, inviteId, inviteType, targetId, expireAt, usageLimit, usageCount, approvalRequired, status, statusName, createdAt, updatedAt, reused, revokedOld)` |
| `AIMInviteUserProfile` | `InviteUser(userID, nickname, faceURL)` |
| `AIMInviteGroupProfile` | `InviteGroup(groupID, groupName, faceURL, notification, introduction, ownerUserID, memberCount, status, needVerification)` |
| `AIMInviteResolveResult` | `ResolvedInvite(inviteType, inviteTypeName, inviteStatus, targetID, user, group, approvalRequired, expireAt, usageLimit, remainingUses)` |
| `AIMInviteAcceptFriendResult` | `FriendAcceptResult(status, targetUserID, needApproval)` |
| `AIMInviteAcceptGroupResult` | `GroupAcceptResult(status, groupID, needApproval)` |

邀请链接规范化：优先保留 SDK 返回的完整 HTTPS 官方邀请 URL；如果 SDK/Server 返回相对于 `/invite/{token}` 的路径，则补全为 `https://im.alsoapp.com/invite/{token}/`。二维码内容始终为完整邀请链接，不编码用户 ID。

## 3.4 错误码映射（`QRRepository.describeError`）

| 错误码 | 展示文案 |
|---|---|
| 1901 | 邀请不存在或链接无效 |
| 1902 | 邀请已过期，请联系对方重新生成 |
| 1903 | 邀请已被撤销，请联系对方获取新的二维码 |
| 1904 | 邀请使用次数已用完 |
| 1905 | 仅群主或管理员可以生成群二维码 |
| 1906 | 邀请对应的用户或群不存在 |
| 1907 | 已有待处理的好友申请，请勿重复发送 |
| 1908 | 你已经是该群成员 |
| 1909 | 群成员已满，暂时无法加入 |
| 1910 | 你已被禁止加入该群 |
| 4001 / 4003 | 邀请链接格式无效 / 登录状态已失效 |
| 1301 / 1302 / 1304 | 不能添加自己 / 对方拒绝 / 已是好友 |
| 1101 / 1201 / 1204 | 用户不存在 / 群聊不存在 / 群聊已解散 |
| 离线（SDK 网络错误） | 当前网络不可用，请检查网络后重试 |