import { beforeEach, describe, expect, it } from 'vitest';
import {
  clearHistoryPageCache,
  deleteHistoryPageCache,
  getHistoryPageCache,
  historyCacheKey,
  historyPageCacheSize,
  setHistoryPageCache,
} from '../../src/utils/historyCache';
import type { MessageData } from '../../src/types/aim';

const msg = (clientMsgID: string): MessageData => ({ clientMsgID } as MessageData);

describe('historyCache 账号隔离与失效', () => {
  beforeEach(() => clearHistoryPageCache());

  it('相同群会话 ID 在不同账号下互不读取', () => {
    const groupConv = 'sg_group-1';
    setHistoryPageCache(historyCacheKey('user-a', groupConv), { messages: [msg('a-1')], nextCursor: 'cursor-a', isEnd: false });
    expect(getHistoryPageCache(historyCacheKey('user-b', groupConv))).toBeUndefined();
    expect(getHistoryPageCache(historyCacheKey('user-a', groupConv))?.messages[0]?.clientMsgID).toBe('a-1');
  });

  it('删除会话或清空账号缓存后不会残留旧消息', () => {
    const key = historyCacheKey('user-a', 'sg_group-1');
    setHistoryPageCache(key, { messages: [msg('a-1')], nextCursor: 'cursor-a', isEnd: false });
    deleteHistoryPageCache('user-a', 'sg_group-1');
    expect(getHistoryPageCache(key)).toBeUndefined();
    setHistoryPageCache(key, { messages: [msg('a-1')], nextCursor: '', isEnd: true });
    clearHistoryPageCache();
    expect(historyPageCacheSize()).toBe(0);
  });

  it('空列表不覆盖已有快照，避免临时空数据冲掉缓存', () => {
    const key = historyCacheKey('user-a', 'si_a$b');
    setHistoryPageCache(key, { messages: [msg('m1')], nextCursor: 'c1', isEnd: false });
    setHistoryPageCache(key, { messages: [], nextCursor: '', isEnd: true });
    expect(getHistoryPageCache(key)?.messages).toHaveLength(1);
  });

  it('更新缓存后保留最新游标与撤回/删除后的消息', () => {
    const key = historyCacheKey('user-a', 'si_a$b');
    setHistoryPageCache(key, { messages: [msg('m1')], nextCursor: 'c1', isEnd: false });
    setHistoryPageCache(key, { messages: [msg('m1'), msg('m2')], nextCursor: 'cursor-2', isEnd: false });
    const hit = getHistoryPageCache(key);
    expect(hit?.messages.map((m) => m.clientMsgID)).toEqual(['m1', 'm2']);
    expect(hit?.nextCursor).toBe('cursor-2');
  });

  it('超过上限时淘汰最久未使用条目', () => {
    for (let i = 0; i < 25; i += 1) {
      setHistoryPageCache(historyCacheKey('user-a', `conv-${i}`), { messages: [msg(`m-${i}`)], nextCursor: '', isEnd: true });
    }
    expect(historyPageCacheSize()).toBe(24);
    expect(getHistoryPageCache(historyCacheKey('user-a', 'conv-0'))).toBeUndefined();
    expect(getHistoryPageCache(historyCacheKey('user-a', 'conv-24'))?.messages[0]?.clientMsgID).toBe('m-24');
  });
});