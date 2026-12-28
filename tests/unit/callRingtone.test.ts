import { describe, expect, it } from 'vitest';
import { waitingRingtoneCallID } from '../../src/features/calls/callRingtone';
import { CallState, type ServerCall } from '../../src/services/rtc/client';

function call(overrides: Partial<ServerCall> = {}): ServerCall {
  return {
    callID: 'call-1',
    roomName: 'room-1',
    callType: 1,
    callerID: 'me',
    calleeID: 'peer',
    callerDevice: 'web',
    calleeDevice: 'android',
    state: CallState.Ringing,
    endReason: '',
    createTime: 1,
    updateTime: 1,
    answeredTime: 0,
    endTime: 0,
    ...overrides,
  };
}

describe('Web 通话铃声判定', () => {
  it('主叫侧呼叫中/等待接听时播放回铃音', () => {
    expect(waitingRingtoneCallID(call({ state: CallState.Initiating }), [], 'me', true)).toBe('call-1');
    expect(waitingRingtoneCallID(call({ state: CallState.Ringing }), [], 'me', true)).toBe('call-1');
  });

  it('主叫接通、结束或已记录接听时间后停止回铃音', () => {
    expect(waitingRingtoneCallID(call({ state: CallState.Connected }), [], 'me', true)).toBe('');
    expect(waitingRingtoneCallID(call({ state: CallState.Cancelled }), [], 'me', true)).toBe('');
    expect(waitingRingtoneCallID(call({ state: CallState.Ringing, answeredTime: 100 }), [], 'me', true)).toBe('');
  });

  it('被叫侧继续支持来电铃声', () => {
    const incoming = call({ callID: 'call-in', callerID: 'peer', calleeID: 'me', state: CallState.Ringing });
    expect(waitingRingtoneCallID(null, [incoming], 'me', true)).toBe('call-in');
  });

  it('关闭铃声/消息声音后不播放', () => {
    expect(waitingRingtoneCallID(call(), [], 'me', false)).toBe('');
    expect(waitingRingtoneCallID(null, [call({ callID: 'call-in', calleeID: 'me' })], 'me', false)).toBe('');
  });

  it('非本机发起的活跃通话不当作主叫回铃音', () => {
    expect(waitingRingtoneCallID(call({ callerID: 'peer', calleeID: 'me' }), [], 'me', true)).toBe('');
  });
});