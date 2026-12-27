/**
 * AIM 官方系统通知账号（对标「微信团队」）。
 *
 * 身份只认服务端下发的 user_id：该 ID 由服务端迁移种入，普通注册无法占用，
 * 只有服务端以系统消息身份才能代发，客户端不能靠昵称/头像判断官方身份。
 */
export const AIM_TEAM_USER_ID = 'u_aim_team';
export const AIM_TEAM_USER_NAME = 'aim_team';
export const AIM_TEAM_DISPLAY_NAME = 'AIM 团队';
export const AIM_TEAM_DESCRIPTION = 'AIM 官方系统通知账号';

export function isAimTeam(userID?: string | null): boolean {
  return !!userID && userID === AIM_TEAM_USER_ID;
}

/** 官方账号展示名固定，不跟随本地备注或服务端昵称变更。 */
export function aimTeamDisplayName(userID?: string | null): string | null {
  return isAimTeam(userID) ? AIM_TEAM_DISPLAY_NAME : null;
}

export type NotifySeverity = 'info' | 'warning' | 'critical';

export interface AccountNotification {
  notificationID: string;
  eventType: string;
  title: string;
  body: string;
  severity: NotifySeverity;
  action: string;
  occurredAt: number;
}

const KNOWN_ACTIONS = new Set(['', 'account.security', 'account.devices', 'account.status', 'support.contact']);

/** 解析官方账号消息 Ex 中的通知元数据；解析失败只回落成普通文本，不影响消息展示。 */
export function parseAccountNotification(ex?: string | null): AccountNotification | null {
  const text = (ex ?? '').trim();
  if (!text.startsWith('{')) return null;
  try {
    const obj = JSON.parse(text) as Record<string, unknown>;
    const id = typeof obj.notification_id === 'string' ? obj.notification_id : '';
    const title = typeof obj.title === 'string' ? obj.title : '';
    if (!id || !title) return null;
    const severity = obj.severity === 'warning' || obj.severity === 'critical' ? obj.severity : 'info';
    return {
      notificationID: id,
      eventType: typeof obj.event_type === 'string' ? obj.event_type : '',
      title,
      body: typeof obj.body === 'string' ? obj.body : '',
      severity,
      action: typeof obj.action === 'string' ? obj.action : '',
      occurredAt: typeof obj.occurred_at === 'number' ? obj.occurred_at : 0,
    };
  } catch {
    return null;
  }
}

/** 未实现的入口不渲染按钮，避免出现「点了没反应」的假入口。 */
export function hasKnownAction(n: AccountNotification | null): boolean {
  return !!n && KNOWN_ACTIONS.has(n.action);
}
