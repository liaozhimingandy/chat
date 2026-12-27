// AIM ID Standard 1.1：会话 ID 规则，必须与服务端 pkg/common/convid、
// SDK Core pkg/utils/convid.go、Android ConversationIds、iOS ConversationIDs 一致。
//
//   - 单聊：si_<较小的 userID>$<较大的 userID>
//   - 群聊：sg_<groupID>（groupID 自带 g_ 前缀）
//
// 1.0 用 "_" 拼接，userID 自带的 "u_" 会和分隔符撞车（"si_u_A_u_B" 无法切开），因此改成 "$"。
// 分隔符不能用 "."：SDK Core 本地库按 im_message_<conversationID> 建表，GORM 会把 "." 当 schema 分隔符。
export const CONVERSATION_ID_SEPARATOR = '$';

export function directConversationID(a: string, b: string): string {
  return `si_${[a, b].sort().join(CONVERSATION_ID_SEPARATOR)}`;
}
export function groupConversationID(groupID: string): string { return `sg_${groupID}`; }

// 解析单聊会话里的对方。1.1 用 "$" 分隔，可以直接切开；
// 旧格式（"_" 拼接）无法无歧义解析，返回空，调用方应改用会话记录里的 peerID。
export function conversationPeer(conversationID: string, selfID: string): string {
  if (!conversationID.startsWith('si_')) return '';
  const parts = conversationID.slice(3).split(CONVERSATION_ID_SEPARATOR);
  if (parts.length !== 2 || !parts[0] || !parts[1]) return '';
  const [a, b] = parts;
  if (a === b) return selfID && a === selfID ? a : '';
  if (a === selfID) return b;
  if (b === selfID) return a;
  return '';
}
// "给自己发消息"的会话：si_<me>$<me>（类似微信文件传输助手）。
export function isSelfConversation(conversationID: string, userID: string): boolean {
  return conversationID === directConversationID(userID, userID);
}