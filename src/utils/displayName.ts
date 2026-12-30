/**
 * 对外展示名工具：内部 userID / groupID 绝不作为展示兜底。
 * - nickname 为空，或历史服务端/本地数据里 nickname 恰好等于 userID 时，视为未设置；
 * - 未设置昵称时使用通用称呼（用户 / 好友 / 群成员），而不是暴露内部 ID。
 */
export function safeNickname(nickname?: string | null, id?: string | null): string {
  const value = (nickname ?? '').trim();
  const uid = (id ?? '').trim();
  if (!value) return '';
  if (uid && value === uid) return '';
  return value;
}

export function userDisplayName(nickname?: string | null, id?: string | null, fallback = '用户'): string {
  return safeNickname(nickname, id) || fallback;
}

export function groupDisplayName(name?: string | null, id?: string | null, fallback = '群聊'): string {
  const value = (name ?? '').trim();
  const gid = (id ?? '').trim();
  if (!value || (gid && value === gid)) return fallback;
  return value;
}
