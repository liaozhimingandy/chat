import { describe, expect, it } from 'vitest';
import { AIM_TEAM_USER_ID, aimTeamDisplayName, hasKnownAction, isAimTeam, parseAccountNotification } from '../src/utils/aimTeam';

describe('aimTeam', () => {
  it('只按 user_id 识别官方身份', () => {
    expect(isAimTeam(AIM_TEAM_USER_ID)).toBe(true);
    expect(isAimTeam('u_attacker')).toBe(false);
    expect(isAimTeam(undefined)).toBe(false);
    expect(aimTeamDisplayName(AIM_TEAM_USER_ID)).toBe('AIM 团队');
    expect(aimTeamDisplayName('u_attacker')).toBeNull();
  });

  it('解析通知元数据', () => {
    const ex = JSON.stringify({
      notification_id: 'account.new_device_login:u1:dev1', event_type: 'account.new_device_login',
      title: '新设备登录提醒', body: '正文', severity: 'warning', action: 'account.devices', occurred_at: 1,
      unknown: 'ignored',
    });
    const n = parseAccountNotification(ex);
    expect(n?.title).toBe('新设备登录提醒');
    expect(n?.severity).toBe('warning');
    expect(hasKnownAction(n)).toBe(true);
  });

  it('拒绝非法或未知动作', () => {
    expect(parseAccountNotification('')).toBeNull();
    expect(parseAccountNotification('[]')).toBeNull();
    expect(parseAccountNotification('{"title":"t"}')).toBeNull();
    expect(hasKnownAction(parseAccountNotification('{"notification_id":"x","title":"t","action":"account.unknown"}'))).toBe(false);
  });
});
