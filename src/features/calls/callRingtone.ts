import { CallState, type ServerCall } from '../../services/rtc/client';

function isWaitingState(state: number): boolean {
  return Number(state) === CallState.Initiating || Number(state) === CallState.Ringing;
}

/**
 * 当前应该循环播放 live.wav 的通话 callID：
 * - 主叫侧：本机发起且仍处于呼叫中/等待接听（对齐 Android 主叫回铃音）；
 * - 被叫侧：来电列表中仍处于振铃状态的来电。
 * 空字符串表示停止铃声。Web 端目前只实现单聊通话，群通话暂无客户端信令链路。
 */
export function waitingRingtoneCallID(
  active: ServerCall | null,
  incoming: ServerCall[],
  userID: string,
  ringEnabled: boolean,
): string {
  if (!ringEnabled || !userID) return '';
  if (active && active.callerID === userID && isWaitingState(active.state) && !(Number(active.answeredTime) > 0)) {
    return active.callID;
  }
  const incomingRinging = incoming.find((item) => (
    item.calleeID === userID && isWaitingState(item.state) && !(Number(item.answeredTime) > 0)
  ));
  return incomingRinging?.callID ?? '';
}