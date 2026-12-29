import { beforeEach, describe, expect, it } from 'vitest';
import {
  DEFAULT_ENDPOINTS,
  ENDPOINT_STORAGE_KEY,
  loadEndpoints,
  resetEndpoints,
  saveEndpoints,
} from '../../src/services/aim-client/endpoints';
import {
  PROD_API_URL,
  PROD_GATEWAY_URL,
  resolveProductionApiURL,
  resolveProductionGatewayURL,
} from '../../src/config';

describe('Web 端点加载', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('忽略并清理旧版 aim.endpoints.v1 中的 localhost 残留', () => {
    localStorage.setItem('aim.endpoints.v1', JSON.stringify({
      gatewayURL: 'ws://localhost:10001',
      apiURL: 'http://localhost:10002',
      brokerURL: 'http://localhost:3001',
    }));

    expect(loadEndpoints()).toEqual(DEFAULT_ENDPOINTS);
    expect(localStorage.getItem('aim.endpoints.v1')).toBeNull();
  });

  it('开发模式下新版 key 保存的自定义端点可以生效', () => {
    const custom = {
      apiURL: 'https://api.example.com',
      gatewayURL: 'wss://ws.example.com',
      brokerURL: 'https://broker.example.com',
    };
    saveEndpoints(custom);

    expect(localStorage.getItem(ENDPOINT_STORAGE_KEY)).toBeTruthy();
    expect(loadEndpoints()).toEqual(custom);
    expect(resetEndpoints()).toEqual(DEFAULT_ENDPOINTS);
    expect(localStorage.getItem(ENDPOINT_STORAGE_KEY)).toBeNull();
  });
});
describe('生产环境正式端点解析', () => {
  it('默认 API 基址固定为带 /api 前缀的正式域名', () => {
    expect(PROD_API_URL).toBe('https://api.aim.alsoapp.com/api');
    expect(resolveProductionApiURL(undefined)).toBe('https://api.aim.alsoapp.com/api');
    expect(resolveProductionApiURL('')).toBe('https://api.aim.alsoapp.com/api');
  });

  it('正式 API 域名缺少 /api 前缀或带尾斜杠时归一化为规范基址', () => {
    expect(resolveProductionApiURL('https://api.aim.alsoapp.com')).toBe('https://api.aim.alsoapp.com/api');
    expect(resolveProductionApiURL('https://api.aim.alsoapp.com/')).toBe('https://api.aim.alsoapp.com/api');
    expect(resolveProductionApiURL('https://api.aim.alsoapp.com/api/')).toBe('https://api.aim.alsoapp.com/api');
  });

  it('拒绝误配到同源站点、localhost 或其他域名的 API 地址', () => {
    const invalid = [
      'https://www.alsoapp.com/api',
      'https://www.alsoapp.com',
      'http://api.aim.alsoapp.com/api',
      'https://api.aim.alsoapp.com.evil.example/api',
      'https://evil.example/api',
      '/api',
      'http://localhost:10002',
      'ws://127.0.0.1:10001',
    ];
    for (const value of invalid) {
      expect(resolveProductionApiURL(value)).toBe('https://api.aim.alsoapp.com/api');
    }
  });

  it('生产 Gateway 只接受正式 wss 域名', () => {
    expect(PROD_GATEWAY_URL).toBe('wss://ws.aim.alsoapp.com');
    expect(resolveProductionGatewayURL(undefined)).toBe('wss://ws.aim.alsoapp.com');
    expect(resolveProductionGatewayURL('wss://ws.aim.alsoapp.com')).toBe('wss://ws.aim.alsoapp.com');
    expect(resolveProductionGatewayURL('wss://ws.aim.alsoapp.com/gateway')).toBe('wss://ws.aim.alsoapp.com');
    expect(resolveProductionGatewayURL('wss://www.alsoapp.com/gateway')).toBe('wss://ws.aim.alsoapp.com');
    expect(resolveProductionGatewayURL('ws://localhost:10001')).toBe('wss://ws.aim.alsoapp.com');
  });
});
