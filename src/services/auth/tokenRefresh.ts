import axios from 'axios';
import { loadEndpoints } from '../aim-client/endpoints';
import {
  clearQrCredentials,
  getQrCredentialsEpoch,
  loadQrCredentials,
  saveQrCredentials,
  type QrLoginToken,
} from './qrLogin';
import {
  isTokenExpired,
  peekStoredSession,
  removeStoredSession,
  saveStoredSession,
} from '../../utils/authSession';

/**
 * Web 端登录态自动续期。
 *
 * 扫码登录领到 Refresh Token 后一直没有任何调用方刷新它，Access Token（默认 120 分钟）
 * 过期后 loadStoredSession 会直接清掉会话，用户被踢回登录页；再次扫码时旧 SDK 登录态
 * 还可能让登录流程报 Token 无效。这里统一封装 /auth/token/refresh：
 * - 单飞，避免同一 Refresh Token 并发刷新触发服务端轮换重放撤销；
 * - 成功立即写回轮换后的 Refresh Token，并同步更新 sessionStorage 中的 Access Token；
 * - 明确鉴权失败才清理本地凭证，网络/超时错误保留会话等待重试。
 */

interface ApiEnvelope<T> {
  errCode?: number;
  errMsg?: string;
  data?: T;
}

export class SessionRefreshError extends Error {
  readonly code?: number;
  /** true 表示刷新凭证/设备/会话已被服务端明确拒绝，必须重新登录；false 表示网络等临时错误 */
  readonly authInvalid: boolean;

  constructor(message: string, options: { code?: number; authInvalid?: boolean } = {}) {
    super(message);
    this.name = 'SessionRefreshError';
    this.code = options.code;
    this.authInvalid = Boolean(options.authInvalid);
  }
}

export interface RefreshedSession {
  token: string;
  refreshToken: string;
  result: QrLoginToken;
}

const AUTH_ERROR_CODES = new Set([401, 403, 1501, 1502, 1503, 1504, 1506, 1507]);

function isAuthErrorCode(code: number | undefined, message: string): boolean {
  if (code !== undefined && AUTH_ERROR_CODES.has(code)) return true;
  return /auth:|token|refresh|unauthorized|forbidden|revoked|invalid|expired|会话|登录|设备|账号/i.test(message);
}

function refreshFailureMessage(code: number | undefined, raw: string): string {
  if (isAuthErrorCode(code, raw)) return '登录已过期或已在其他设备退出，请重新扫码登录';
  return raw || `刷新登录态失败${code ? ` (${code})` : ''}`;
}

async function requestTokenRefresh(refreshToken: string, deviceId: string): Promise<QrLoginToken> {
  const http = axios.create({
    baseURL: loadEndpoints().apiURL,
    timeout: 15000,
    headers: { operationID: `aim-web-refresh-${Date.now()}-${Math.random().toString(36).slice(2, 8)}` },
  });
  let data: ApiEnvelope<QrLoginToken>;
  try {
    const resp = await http.post<ApiEnvelope<QrLoginToken>>('/auth/token/refresh', {
      refresh_token: refreshToken,
      device_id: deviceId,
    });
    data = resp.data;
  } catch (error) {
    const e = error as {
      response?: { status?: number; data?: ApiEnvelope<QrLoginToken> };
      message?: string;
    } | null;
    const status = e?.response?.status;
    const respData = e?.response?.data;
    if (respData && typeof respData.errCode === 'number' && respData.errCode !== 0) {
      const code = respData.errCode;
      const raw = String(respData.errMsg || '');
      throw new SessionRefreshError(refreshFailureMessage(code, raw), {
        code,
        authInvalid: isAuthErrorCode(code, raw),
      });
    }
    if (status === 401 || status === 403) {
      throw new SessionRefreshError('登录已过期或已在其他设备退出，请重新扫码登录', { code: status, authInvalid: true });
    }
    throw new SessionRefreshError('无法连接服务器，刷新登录态失败，请检查网络', { authInvalid: false });
  }

  if (data?.errCode !== 0 || !data.data?.access_token || !data.data?.refresh_token) {
    const code = typeof data?.errCode === 'number' && data.errCode !== 0 ? data.errCode : undefined;
    const raw = String(data?.errMsg || '');
    throw new SessionRefreshError(refreshFailureMessage(code, raw), {
      code,
      authInvalid: isAuthErrorCode(code, raw),
    });
  }
  return data.data;
}

let inFlight: Promise<RefreshedSession> | null = null;

/**
 * 用本地保存的扫码 Refresh Token 换新的一对 Access/Refresh Token。
 * 返回前已经写回本地凭证与会话；调用方只需把新 Access Token 同步给 SDK。
 */
export function refreshWebSessionToken(): Promise<RefreshedSession> {
  if (inFlight) return inFlight;
  const credentials = loadQrCredentials();
  if (!credentials?.refresh_token || !credentials.device_id) {
    return Promise.reject(new SessionRefreshError('登录已过期，请重新登录', { authInvalid: true }));
  }
  const epoch = getQrCredentialsEpoch();
  const task = (async (): Promise<RefreshedSession> => {
    try {
      const raw = await requestTokenRefresh(credentials.refresh_token, credentials.device_id);
      if (getQrCredentialsEpoch() !== epoch) {
        throw new SessionRefreshError('会话已退出', { authInvalid: true });
      }
      const next: QrLoginToken = {
        ...raw,
        user_id: raw.user_id || credentials.user_id,
        device_id: raw.device_id || credentials.device_id,
      };
      saveQrCredentials(next);
      const stored = peekStoredSession();
      if (stored && (!next.user_id || stored.user.userID === next.user_id)) {
        saveStoredSession(next.access_token, stored.user);
      }
      return { token: next.access_token, refreshToken: next.refresh_token, result: next };
    } catch (error) {
      if (error instanceof SessionRefreshError && error.authInvalid) {
        if (getQrCredentialsEpoch() === epoch) {
          clearQrCredentials();
          removeStoredSession();
        }
      }
      throw error;
    }
  })();
  inFlight = task;
  task.finally(() => {
    if (inFlight === task) inFlight = null;
  }).catch(() => undefined);
  return task;
}

/**
 * 给 RTC / 表情素材等非 SDK HTTP 调用取一个不过期的 Access Token。
 * 网络错误时回退现有 token，由调用方按原逻辑报错；明确鉴权失败返回 null。
 */
export async function ensureFreshAccessTokenForRequest(minValidityMs = 60_000): Promise<string | null> {
  const stored = peekStoredSession();
  if (!stored) return null;
  if (!isTokenExpired(stored.token, Date.now() + minValidityMs)) return stored.token;
  try {
    const refreshed = await refreshWebSessionToken();
    return refreshed.token;
  } catch (error) {
    if (error instanceof SessionRefreshError && error.authInvalid) return null;
    return stored.token;
  }
}
