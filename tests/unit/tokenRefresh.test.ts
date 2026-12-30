import { beforeEach, describe, expect, it, vi } from 'vitest';

const post = vi.fn();
const create = vi.fn(() => ({ post }));

vi.mock('axios', () => ({
  default: {
    create: (config: unknown) => create(config),
  },
}));

vi.mock('../../src/services/aim-client/endpoints', () => ({
  loadEndpoints: () => ({ apiURL: '/api', gatewayURL: 'ws://127.0.0.1:10001', brokerURL: '/broker' }),
}));

const {
  clearQrCredentials, loadQrCredentials, saveQrCredentials,
} = await import('../../src/services/auth/qrLogin');
const {
  ensureFreshAccessTokenForRequest, refreshWebSessionToken, SessionRefreshError,
} = await import('../../src/services/auth/tokenRefresh');
const {
  peekStoredSession, saveStoredSession,
} = await import('../../src/utils/authSession');
import type { AIMUser } from '../../src/types/aim';

function fakeJwt(payload: Record<string, unknown>): string {
  const enc = (obj: unknown) => btoa(JSON.stringify(obj)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `${enc({ alg: 'HS256', typ: 'JWT' })}.${enc(payload)}.sig`;
}

const user: AIMUser = { userID: 'u1', nickname: '测试用户', faceURL: '' };

const loginToken = (overrides: Record<string, unknown> = {}) => ({
  user_id: 'u1',
  device_id: 'web-dev-1',
  access_token: fakeJwt({ UserID: 'u1', exp: Math.floor(Date.now() / 1000) + 7200 }),
  refresh_token: 'refresh-old',
  token_type: 'Bearer',
  expires_in: 7200,
  refresh_expires_in: 2592000,
  platform: 'web',
  nickname: '测试用户',
  face_url: '',
  ...overrides,
});

const okEnvelope = (data: unknown) => ({ data: { errCode: 0, errMsg: '', data } });

describe('Web 登录态自动续期', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    clearQrCredentials();
    post.mockReset();
    create.mockClear();
  });

  it('刷新成功会轮换 Refresh Token 并同步更新 sessionStorage 的 Access Token', async () => {
    const oldSession = fakeJwt({ UserID: 'u1', exp: Math.floor(Date.now() / 1000) - 10 });
    const nextAccess = fakeJwt({ UserID: 'u1', exp: Math.floor(Date.now() / 1000) + 7200 });
    saveQrCredentials(loginToken({ refresh_token: 'refresh-old' }));
    saveStoredSession(oldSession, user);
    post.mockResolvedValueOnce(okEnvelope(loginToken({ access_token: nextAccess, refresh_token: 'refresh-new' })));

    const result = await refreshWebSessionToken();

    expect(result.token).toBe(nextAccess);
    expect(result.refreshToken).toBe('refresh-new');
    expect(post).toHaveBeenCalledWith('/auth/token/refresh', {
      refresh_token: 'refresh-old',
      device_id: 'web-dev-1',
    });
    expect(loadQrCredentials()?.refresh_token).toBe('refresh-new');
    expect(peekStoredSession()?.token).toBe(nextAccess);
    expect(peekStoredSession()?.user.userID).toBe('u1');
  });

  it('并发刷新单飞，只打一次刷新接口，避免旧 Refresh Token 重放撤销会话', async () => {
    saveQrCredentials(loginToken({ refresh_token: 'refresh-old' }));
    let resolvePost: (value: unknown) => void = () => undefined;
    post.mockReturnValueOnce(new Promise((resolve) => { resolvePost = resolve; }));

    const first = refreshWebSessionToken();
    const second = refreshWebSessionToken();
    expect(second).toBe(first);
    resolvePost(okEnvelope(loginToken({ refresh_token: 'refresh-new' })));

    const [a, b] = await Promise.all([first, second]);
    expect(post).toHaveBeenCalledTimes(1);
    expect(a.token).toBe(b.token);
  });

  it('服务端明确拒绝刷新时清理本地刷新凭证与会话', async () => {
    saveQrCredentials(loginToken({ refresh_token: 'refresh-revoked' }));
    saveStoredSession(loginToken().access_token, user);
    post.mockResolvedValueOnce({ data: { errCode: 1502, errMsg: 'auth: invalid or expired refresh token' } });

    const error = await refreshWebSessionToken().catch((err) => err);
    expect(error).toBeInstanceOf(SessionRefreshError);
    expect((error as InstanceType<typeof SessionRefreshError>).authInvalid).toBe(true);
    expect(loadQrCredentials()).toBeNull();
    expect(peekStoredSession()).toBeNull();
  });

  it('网络抖动保留刷新凭证与会话，交给后续重试', async () => {
    saveQrCredentials(loginToken({ refresh_token: 'refresh-old' }));
    saveStoredSession(loginToken().access_token, user);
    post.mockRejectedValueOnce(new Error('Network Error'));

    const error = await refreshWebSessionToken().catch((err) => err);
    expect(error).toBeInstanceOf(SessionRefreshError);
    expect((error as InstanceType<typeof SessionRefreshError>).authInvalid).toBe(false);
    expect(loadQrCredentials()?.refresh_token).toBe('refresh-old');
    expect(peekStoredSession()).not.toBeNull();
  });

  it('HTTP 调用前发现 token 临近过期时自动刷新', async () => {
    const nearExpiry = fakeJwt({ UserID: 'u1', exp: Math.floor(Date.now() / 1000) + 30 });
    const nextAccess = fakeJwt({ UserID: 'u1', exp: Math.floor(Date.now() / 1000) + 7200 });
    saveQrCredentials(loginToken({ refresh_token: 'refresh-old' }));
    saveStoredSession(nearExpiry, user);
    post.mockResolvedValueOnce(okEnvelope(loginToken({ access_token: nextAccess, refresh_token: 'refresh-new' })));

    const token = await ensureFreshAccessTokenForRequest();
    expect(token).toBe(nextAccess);
  });
});
