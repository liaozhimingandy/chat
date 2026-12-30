import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import vm from 'node:vm';
import { describe, expect, it, vi } from 'vitest';

const WASM_BYTES = new Uint8Array([0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00, 1, 2, 3, 4]);
const BASE_URL = 'https://www.alsoapp.com/chat/';

class FakeResponse {
  readonly status: number;
  readonly ok: boolean;
  readonly headers: Record<string, string>;
  private readonly bytes: Uint8Array;

  constructor(body: Uint8Array | ArrayBuffer, init: { status?: number; headers?: Record<string, string> } = {}) {
    this.bytes = body instanceof Uint8Array ? body : new Uint8Array(body);
    this.status = init.status ?? 200;
    this.ok = this.status >= 200 && this.status < 300;
    this.headers = init.headers ?? {};
  }

  async arrayBuffer(): Promise<ArrayBuffer> {
    return this.bytes.buffer.slice(this.bytes.byteOffset, this.bytes.byteOffset + this.bytes.byteLength) as ArrayBuffer;
  }
}

function keyOf(key: unknown): string {
  if (typeof key === 'string') return key;
  if (key && typeof key === 'object' && 'url' in key) return String((key as { url?: unknown }).url || '');
  return String(key);
}

function createCacheStore() {
  const entries = new Map<string, FakeResponse>();
  const cache = {
    async match(key: unknown) { return entries.get(keyOf(key)); },
    async put(key: unknown, value: FakeResponse) { entries.set(keyOf(key), value); },
    async delete(key: unknown) { return entries.delete(keyOf(key)); },
    async keys() { return [...entries.keys()].map((url) => ({ url })); },
  };
  return {
    entries,
    async open() { return cache; },
  };
}

function createFacade(cacheStore: unknown, fetchImpl: (url: string) => Promise<unknown>) {
  const scripts = new Map<string, Record<string, unknown>>();
  const instantiate = vi.fn(async () => ({ instance: {} }));
  const sandbox: Record<string, unknown> = {
    console: { log: () => undefined, error: () => undefined, warn: () => undefined },
    setTimeout,
    clearTimeout,
    performance,
    URL,
    Response: FakeResponse,
    WebAssembly: { instantiate },
    TextEncoder,
    TextDecoder,
    caches: cacheStore,
    location: { href: BASE_URL },
    fetch: fetchImpl,
    initSDK: () => undefined,
    document: {
      querySelector(selector: string) { return scripts.get(selector) ?? null; },
      createElement() {
        const script: Record<string, unknown> = {
          attrs: {} as Record<string, string>,
          setAttribute(name: string, value: string) { (script.attrs as Record<string, string>)[name] = value; },
          addEventListener() {},
          removeEventListener() {},
          remove() {},
        };
        return script;
      },
      head: {
        appendChild(script: Record<string, unknown>) {
          const marker = (script.attrs as Record<string, string>)['data-aim'] || '';
          if (marker === 'exec') {
            sandbox.Go = function Go() {
              this.importObject = {};
              this.run = () => Promise.resolve();
            };
          }
          scripts.set(`script[data-aim="${marker}"]`, script);
          setTimeout(() => {
            const onLoad = script.onload as (() => void) | undefined;
            onLoad?.();
          }, 0);
        },
      },
    },
  };
  vm.createContext(sandbox);
  vm.runInContext(readFileSync(resolve(process.cwd(), 'public/sdk/aim-sdk.js'), 'utf8'), sandbox);
  return { sandbox, instantiate };
}

describe('AIMWasm 浏览器 wasm 缓存', () => {
  it('首次下载写入 Cache Storage，第二次页面加载直接命中缓存不重复下载', async () => {
    const store = createCacheStore();
    const fetchImpl = vi.fn(async () => ({
      ok: true,
      status: 200,
      arrayBuffer: async () => WASM_BYTES.buffer.slice(0),
    }));
    const first = createFacade(store, fetchImpl);
    const sdk1 = first.sandbox.AIMWasm as { load: (opts: Record<string, unknown>) => Promise<void> };
    await sdk1.load({ assetBase: 'https://www.alsoapp.com/chat/sdk', wasmFile: 'aim.wasm?v=v1-abc123' });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(first.instantiate).toHaveBeenCalledTimes(1);
    expect(store.entries.size).toBe(1);
    const [cacheKey, cached] = [...store.entries.entries()][0];
    expect(cacheKey).toBe('https://www.alsoapp.com/chat/sdk/aim.wasm?v=v1-abc123');
    expect(new Uint8Array(await cached.arrayBuffer()).slice(0, 4)).toEqual(WASM_BYTES.slice(0, 4));

    const second = createFacade(store, fetchImpl);
    const sdk2 = second.sandbox.AIMWasm as { load: (opts: Record<string, unknown>) => Promise<void> };
    await sdk2.load({ assetBase: 'https://www.alsoapp.com/chat/sdk', wasmFile: 'aim.wasm?v=v1-abc123' });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(second.instantiate).toHaveBeenCalledTimes(1);
    const instantiated = second.instantiate.mock.calls[0][0] as ArrayBuffer;
    expect(new Uint8Array(instantiated).slice(0, 4)).toEqual(WASM_BYTES.slice(0, 4));
  });

  it('版本变化时写入新缓存并清理同路径旧版本缓存，避免 37MB 文件无限累积', async () => {
    const store = createCacheStore();
    const fetchImpl = vi.fn(async () => ({
      ok: true,
      status: 200,
      arrayBuffer: async () => WASM_BYTES.buffer.slice(0),
    }));
    const first = createFacade(store, fetchImpl);
    await (first.sandbox.AIMWasm as { load: (opts: Record<string, unknown>) => Promise<void> }).load({
      assetBase: 'https://www.alsoapp.com/chat/sdk',
      wasmFile: 'aim.wasm?v=v1-abc123',
    });
    const second = createFacade(store, fetchImpl);
    await (second.sandbox.AIMWasm as { load: (opts: Record<string, unknown>) => Promise<void> }).load({
      assetBase: 'https://www.alsoapp.com/chat/sdk',
      wasmFile: 'aim.wasm?v=v2-def456',
    });

    expect(fetchImpl).toHaveBeenCalledTimes(2);
    expect([...store.entries.keys()]).toEqual(['https://www.alsoapp.com/chat/sdk/aim.wasm?v=v2-def456']);
  });

  it('缓存内容不是合法 wasm 时丢弃并回退网络，避免 404 HTML 污染缓存', async () => {
    const store = createCacheStore();
    const key = 'https://www.alsoapp.com/chat/sdk/aim.wasm?v=v1-abc123';
    store.entries.set(key, new FakeResponse(new TextEncoder().encode('<html>404</html>')));
    const fetchImpl = vi.fn(async () => ({
      ok: true,
      status: 200,
      arrayBuffer: async () => WASM_BYTES.buffer.slice(0),
    }));
    const facade = createFacade(store, fetchImpl);
    await (facade.sandbox.AIMWasm as { load: (opts: Record<string, unknown>) => Promise<void> }).load({
      assetBase: 'https://www.alsoapp.com/chat/sdk',
      wasmFile: 'aim.wasm?v=v1-abc123',
    });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(new Uint8Array(await store.entries.get(key)!.arrayBuffer()).slice(0, 4)).toEqual(WASM_BYTES.slice(0, 4));
  });

  it('无 Cache API 环境自动回退网络加载', async () => {
    const fetchImpl = vi.fn(async () => ({
      ok: true,
      status: 200,
      arrayBuffer: async () => WASM_BYTES.buffer.slice(0),
    }));
    const facade = createFacade(undefined, fetchImpl);
    await (facade.sandbox.AIMWasm as { load: (opts: Record<string, unknown>) => Promise<void> }).load({
      assetBase: 'https://www.alsoapp.com/chat/sdk',
      wasmFile: 'aim.wasm?v=v1-abc123',
    });
    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(facade.instantiate).toHaveBeenCalledTimes(1);
  });
});