import type { MessageData } from '../types/aim';

export interface HistoryPageCacheEntry {
  messages: MessageData[];
  nextCursor: string;
  isEnd: boolean;
}

const MAX_ENTRIES = 24;
// 以「账号 + 会话」作为完整键：相同 groupID 会在不同账号登录时复用会话 ID，
// 若只按 conversationID 缓存会把上一个账号的历史消息展示给下一个账号。
const cache = new Map<string, HistoryPageCacheEntry>();

export function historyCacheKey(userID: string, conversationID: string): string {
  return `${userID}\u0000${conversationID}`;
}

export function getHistoryPageCache(key: string): HistoryPageCacheEntry | undefined {
  const entry = cache.get(key);
  if (!entry) return undefined;
  // 最近使用置后，按 Map 插入顺序对最久未使用的账号/会话做淘汰。
  cache.delete(key);
  cache.set(key, entry);
  return entry;
}

export function setHistoryPageCache(key: string, entry: HistoryPageCacheEntry): void {
  if (entry.messages.length === 0) return;
  cache.delete(key);
  cache.set(key, entry);
  while (cache.size > MAX_ENTRIES) {
    const oldest = cache.keys().next().value;
    if (oldest === undefined) break;
    cache.delete(oldest);
  }
}

export function deleteHistoryPageCache(userID: string, conversationID: string): void {
  cache.delete(historyCacheKey(userID, conversationID));
}

export function clearHistoryPageCache(): void {
  cache.clear();
}

export function historyPageCacheSize(): number {
  return cache.size;
}
