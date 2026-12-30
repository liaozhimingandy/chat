/**
 * 浏览器系统通知封装。
 * 页面切到其他标签、窗口失焦或浏览器最小化时，由事件回调触发系统通知；
 * 点击通知会将窗口置前并执行回调（跳转到对应会话）。
 */

export interface SystemNotificationOptions {
  title: string;
  body: string;
  tag: string;
  silent?: boolean;
  /** 通知左侧大头像（单聊/群聊头像）；未提供时回落为应用图标 */
  icon?: string;
  onClick?: () => void;
}

export function appIconURL(): string {
  const base = import.meta.env.BASE_URL || '/';
  const prefix = base.endsWith('/') ? base : `${base}/`;
  return `${prefix}favicon.png`;
}

export function notificationSupport(): NotificationPermission | 'unsupported' {
  if (typeof Notification === 'undefined') return 'unsupported';
  return Notification.permission;
}

/** 在用户手势内请求浏览器通知权限；不支持或请求失败时返回当前状态。 */
export async function requestNotificationPermission(): Promise<NotificationPermission | 'unsupported'> {
  if (typeof Notification === 'undefined') return 'unsupported';
  if (Notification.permission !== 'default') return Notification.permission;
  try {
    return await Notification.requestPermission();
  } catch {
    return Notification.permission;
  }
}

/** 当前页面是否不处于前台（切换标签页、浏览器最小化、窗口失焦）。 */
export function isPageBackgrounded(): boolean {
  if (typeof document === 'undefined') return false;
  return document.hidden || !document.hasFocus();
}

export function showSystemNotification(options: SystemNotificationOptions): boolean {
  if (typeof Notification === 'undefined' || Notification.permission !== 'granted') return false;
  try {
    const appIcon = appIconURL();
    const notification = new Notification(options.title, {
      body: options.body,
      tag: options.tag,
      icon: options.icon || appIcon,
      // 右下角角标固定为应用图标，与移动端“用户头像 + App 角标”的通知观感保持一致
      badge: appIcon,
      silent: options.silent ?? false,
    });
    notification.onclick = () => {
      try { window.focus(); } catch { /* 某些环境不允许聚焦窗口 */ }
      try { options.onClick?.(); } finally { notification.close(); }
    };
    return true;
  } catch {
    return false;
  }
}