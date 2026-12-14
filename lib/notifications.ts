export type NotificationType = 'success' | 'info' | 'warning' | 'error' | 'sync';

export interface AppNotification {
  id: string;
  message: string;
  type: NotificationType;
  duration: number;
  actionLabel?: string;
  onAction?: () => void;
  deepLink?: string;
  timestamp: number;
}

export interface ShowNotificationOptions {
  id?: string;
  title?: string;
  message: string;
  details?: string;
  type?: NotificationType;
  duration?: number;
  actionLabel?: string;
  onAction?: () => void;
  deepLink?: string;
}

type NotificationListener = (notification: AppNotification | null) => void;
type BottomNavListener = (visible: boolean) => void;

const DEFAULT_DURATIONS: Record<NotificationType, number> = {
  success: 2400,
  info: 2600,
  warning: 3400,
  error: 3800,
  sync: 0,
};

function formatSingleLineMessage(raw: string): string {
  return raw
    .replace(/\r?\n+/g, ' · ')
    .replace(/\s{2,}/g, ' ')
    .trim();
}

function formatSingleLineActionLabel(raw?: string): string | undefined {
  if (!raw) return undefined;
  const cleaned = raw.replace(/\r?\n+/g, ' ').replace(/\s{2,}/g, ' ').trim();
  return cleaned || undefined;
}

let currentNotification: AppNotification | null = null;
let bottomNavVisible = false;
let autoDismissTimer: ReturnType<typeof setTimeout> | null = null;
let offlineSyncSuppressedUntil = 0;

const notificationListeners = new Set<NotificationListener>();
const bottomNavListeners = new Set<BottomNavListener>();

export function suppressOfflineSyncNotifications(durationMs = 5000): void {
  const until = Date.now() + Math.max(0, durationMs);
  if (until > offlineSyncSuppressedUntil) {
    offlineSyncSuppressedUntil = until;
  }
  if (currentNotification?.id === 'cloud-sync') {
    dismissNotification('cloud-sync');
  }
}

export function isOfflineSyncNotificationSuppressed(): boolean {
  return Date.now() < offlineSyncSuppressedUntil;
}

function emitNotification() {
  notificationListeners.forEach((listener) => {
    listener(currentNotification);
  });
}

function clearAutoDismissTimer() {
  if (autoDismissTimer !== null) {
    clearTimeout(autoDismissTimer);
    autoDismissTimer = null;
  }
}

export function showNotification(options: ShowNotificationOptions): string {
  if (options.type === 'sync') {
    return options.id || 'sync-disabled';
  }
  if (options.id === 'cloud-sync' && isOfflineSyncNotificationSuppressed()) {
    return options.id;
  }

  const type: NotificationType = options.type ?? 'info';
  const duration =
    typeof options.duration === 'number'
      ? Math.max(0, options.duration)
      : options.deepLink
      ? Math.max(DEFAULT_DURATIONS[type], 4500)
      : DEFAULT_DURATIONS[type];

  const normalizedMessage = formatSingleLineMessage(
    options.message || options.title || ''
  );
  if (!normalizedMessage) {
    return options.id || 'empty-toast';
  }

  const timestamp = Date.now();
  const id = options.id || `notif-${timestamp}-${Math.random().toString(36).slice(2, 6)}`;

  clearAutoDismissTimer();

  currentNotification = {
    id,
    message: normalizedMessage,
    type,
    duration,
    actionLabel: formatSingleLineActionLabel(options.actionLabel),
    onAction: options.onAction,
    deepLink: options.deepLink,
    timestamp,
  };

  emitNotification();

  if (duration > 0) {
    autoDismissTimer = setTimeout(() => {
      if (currentNotification && currentNotification.id === id && currentNotification.timestamp === timestamp) {
        currentNotification = null;
        autoDismissTimer = null;
        emitNotification();
      }
    }, duration);
  }

  return id;
}

export function dismissNotification(id?: string): void {
  if (!currentNotification) return;
  if (id && currentNotification.id !== id) return;
  clearAutoDismissTimer();
  currentNotification = null;
  emitNotification();
}

export function getActiveNotification(): AppNotification | null {
  return currentNotification;
}

export function subscribeNotifications(listener: NotificationListener): () => void {
  notificationListeners.add(listener);
  listener(currentNotification);
  return () => {
    notificationListeners.delete(listener);
  };
}

export function setBottomNavVisible(visible: boolean): void {
  if (bottomNavVisible === visible) return;
  bottomNavVisible = visible;
  bottomNavListeners.forEach((listener) => {
    listener(bottomNavVisible);
  });
}

export function getBottomNavVisible(): boolean {
  return bottomNavVisible;
}

export function subscribeBottomNavVisibility(listener: BottomNavListener): () => void {
  bottomNavListeners.add(listener);
  listener(bottomNavVisible);
  return () => {
    bottomNavListeners.delete(listener);
  };
}
