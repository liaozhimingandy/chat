import { describe, expect, it } from 'vitest';
import {
  CONVERSATION_ID_SEPARATOR,
  conversationPeer,
  directConversationID,
  groupConversationID,
  isSelfConversation,
} from '../../src/utils/conversation';

// AIM ID Standard 1.1 固定向量：服务端 pkg/common/convid 与 SDK Core 必须一致。
const A = 'u_0192f3a4b5c607d8e9f0011223344556';
const B = 'u_0192f3a4b5c607d8e9f0011223344600';

describe('conversation ids (AIM ID Standard 1.1)', () => {
  it('单聊 ID 与顺序无关，用 $ 分隔', () => {
    expect(CONVERSATION_ID_SEPARATOR).toBe('$');
    expect(directConversationID(B, A)).toBe(directConversationID(A, B));
    expect(directConversationID(A, B)).toBe(`si_${A}$${B}`);
  });

  it('能解析出对端，含 u_ 前缀也不会切错', () => {
    const id = directConversationID(A, B);
    expect(conversationPeer(id, A)).toBe(B);
    expect(conversationPeer(id, B)).toBe(A);
    expect(conversationPeer(id, 'u_other')).toBe('');
  });

  it('旧格式无法无歧义解析，返回空', () => {
    expect(conversationPeer('si_u_a_u_b', 'u_a')).toBe('');
  });

  it('群会话不解析对端，groupID 原样保留 g_ 前缀', () => {
    expect(groupConversationID('g_123')).toBe('sg_g_123');
    expect(conversationPeer(groupConversationID('g_123'), A)).toBe('');
  });

  it('给自己发消息的会话判定', () => {
    expect(isSelfConversation(directConversationID(A, A), A)).toBe(true);
    expect(isSelfConversation(directConversationID(A, B), A)).toBe(false);
  });
});