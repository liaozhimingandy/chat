// Vite 的 MODE 是环境判断的权威来源：默认 vite build 为 production，开发服务器与 --mode test 等测试构建为非 production。
// 不使用 VITE_AIM_ENV 的默认值推断，避免生产构建读取 .env 里的 development 而误开启开发工具。
export const IS_PRODUCTION = import.meta.env.MODE === 'production';
export const IS_DEV_TEST_ENV = !IS_PRODUCTION;
export const AIM_ENV = IS_PRODUCTION ? 'production' : ((import.meta.env.VITE_AIM_ENV as string) || 'development');

// 应用名称按构建环境区分：生产“快聊”，测试“快聊测试版”，与移动端显示名同步。
// 运维可直接改 VITE_AIM_APP_NAME（构建期变量）后重新构建，无需改代码。
const configuredAppName = ((import.meta.env.VITE_AIM_APP_NAME as string) || '').trim();
export const APP_NAME = configuredAppName || (IS_PRODUCTION ? '快聊' : '快聊测试版');

// 生产（GitHub Pages / 正式站点）不能依赖同源 /api、/gateway，也无法从 Pages 访问 localhost。
// 默认指向 AIM 正式服务域名；仍允许通过构建期变量覆盖，但过滤掉误配的 localhost/相对路径，
// 避免历史 Actions Variables 把测试机地址带进线上构建。
// 注意：api.aim.alsoapp.com 的 REST 路由直接挂在根路径（/auth/...、/user/...），
// 不是 /api/auth/... —— 多带 /api 会绕过服务端匿名白名单并返回 header must have token。
export const PROD_API_URL = 'https://api.aim.alsoapp.com';
export const PROD_GATEWAY_URL = 'wss://ws.aim.alsoapp.com';
const PROD_BROKER_URL = '/broker';
const LOOPBACK_OR_RELATIVE = /^(?:\/|(?:https?|wss?):\/\/(?:localhost|127\.0\.0\.1|0\.0\.0\.0|\[::1\])(?::\d+)?(?:\/|$))/i;

function productionEndpoint(configured: string | undefined, fallback: string): string {
  const value = (configured || '').trim();
  if (!value || LOOPBACK_OR_RELATIVE.test(value)) return fallback;
  return value;
}

// 生产环境 API 基址固定为 https://api.aim.alsoapp.com（根路径，无 /api 前缀）：
// 服务端路由与匿名白名单均以 /auth/... 这类根路径匹配，带 /api 会得到 404 或 header must have token。
// 误配成 www.alsoapp.com 等同源站点也会请求到错误的静态站点。build-time 变量只在域名与协议
// 都匹配正式 API 时采纳，且无论变量是否带 /api 或尾斜杠都归一化为规范基址。
export function resolveProductionApiURL(configured: string | undefined): string {
  const value = (configured || '').trim();
  if (!value) return PROD_API_URL;
  try {
    const parsed = new URL(value);
    if (parsed.protocol !== 'https:' || parsed.hostname !== 'api.aim.alsoapp.com') return PROD_API_URL;
    return parsed.origin;
  } catch {
    return PROD_API_URL;
  }
}

// 同理，正式 Gateway 只接受 wss://ws.aim.alsoapp.com，避免历史变量把测试机或错误域名带进线上。
export function resolveProductionGatewayURL(configured: string | undefined): string {
  const value = (configured || '').trim();
  if (!value) return PROD_GATEWAY_URL;
  try {
    const parsed = new URL(value);
    if (parsed.protocol !== 'wss:' || parsed.hostname !== 'ws.aim.alsoapp.com') return PROD_GATEWAY_URL;
    return parsed.origin;
  } catch {
    return PROD_GATEWAY_URL;
  }
}

const configuredApiURL = (import.meta.env.VITE_AIM_API_URL as string) || '';
// 正式构建固定使用正式 API 根域名，不再读取可能过期/误配的 VITE_AIM_API_URL。
export const API_URL = IS_PRODUCTION ? PROD_API_URL : (configuredApiURL || '/api');
const wsScheme = typeof location !== 'undefined' && location.protocol === 'https:' ? 'wss:' : 'ws:';
const defaultGateway = typeof location !== 'undefined' ? `${wsScheme}//${location.host}/gateway` : 'ws://127.0.0.1:5173/gateway';
const configuredGatewayURL = (import.meta.env.VITE_AIM_GATEWAY_URL as string) || '';
export const GATEWAY_URL = IS_PRODUCTION ? PROD_GATEWAY_URL : (configuredGatewayURL || defaultGateway);
const configuredBrokerURL = (import.meta.env.VITE_AIM_BROKER_URL as string) || '';
export const BROKER_URL = IS_PRODUCTION
  ? productionEndpoint(configuredBrokerURL, PROD_BROKER_URL)
  : (configuredBrokerURL || '/broker');

// 登录方式边界：生产环境只允许扫码登录（浏览器永远不接触 Logto 与账号密码）；
// 测试/开发环境额外允许直接填 AIM Token，并可配置开发服务器地址。
export const ALLOW_QR_LOGIN = true;
export const ALLOW_TOKEN_LOGIN = IS_DEV_TEST_ENV;
export const ALLOW_SERVER_CONFIG = IS_DEV_TEST_ENV;

export const PLATFORM_ID = 5;
export const ENABLE_DEVTOOLS = IS_DEV_TEST_ENV;
export const APP_VERSION = '27.1.2-beta';
