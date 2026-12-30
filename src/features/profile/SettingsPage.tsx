import { useCallback, useEffect, useState } from 'react';
import {
  Alert, Box, Button, Chip, Divider, List, ListItem, ListItemText, Paper, Snackbar, Stack, Switch, Typography,
} from '@mui/material';
import { useNavigate } from 'react-router-dom';
import { aimClient } from '../../services/aim/client';
import { clearQrCredentials } from '../../services/auth/qrLogin';
import { soundPlayer, type SoundKind } from '../../services/soundPlayer';
import {
  notificationSupport, requestNotificationPermission, showSystemNotification,
} from '../../services/systemNotify';
import { useUiStore } from '../../stores/ui';
import { clearAllDrafts } from '../../utils/drafts';
import { APP_NAME, APP_VERSION } from '../../config';

type NotificationPermissionState = NotificationPermission | 'unsupported';

function readPermission(): NotificationPermissionState {
  return notificationSupport();
}

function permissionLabel(permission: NotificationPermissionState): string {
  if (permission === 'unsupported') return '当前浏览器不支持系统通知';
  if (permission === 'granted') return '已授权';
  if (permission === 'denied') return '已拒绝';
  return '未授权';
}

export function SettingsPage() {
  const navigate = useNavigate();
  const themeMode = useUiStore((s) => s.themeMode);
  const setThemeMode = useUiStore((s) => s.setThemeMode);
  const notifyEnabled = useUiStore((s) => s.notifyEnabled);
  const setNotifyEnabled = useUiStore((s) => s.setNotifyEnabled);
  const soundEnabled = useUiStore((s) => s.soundEnabled);
  const setSoundEnabled = useUiStore((s) => s.setSoundEnabled);
  const vibrationEnabled = useUiStore((s) => s.vibrationEnabled);
  const setVibrationEnabled = useUiStore((s) => s.setVibrationEnabled);
  const ringSoundEnabled = useUiStore((s) => s.ringSoundEnabled);
  const setRingSoundEnabled = useUiStore((s) => s.setRingSoundEnabled);
  const notifyPreview = useUiStore((s) => s.notifyPreview);
  const setNotifyPreview = useUiStore((s) => s.setNotifyPreview);
  const [permission, setPermission] = useState<NotificationPermissionState>(readPermission);
  const [toast, setToast] = useState('');
  const dark = themeMode === 'dark';
  const vibrationSupported = typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function';

  // 用户可能在地址栏/站点设置里修改通知权限，回到本页或重新获得焦点时同步状态
  useEffect(() => {
    const refresh = () => setPermission(readPermission());
    window.addEventListener('focus', refresh);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      window.removeEventListener('focus', refresh);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, []);

  const handleRequestPermission = useCallback(async () => {
    const next = await requestNotificationPermission();
    setPermission(next);
    if (next === 'granted') {
      setNotifyEnabled(true);
      setToast('系统通知权限已开启');
    } else if (next === 'denied') {
      setNotifyEnabled(false);
      setToast('浏览器已拒绝通知权限，请在站点设置中允许通知后点击“重新检查”');
    } else if (next === 'unsupported') {
      setToast('当前浏览器不支持系统通知');
    } else {
      setToast('尚未授权通知，开启时浏览器会再次请求权限');
    }
  }, [setNotifyEnabled]);

  const handleNotifyToggle = useCallback(async (checked: boolean) => {
    if (!checked) {
      setNotifyEnabled(false);
      return;
    }
    if (permission === 'unsupported') {
      setNotifyEnabled(false);
      setToast('当前浏览器不支持系统通知');
      return;
    }
    if (permission === 'denied') {
      setNotifyEnabled(false);
      setToast('浏览器已拒绝通知权限，请在站点设置中允许通知后点击“重新检查”');
      return;
    }
    let next: NotificationPermissionState = permission;
    if (next === 'default') next = await requestNotificationPermission();
    setPermission(next);
    if (next === 'granted') {
      setNotifyEnabled(true);
    } else {
      setNotifyEnabled(false);
      setToast(next === 'denied' ? '浏览器已拒绝通知权限，请在站点设置中允许通知' : '未获得通知权限，系统通知不会弹出');
    }
  }, [permission, setNotifyEnabled]);

  const previewSound = useCallback(async (kind: SoundKind) => {
    const ok = await soundPlayer.preview(kind);
    if (!ok) {
      const detail = soundPlayer.getState().lastError;
      setToast(detail ? `试听失败：${detail}` : '当前浏览器拦截了音频播放，请再点击一次页面后重试');
    }
  }, []);

  const sendTestNotification = useCallback(() => {
    if (permission !== 'granted') {
      setToast(permission === 'denied' ? '请先在站点设置中允许通知，再点击“重新检查”' : '请先开启系统通知权限');
      return;
    }
    const ok = showSystemNotification({
      title: APP_NAME,
      body: '这是一条测试通知，收到说明系统通知正常。',
      tag: 'aim-test-notification',
      silent: true,
      onClick: () => {
        try { window.focus(); } catch { /* ignore */ }
      },
    });
    setToast(ok ? '已发送测试通知' : '发送测试通知失败，请检查浏览器通知设置');
  }, [permission]);

  const logout = async () => {
    clearAllDrafts();
    await aimClient.logout();
    clearQrCredentials();
    navigate('/login');
  };

  return (
    <Box sx={{ maxWidth: 640, mx: 'auto', p: { xs: 2, md: 4 }, pb: 8 }}>
      <Typography variant="h5" style={{ fontWeight: 700 }} sx={{ mb: 3 }}>设置</Typography>

      <Paper elevation={0} sx={{ border: '1px solid', borderColor: 'divider', mb: 2 }}>
        <Box sx={{ px: 2.5, pt: 2.5 }}>
          <Typography style={{ fontWeight: 600 }}>外观</Typography>
        </Box>
        <List disablePadding>
          <ListItem>
            <ListItemText primary="深色模式" />
            <Switch checked={dark} onChange={(e) => setThemeMode(e.target.checked ? 'dark' : 'light')} slotProps={{ input: { 'aria-label': '深色模式' } }} />
          </ListItem>
        </List>
      </Paper>

      <Paper elevation={0} sx={{ border: '1px solid', borderColor: 'divider', mb: 2 }}>
        <Box sx={{ px: 2.5, pt: 2.5 }}>
          <Typography style={{ fontWeight: 600 }}>通知与提醒</Typography>
          <Typography variant="body2" color="text.secondary" sx={{ mt: 0.5 }}>
            切到其他标签页、窗口失焦或其它会话收到消息时提醒；免打扰会话不会提醒
          </Typography>
        </Box>
        <List>
          <ListItem sx={{ alignItems: 'flex-start' }}>
            <ListItemText
              primary="系统通知权限"
              secondary={permission === 'denied'
                ? '浏览器已拒绝通知。请在地址栏左侧的站点设置（锁形图标）中允许“通知”，然后返回本页或点击重新检查。'
                : permission === 'granted'
                  ? '浏览器已授权，系统通知可以正常弹出'
                  : permission === 'unsupported'
                    ? '当前浏览器不支持 Notification API，无法弹出系统通知'
                    : '首次开启时浏览器会弹出授权请求，请选择“允许”'}
            />
            <Stack direction="row" spacing={1} sx={{ flexShrink: 0, alignItems: 'center', pl: 1 }}>
              {permission === 'granted' && <Chip size="small" color="success" label={permissionLabel(permission)} />}
              {permission === 'denied' && <Chip size="small" color="error" label={permissionLabel(permission)} />}
              {permission === 'unsupported' && <Chip size="small" label="不支持" variant="outlined" />}
              {permission === 'default' && (
                <Button size="small" variant="outlined" onClick={() => void handleRequestPermission()}>开启权限</Button>
              )}
              {permission === 'denied' && (
                <Button size="small" variant="outlined" onClick={() => setPermission(readPermission())}>重新检查</Button>
              )}
              {permission === 'granted' && (
                <Button size="small" variant="outlined" onClick={sendTestNotification}>发送测试通知</Button>
              )}
            </Stack>
          </ListItem>
          <Divider component="li" />
          {notifyEnabled && permission !== 'granted' && permission !== 'unsupported' && (
            <>
              <ListItem sx={{ py: 1 }}>
                <Alert severity={permission === 'denied' ? 'error' : 'warning'} sx={{ width: '100%' }}>
                  {permission === 'denied'
                    ? '无法弹出系统通知：浏览器已拒绝通知权限，请在站点设置中允许通知后点击“重新检查”。'
                    : '系统通知尚未授权，当前不会弹出桌面通知；请点击上方“开启权限”。'}
                </Alert>
              </ListItem>
              <Divider component="li" />
            </>
          )}
          <ListItem>
            <ListItemText
              primary="接收新消息通知"
              secondary={permission === 'granted'
                ? (notifyEnabled ? '已开启，后台或其它会话收到消息时弹出系统通知' : '已关闭，不会弹出系统通知')
                : permission === 'denied'
                  ? '浏览器已拒绝通知权限，需先在站点设置中允许通知'
                  : permission === 'unsupported'
                    ? '当前浏览器不支持系统通知'
                    : '开启时自动请求浏览器通知权限'}
            />
            <Switch
              checked={notifyEnabled && permission === 'granted'}
              disabled={permission === 'unsupported' || permission === 'denied'}
              onChange={(e) => void handleNotifyToggle(e.target.checked)}
              slotProps={{ input: { 'aria-label': '接收新消息通知' } }}
            />
          </ListItem>
          <Divider component="li" />
          <ListItem>
            <ListItemText primary="通知显示消息预览" secondary="关闭后桌面通知只显示“你收到一条新消息”，不展示发送者和正文" />
            <Switch checked={notifyPreview} onChange={(e) => setNotifyPreview(e.target.checked)} slotProps={{ input: { 'aria-label': '通知显示消息预览' } }} />
          </ListItem>
          <Divider component="li" />
          <ListItem>
            <ListItemText primary="新消息提示音" secondary="收到新消息时播放 message.wav；首次播放会在任意点击或按键后自动解锁" />
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexShrink: 0 }}>
              <Button size="small" onClick={() => void previewSound('message')}>试听</Button>
              <Switch checked={soundEnabled} onChange={(e) => setSoundEnabled(e.target.checked)} slotProps={{ input: { 'aria-label': '新消息提示音' } }} />
            </Stack>
          </ListItem>
          <Divider component="li" />
          <ListItem>
            <ListItemText
              primary="新消息震动"
              secondary={vibrationSupported ? '收到新消息时触发短震动；部分浏览器要求页面已进行过交互' : '当前浏览器不支持震动反馈'}
            />
            <Switch
              checked={vibrationEnabled && vibrationSupported}
              disabled={!vibrationSupported}
              onChange={(e) => setVibrationEnabled(e.target.checked)}
              slotProps={{ input: { 'aria-label': '新消息震动' } }}
            />
          </ListItem>
          <Divider component="li" />
          <ListItem>
            <ListItemText primary="语音/视频来电铃声" secondary="收到来电时循环播放 live.wav，接听、拒绝、挂断或取消后停止" />
            <Stack direction="row" spacing={1} sx={{ alignItems: 'center', flexShrink: 0 }}>
              <Button size="small" onClick={() => void previewSound('live')}>试听</Button>
              <Switch checked={ringSoundEnabled} onChange={(e) => setRingSoundEnabled(e.target.checked)} slotProps={{ input: { 'aria-label': '语音/视频来电铃声' } }} />
            </Stack>
          </ListItem>
        </List>
      </Paper>

      <Paper elevation={0} sx={{ border: '1px solid', borderColor: 'divider' }}>
        <List disablePadding>
          <ListItem sx={{ py: 1.5 }}>
            <Button fullWidth color="error" variant="outlined" onClick={() => void logout()}>退出登录</Button>
          </ListItem>
        </List>
      </Paper>
      <Typography variant="caption" color="text.secondary" sx={{ display: 'block', textAlign: 'center', mt: 2 }}>
        {APP_NAME} Web {APP_VERSION}
      </Typography>
      <Snackbar open={Boolean(toast)} autoHideDuration={3200} onClose={() => setToast('')} message={toast} />
    </Box>
  );
}