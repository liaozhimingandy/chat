import { beforeEach, describe, expect, it } from 'vitest';
import {
  DEFAULT_ENDPOINTS,
  ENDPOINT_STORAGE_KEY,
  loadEndpoints,
  resetEndpoints,
  saveEndpoints,
} from '../../src/services/aim-client/endpoints';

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